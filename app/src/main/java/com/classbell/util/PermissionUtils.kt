package com.classbell.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.classbell.alarm.AlarmScheduler
import com.classbell.notify.Notifications

/** Snapshot of every permission/OEM setting the app depends on. */
data class PermissionStatus(
    val notificationsGranted: Boolean,
    val exactAlarmsGranted: Boolean,
    val batteryOptimizationIgnored: Boolean
) {
    val allGood: Boolean
        get() = notificationsGranted && exactAlarmsGranted && batteryOptimizationIgnored
}

object PermissionUtils {

    fun status(context: Context) = PermissionStatus(
        notificationsGranted = notificationsEnabled(context),
        exactAlarmsGranted = AlarmScheduler.canScheduleExactAlarms(context),
        batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context)
    )

    /** Runtime permission (13+) AND the user not having muted us in Settings. */
    fun notificationsEnabled(context: Context): Boolean =
        Notifications.hasPostPermission(context) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** Settings > Apps > ClassBell > Alarms & reminders (API 31+). */
    fun exactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData(Uri.fromParts("package", context.packageName, null))
        } else {
            appSettingsIntent(context)
        }

    /** System dialog: "Allow ClassBell to ignore battery optimisations?" */
    @Suppress("BatteryLife")
    fun ignoreBatteryOptimizationsIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.fromParts("package", context.packageName, null))

    /** Fallback list of all apps' battery-optimisation state. */
    fun batteryOptimizationListIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    /** App notification settings (for when the runtime permission is permanently denied). */
    fun notificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))

    /**
     * Launches [intent], falling back to the app detail page if the OEM ROM does
     * not implement the screen (happens on some Chinese ROMs).
     */
    fun safeStart(context: Context, intent: Intent, fallback: Intent? = null) {
        val flagged = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(flagged)
        } catch (_: Exception) {
            val alt = (fallback ?: appSettingsIntent(context))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(alt)
            } catch (_: Exception) {
                // Nothing sensible left to do.
            }
        }
    }
}
