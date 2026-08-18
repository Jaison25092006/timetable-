package com.classbell

import android.app.Application
import android.util.Log
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.FirstLaunchSeed
import com.classbell.data.ServiceLocator
import com.classbell.data.settings.AppSettings
import com.classbell.notify.Notifications
import com.classbell.widget.WidgetRefresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ClassBellApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        // One channel per alert profile; must exist before anything is posted.
        Notifications.syncChannels(this, AppSettings.get(this).current())

        appScope.launch {
            val repository = ServiceLocator.repository(this@ClassBellApp)
            try {
                // Carries the v1 hardcoded timetable into the database, once.
                FirstLaunchSeed.runIfNeeded(this@ClassBellApp, repository)
                // Mutes only ever apply to a date, so yesterday's are dead weight.
                repository.pruneOldMutes()
            } catch (e: Exception) {
                Log.e("ClassBell/App", "Startup maintenance failed", e)
            }
            // Re-arm on every cold start, after any seeding. Going through the
            // scheduler's single worker means this lands *after* the reschedule
            // MainActivity queues in its own onCreate, so a first launch that
            // seeds still ends up with the seeded alarms armed. rescheduleAll
            // also refreshes the widget.
            AlarmScheduler.rescheduleInBackground(this@ClassBellApp)
            WidgetRefresh.ensurePeriodicRefresh(this@ClassBellApp)
        }
    }
}
