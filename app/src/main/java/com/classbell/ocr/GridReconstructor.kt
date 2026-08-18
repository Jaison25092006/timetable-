package com.classbell.ocr

import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.Periods

/**
 * Rebuilds a timetable table from positioned OCR lines.
 *
 * ## Why this is done geometrically
 * OCR returns text in *reading order*, which on a grid is meaningless — it will
 * happily emit "Monday Assembly 23CS2046 Theory Tuesday..." with no indication of
 * which cell anything belonged to. The only reliable structure is where the ink
 * physically sits, so every step below works from bounding boxes:
 *
 *  1. find the `HOUR n` headers        -> they define the **column** x-ranges
 *  2. find the `MON`..`SAT` labels     -> they define the **row** y-ranges
 *  3. drop every other line into the (column, row) its centre lands in
 *  4. parse each cell's collected lines into course / batch / room
 *
 * Bands are derived from the *midpoints between adjacent headers* rather than
 * from the header boxes themselves, because a header box is only as wide as the
 * words "HOUR 4" while its column is much wider.
 */
object GridReconstructor {

    /** How confident we are that this was a timetable at all. */
    enum class Quality {
        /** Enough structure and cells to be worth reviewing. */
        GOOD,

        /** Some structure, but sparse — warn the user before they review. */
        PARTIAL,

        /** No usable grid; tell them to retake or enter it manually. */
        FAILED
    }

    data class Diagnostics(
        val hoursDetected: List<Int>,
        val daysDetected: List<DayOfWeek>,
        val linesTotal: Int,
        val linesPlaced: Int,
        val cellsFound: Int,
        val cellsNeedingReview: Int,
        val quality: Quality
    ) {
        val message: String
            get() = when (quality) {
                Quality.GOOD ->
                    "Found ${daysDetected.size} days and ${hoursDetected.size} hour columns."

                Quality.PARTIAL ->
                    "Only found ${daysDetected.size} day rows and " +
                        "${hoursDetected.size} hour columns — check the result carefully."

                Quality.FAILED ->
                    "Couldn't find the timetable grid in that image."
            }
    }

    /** One cell, located and parsed. */
    data class GridCell(
        val day: DayOfWeek,
        val hour: Int,
        val parsed: ParsedCell
    )

    data class GridResult(
        val cells: List<GridCell>,
        val diagnostics: Diagnostics
    ) {
        val isUsable: Boolean get() = diagnostics.quality != Quality.FAILED
    }

    /* ------------------------------------------------------------------ */
    /*  Header / label recognition                                        */
    /* ------------------------------------------------------------------ */

    /** `HOUR 4`, `HR 4`, `H4`, or a bare `4` once merged with a stray "HOUR". */
    private val HOUR_HEADER = Regex(
        """^(?:HOUR|HR|H)\s*[.:]?\s*(\d{1,2})$""",
        RegexOption.IGNORE_CASE
    )

    /** The word on its own — ML Kit wraps "HOUR 6" onto two lines surprisingly often. */
    private val HOUR_WORD = Regex("""^(?:HOUR|HR)$""", RegexOption.IGNORE_CASE)
    private val BARE_NUMBER = Regex("""^(\d{1,2})$""")

    private val DAY_TOKENS: Map<String, DayOfWeek> = mapOf(
        "mon" to DayOfWeek.MON, "monday" to DayOfWeek.MON,
        "tue" to DayOfWeek.TUE, "tues" to DayOfWeek.TUE, "tuesday" to DayOfWeek.TUE,
        "wed" to DayOfWeek.WED, "weds" to DayOfWeek.WED, "wednesday" to DayOfWeek.WED,
        "thu" to DayOfWeek.THU, "thur" to DayOfWeek.THU, "thurs" to DayOfWeek.THU,
        "thursday" to DayOfWeek.THU,
        "fri" to DayOfWeek.FRI, "friday" to DayOfWeek.FRI,
        "sat" to DayOfWeek.SAT, "saturday" to DayOfWeek.SAT
    )

    private fun dayOf(text: String): DayOfWeek? =
        DAY_TOKENS[text.trim().trim('.', ':', '-').lowercase()]

