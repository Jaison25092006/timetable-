package com.classbell.ui.share

import com.classbell.data.model.ClassBlock
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.TimetableInfo
import com.classbell.share.ClassMessage
import com.classbell.ui.Occurrence
import java.time.LocalDate

/**
 * Turns the app's schedule types into [ShareRequest]s. Kept here rather than in
 * the `share` package so the message builder stays free of UI/schedule types and
 * remains trivially unit-testable.
 */

/** One class from the Home hero card or the Today timeline. */
fun Occurrence.toShareRequest(): ShareRequest = ShareRequest(
    title = course,
    message = ClassMessage.single(
        // A multi-hour lab shares its *start* hour and start time.
        startHour = startHour,
        course = course,
        batch = batch,
        room = room,
        start = start.toLocalTime()
    ),
    accentCourse = course
)

/** One cell from the Week grid, which has no calendar date attached. */
fun ClassBlock.toShareRequest(info: TimetableInfo): ShareRequest? {
    val start = info.startOf(startHour) ?: return null
    return ShareRequest(
        title = course,
        message = ClassMessage.single(
            startHour = startHour,
            course = course,
            batch = batch,
            room = room,
            start = start
        ),
        accentCourse = course
    )
}

/** A whole day of classes as a single message. */
fun List<Occurrence>.toDayShareRequest(date: LocalDate): ShareRequest {
    val dayLabel = DayOfWeek.of(date).label
    return ShareRequest(
        title = "$dayLabel classes",
        message = ClassMessage.day(
            dayLabel = dayLabel,
            lines = map { occurrence ->
                ClassMessage.DayLine(
                    startHour = occurrence.startHour,
                    endHour = occurrence.block.endHour,
                    course = occurrence.course,
                    room = occurrence.room,
                    start = occurrence.start.toLocalTime(),
                    cancelled = occurrence.muted
                )
            }
        ),
        accentCourse = null
    )
}
