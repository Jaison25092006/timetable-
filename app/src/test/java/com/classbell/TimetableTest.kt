package com.classbell

import com.classbell.alarm.AlarmScheduler
import com.classbell.data.SeedTimetable
import com.classbell.data.db.decodePeriodStarts
import com.classbell.data.db.encodePeriodStarts
import com.classbell.data.model.AlertKind
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import com.classbell.data.model.collapseToBlocks
import com.classbell.notify.Notifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/** Guards the rules that are easy to break as the app grows. */
class TimetableTest {

    private fun seedBlocksOn(day: DayOfWeek) =
        SeedTimetable.SLOTS.filter { it.day == day }.collapseToBlocks()

    /* ---------------- block collapsing (BLOCK START ONLY) ---------------- */

    @Test
    fun twoHourLabsCollapseIntoOneBlock() {
        val lab = seedBlocksOn(DayOfWeek.TUE)
            .single { it.course.contains("Database Management Systems Lab") }
        assertEquals(4, lab.startHour)
        assertEquals(5, lab.endHour)
        assertTrue(lab.isMultiHour)

        val wtLab = seedBlocksOn(DayOfWeek.WED)
            .single { it.course.contains("Web Technology Lab") }
        assertEquals(4, wtLab.startHour)
        assertEquals(5, wtLab.endHour)

        val dsLab = seedBlocksOn(DayOfWeek.THU)
            .single { it.course.contains("Data Science Ecosystem Lab") }
        assertEquals(4, dsLab.startHour)
        assertEquals(5, dsLab.endHour)
    }

    @Test
    fun nonAdjacentRepeatsOfTheSameCourseStaySeparate() {
        val tue = seedBlocksOn(DayOfWeek.TUE)
        assertEquals(listOf(1, 2, 3, 4, 7, 8), tue.map { it.startHour })
    }

    @Test
    fun alarmCountPerDayMatchesBlockCount() {
        assertEquals(5, seedBlocksOn(DayOfWeek.MON).size)
        assertEquals(6, seedBlocksOn(DayOfWeek.TUE).size)
        assertEquals(3, seedBlocksOn(DayOfWeek.WED).size)
        assertEquals(6, seedBlocksOn(DayOfWeek.THU).size)
        assertEquals(6, seedBlocksOn(DayOfWeek.FRI).size)
        assertEquals(0, seedBlocksOn(DayOfWeek.SAT).size)
    }

    @Test
    fun collapsingIsCaseAndWhitespaceInsensitiveOnUserInput() {
        // What a user actually types is rarely byte-identical between two hours.
        val slots = listOf(
            ClassSlot(day = DayOfWeek.MON, hour = 4, course = "DBMS Lab", room = "Lab 12"),
            ClassSlot(day = DayOfWeek.MON, hour = 5, course = " dbms lab ", room = "Lab 12")
        )
        val blocks = slots.collapseToBlocks()
        assertEquals(1, blocks.size)
        assertEquals(4, blocks.single().startHour)
        assertEquals(5, blocks.single().endHour)
    }

    @Test
    fun aGapBetweenHoursBreaksTheBlock() {
        val slots = listOf(
            ClassSlot(day = DayOfWeek.MON, hour = 4, course = "Same Course"),
            ClassSlot(day = DayOfWeek.MON, hour = 6, course = "Same Course")
        )
        assertEquals(2, slots.collapseToBlocks().size)
    }

    @Test
    fun sameCourseOnDifferentDaysNeverMerges() {
        val slots = listOf(
            ClassSlot(day = DayOfWeek.MON, hour = 11, course = "Same Course"),
            ClassSlot(day = DayOfWeek.TUE, hour = 1, course = "Same Course")
        )
        assertEquals(2, slots.collapseToBlocks().size)
    }

    /* ---------------- request codes: the multi-timetable fix ---------------- */

    @Test
    fun requestCodesAreUniqueAcrossTimetablesDaysAndHours() {
        val codes = mutableSetOf<Int>()
        var generated = 0
        for (timetableId in 1L..200L) {
            for (day in DayOfWeek.entries) {
                for (hour in Periods.HOURS) {
                    codes += AlarmScheduler.requestCodeFor(timetableId, day, hour)
                    generated++
                }
            }
        }
        assertEquals("request codes collided", generated, codes.size)
    }

    @Test
    fun twoTimetablesSharingASlotGetDifferentCodes() {
        // This is exactly the v1 bug: same day, same hour, different timetable.
        assertNotEquals(
            AlarmScheduler.requestCodeFor(1L, DayOfWeek.MON, 2),
            AlarmScheduler.requestCodeFor(2L, DayOfWeek.MON, 2)
        )
    }

