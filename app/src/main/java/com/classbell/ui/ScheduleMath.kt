package com.classbell.ui

import com.classbell.data.MuteState
import com.classbell.data.model.ClassBlock
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.FullTimetable
import com.classbell.data.model.Periods
import com.classbell.data.model.collapseToBlocks
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** One class block pinned to a real calendar date, across all enabled timetables. */
data class Occurrence(
    val timetableId: Long,
    val timetableName: String,
    val block: ClassBlock,
    val date: LocalDate,
    val start: LocalDateTime,
    val end: LocalDateTime,
    /** Minutes before [start] that this class's alarm fires. */
    val leadMinutes: Int,
    /** True when this instance is silenced (whole day muted, or cancelled once). */
    val muted: Boolean = false
) {
    val course: String get() = block.course
    val batch: String get() = block.batch
    val room: String get() = block.room
    val startHour: Int get() = block.startHour
    val day: DayOfWeek get() = block.day

    fun isLiveAt(now: LocalDateTime): Boolean = !now.isBefore(start) && now.isBefore(end)

    /** The moment the notification fires: start minus this timetable's lead time. */
    val notifyAt: LocalDateTime get() = start.minusMinutes(leadMinutes.toLong())

    /** Stable key for lazy lists. */
    val key: String get() = "$timetableId-${date.toEpochDay()}-$startHour"
}

/** A stretch of today with no class in it, between the first and last class. */
data class FreeGap(
    val date: LocalDate,
    val startHour: Int,
    val endHour: Int,
    val start: LocalDateTime,
    val end: LocalDateTime,
    /** The class that ends the gap, if there is one after it. */
    val nextOccurrence: Occurrence?
) {
    val hours: IntRange get() = startHour..endHour
    val hourCount: Int get() = endHour - startHour + 1

    fun isLiveAt(now: LocalDateTime): Boolean = !now.isBefore(start) && now.isBefore(end)

    val durationMinutes: Long get() = Duration.between(start, end).toMinutes()
}

/** Blocks of one timetable, keyed by day. */
private fun FullTimetable.blocksByDay(): Map<DayOfWeek, List<ClassBlock>> =
    slots.collapseToBlocks().groupBy { it.day }

/**
 * End of a block: the start of the hour after its last hour, falling back to
 * "last hour + 60 minutes" when the timetable has no such period defined.
 */
private fun endOf(starts: Map<Int, LocalTime>, endHour: Int): LocalTime {
    starts[endHour + 1]?.let { return it }
    val last = starts[endHour] ?: return LocalTime.MAX
    return if (last.isAfter(LocalTime.of(23, 0))) LocalTime.MAX else last.plusHours(1)
}

/**
 * Every occurrence on [date] across all given timetables, sorted by start time.
 *
 * [mutes] does not remove anything — each occurrence is tagged with [Occurrence.muted]
 * so the UI can still show a cancelled class struck through, while "next class"
 * and free-gap calculations filter it out.
 */
fun List<FullTimetable>.occurrencesOn(
    date: LocalDate,
    defaultLeadMinutes: Int = Periods.DEFAULT_LEAD_MINUTES,
    mutes: MuteState = MuteState()
): List<Occurrence> {
    val day = DayOfWeek.of(date)
    val dayMuted = mutes.isDayMuted(date)
    return flatMap { timetable ->
        val starts = timetable.info.periodStarts
        val lead = timetable.info.effectiveLeadMinutes(defaultLeadMinutes)
        timetable.blocksByDay()[day].orEmpty().mapNotNull { block ->
            val start = starts[block.startHour] ?: return@mapNotNull null
            Occurrence(
                timetableId = timetable.info.id,
                timetableName = timetable.info.name,
                block = block,
                date = date,
                start = LocalDateTime.of(date, start),
                end = LocalDateTime.of(date, endOf(starts, block.endHour)),
                leadMinutes = lead,
                muted = dayMuted || mutes.isClassMuted(
                    date, timetable.info.id, day, block.startHour
                )
            )
        }
    }.sortedBy { it.start }
}

/** The class happening right now, if any. Muted classes never count. */
fun List<Occurrence>.liveAt(now: LocalDateTime): Occurrence? =
    firstOrNull { !it.muted && it.isLiveAt(now) }

/** The next class that has not started yet, among these occurrences. */
fun List<Occurrence>.nextAfter(now: LocalDateTime): Occurrence? =
    firstOrNull { !it.muted && it.start.isAfter(now) }

/** Today's classes that have not finished yet — muted ones included, for display. */
fun List<Occurrence>.remainingAfter(now: LocalDateTime): List<Occurrence> =
    filter { it.end.isAfter(now) }

/**
 * The next class across the coming [horizonDays], skipping muted instances and
 * fully muted days.
 */
