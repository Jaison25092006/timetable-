package com.classbell.data

import com.classbell.data.model.FullTimetable
import com.classbell.data.model.Periods
import com.classbell.data.settings.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Everything needed to answer "what is on right now?" — the alarm-enabled
 * timetables, what is muted, and the global lead-time default.
 *
 * Home, the Today view and the widget all read this one shape, so the widget can
 * never disagree with the app about which class is next.
 */
data class ActiveSchedule(
    val timetables: List<FullTimetable> = emptyList(),
    val mutes: MuteState = MuteState(),
    val defaultLeadMinutes: Int = Periods.DEFAULT_LEAD_MINUTES
) {
    val isEmpty: Boolean get() = timetables.isEmpty()
}

/** Reactive version for Compose screens. */
fun TimetableRepository.observeActiveSchedule(settings: AppSettings): Flow<ActiveSchedule> =
    combine(
        observeEnabled(),
        observeMuteState(),
        settings.state
    ) { timetables, mutes, snapshot ->
        ActiveSchedule(timetables, mutes, snapshot.defaultLeadMinutes)
    }

/**
 * Blocking snapshot for the widget and the scheduler. Must not run on the main
 * thread — it hits Room directly.
 */
fun TimetableRepository.activeScheduleNow(settings: AppSettings): ActiveSchedule =
    ActiveSchedule(
        timetables = enabledTimetablesNow(),
        mutes = muteStateNow(),
        defaultLeadMinutes = settings.current().defaultLeadMinutes
    )