    @Test
    fun classCodesNeverCollideWithTheReservedAppCodes() {
        // 0..127 is reserved (the daily refresh alarm lives at 1).
        for (day in DayOfWeek.entries) {
            for (hour in Periods.HOURS) {
                assertTrue(AlarmScheduler.requestCodeFor(1L, day, hour) >= 128)
            }
        }
    }

    /* ---------------- period times ---------------- */

    @Test
    fun everySeededHourHasAStartTime() {
        SeedTimetable.SLOTS.forEach { slot ->
            assertTrue(
                "H${slot.hour} has no default start time",
                Periods.DEFAULT_STARTS.containsKey(slot.hour)
            )
        }
    }

    @Test
    fun periodStartsSurviveARoundTrip() {
        val custom = Periods.DEFAULT_STARTS + mapOf(
            1 to LocalTime.of(8, 30),
            7 to LocalTime.of(14, 15)
        )
        assertEquals(custom, decodePeriodStarts(encodePeriodStarts(custom)))
    }

    @Test
    fun blankOrDamagedPeriodStartsFallBackToDefaults() {
        assertEquals(Periods.DEFAULT_STARTS, decodePeriodStarts(""))
        assertEquals(Periods.DEFAULT_STARTS, decodePeriodStarts("garbage;;;"))
        // A partial string keeps the defaults for the hours it does not mention.
        val partial = decodePeriodStarts("1=07:00")
        assertEquals(LocalTime.of(7, 0), partial[1])
        assertEquals(Periods.DEFAULT_STARTS[5], partial[5])
    }

    /* ---------------- lead time ---------------- */

    @Test
    fun leadTimeFallsBackToTheGlobalDefault() {
        val following = TimetableInfo(name = "Follows", leadMinutesOverride = null)
        assertEquals(5, following.effectiveLeadMinutes(globalDefault = 5))
        assertEquals(15, following.effectiveLeadMinutes(globalDefault = 15))

        val overriding = TimetableInfo(name = "Overrides", leadMinutesOverride = 10)
        assertEquals(10, overriding.effectiveLeadMinutes(globalDefault = 5))
    }

    @Test
    fun notificationBodyReflectsTheLeadTime() {
        assertEquals(
            "Batch 4 CTC II · Lab 12 — starts in 10 min",
            Notifications.buildBody("Batch 4 CTC II", "Lab 12", leadMinutes = 10)
        )
        assertEquals("starts in 1 min", Notifications.buildBody("", "", leadMinutes = 1))
        assertEquals("starting now", Notifications.buildBody("", "", leadMinutes = 0))
    }

    /* ---------------- notification text ---------------- */

    @Test
    fun notificationTextMatchesSpec() {
        assertEquals(
            "Hour 4 · 23CS2014 Database Management Systems Lab",
            Notifications.buildTitle(4, "23CS2014 Database Management Systems Lab")
        )
        assertEquals(
            "Batch 4 CTC II · Lab 12 — starts in 2 min",
            Notifications.buildBody("Batch 4 CTC II", "Lab 12", leadMinutes = 2)
        )
        // Assembly has no batch/room.
        assertEquals("starts in 2 min", Notifications.buildBody("", "", leadMinutes = 2))
    }

    /* ---------------- lab vs lecture detection ---------------- */

    @Test
    fun labsAreDetectedFromTheCourseName() {
        assertEquals(
            AlertKind.LAB,
            AlertKind.resolve(ClassType.AUTO, "23CS2014 Database Management Systems Lab")
        )
        assertEquals(
            AlertKind.LECTURE,
            AlertKind.resolve(ClassType.AUTO, "23CS2013 Database Management Systems")
        )
        // Case does not matter.
        assertEquals(AlertKind.LAB, AlertKind.resolve(ClassType.AUTO, "Physics LABORATORY"))
    }

    @Test
    fun explicitTypeOverridesNameDetection() {
        // A seminar that happens to have "Lab" in the title can be forced back.
        assertEquals(
            AlertKind.LECTURE,
            AlertKind.resolve(ClassType.LECTURE, "Lab Safety Briefing")
        )
        assertEquals(
            AlertKind.LAB,
            AlertKind.resolve(ClassType.LAB, "23CS2048 Web Technology")
        )
    }

    @Test
    fun seededLabsResolveToTheLabProfile() {
        val labs = SeedTimetable.SLOTS.filter { it.alertKind == AlertKind.LAB }
        // The three two-hour labs, each listed twice in the seed.
        assertEquals(6, labs.size)
        assertTrue(labs.all { it.course.contains("Lab") })
    }
}
