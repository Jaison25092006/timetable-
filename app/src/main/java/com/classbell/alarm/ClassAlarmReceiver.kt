package com.classbell.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.classbell.data.model.Periods
import com.classbell.data.settings.AlertImportance
import com.classbell.data.settings.AlertProfile
import com.classbell.data.settings.VibrationStyle
import com.classbell.notify.Notifications

/**
 * Fires `leadMinutes` before a class block starts, posts the heads-up
 * notification on that class's alert channel, and tops the rolling 7-day alarm
 * window back up.
 */
class ClassAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val hour = intent.getIntExtra(AlarmScheduler.EXTRA_HOUR, -1)
        val course = intent.getStringExtra(AlarmScheduler.EXTRA_COURSE).orEmpty()
        val batch = intent.getStringExtra(AlarmScheduler.EXTRA_BATCH).orEmpty()
        val room = intent.getStringExtra(AlarmScheduler.EXTRA_ROOM).orEmpty()
        val timetableName = intent.getStringExtra(AlarmScheduler.EXTRA_TIMETABLE).orEmpty()
        val requestCode = intent.getIntExtra(AlarmScheduler.EXTRA_REQUEST_CODE, hour)
        val leadMinutes = intent.getIntExtra(
            AlarmScheduler.EXTRA_LEAD_MINUTES,
            Periods.DEFAULT_LEAD_MINUTES
        )
        val channelId = intent.getStringExtra(AlarmScheduler.EXTRA_CHANNEL_ID)

        Log.i("ClassBell/Alarm", "Alarm fired: H$hour $course ($timetableName)")

        if (hour >= 0 && course.isNotBlank() && !channelId.isNullOrBlank()) {
            // Channels may not exist yet if the process was cold-started by the
            // alarm, or if app data was cleared after this alarm was scheduled.
            // The profile travelled with the intent precisely so we can rebuild
            // the exact channel here rather than guessing.
            val profileKey = intent.getStringExtra(AlarmScheduler.EXTRA_PROFILE_KEY)
            if (profileKey != null) {
                Notifications.ensureChannel(
                    context = context,
                    profileKey = profileKey,
                    profile = AlertProfile(
                        soundUri = intent.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI),
                        vibration = VibrationStyle.from(
                            intent.getStringExtra(AlarmScheduler.EXTRA_VIBRATION)
                        ),
                        importance = AlertImportance.from(
                            intent.getStringExtra(AlarmScheduler.EXTRA_IMPORTANCE)
                        )
                    )
                )
            } else {
                Notifications.syncChannels(context)
            }
            Notifications.notifyClass(
                context = context,
                notificationId = requestCode,
                hour = hour,
                course = course,
                batch = batch,
                room = room,
                leadMinutes = leadMinutes,
                channelId = channelId,
                timetableName = timetableName
            )
        }

        // The alarm that just fired has left the window; re-arm so the horizon
        // keeps sliding forward even if the app is never opened. This also
        // refreshes the widget.
        val pending = goAsync()
        AlarmScheduler.rescheduleInBackground(context) { pending.finish() }
    }
}
