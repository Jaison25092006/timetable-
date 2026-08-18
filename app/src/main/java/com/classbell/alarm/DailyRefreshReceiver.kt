package com.classbell.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.classbell.notify.Notifications

/**
 * Fires at 00:05 every night. Rebuilds the rolling 7-day window (which also
 * re-arms tomorrow's 00:05 refresh), so the app self-heals even if it is never
 * opened and never reboots.
 */
class DailyRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Log.i("ClassBell/DailyRefresh", "Nightly refresh")
        Notifications.createChannel(context)
        val pending = goAsync()
        AlarmScheduler.rescheduleInBackground(context) { pending.finish() }
    }
}