    /* ------------------------------------------------------------------ */
    /*  Main entry point                                                  */
    /* ------------------------------------------------------------------ */

    fun reconstruct(result: OcrResult): GridResult {
        if (result.isEmpty) {
            return GridResult(
                emptyList(),
                Diagnostics(emptyList(), emptyList(), 0, 0, 0, 0, Quality.FAILED)
            )
        }

        val lines = mergeWrappedHourHeaders(result.lines)

        // --- 1. Column anchors: the hour headers -------------------------
        val hourAnchors = lines.mapNotNull { line ->
            HOUR_HEADER.find(line.text.trim())?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it in Periods.HOURS }
                ?.let { hour -> hour to line }
        }
            // A header can be detected twice (e.g. a repeated footer row); keep the
            // topmost occurrence, which is the real header.
            .groupBy { it.first }
            .mapValues { (_, matches) -> matches.minByOrNull { it.second.top }!!.second }
            .toList()
            .sortedBy { it.second.centerX }

        // --- 2. Row anchors: the day labels ------------------------------
        val dayAnchors = lines.mapNotNull { line ->
            dayOf(line.text)?.let { day -> day to line }
        }
            .groupBy { it.first }
            .mapValues { (_, matches) -> matches.minByOrNull { it.second.left }!!.second }
            .toList()
            .sortedBy { it.second.centerY }

        val quality = when {
            hourAnchors.size >= 3 && dayAnchors.size >= 3 -> Quality.GOOD
            hourAnchors.size >= 2 && dayAnchors.size >= 2 -> Quality.PARTIAL
            else -> Quality.FAILED
        }

        if (quality == Quality.FAILED) {
            return GridResult(
                emptyList(),
                Diagnostics(
                    hoursDetected = hourAnchors.map { it.first }.sorted(),
                    daysDetected = dayAnchors.map { it.first },
                    linesTotal = lines.size,
                    linesPlaced = 0,
                    cellsFound = 0,
                    cellsNeedingReview = 0,
                    quality = Quality.FAILED
                )
            )
        }

        // --- 3. Turn anchors into bands ----------------------------------
        val columns = buildColumnBands(hourAnchors, result.imageWidth)
        val rows = buildRowBands(dayAnchors, result.imageHeight, hourAnchors)

        // --- 4. Drop every remaining line into a cell --------------------
        val anchorLines = (hourAnchors.map { it.second } + dayAnchors.map { it.second }).toSet()
        val buckets = linkedMapOf<Pair<DayOfWeek, Int>, MutableList<OcrLine>>()
        var placed = 0

        for (line in lines) {
            if (line in anchorLines) continue

            val column = columns.firstOrNull { line.centerX in it.left..it.right } ?: continue
            val row = rows.firstOrNull { line.centerY in it.top..it.bottom } ?: continue

            buckets.getOrPut(row.day to column.hour) { mutableListOf() }.add(line)
            placed++
        }

        // --- 5. Parse each bucket ----------------------------------------
        val cells = buckets.mapNotNull { (key, cellLines) ->
            val (day, hour) = key
            // Reading order within a cell: top to bottom, then left to right.
            val ordered = cellLines.sortedWith(compareBy({ it.top }, { it.left }))
            val parsed = CellParser.parse(ordered.map { it.text })
            if (parsed.course.isBlank()) null else GridCell(day, hour, parsed)
        }.sortedWith(compareBy({ it.day.ordinal }, { it.hour }))

