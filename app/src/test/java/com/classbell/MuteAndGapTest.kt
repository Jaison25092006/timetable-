package com.classbell

import com.classbell.data.MuteState
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.FullTimetable
import com.classbell.data.model.MutedEntry
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import com.classbell.data.settings.AlertProfile
import com.classbell.data.settings.SettingsSnapshot
import com.classbell.data.settings.VibrationStyle
import com.classbell.data.settings.subjectKeyOf
import com.classbell.data.model.AlertKind
import com.classbell.notify.Notifications
import com.classbell.ui.freeGaps
import com.classbell.ui.liveAt
import com.classbell.ui.nextAfter
import com.classbell.ui.occurrencesOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class MuteAndGapTest {

    /** A Monday, so the fixtures below always land on a weekday. */
    private val monday: LocalDate = LocalDate.of(2026, 8, 10)

    private fun timetable(
        id: Long = 1L,
        name: String = "Test",
        leadOverride: Int? = null,
        vararg slots: ClassSlot
    ) = FullTimetable(
        info = TimetableInfo(
            id = id,
            name = name,
            alarmsEnabled = true,
            leadMinutesOverride = leadOverride
        ),
        slots = slots.map { it.copy(timetableId = id) }
    )

    private fun slot(hour: Int, course: String) =
        ClassSlot(day = DayOfWeek.MON, hour = hour, course = course)

    private fun at(hour: Int, minute: Int = 0): LocalDateTime =
        LocalDateTime.of(monday, LocalTime.of(hour, minute))

    /* ---------------- mutes ---------------- */

    @Test
    fun aMutedDaySilencesEveryClassOnIt() {
        val mutes = MuteState(mutedDays = setOf(monday))
        assertTrue(mutes.isDayMuted(monday))
        assertTrue(mutes.isSilenced(monday, 1L, DayOfWeek.MON, 2))
        // Only that date, though.
        assertFalse(mutes.isDayMuted(monday.plusDays(1)))
        assertFalse(mutes.isSilenced(monday.plusDays(1), 1L, DayOfWeek.MON, 2))
    }

    @Test
    fun cancellingOneClassLeavesTheRestOfTheDayAlone() {
        val mutes = MuteState(
            mutedClasses = setOf(MutedEntry(monday, timetableId = 1L, day = DayOfWeek.MON, hour = 3))
        )
        assertTrue(mutes.isSilenced(monday, 1L, DayOfWeek.MON, 3))
        assertFalse(mutes.isSilenced(monday, 1L, DayOfWeek.MON, 2))
        // Same hour on a *different* timetable is a different class.
        assertFalse(mutes.isSilenced(monday, 2L, DayOfWeek.MON, 3))
        assertFalse(mutes.isDayMuted(monday))
    }

    @Test
    fun occurrencesAreTaggedMutedRatherThanDropped() {
        val schedule = listOf(
            timetable(slots = arrayOf(slot(2, "Maths"), slot(3, "Physics")))
        )
        val mutes = MuteState(
            mutedClasses = setOf(MutedEntry(monday, 1L, DayOfWeek.MON, 3))
        )
        val occurrences = schedule.occurrencesOn(monday, 2, mutes)

        assertEquals(2, occurrences.size)
        assertFalse(occurrences.first { it.startHour == 2 }.muted)
        assertTrue(occurrences.first { it.startHour == 3 }.muted)
    }

    @Test
    fun mutedClassesAreNeverTheNextClass() {
        val schedule = listOf(
            timetable(slots = arrayOf(slot(2, "Maths"), slot(3, "Physics")))
        )
        val mutes = MuteState(mutedClasses = setOf(MutedEntry(monday, 1L, DayOfWeek.MON, 2)))
        val occurrences = schedule.occurrencesOn(monday, 2, mutes)

        // 08:00 is before both; H2 is muted so H3 is up next.
        assertEquals(3, occurrences.nextAfter(at(8))?.startHour)
    }

    @Test
    fun aMutedClassIsNotLiveEvenDuringItsHour() {
        val schedule = listOf(timetable(slots = arrayOf(slot(2, "Maths"))))
        val mutes = MuteState(mutedDays = setOf(monday))
        val occurrences = schedule.occurrencesOn(monday, 2, mutes)
        // H2 runs 09:00-10:00; 09:30 is inside it.
        assertNull(occurrences.liveAt(at(9, 30)))
    }

    /* ---------------- free gaps ---------------- */

    @Test
    fun aGapBetweenTwoClassesIsFound() {
        // H2 (09:00), free H3, H4 (11:00).
        val schedule = listOf(
            timetable(slots = arrayOf(slot(2, "Maths"), slot(4, "Physics")))
        )
        val gaps = schedule.occurrencesOn(monday, 2).freeGaps()

        assertEquals(1, gaps.size)
        val gap = gaps.single()
        assertEquals(3, gap.startHour)
        assertEquals(3, gap.endHour)
        // From the end of H2 (10:00) to the start of H4 (11:00).
        assertEquals(LocalTime.of(10, 0), gap.start.toLocalTime())
        assertEquals(LocalTime.of(11, 0), gap.end.toLocalTime())
        assertEquals(60L, gap.durationMinutes)
        assertEquals("Physics", gap.nextOccurrence?.course)
    }

    @Test
    fun consecutiveFreeHoursMergeIntoOneGap() {
        // H2, free H3+H4+H5, H6.
        val schedule = listOf(
            timetable(slots = arrayOf(slot(2, "Maths"), slot(6, "Physics")))
        )
        val gaps = schedule.occurrencesOn(monday, 2).freeGaps()

        assertEquals(1, gaps.size)
        assertEquals(3, gaps.single().startHour)
        assertEquals(5, gaps.single().endHour)
        assertEquals(3, gaps.single().hourCount)
    }

    @Test
    fun timeBeforeTheFirstAndAfterTheLastClassIsNotAFreePeriod() {
        // Only H4 and H5 — nothing in between, and the morning/evening do not count.
        val schedule = listOf(
            timetable(slots = arrayOf(slot(4, "Maths"), slot(5, "Physics")))
        )
        assertTrue(schedule.occurrencesOn(monday, 2).freeGaps().isEmpty())
    }

    @Test
    fun aSingleClassDayHasNoGaps() {
        val schedule = listOf(timetable(slots = arrayOf(slot(2, "Maths"))))
        assertTrue(schedule.occurrencesOn(monday, 2).freeGaps().isEmpty())
    }

    @Test
    fun cancellingAClassTurnsItsHourIntoFreeTime() {
        // H2, H3, H4 back to back — no gaps at all...
        val schedule = listOf(
            timetable(slots = arrayOf(slot(2, "Maths"), slot(3, "Physics"), slot(4, "Chem")))
        )
        assertTrue(schedule.occurrencesOn(monday, 2).freeGaps().isEmpty())

        // ...until the middle one is cancelled, which is the whole point.
        val mutes = MuteState(mutedClasses = setOf(MutedEntry(monday, 1L, DayOfWeek.MON, 3)))
        val gaps = schedule.occurrencesOn(monday, 2, mutes).freeGaps()
        assertEquals(1, gaps.size)
        assertEquals(3, gaps.single().startHour)
        assertEquals(3, gaps.single().endHour)
    }

    @Test
    fun aMultiHourLabDoesNotCountAsAGapInTheMiddle() {
        // A lab across H4+H5 is one block; H4..H5 are both busy.
        val schedule = listOf(
            timetable(
                slots = arrayOf(slot(2, "Maths"), slot(4, "DBMS Lab"), slot(5, "DBMS Lab"))
            )
        )
        val gaps = schedule.occurrencesOn(monday, 2).freeGaps()
        // Only H3 is free.
        assertEquals(1, gaps.size)
        assertEquals(3, gaps.single().startHour)
        assertEquals(3, gaps.single().endHour)
    }

    /* ---------------- lead time in occurrences ---------------- */

    @Test
    fun occurrencesCarryTheirTimetablesLeadTime() {
        val schedule = listOf(
            timetable(id = 1L, name = "Default", leadOverride = null, slots = arrayOf(slot(2, "A"))),
            timetable(id = 2L, name = "Custom", leadOverride = 15, slots = arrayOf(slot(3, "B")))
        )
        val occurrences = schedule.occurrencesOn(monday, defaultLeadMinutes = 5)

        val followsDefault = occurrences.first { it.timetableId == 1L }
        assertEquals(5, followsDefault.leadMinutes)
        // H2 starts 09:00, so the alert is 08:55.
        assertEquals(LocalTime.of(8, 55), followsDefault.notifyAt.toLocalTime())

        val overrides = occurrences.first { it.timetableId == 2L }
        assertEquals(15, overrides.leadMinutes)
        // H3 starts 10:00, so the alert is 09:45.
        assertEquals(LocalTime.of(9, 45), overrides.notifyAt.toLocalTime())
    }

    /* ---------------- alert channels ---------------- */

    @Test
    fun changingSoundOrVibrationYieldsADifferentChannelId() {
        // The platform freezes a channel's sound at creation, so a changed profile
        // MUST produce a new channel id or the old sound would silently persist.
        val gentle = AlertProfile(vibration = VibrationStyle.GENTLE)
        val strong = AlertProfile(vibration = VibrationStyle.STRONG)
        val otherSound = gentle.copy(soundUri = "content://media/alarm/7")

        assertNotEquals(
            Notifications.channelId("LECTURE", gentle),
            Notifications.channelId("LECTURE", strong)
        )
        assertNotEquals(
            Notifications.channelId("LECTURE", gentle),
            Notifications.channelId("LECTURE", otherSound)
        )
        // Same profile, same id — so we do not churn channels for no reason.
        assertEquals(
            Notifications.channelId("LECTURE", gentle),
            Notifications.channelId("LECTURE", AlertProfile(vibration = VibrationStyle.GENTLE))
        )
    }

    @Test
    fun lecturesAndLabsLandOnDifferentChannelsByDefault() {
        val settings = SettingsSnapshot()
        val lecture = settings.profileFor("23CS2013 Database Management Systems", AlertKind.LECTURE)
        val lab = settings.profileFor("23CS2014 DBMS Lab", AlertKind.LAB)
        assertNotEquals(
            Notifications.channelId(AlertKind.LECTURE.name, lecture),
            Notifications.channelId(AlertKind.LAB.name, lab)
        )
    }

    @Test
    fun aPerSubjectOverrideWinsOverTheTypeProfile() {
        val settings = SettingsSnapshot(
            subjectProfiles = mapOf("23cs2013" to AlertProfile(vibration = VibrationStyle.NONE))
        )
        val course = "23CS2013 Database Management Systems"

        assertEquals("subject-23cs2013", settings.profileKeyFor(course, AlertKind.LECTURE))
        assertEquals(VibrationStyle.NONE, settings.profileFor(course, AlertKind.LECTURE).vibration)

        // An unrelated course still gets the lecture profile.
        val other = "23CS2048 Web Technology"
        assertEquals(AlertKind.LECTURE.name, settings.profileKeyFor(other, AlertKind.LECTURE))
    }

    @Test
    fun subjectKeysIgnoreTheCourseTitle() {
        // Renaming the course must not orphan its sound override.
        assertEquals("23cs2013", subjectKeyOf("23CS2013 Database Management Systems"))
        assertEquals("23cs2013", subjectKeyOf("23CS2013 DBMS (renamed)"))
        assertEquals("assembly", subjectKeyOf("Assembly"))
    }

    @Test
    fun allProfilesCoversEveryConfiguredGroup() {
        val settings = SettingsSnapshot(
            subjectProfiles = mapOf("23cs2013" to AlertProfile())
        )
        val keys = settings.allProfiles().keys
        assertTrue(AlertKind.LECTURE.name in keys)
        assertTrue(AlertKind.LAB.name in keys)
        assertTrue("subject-23cs2013" in keys)
        assertEquals(3, keys.size)
    }

    /* ---------------- sanity ---------------- */

    @Test
    fun defaultLeadMinutesIsStillTwo() {
        // The factory default must not drift; it is what upgrading users inherit.
        assertEquals(2, Periods.DEFAULT_LEAD_MINUTES)
        assertEquals(2, SettingsSnapshot().defaultLeadMinutes)
    }
}
