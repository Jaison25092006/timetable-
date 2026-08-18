package com.classbell.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Keeps the widget's countdown roughly honest.
 *
 * Two mechanisms, deliberately both cheap:
 *  1. [ensurePeriodicRefresh] — an **inexact** repeating alarm every 5 minutes.
 *     Inexact is the right call here: the OS batches it with other wakeups, and a
 *     widget countdown that is a minute stale is fine. The precise, exact alarms
 *     stay reserved for the actual class notifications.
 *  2. [requestUpdate] — an immediate redraw, called whenever something the widget
 *     displays changes: a reschedule, a mute toggle, a lead-time edit.
 */
object WidgetRefresh {

    private const val TAG = "ClassBell/Widget"

    const val ACTION_REFRESH = "com.classbell.action.WIDGET_REFRESH"

    private const val REQUEST_CODE = 2

    /** 5 minutes: inside the "~1-5 min" target without waking the phone often. */
    private val INTERVAL_MILLIS = 5 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Redraw every placed widget now. Safe to call from any thread. */
    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                NowNextWidget().updateAll(appContext)
            } catch (e: Exception) {
                Log.w(TAG, "Widget update failed", e)
            }
        }
    }

    /** Arms the repeating refresh, but only if a widget is actually on a screen. */
    fun ensurePeriodicRefresh(context: Context) {
        val appContext = context.applicationContext
        if (!hasWidgets(appContext)) {
            cancelPeriodicRefresh(appContext)
            return
        }
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + INTERVAL_MILLIS,
            INTERVAL_MILLIS,
            refreshPendingIntent(appContext, PendingIntent.FLAG_UPDATE_CURRENT)
        )
    }

    fun cancelPeriodicRefresh(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(refreshPendingIntent(appContext, 0))
    }

    private fun hasWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        val ids = manager.getAppWidgetIds(
            ComponentName(context, NowNextWidgetReceiver::class.java)
        )
        return ids.isNotEmpty()
    }

    private fun refreshPendingIntent(context: Context, extraFlags: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, WidgetRefreshReceiver::class.java).apply {
                action = ACTION_REFRESH
                data = Uri.parse("classbell://widget-refresh")
            },
            PendingIntent.FLAG_IMMUTABLE or extraFlags
        )
}

/** Receives the periodic tick and redraws the widget. */
class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetRefresh.requestUpdate(context)
        // Re-arm defensively: setInexactRepeating survives, but a reboot or an
        // OEM task-killer can drop it.
        WidgetRefresh.ensurePeriodicRefresh(context)
    }
}
