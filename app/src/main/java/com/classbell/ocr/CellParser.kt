package com.classbell.ocr

/**
 * Pulls structured fields out of one cell's worth of OCR text.
 *
 * Every field is optional and nothing here throws. A cell that cannot be parsed
 * comes back with blank fields and [ParsedCell.needsReview] set, which the review
 * screen surfaces — the user fixes it there rather than the app guessing.
 */
data class ParsedCell(
    val rawText: String,
    /** Full course string, e.g. "23CS2046 Theory of Computation". */
    val course: String,
    /** Just the code, when one was recognised. */
    val courseCode: String?,
    val batch: String,
    val room: String,
    /** True when nothing recognisable was found and the user should check it. */
    val needsReview: Boolean
)

object CellParser {

    /**
     * Course codes in this timetable look like `23CS2046`, `21SE2008`, `SIP2912`
     * — two digits + letters + digits, or letters + digits.
     *
     * Note this *also* matches `CSLH007`, which is a room. That ambiguity is why
     * rooms are extracted and removed first; see [parse].
     */
    private val COURSE_CODE = Regex("""\b(\d{2}[A-Z]{2,4}\d{3,4}|[A-Z]{2,4}\d{3,4})\b""")

    /**
     * Room patterns, most specific first. Kept as a small list rather than one
     * clever regex so an unfamiliar campus can have its own line added.
     */
    private val ROOM_PATTERNS = listOf(
        Regex("""\bIOT\s*Lab\b""", RegexOption.IGNORE_CASE),
        Regex("""\bLecture\s+Hall\s+[IVXLC]+\b""", RegexOption.IGNORE_CASE),
        Regex("""\bCSLH\s*\d{2,4}\b""", RegexOption.IGNORE_CASE),
        Regex("""\bLab\s*\d{1,3}\b""", RegexOption.IGNORE_CASE),
        Regex("""\bLH\s*\d{2,4}\b""", RegexOption.IGNORE_CASE),
        Regex("""\bRoom\s*\d{1,4}\b""", RegexOption.IGNORE_CASE)
    )

    /** Cells that are legitimately just a word — not parse failures. */
    private val KNOWN_LABELS = setOf(
        "assembly", "lunch", "break", "free", "library", "sports", "mentor"
    )

    /**
     * Characters OCR routinely confuses in the *digit* runs of a course code.
     * Only applied inside a code-shaped token, never to prose.
     */
    private val DIGIT_REPAIRS = mapOf('O' to '0', 'o' to '0', 'I' to '1', 'l' to '1', 'S' to '5')

    fun parse(rawLines: List<String>): ParsedCell {
        val raw = rawLines.joinToString("\n")
        // Collapse the assorted separators OCR emits into one form, and squash
        // the whitespace, so downstream indexing is predictable.
        var working = rawLines
            .joinToString(" ")
            .replace('·', '-')
            .replace('|', '-')
            .replace('–', '-')
            .replace('—', '-')
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (working.isEmpty()) {
            return ParsedCell(raw, "", null, "", "", needsReview = false)
        }

        // 1. Room first. Taking the LAST match matters: the room is at the tail of
        //    a cell, and an early false positive (a course code shaped like a room)
        //    would otherwise win.
        val room = ROOM_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.findAll(working).lastOrNull()?.value
        }?.trim().orEmpty()

        // 2. Remove it, so it cannot be mistaken for the course code.
        if (room.isNotEmpty()) {
            working = working.replace(room, " ").replace(Regex("""\s+"""), " ").trim()
        }

        // 3. "Batch ..." runs to the end of what's left.
        val batchStart = working.indexOf("Batch", ignoreCase = true)
        val batch: String
        val courseSegment: String
        if (batchStart >= 0) {
            batch = working.substring(batchStart).trimSeparators()
            courseSegment = working.substring(0, batchStart).trimSeparators()
        } else {
            batch = ""
            courseSegment = working.trimSeparators()
        }

        // 4. Course code, repaired for the usual O/0 and I/1 confusions.
        val repaired = repairCodeDigits(courseSegment)
        val code = COURSE_CODE.find(repaired)?.value

        // 5. Whatever is left of the course segment is the title.
        val title = (if (code != null) repaired.replaceFirst(code, "") else repaired)
            .trimSeparators()

        val course = listOfNotNull(code, title.takeIf { it.isNotBlank() })
            .joinToString(" ")
            .trim()

        // A cell is fine unmarked if it produced a code, or is a known one-word
        // label. Everything else gets flagged for the human to confirm.
        val isKnownLabel = course.trim().lowercase() in KNOWN_LABELS
        val needsReview = code == null && !isKnownLabel && course.isNotBlank()

        return ParsedCell(
            rawText = raw,
            course = course.ifBlank { working },
            courseCode = code,
            batch = batch,
            room = room,
            needsReview = needsReview || course.isBlank()
        )
    }

    /** Anchored form of [COURSE_CODE], used to verify a repair actually helped. */
    private val COURSE_CODE_EXACT =
        Regex("""^(\d{2}[A-Z]{2,4}\d{3,4}|[A-Z]{2,4}\d{3,4})$""")

    /**
     * Fixes letter-for-digit confusions inside code-shaped tokens only.
     *
     * "23CS2O46" becomes "23CS2046"; "Theory of Computation" is untouched.
     *
     * The repair walks inward from each end over the runs that *should* be
     * digits — at most 4 trailing and 2 leading — rather than trying to identify
     * the letter run, because the misread character is itself a letter and would
     * be swallowed by any such attempt.
     *
     * Crucially the result is only kept if it now matches the course-code shape.
     * That guard is what makes this safe to run over arbitrary words: "SCHOOL"
     * repairs to nothing valid, so the original survives.
     */
    internal fun repairCodeDigits(text: String): String =
        text.split(' ').joinToString(" ") { token -> repairToken(token) }

    private fun repairToken(token: String): String {
        if (token.isEmpty()) return token
        if (COURSE_CODE_EXACT.matches(token)) return token
        if (!token.looksLikeCourseCode()) return token

        val chars = token.toCharArray()

        // Trailing digit run (3-4 characters in a real code).
        var i = chars.lastIndex
        var tail = 0
        while (i >= 0 && tail < 4) {
            val c = chars[i]
            if (c.isDigit()) { i--; tail++; continue }
            val fix = DIGIT_REPAIRS[c] ?: break
            chars[i] = fix
            i--
            tail++
        }

        // Leading digit run (2 characters, e.g. the "23" of 23CS2046).
        var j = 0
        var head = 0
        while (j < chars.size && head < 2) {
            val c = chars[j]
            if (c.isDigit()) { j++; head++; continue }
            val fix = DIGIT_REPAIRS[c] ?: break
            chars[j] = fix
            j++
            head++
        }

        val repaired = String(chars)
        return if (COURSE_CODE_EXACT.matches(repaired)) repaired else token
    }

    /**
     * Cheap shape test: 5-10 characters, letters and digits only, containing at
     * least two of each. Good enough to avoid touching ordinary words.
     */
    private fun String.looksLikeCourseCode(): Boolean {
        if (length !in 5..10) return false
        if (!all { it.isLetterOrDigit() }) return false
        val digits = count { it.isDigit() || it in DIGIT_REPAIRS.keys }
        val letters = count { it.isLetter() }
        return digits >= 2 && letters >= 2
    }

    /** Strips the separator debris left behind after cutting fields out. */
    private fun String.trimSeparators(): String =
        trim().trim('-', '·', ',', ':', ';', ' ').trim()
}
