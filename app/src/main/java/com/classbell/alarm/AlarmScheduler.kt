package com.classbell.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.classbell.data.MuteState
import com.classbell.data.ServiceLocator
import com.classbell.data.model.ClassBlock
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.FullTimetable
import com.classbell.data.model.collapseToBlocks
import com.classbell.data.settings.AlertProfile
import com.classbell.data.settings.AppSettings
import com.classbell.notify.Notifications
import com.classbell.widget.WidgetRefresh
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Owns every alarm the app sets.
 *
 * Strategy is unchanged: keep a rolling 7-day window of exact alarms, rebuilt
 * (cancel-all, then schedule-all) on app launch, on device boot, when an alarm
 * fires, and by a 00:05 daily refresh alarm.
 *
 * What it now also honours:
 *  - **mutes** — a muted day, or a single cancelled class, is skipped entirely
 *  - **lead time** — per timetable, falling back to the global default
 *  - **alert profiles** — each alarm carries the channel it must post on
 */
object AlarmScheduler {

    private const val TAG = "ClassBell/Scheduler"

    private const val PREFS = "classbell_alarms"
    private const val KEY_SCHEDULED_CODES = "scheduled_request_codes"

    const val ACTION_CLASS_ALARM = "com.classbell.action.CLASS_ALARM"
    const val ACTION_DAILY_REFRESH = "com.classbell.action.DAILY_REFRESH"

    const val EXTRA_HOUR = "extra_hour"
    const val EXTRA_COURSE = "extra_course"
    const val EXTRA_BATCH = "extra_batch"
    const val EXTRA_ROOM = "extra_room"
    const val EXTRA_TIMETABLE = "extra_timetable_name"
    const val EXTRA_REQUEST_CODE = "extra_request_code"
    const val EXTRA_LEAD_MINUTES = "extra_lead_minutes"
    const val EXTRA_CHANNEL_ID = "extra_channel_id"

    // The resolved alert profile travels with the alarm so the receiver can
    // recreate its channel if the app's data was cleared between scheduling and
    // firing. Cheaper and more robust than re-reading the database at fire time.
    const val EXTRA_PROFILE_KEY = "extra_profile_key"
    const val EXTRA_SOUND_URI = "extra_sound_uri"
    const val EXTRA_VIBRATION = "extra_vibration"
    const val EXTRA_IMPORTANCE = "extra_importance"

    /**
     * Exactly 7 days: today plus the next six. Because the window is exactly one
     * week long, each weekday appears in it exactly once — which is what makes
     * the day-of-week component of [requestCodeFor] unambiguous.
     */
    private const val HORIZON_DAYS = 6

    /** Codes 0..[CODES_PER_TIMETABLE) are reserved for the app's own alarms. */
    private const val CODES_PER_TIMETABLE = 128
    private const val DAILY_REFRESH_REQUEST_CODE = 1

    /** Daily refresh runs at 00:05 local time. */
    private val DAILY_REFRESH_TIME: LocalTime = LocalTime.of(0, 5)

