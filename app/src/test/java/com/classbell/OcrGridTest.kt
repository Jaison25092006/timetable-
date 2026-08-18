package com.classbell

import com.classbell.data.model.DayOfWeek
import com.classbell.ocr.CellParser
import com.classbell.ocr.GridReconstructor
import com.classbell.ocr.OcrLine
import com.classbell.ocr.OcrResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grid logic is the riskiest part of the scan feature and the easiest to get
 * subtly wrong, so it is tested against synthetic OCR output that mirrors the
 * real timetable's geometry.
 */
class OcrGridTest {

    /* ---------------- fixture ---------------- */

    // Columns at x = 150, 350, 550, 750 for HOUR 1..4; rows at y = 200, 320, 440.
    private fun line(text: String, cx: Int, cy: Int, w: Int = 120, h: Int = 30) = OcrLine(
        text = text,
        left = cx - w / 2,
        top = cy - h / 2,
        right = cx + w / 2,
        bottom = cy + h / 2
    )

    private val headerY = 100
    private fun header(hour: Int, cx: Int) = line("HOUR $hour", cx, headerY, w = 90)

    private fun sampleGrid(): OcrResult {
        val lines = mutableListOf<OcrLine>()
        // Header row
        lines += header(1, 150)
        lines += header(2, 350)
        lines += header(3, 550)
        lines += header(4, 750)
        // Day column at x = 40
        lines += line("MON", 40, 200, w = 70)
        lines += line("TUE", 40, 320, w = 70)
        lines += line("WED", 40, 440, w = 70)
        // Monday content
        lines += line("Assembly", 150, 200)
        lines += line("23CS2046 Theory of Computation", 350, 195, w = 180)
        lines += line("Batch 6 - CSE - CSLH007", 350, 215, w = 180)
        // Tuesday content
        lines += line("23CS2013 Database Management Systems", 350, 315, w = 180)
        lines += line("Batch 2 - CSLH401", 350, 335, w = 180)
        // Wednesday: a two-hour lab across H3 and H4
        lines += line("23CS2049 Web Technology Lab", 550, 435, w = 180)
        lines += line("Batch 4 - IOT Lab", 550, 455, w = 180)
        lines += line("23CS2049 Web Technology Lab", 750, 435, w = 180)
        lines += line("Batch 4 - IOT Lab", 750, 455, w = 180)

        return OcrResult(lines, imageWidth = 900, imageHeight = 520)
    }

    /* ---------------- reconstruction ---------------- */

    @Test
    fun detectsColumnsAndRowsFromHeadersAndDayLabels() {
        val result = GridReconstructor.reconstruct(sampleGrid())
        assertEquals(listOf(1, 2, 3, 4), result.diagnostics.hoursDetected)
        assertEquals(
            listOf(DayOfWeek.MON, DayOfWeek.TUE, DayOfWeek.WED),
            result.diagnostics.daysDetected
        )
        assertEquals(GridReconstructor.Quality.GOOD, result.diagnostics.quality)
    }

    @Test
    fun assignsEachCellToTheRightDayAndHour() {
        val cells = GridReconstructor.reconstruct(sampleGrid()).cells

        val assembly = cells.single { it.day == DayOfWeek.MON && it.hour == 1 }
        assertEquals("Assembly", assembly.parsed.course)

        val toc = cells.single { it.day == DayOfWeek.MON && it.hour == 2 }
        assertEquals("23CS2046", toc.parsed.courseCode)
        assertEquals("CSLH007", toc.parsed.room)

        val dbms = cells.single { it.day == DayOfWeek.TUE && it.hour == 2 }
        assertEquals("23CS2013", dbms.parsed.courseCode)
        assertEquals("CSLH401", dbms.parsed.room)
    }

    @Test
    fun multipleLinesInOneCellAreGroupedTogether() {
        val cells = GridReconstructor.reconstruct(sampleGrid()).cells
        val toc = cells.single { it.day == DayOfWeek.MON && it.hour == 2 }
        // The course line and the batch/room line both belong to this one cell.
        assertTrue(toc.parsed.course.contains("Theory of Computation"))
        assertTrue(toc.parsed.batch.contains("Batch 6"))
    }

