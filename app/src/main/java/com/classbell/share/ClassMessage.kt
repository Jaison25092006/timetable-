package com.classbell.share

import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Builds the plain-text messages the share sheet sends to WhatsApp / SMS / anywhere.
 *
 * Deliberately plain text with no markup: it has to read well in WhatsApp, in an
 * SMS, and pasted into an email, so the only formatting is line breaks and the
 * middle dot the rest of the app already uses.
 */
object ClassMessage {

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * One class:
     * ```
     * Hour 4 · 23CS2014 Database Management Systems Lab
     * Batch 4 CTC II · Lab 12
     * Starts 11:00
     * ```
     * A lab spanning several hours uses the block's **start** hour and time.
     * Assembly (or anything else with no batch and no room) drops the middle line.
     */
    fun single(
        startHour: Int,
        course: String,
        batch: String,
        room: String,
        start: LocalTime
    ): String = buildString {
        append("Hour ")
        append(startHour)
        append(" · ")
        append(course.trim())

        val detail = listOf(batch, room).filter { it.isNotBlank() }.joinToString(" · ")
        if (detail.isNotBlank()) {
            append('\n')
            append(detail)
        }

        append('\n')
        append("Starts ")
        append(start.format(TIME))
    }

    /** One line of the whole-day message. */
    data class DayLine(
        val startHour: Int,
        val endHour: Int,
        val course: String,
        val room: String,
        val start: LocalTime,
        val cancelled: Boolean = false
    )

    /**
     * A whole day:
     * ```
     * Tuesday classes:
     * H1 · 08:45 · Assembly
     * H2 · 09:00 · 23CS2013 Database Management Systems · CSLH401
     * H4–H5 · 11:00 · 23CS2014 DBMS Lab · Lab 12
     * ```
     * Cancelled classes are still listed but marked, because "X is cancelled" is
     * exactly the kind of thing you share with the group.
     */
    fun day(dayLabel: String, lines: List<DayLine>): String {
        if (lines.isEmpty()) return "$dayLabel: no classes."

        return buildString {
            append(dayLabel)
            append(" classes:")
            lines.sortedBy { it.startHour }.forEach { line ->
                append('\n')
                append('H')
                append(line.startHour)
                if (line.endHour > line.startHour) {
                    append('–')
                    append('H')
                    append(line.endHour)
                }
                append(" · ")
                append(line.start.format(TIME))
                append(" · ")
                append(line.course.trim())
                if (line.room.isNotBlank()) {
                    append(" · ")
                    append(line.room.trim())
                }
                if (line.cancelled) append(" (cancelled)")
            }
        }
    }
}
