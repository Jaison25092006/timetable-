package com.classbell.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.classbell.notify.Notifications

/**
 * Alarms are wiped by a reboot, an app update, and (effectively) by a clock or
 * timezone change. Re-arm the whole window whenever any of those happen.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON" -> {
                Log.i("ClassBell/Boot", "Re-scheduling after ${intent.action}")
                Notifications.createChannel(context)
                val pending = goAsync()
                AlarmScheduler.rescheduleInBackground(context) { pending.finish() }
            }
        }
    }
}