    @Test
    fun aTwoHourLabAppearsInBothHoursSoTheAppCanCollapseIt() {
        // The reconstructor reports what is on the page; block collapsing is the
        // existing app rule and runs later on identical adjacent course text.
        val cells = GridReconstructor.reconstruct(sampleGrid()).cells
        val h3 = cells.single { it.day == DayOfWeek.WED && it.hour == 3 }
        val h4 = cells.single { it.day == DayOfWeek.WED && it.hour == 4 }
        assertEquals(h3.parsed.course, h4.parsed.course)
        assertEquals("IOT Lab", h3.parsed.room)
    }

    @Test
    fun contentAboveTheHeaderRowIsIgnored() {
        val base = sampleGrid()
        val withTitle = base.copy(
            lines = base.lines + line("Class Time Table List", 450, 30, w = 300)
        )
        val cells = GridReconstructor.reconstruct(withTitle).cells
        assertTrue(cells.none { it.parsed.course.contains("Time Table List") })
    }

    @Test
    fun emptyCellsSimplyDoNotAppear() {
        val cells = GridReconstructor.reconstruct(sampleGrid()).cells
        // Monday has nothing in H3 or H4.
        assertTrue(cells.none { it.day == DayOfWeek.MON && it.hour == 3 })
        assertTrue(cells.none { it.day == DayOfWeek.MON && it.hour == 4 })
    }

    @Test
    fun aPhotoWithNoGridFailsCleanlyInsteadOfGuessing() {
        val junk = OcrResult(
            lines = listOf(line("shopping list", 100, 100), line("milk", 100, 140)),
            imageWidth = 400,
            imageHeight = 400
        )
        val result = GridReconstructor.reconstruct(junk)
        assertEquals(GridReconstructor.Quality.FAILED, result.diagnostics.quality)
        assertTrue(result.cells.isEmpty())
        assertFalse(result.isUsable)
    }

    @Test
    fun emptyOcrOutputDoesNotCrash() {
        val result = GridReconstructor.reconstruct(OcrResult(emptyList(), 0, 0))
        assertEquals(GridReconstructor.Quality.FAILED, result.diagnostics.quality)
    }

    /* ---------------- wrapped header repair ---------------- */

    @Test
    fun aHeaderSplitOntoTwoLinesIsStitchedBackTogether() {
        // "HOUR 6" wrapping to "HOUR" / "6" is common and would otherwise lose the
        // entire column.
        val lines = listOf(
            line("HOUR", 550, 90, w = 70, h = 24),
            line("6", 550, 118, w = 20, h = 24)
        )
        val merged = GridReconstructor.mergeWrappedHourHeaders(lines)
        assertEquals(1, merged.size)
        assertEquals("HOUR 6", merged.single().text)
    }

    @Test
    fun aNumberFarFromTheWordIsNotStitched() {
        val lines = listOf(
            line("HOUR", 550, 90, w = 70, h = 24),
            // Way down the page — this is a class, not the header's other half.
            line("6", 550, 400, w = 20, h = 24)
        )
        val merged = GridReconstructor.mergeWrappedHourHeaders(lines)
        assertEquals(2, merged.size)
    }

    @Test
    fun wrappedHeadersStillProduceUsableColumns() {
        val base = sampleGrid()
        val split = base.lines.filterNot { it.text == "HOUR 3" } +
            line("HOUR", 550, 88, w = 70, h = 22) +
            line("3", 550, 112, w = 20, h = 22)

        val result = GridReconstructor.reconstruct(base.copy(lines = split))
        assertTrue(3 in result.diagnostics.hoursDetected)
        assertNotNull(result.cells.firstOrNull { it.day == DayOfWeek.WED && it.hour == 3 })
    }

    /* ---------------- cell parsing ---------------- */

    @Test
    fun parsesTheFullCourseBatchRoomShape() {
        val cell = CellParser.parse(
            listOf("23CS2014 Database Management Systems Lab", "Batch 4 CTC II - Lab 12")
        )
        assertEquals("23CS2014", cell.courseCode)
        assertEquals("Lab 12", cell.room)
        assertEquals("Batch 4 CTC II", cell.batch)
        assertTrue(cell.course.startsWith("23CS2014 Database Management Systems Lab"))
        assertFalse(cell.needsReview)
    }

