package com.classbell.data.model

import java.time.LocalDate
import java.time.LocalTime

/** Days of the week. Ordinal order matches java.time (Monday = 1). */
enum class DayOfWeek(val label: String, val shortLabel: String) {
    MON("Monday", "Mon"),
    TUE("Tuesday", "Tue"),
    WED("Wednesday", "Wed"),
    THU("Thursday", "Thu"),
    FRI("Friday", "Fri"),
    SAT("Saturday", "Sat"),
    SUN("Sunday", "Sun");

    companion object {
        /** @param isoValue 1 = Monday .. 7 = Sunday (i.e. `LocalDate.getDayOfWeek().value`) */
        fun fromIso(isoValue: Int): DayOfWeek = entries[isoValue - 1]

        fun of(date: LocalDate): DayOfWeek = fromIso(date.dayOfWeek.value)

        /** Days shown by default in the editor and the week grid. */
        val WEEKDAYS: List<DayOfWeek> = listOf(MON, TUE, WED, THU, FRI)
    }

    val isoValue: Int get() = ordinal + 1
}

/**
 * What kind of class this is. Drives which notification channel (and therefore
 * which sound + vibration) the alert uses.
 *
 * [AUTO] infers from the course name, which is right for almost every timetable
 * ("… Lab" is a lab); the explicit values are the manual override.
 */
enum class ClassType(val label: String) {
    AUTO("Auto-detect"),
    LECTURE("Lecture"),
    LAB("Lab")
}

/** The resolved kind — what the notification layer actually keys off. */
enum class AlertKind(val label: String) {
    LECTURE("Lecture"),
    LAB("Lab");

    companion object {
        /** A course is a lab when its name says so. */
        fun detect(course: String): AlertKind =
            if (course.contains("lab", ignoreCase = true)) LAB else LECTURE

        fun resolve(type: ClassType, course: String): AlertKind = when (type) {
            ClassType.AUTO -> detect(course)
            ClassType.LECTURE -> LECTURE
            ClassType.LAB -> LAB
        }
    }
}

/**
 * One hour of one timetable.
 * [batch] and [room] may be blank (e.g. Assembly) — the notification body adapts.
 */
data class ClassSlot(
    val id: Long = 0L,
    val timetableId: Long = 0L,
    val day: DayOfWeek,
    val hour: Int,
    val course: String,
    val batch: String = "",
    val room: String = "",
    val type: ClassType = ClassType.AUTO
) {
    val alertKind: AlertKind get() = AlertKind.resolve(type, course)
}

/**
 * A run of consecutive hours on the same day that share the same course
 * (a lab spanning H4+H5). Only the *first* hour of a block ever notifies.
 */
data class ClassBlock(
    val timetableId: Long,
    val day: DayOfWeek,
    val startHour: Int,
    val endHour: Int,
    val course: String,
    val batch: String,
    val room: String,
    val type: ClassType = ClassType.AUTO
) {
    val isMultiHour: Boolean get() = endHour > startHour
    val hourSpan: Int get() = endHour - startHour + 1
    val alertKind: AlertKind get() = AlertKind.resolve(type, course)

    /** Every hour the block covers — used by the free-period calculation. */
    val hours: IntRange get() = startHour..endHour
}

/** A timetable's identity and settings (its slots live separately). */
data class TimetableInfo(
    val id: Long = 0L,
    val name: String,
    val ownerLabel: String = "",
    val colorSeed: Int = 0,
    val alarmsEnabled: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Per-timetable period start times, hour -> start. Defaults to [Periods.DEFAULT_STARTS]. */
    val periodStarts: Map<Int, LocalTime> = Periods.DEFAULT_STARTS,
    /**
     * Minutes before the period start to notify, or null to follow the global
     * default from Settings.
     */
    val leadMinutesOverride: Int? = null,
    /**
     * Per-timetable alert sound as a content URI, chosen with the system
     * ringtone picker. null = use the lecture/lab profile's sound.
     */
    val soundUri: String? = null
) {
    fun startOf(hour: Int): LocalTime? = periodStarts[hour]

    /** The lead time actually used, given the global default. */
    fun effectiveLeadMinutes(globalDefault: Int): Int = leadMinutesOverride ?: globalDefault
}

