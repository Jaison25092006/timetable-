package com.classbell

import com.classbell.share.ClassMessage
import com.classbell.share.PhoneNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class ShareTest {

    /* ---------------- single-class message ---------------- */

    @Test
    fun singleClassMatchesTheSpecifiedFormat() {
        val message = ClassMessage.single(
            startHour = 4,
            course = "23CS2014 Database Management Systems Lab",
            batch = "Batch 4 CTC II",
            room = "Lab 12",
            start = LocalTime.of(11, 0)
        )
        assertEquals(
            "Hour 4 · 23CS2014 Database Management Systems Lab\n" +
                "Batch 4 CTC II · Lab 12\n" +
                "Starts 11:00",
            message
        )
    }

    @Test
    fun assemblyDropsTheEmptyBatchRoomLine() {
        val message = ClassMessage.single(
            startHour = 1,
            course = "Assembly",
            batch = "",
            room = "",
            start = LocalTime.of(8, 45)
        )
        // Just the name and the time, with no dangling separator line.
        assertEquals("Hour 1 · Assembly\nStarts 08:45", message)
        assertEquals(2, message.lines().size)
    }

    @Test
    fun onlyOneOfBatchOrRoomStillReadsCleanly() {
        val roomOnly = ClassMessage.single(
            startHour = 7, course = "Quantum Computing", batch = "", room = "CSLH006",
            start = LocalTime.of(14, 0)
        )
        assertEquals("Hour 7 · Quantum Computing\nCSLH006\nStarts 14:00", roomOnly)
    }

    @Test
    fun aLabBlockSharesItsStartHourAndStartTime() {
        // A lab covering H4+H5 must advertise H4 and 11:00, not H5 or the end time.
        val message = ClassMessage.single(
            startHour = 4,
            course = "23CS2049 Web Technology Lab",
            batch = "Batch 4",
            room = "IOT Lab",
            start = LocalTime.of(11, 0)
        )
        assertTrue(message.startsWith("Hour 4 · "))
        assertTrue(message.endsWith("Starts 11:00"))
    }

    /* ---------------- whole-day message ---------------- */

    @Test
    fun wholeDayMessageHasAHeaderAndOneLinePerClass() {
        val message = ClassMessage.day(
            dayLabel = "Tuesday",
            lines = listOf(
                ClassMessage.DayLine(1, 1, "Assembly", "", LocalTime.of(8, 45)),
                ClassMessage.DayLine(
                    2, 2, "23CS2013 Database Management Systems", "CSLH401",
                    LocalTime.of(9, 0)
                ),
                ClassMessage.DayLine(
                    4, 5, "23CS2014 DBMS Lab", "Lab 12", LocalTime.of(11, 0)
                )
            )
        )
        assertEquals(
            "Tuesday classes:\n" +
                "H1 · 08:45 · Assembly\n" +
                "H2 · 09:00 · 23CS2013 Database Management Systems · CSLH401\n" +
                "H4–H5 · 11:00 · 23CS2014 DBMS Lab · Lab 12",
            message
        )
    }

    @Test
    fun wholeDayMessageSortsByHourAndMarksCancellations() {
        val message = ClassMessage.day(
            dayLabel = "Monday",
            lines = listOf(
                ClassMessage.DayLine(7, 7, "Late class", "R2", LocalTime.of(14, 0)),
                ClassMessage.DayLine(
                    2, 2, "Early class", "R1", LocalTime.of(9, 0), cancelled = true
                )
            )
        )
        val lines = message.lines()
        assertEquals("Monday classes:", lines[0])
        assertTrue(lines[1].startsWith("H2"))
        assertTrue(lines[1].endsWith("(cancelled)"))
        assertTrue(lines[2].startsWith("H7"))
    }

    @Test
    fun anEmptyDayStillSaysSomethingUseful() {
        assertEquals("Sunday: no classes.", ClassMessage.day("Sunday", emptyList()))
    }

    /* ---------------- phone normalisation ---------------- */

    @Test
    fun tenDigitIndianNumbersGetTheCountryCode() {
        assertEquals("919876543210", PhoneNumbers.normalize("9876543210"))
        assertEquals("919876543210", PhoneNumbers.normalize("98765 43210"))
        assertEquals("919876543210", PhoneNumbers.normalize("98765-43210"))
    }

    @Test
    fun trunkPrefixAndPlusFormsAreHandled() {
        assertEquals("919876543210", PhoneNumbers.normalize("09876543210"))
        assertEquals("919876543210", PhoneNumbers.normalize("+91 98765 43210"))
        assertEquals("919876543210", PhoneNumbers.normalize("+919876543210"))
        assertEquals("919876543210", PhoneNumbers.normalize("0091 9876543210"))
        assertEquals("919876543210", PhoneNumbers.normalize("(+91) 98765-43210"))
    }

    @Test
    fun alreadyNormalisedNumbersPassThroughUnchanged() {
        assertEquals("919876543210", PhoneNumbers.normalize("919876543210"))
    }

    @Test
    fun nonIndianInternationalNumbersAreLeftAlone() {
        // A + means the user supplied the country code; do not bolt 91 onto it.
        assertEquals("14155550123", PhoneNumbers.normalize("+1 415 555 0123"))
        assertEquals("442071838750", PhoneNumbers.normalize("+44 20 7183 8750"))
    }

    @Test
    fun nonsenseIsRejectedRatherThanGuessed() {
        assertNull(PhoneNumbers.normalize(""))
        assertNull(PhoneNumbers.normalize("   "))
        assertNull(PhoneNumbers.normalize("abc"))
        assertNull(PhoneNumbers.normalize("12345"))          // too short
        assertNull(PhoneNumbers.normalize("1234567890123456789")) // too long
        assertFalse(PhoneNumbers.isValid("99"))
        assertTrue(PhoneNumbers.isValid("9876543210"))
    }

    @Test
    fun prettyFormattingIsReadable() {
        assertEquals("+91 98765 43210", PhoneNumbers.pretty("919876543210"))
        assertEquals("+14155550123", PhoneNumbers.pretty("14155550123"))
    }

    /* ---------------- the wa.me contract ---------------- */

    @Test
    fun normalisedNumbersAreDigitsOnlyAsWaMeRequires() {
        // wa.me rejects '+', spaces and dashes outright.
        listOf("+91 98765 43210", "098765-43210", "9876543210").forEach { raw ->
            val normalized = PhoneNumbers.normalize(raw)!!
            assertTrue(
                "'$normalized' must be digits only",
                normalized.all { it.isDigit() }
            )
        }
    }
}