    @Test
    fun roomIsExtractedBeforeTheCourseCodeSoRoomsAreNotMistakenForCodes() {
        // CSLH007 matches the course-code shape too; order of extraction is what
        // keeps them straight.
        val cell = CellParser.parse(listOf("23CS2046 Theory of Computation Batch 6 - CSE - CSLH007"))
        assertEquals("CSLH007", cell.room)
        assertEquals("23CS2046", cell.courseCode)
        assertEquals("Batch 6 - CSE", cell.batch)
    }

    @Test
    fun handlesLetterPrefixedCodesLikeSip() {
        val cell = CellParser.parse(listOf("SIP2912 Summer Internship Program Batch 8 - Lecture Hall I"))
        assertEquals("SIP2912", cell.courseCode)
        assertEquals("Lecture Hall I", cell.room)
    }

    @Test
    fun assemblyIsNotFlaggedForReviewDespiteHavingNoCode() {
        val cell = CellParser.parse(listOf("Assembly"))
        assertEquals("Assembly", cell.course)
        assertNull(cell.courseCode)
        assertFalse("Assembly should not be flagged", cell.needsReview)
    }

    @Test
    fun anUnrecognisableCellIsFlaggedRatherThanGuessed() {
        val cell = CellParser.parse(listOf("smudged blur"))
        assertTrue(cell.needsReview)
        assertNull(cell.courseCode)
    }

    @Test
    fun missingFieldsComeBackBlankNotNull() {
        val cell = CellParser.parse(listOf("23CS2037 Quantum Computing"))
        assertEquals("", cell.room)
        assertEquals("", cell.batch)
        assertEquals("23CS2037", cell.courseCode)
    }

    @Test
    fun emptyCellParsesToNothingWithoutBeingFlagged() {
        val cell = CellParser.parse(emptyList())
        assertEquals("", cell.course)
        assertFalse(cell.needsReview)
    }

    @Test
    fun repairsTheClassicOcrDigitConfusions() {
        // O for 0 and I for 1 inside a code-shaped token.
        assertEquals("23CS2046", CellParser.repairCodeDigits("23CS2O46"))
        assertEquals("21SE2010", CellParser.repairCodeDigits("21SE2O1O"))
        // Ordinary words must be left alone.
        assertEquals("Theory of Computation", CellParser.repairCodeDigits("Theory of Computation"))
        assertEquals("IOT Lab", CellParser.repairCodeDigits("IOT Lab"))
    }

    @Test
    fun repairedCodesActuallyParse() {
        val cell = CellParser.parse(listOf("23CS2O46 Theory of Computation Batch 6 - CSLH007"))
        assertEquals("23CS2046", cell.courseCode)
        assertFalse(cell.needsReview)
    }

    @Test
    fun variousRoomFormatsAreRecognised() {
        fun roomOf(text: String) = CellParser.parse(listOf(text)).room
        assertEquals("CSLH401", roomOf("23CS2013 DBMS Batch 2 - CSLH401"))
        assertEquals("Lab 12", roomOf("23CS2014 DBMS Lab Batch 4 - Lab 12"))
        assertEquals("IOT Lab", roomOf("23CS2049 WT Lab Batch 4 - IOT Lab"))
        assertEquals("Lecture Hall I", roomOf("21SE2010 Mentor Batch 128 - Lecture Hall I"))
    }

    @Test
    fun separatorsFromOcrAreNormalised() {
        // Middle dots, pipes and en dashes all show up depending on the font.
        val withDots = CellParser.parse(listOf("23CS2013 DBMS · Batch 2 · CSLH401"))
        val withPipes = CellParser.parse(listOf("23CS2013 DBMS | Batch 2 | CSLH401"))
        assertEquals(withDots.room, withPipes.room)
        assertEquals(withDots.courseCode, withPipes.courseCode)
        assertEquals("Batch 2", withDots.batch)
    }
}