/** A timetable plus its slots, used by the exporter and the scheduler. */
data class FullTimetable(
    val info: TimetableInfo,
    val slots: List<ClassSlot>
)

/** Row for the list screen. */
data class TimetableSummary(
    val info: TimetableInfo,
    val slotCount: Int
)

/**
 * A class silenced for one specific date. `hour == null` means the whole day is
 * muted; otherwise just that one block on that one timetable.
 */
data class MutedEntry(
    val date: LocalDate,
    val timetableId: Long? = null,
    val day: DayOfWeek? = null,
    val hour: Int? = null
) {
    val isWholeDay: Boolean get() = hour == null
}

// ---------------------------------------------------------------------------
//  ███  PERIOD TIMES  ███
//  These are only the *defaults* now — every timetable carries its own copy,
//  editable from the UI (Timetables -> ⋮ -> Period times).
// ---------------------------------------------------------------------------
object Periods {

    /** Hours a timetable can contain. */
    val HOURS: List<Int> = (1..11).toList()

    /** Default start time of every period, keyed by hour number. */
    val DEFAULT_STARTS: Map<Int, LocalTime> = mapOf(
        1 to LocalTime.of(8, 45),   // H1  Assembly
        2 to LocalTime.of(9, 0),    // H2
        3 to LocalTime.of(10, 0),   // H3
        4 to LocalTime.of(11, 0),   // H4
        5 to LocalTime.of(12, 0),   // H5
        6 to LocalTime.of(13, 0),   // H6
        7 to LocalTime.of(14, 0),   // H7
        8 to LocalTime.of(15, 0),   // H8
        9 to LocalTime.of(16, 0),   // H9
        10 to LocalTime.of(17, 0),  // H10
        11 to LocalTime.of(18, 0)   // H11
    )

    /**
     * Factory default lead time. Now only a starting value: the global default
     * lives in Settings and each timetable can override it.
     */
    const val DEFAULT_LEAD_MINUTES: Int = 2

    /** Quick-pick lead times offered in the UI; any other number is allowed too. */
    val LEAD_CHOICES: List<Int> = listOf(2, 5, 10, 15)

    const val MIN_LEAD_MINUTES: Int = 0
    const val MAX_LEAD_MINUTES: Int = 120
}

/**
 * Collapses consecutive same-course hours on the same day into blocks.
 *
 * This is the BLOCK-START-ONLY rule, now running on user-entered data: two
 * adjacent hours merge when the day matches and the course string matches
 * (trimmed, case-insensitive, so "DBMS Lab" and "dbms lab " still merge).
 */
fun List<ClassSlot>.collapseToBlocks(): List<ClassBlock> {
    if (isEmpty()) return emptyList()

    return groupBy { it.day }
        .toSortedMap(compareBy { it.ordinal })
        .flatMap { (day, daySlots) ->
            val sorted = daySlots.sortedBy { it.hour }
            val blocks = mutableListOf<ClassBlock>()
            var i = 0
            while (i < sorted.size) {
                val start = sorted[i]
                var end = start
                while (i + 1 < sorted.size &&
                    sorted[i + 1].hour == end.hour + 1 &&
                    sorted[i + 1].course.sameCourseAs(start.course)
                ) {
                    end = sorted[i + 1]
                    i++
                }
                blocks += ClassBlock(
                    timetableId = start.timetableId,
                    day = day,
                    startHour = start.hour,
                    endHour = end.hour,
                    course = start.course,
                    batch = start.batch,
                    room = start.room,
                    type = start.type
                )
                i++
            }
            blocks
        }
}

private fun String.sameCourseAs(other: String): Boolean =
    trim().equals(other.trim(), ignoreCase = true)