        return GridResult(
            cells = cells,
            diagnostics = Diagnostics(
                hoursDetected = hourAnchors.map { it.first }.sorted(),
                daysDetected = dayAnchors.map { it.first },
                linesTotal = lines.size,
                linesPlaced = placed,
                cellsFound = cells.size,
                cellsNeedingReview = cells.count { it.parsed.needsReview },
                quality = if (cells.size < 3) Quality.PARTIAL else quality
            )
        )
    }

    /* ------------------------------------------------------------------ */
    /*  Band construction                                                 */
    /* ------------------------------------------------------------------ */

    data class ColumnBand(val hour: Int, val left: Int, val right: Int)
    data class RowBand(val day: DayOfWeek, val top: Int, val bottom: Int)

    /**
     * A column runs from the midpoint between this header and the previous one to
     * the midpoint between this header and the next.
     *
     * The header box itself is useless as a boundary — "HOUR 4" is narrow while
     * its column is wide — so only the header *centres* are used.
     */
    internal fun buildColumnBands(
        anchors: List<Pair<Int, OcrLine>>,
        imageWidth: Int
    ): List<ColumnBand> = anchors.mapIndexed { index, (hour, line) ->
        val previous = anchors.getOrNull(index - 1)?.second
        val next = anchors.getOrNull(index + 1)?.second

        val left = if (previous == null) {
            // First column: reach back halfway to the left edge, but never past it.
            maxOf(0, line.centerX - (next?.let { (it.centerX - line.centerX) / 2 } ?: line.width))
        } else {
            (previous.centerX + line.centerX) / 2
        }

        val right = if (next == null) {
            imageWidth.coerceAtLeast(line.right)
        } else {
            (line.centerX + next.centerX) / 2
        }

        ColumnBand(hour, left, right)
    }

    /**
     * Rows work the same way vertically, with two adjustments:
     *  - the first row starts below the header line, so column titles are not
     *    swept into Monday;
     *  - the last row runs to the bottom of the image, since a final row's
     *    content usually extends well below its day label.
     */
    internal fun buildRowBands(
        anchors: List<Pair<DayOfWeek, OcrLine>>,
        imageHeight: Int,
        hourAnchors: List<Pair<Int, OcrLine>>
    ): List<RowBand> {
        val headerBottom = hourAnchors.maxOfOrNull { it.second.bottom } ?: 0

        return anchors.mapIndexed { index, (day, line) ->
            val previous = anchors.getOrNull(index - 1)?.second
            val next = anchors.getOrNull(index + 1)?.second

            val top = if (previous == null) {
                // Keep clear of the header row.
                maxOf(headerBottom + 1, line.top - line.height * 2)
            } else {
                (previous.centerY + line.centerY) / 2
            }

            val bottom = if (next == null) {
                imageHeight.coerceAtLeast(line.bottom)
            } else {
                (line.centerY + next.centerY) / 2
            }

            RowBand(day, top, bottom)
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Wrapped-header repair                                             */
    /* ------------------------------------------------------------------ */

    /**
     * ML Kit often splits a narrow header cell into "HOUR" and "6" on separate
     * lines. Left alone, that column would have no anchor at all and every class
     * in it would be dropped.
     *
     * Fix: pair a bare "HOUR" with a bare number that sits directly below it and
     * overlaps horizontally, and replace both with one synthetic line.
     */
    internal fun mergeWrappedHourHeaders(lines: List<OcrLine>): List<OcrLine> {
        val words = lines.withIndex().filter { HOUR_WORD.matches(it.value.text.trim()) }
        if (words.isEmpty()) return lines

        val consumed = mutableSetOf<Int>()
        val merged = mutableListOf<OcrLine>()

        for ((wordIndex, word) in words) {
            val partner = lines.withIndex().firstOrNull { (numberIndex, candidate) ->
                numberIndex !in consumed &&
                    numberIndex != wordIndex &&
                    BARE_NUMBER.matches(candidate.text.trim()) &&
                    // Directly beneath, within about two line heights...
                    candidate.top >= word.top &&
                    candidate.top - word.bottom < word.height * 2 &&
                    // ...and horizontally overlapping the word.
                    candidate.centerX in (word.left - word.width)..(word.right + word.width)
            } ?: continue

            consumed += wordIndex
            consumed += partner.index
            merged += OcrLine(
                text = "HOUR ${partner.value.text.trim()}",
                left = minOf(word.left, partner.value.left),
                top = word.top,
                right = maxOf(word.right, partner.value.right),
                bottom = partner.value.bottom
            )
        }

        if (merged.isEmpty()) return lines
        return lines.filterIndexed { index, _ -> index !in consumed } + merged
    }
}