fun List<FullTimetable>.nextOccurrence(
    now: LocalDateTime,
    defaultLeadMinutes: Int = Periods.DEFAULT_LEAD_MINUTES,
    mutes: MuteState = MuteState(),
    horizonDays: Int = 7
): Occurrence? {
    for (offset in 0..horizonDays) {
        val date = now.toLocalDate().plusDays(offset.toLong())
        occurrencesOn(date, defaultLeadMinutes, mutes).nextAfter(now)?.let { return it }
    }
    return null
}

/* ------------------------------------------------------------------ */
/*  Free periods                                                      */
/* ------------------------------------------------------------------ */

/**
 * Gaps between today's classes: every hour with no (unmuted) class, bounded by
 * the first and last class of the day. Nothing before the first class or after
 * the last one counts — that is not a "free period", that is just not school.
 *
 * A muted class turns its hour into free time, which is the whole point of
 * cancelling a single class.
 */
fun List<Occurrence>.freeGaps(): List<FreeGap> {
    val active = filter { !it.muted }
    if (active.size < 2) return emptyList()

    val date = active.first().date
    val busyHours = active.flatMap { it.block.hours }.toSet()
    val firstHour = busyHours.min()
    val lastHour = busyHours.max()

    // Period start times can differ per timetable; for gap boundaries use the
    // timetable that owns the class on each side of the gap.
    val startsByHour: Map<Int, LocalDateTime> = active.associate { it.startHour to it.start }
    val endsByHour: Map<Int, LocalDateTime> = active.associate { it.block.endHour to it.end }

    val gaps = mutableListOf<FreeGap>()
    var cursor = firstHour + 1
    while (cursor < lastHour) {
        if (cursor in busyHours) {
            cursor++
            continue
        }
        val gapStartHour = cursor
        var gapEndHour = cursor
        while (gapEndHour + 1 < lastHour && (gapEndHour + 1) !in busyHours) {
            gapEndHour++
        }

        // The gap runs from the end of the previous class to the start of the next.
        val previousEnd = (gapStartHour - 1 downTo firstHour)
            .firstNotNullOfOrNull { endsByHour[it] }
        val nextClass = active.firstOrNull { it.startHour == gapEndHour + 1 }
            ?: active.firstOrNull { it.startHour > gapEndHour }
        val nextStart = nextClass?.start ?: startsByHour[gapEndHour + 1]

        if (previousEnd != null && nextStart != null) {
            gaps += FreeGap(
                date = date,
                startHour = gapStartHour,
                endHour = gapEndHour,
                start = previousEnd,
                end = nextStart,
                nextOccurrence = nextClass
            )
        }
        cursor = gapEndHour + 1
    }
    return gaps
}

/** The gap containing [now], if we are currently in one. */
fun List<FreeGap>.liveAt(now: LocalDateTime): FreeGap? = firstOrNull { it.isLiveAt(now) }

/** The next gap that has not started yet. */
fun List<FreeGap>.nextAfter(now: LocalDateTime): FreeGap? =
    firstOrNull { it.start.isAfter(now) }

/** Hours today that are inside a free gap — used to shade the timeline. */
fun List<FreeGap>.freeHours(): Set<Int> = flatMap { it.hours }.toSet()

/* ------------------------------------------------------------------ */
/*  Formatting                                                        */
/* ------------------------------------------------------------------ */

/** "12:34" while under an hour, "2h 05m" beyond that, "1d 3h" past a day. */
fun countdownLabel(from: LocalDateTime, to: LocalDateTime): String {
    val seconds = Duration.between(from, to).seconds
    if (seconds <= 0) return "now"

    val days = seconds / 86_400
    val hours = (seconds % 86_400) / 3_600
    val minutes = (seconds % 3_600) / 60
    val secs = seconds % 60

    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "%dh %02dm".format(hours, minutes)
        else -> "%d:%02d".format(minutes, secs)
    }
}

/** Coarser, widget-friendly version: "in 12 min", "in 2h 15m", "now". */
fun shortCountdown(from: LocalDateTime, to: LocalDateTime): String {
    val minutes = Duration.between(from, to).toMinutes()
    return when {
        minutes <= 0 -> "now"
        minutes < 60 -> "in $minutes min"
        minutes < 60 * 24 -> "in ${minutes / 60}h ${minutes % 60}m"
        else -> "in ${minutes / (60 * 24)}d"
    }
}

/** "Mon 11 Aug" — used above the hero card and on the week grid. */
fun friendlyDate(date: LocalDate): String =
    "${DayOfWeek.of(date).shortLabel} ${date.dayOfMonth} " +
        date.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }

/** "1h 20m" / "45 min" for gap durations. */
fun durationLabel(minutes: Long): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0L -> "${minutes / 60}h"
    else -> "${minutes / 60}h ${minutes % 60}m"
}