    /**
     * Rescheduling reads Room, which must never happen on the main thread — and
     * `BroadcastReceiver.onReceive` *is* the main thread. Everything funnels
     * through this single worker, which also serialises concurrent requests.
     */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "classbell-scheduler").apply { isDaemon = true }
    }

    /**
     * Off-main-thread [rescheduleAll]. [onComplete] runs on the worker thread —
     * receivers use it to call `PendingResult.finish()`.
     */
    fun rescheduleInBackground(context: Context, onComplete: ((Int) -> Unit)? = null) {
        val appContext = context.applicationContext
        worker.execute {
            val armed = try {
                rescheduleAll(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "Reschedule failed", e)
                0
            }
            onComplete?.invoke(armed)
        }
    }

    // -----------------------------------------------------------------------

    /**
     * Cancels everything currently pending and re-arms the next 7 days for every
     * timetable with `alarmsEnabled = true`, skipping anything muted.
     *
     * Safe to call from a BroadcastReceiver: it reads the database on the calling
     * thread via the DAO's blocking snapshot queries.
     *
     * @return the number of class alarms armed.
     */
    @Synchronized
    fun rescheduleAll(context: Context): Int {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return 0

        cancelAll(appContext, alarmManager)

        val repository = ServiceLocator.repository(appContext)
        val enabled: List<FullTimetable>
        val mutes: MuteState
        try {
            enabled = repository.enabledTimetablesNow()
            mutes = repository.muteStateNow()
        } catch (e: Exception) {
            Log.e(TAG, "Could not read timetables", e)
            return 0
        }

        val settings = AppSettings.get(appContext).current()
        val now = LocalDateTime.now()
        val armedCodes = mutableSetOf<String>()
        var skippedByMute = 0

        for (timetable in enabled) {
            // BLOCK START ONLY: adjacent same-course hours collapse into one block,
            // so a 2-hour lab yields exactly one alarm.
            val blocksByDay = timetable.slots.collapseToBlocks().groupBy { it.day }
            val leadMinutes = timetable.info.effectiveLeadMinutes(settings.defaultLeadMinutes)

            for (offset in 0..HORIZON_DAYS) {
                val date = now.toLocalDate().plusDays(offset.toLong())
                val day = DayOfWeek.of(date)

                // A muted day silences the whole date in one check.
                if (mutes.isDayMuted(date)) {
                    skippedByMute += blocksByDay[day].orEmpty().size
                    continue
                }

                for (block in blocksByDay[day].orEmpty()) {
                    if (mutes.isClassMuted(date, timetable.info.id, day, block.startHour)) {
                        skippedByMute++
                        continue
                    }

                    val start = timetable.info.startOf(block.startHour) ?: continue
                    val fireAt = LocalDateTime.of(date, start).minusMinutes(leadMinutes.toLong())
                    if (!fireAt.isAfter(now)) continue

                    val profileKey = settings.profileKeyFor(block.course, block.alertKind)
                    // A timetable's own ringtone overrides the profile's sound.
                    // Because the channel id embeds a fingerprint of the profile,
                    // this automatically lands on its own channel — which is the
                    // only way to change a sound on Android.
                    val profile = settings.profileFor(block.course, block.alertKind)
                        .let { base ->
                            timetable.info.soundUri?.let { base.copy(soundUri = it) } ?: base
                        }

                    // Create it now rather than at fire time, so the very first
                    // alert already has the right sound.
                    Notifications.ensureChannel(appContext, profileKey, profile)

                    val code = requestCodeFor(timetable.info.id, day, block.startHour)
                    scheduleClassAlarm(
                        context = appContext,
                        alarmManager = alarmManager,
                        fireAt = fireAt,
                        requestCode = code,
                        block = block,
                        timetableName = timetable.info.name,
                        leadMinutes = leadMinutes,
                        profileKey = profileKey,
                        profile = profile
                    )
                    armedCodes += code.toString()
                }
            }
        }

        prefs(appContext).edit()
            .putStringSet(KEY_SCHEDULED_CODES, armedCodes)
            .apply()

        scheduleDailyRefresh(appContext, alarmManager)

        // The widget shows the same "next class" these alarms cover, so it has to
        // move whenever they do.
        WidgetRefresh.requestUpdate(appContext)
        WidgetRefresh.ensurePeriodicRefresh(appContext)

        Log.i(
            TAG,
            "Armed ${armedCodes.size} alarms across ${enabled.size} enabled timetable(s)" +
                if (skippedByMute > 0) ", $skippedByMute skipped by mutes" else ""
        )
        return armedCodes.size
    }

    /** Cancels every alarm we previously recorded, plus the daily refresh. */
    @Synchronized
    fun cancelAll(
        context: Context,
        alarmManager: AlarmManager? =
            context.applicationContext.getSystemService(AlarmManager::class.java)
    ) {
        val appContext = context.applicationContext
        val am = alarmManager ?: return

        val codes = prefs(appContext).getStringSet(KEY_SCHEDULED_CODES, emptySet()).orEmpty()
        for (raw in codes) {
            val code = raw.toIntOrNull() ?: continue
            val pi = classPendingIntent(appContext, code, PendingIntent.FLAG_IMMUTABLE)
            am.cancel(pi)
            pi.cancel()
        }
        prefs(appContext).edit().remove(KEY_SCHEDULED_CODES).apply()

        val refresh = dailyRefreshPendingIntent(appContext, PendingIntent.FLAG_IMMUTABLE)
        am.cancel(refresh)
    }

    /** How many alarms are currently armed (for the Settings screen). */
    fun armedAlarmCount(context: Context): Int =
        prefs(context.applicationContext)
            .getStringSet(KEY_SCHEDULED_CODES, emptySet())
            .orEmpty()
            .size

    // -----------------------------------------------------------------------

    private fun scheduleClassAlarm(
        context: Context,
        alarmManager: AlarmManager,
        fireAt: LocalDateTime,
        requestCode: Int,
        block: ClassBlock,
        timetableName: String,
        leadMinutes: Int,
        profileKey: String,
        profile: AlertProfile
    ) {
        val intent = classIntent(context, requestCode).apply {
            putExtra(EXTRA_HOUR, block.startHour)
            putExtra(EXTRA_COURSE, block.course)
            putExtra(EXTRA_BATCH, block.batch)
            putExtra(EXTRA_ROOM, block.room)
            putExtra(EXTRA_TIMETABLE, timetableName)
            putExtra(EXTRA_REQUEST_CODE, requestCode)
            putExtra(EXTRA_LEAD_MINUTES, leadMinutes)
            putExtra(EXTRA_CHANNEL_ID, Notifications.channelId(profileKey, profile))
            putExtra(EXTRA_PROFILE_KEY, profileKey)
            putExtra(EXTRA_SOUND_URI, profile.soundUri)
            putExtra(EXTRA_VIBRATION, profile.vibration.name)
            putExtra(EXTRA_IMPORTANCE, profile.importance.name)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        setExact(alarmManager, fireAt.toEpochMillis(), pendingIntent)
    }

    private fun scheduleDailyRefresh(context: Context, alarmManager: AlarmManager) {
        val now = LocalDateTime.now()
        var next = LocalDateTime.of(now.toLocalDate(), DAILY_REFRESH_TIME)
        if (!next.isAfter(now)) next = next.plusDays(1)

        val pendingIntent = dailyRefreshPendingIntent(
            context,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        setExact(alarmManager, next.toEpochMillis(), pendingIntent)
    }

    private fun setExact(alarmManager: AlarmManager, triggerAtMillis: Long, pi: PendingIntent) {
        try {
            if (canScheduleExactAlarms(alarmManager)) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, triggerAtMillis, pi
                )
            } else {
                // Best effort until the user grants "Alarms & reminders".
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied, falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.applicationContext.getSystemService(AlarmManager::class.java)
            ?: return false
        return canScheduleExactAlarms(am)
    }

    private fun canScheduleExactAlarms(alarmManager: AlarmManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

    // -----------------------------------------------------------------------

    /**
     * Collision-safe request code, unique per (timetableId, day-of-week, hour).
     *
     * v1 used `dayOfYear * 16 + hour`, which had no timetable component — two
     * timetables with a class in the same slot would have overwritten each
     * other's PendingIntent. The date component is now the day of week rather
     * than the day of year, which is unambiguous because the scheduling horizon
     * is exactly 7 days, and that frees the high bits for the timetable id:
     *
     *     code = timetableId * 128 + (dayIndex 0..6) * 16 + (hour 1..11)
     *
     * The per-timetable span is 128 while the largest in-block value is
     * 6 * 16 + 11 = 107, so blocks never bleed into each other. Timetable ids
     * start at 1, leaving 0..127 for the app's own alarms (the daily refresh).
     * Int overflow would need ~16.7 million timetables.
     */
    fun requestCodeFor(timetableId: Long, day: DayOfWeek, hour: Int): Int =
        (timetableId * CODES_PER_TIMETABLE + (day.ordinal * 16) + hour).toInt()

    private fun classIntent(context: Context, requestCode: Int): Intent =
        Intent(context, ClassAlarmReceiver::class.java).apply {
            action = ACTION_CLASS_ALARM
            // Distinct data Uri => distinct PendingIntent even if codes were reused.
            data = Uri.parse("classbell://alarm/$requestCode")
        }

    private fun classPendingIntent(context: Context, requestCode: Int, flags: Int): PendingIntent =
        PendingIntent.getBroadcast(context, requestCode, classIntent(context, requestCode), flags)

    private fun dailyRefreshPendingIntent(context: Context, flags: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            DAILY_REFRESH_REQUEST_CODE,
            Intent(context, DailyRefreshReceiver::class.java).apply {
                action = ACTION_DAILY_REFRESH
                data = Uri.parse("classbell://daily-refresh")
            },
            flags
        )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun LocalDateTime.toEpochMillis(): Long =
        atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
