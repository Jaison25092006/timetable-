package com.classbell.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.classbell.MainActivity
import com.classbell.R
import com.classbell.data.model.AlertKind
import com.classbell.data.settings.AlertImportance
import com.classbell.data.settings.AlertProfile
import com.classbell.data.settings.AppSettings
import com.classbell.data.settings.SettingsSnapshot

/**
 * Notification channels + posting the "starts in N min" alert.
 *
 * ## Why several channels
 * Android freezes a channel's sound, vibration and importance when the channel is
 * created; editing them afterwards is silently ignored. So each distinct alert
 * profile gets its own channel, and the channel id embeds a fingerprint of the
 * profile — change the sound and a *new* channel appears rather than an old one
 * that quietly keeps the previous sound. [syncChannels] then deletes the orphans.
 */
object Notifications {

    private const val TAG = "ClassBell/Notify"

    /** All our channels start with this, so we can find and prune our own. */
    private const val CHANNEL_PREFIX = "cb_class_"

    private const val CHANNEL_GROUP_ID = "cb_class_alerts"

    const val TEST_NOTIFICATION_ID = 999_000

    /* ------------------------------------------------------------------ */
    /*  Channels                                                          */
    /* ------------------------------------------------------------------ */

    /** Deterministic channel id for a profile under a given name. */
    fun channelId(profileKey: String, profile: AlertProfile): String =
        CHANNEL_PREFIX + profileKey.lowercase() + "_" + profile.fingerprint()

    /** Human label shown in the system notification settings. */
    private fun channelName(profileKey: String): String = when {
        profileKey == AlertKind.LECTURE.name -> "Lecture alerts"
        profileKey == AlertKind.LAB.name -> "Lab alerts"
        profileKey.startsWith("subject-") ->
            "Alerts for ${profileKey.removePrefix("subject-").uppercase()}"

        else -> "Class alerts"
    }

    /**
     * Creates a channel for every profile currently configured and removes any of
     * ours that no longer correspond to one. Idempotent — call on app start and
     * after any profile edit.
     */
    fun syncChannels(context: Context, settings: SettingsSnapshot = AppSettings.get(context).current()) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        manager.createNotificationChannelGroup(
            android.app.NotificationChannelGroup(CHANNEL_GROUP_ID, "Class alerts")
        )

        // channel id -> (profile key, profile). Two profiles that happen to be
        // identical collapse onto one channel, which is exactly what we want.
        val wanted = LinkedHashMap<String, Pair<String, AlertProfile>>()
        settings.allProfiles().forEach { (key, profile) ->
            wanted.putIfAbsent(channelId(key, profile), key to profile)
        }

        wanted.forEach { (id, keyed) ->
            val (key, profile) = keyed
            manager.createNotificationChannel(buildChannel(id, channelName(key), profile))
        }

        // Prune stale channels so the system settings list does not grow forever
        // with every sound the user auditions.
        manager.notificationChannels
            .filter { it.id.startsWith(CHANNEL_PREFIX) && it.id !in wanted.keys }
            .forEach { manager.deleteNotificationChannel(it.id) }

        Log.i(TAG, "Channels synced: ${wanted.keys.joinToString()}")
    }

    private fun buildChannel(
        id: String,
        name: String,
        profile: AlertProfile
    ): NotificationChannel {
        val channel = NotificationChannel(id, name, profile.importance.platformValue).apply {
            description = "Heads-up before each class"
            group = CHANNEL_GROUP_ID
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)

            val pattern = profile.vibration.pattern
            if (pattern == null) {
                enableVibration(false)
            } else {
                enableVibration(true)
                vibrationPattern = pattern
            }

            if (profile.isSilent) {
                setSound(null, null)
            } else {
                setSound(
                    profile.soundUri?.let { Uri.parse(it) }
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .build()
                )
            }
        }
        return channel
    }

    /* ------------------------------------------------------------------ */
    /*  Text                                                              */
    /* ------------------------------------------------------------------ */

    /** Title: "Hour 4 · 23CS2014 Database Management Systems Lab" */
    fun buildTitle(hour: Int, course: String): String = "Hour $hour · $course"

    /**
     * Body: "Batch 4 CTC II · Lab 12 — starts in 5 min".
     * Assembly (and anything else without batch/room) collapses to "starts in 5 min".
     */
    fun buildBody(batch: String, room: String, leadMinutes: Int): String {
        val lead = listOf(batch, room).filter { it.isNotBlank() }.joinToString(" · ")
        val tail = when (leadMinutes) {
            0 -> "starting now"
            1 -> "starts in 1 min"
            else -> "starts in $leadMinutes min"
        }
        return if (lead.isBlank()) tail else "$lead — $tail"
    }

    /* ------------------------------------------------------------------ */
    /*  Posting                                                           */
    /* ------------------------------------------------------------------ */

    fun notifyClass(
        context: Context,
        notificationId: Int,
        hour: Int,
        course: String,
        batch: String,
        room: String,
        leadMinutes: Int,
        channelId: String,
        timetableName: String = ""
    ) {
        post(
            context = context,
            notificationId = notificationId,
            channelId = channelId,
            title = buildTitle(hour, course),
            body = buildBody(batch, room, leadMinutes),
            // With several timetables armed at once, say which one this came from.
            subText = timetableName.takeIf { it.isNotBlank() }
        )
    }

    /** Sample alert used by the "Test" buttons on the alert-profile screen. */
    fun sendTestNotification(
        context: Context,
        profileKey: String = AlertKind.LECTURE.name,
        profile: AlertProfile? = null
    ) {
        val settings = AppSettings.get(context).current()
        val resolved = profile ?: settings.allProfiles()[profileKey] ?: AlertProfile()
        // The channel has to exist before we can post on it.
        ensureChannel(context, profileKey, resolved)
        post(
            context = context,
            notificationId = TEST_NOTIFICATION_ID + profileKey.hashCode().and(0xFF),
            channelId = channelId(profileKey, resolved),
            title = buildTitle(4, "23CS2014 Database Management Systems Lab"),
            body = buildBody("Batch 4 CTC II", "Lab 12", settings.defaultLeadMinutes),
            subText = "Test · ${channelName(profileKey)}"
        )
    }

    /**
     * Creates one channel on demand. Needed because a freshly-edited profile is
     * tested before the next full [syncChannels].
     */
    fun ensureChannel(context: Context, profileKey: String, profile: AlertProfile) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannelGroup(
            android.app.NotificationChannelGroup(CHANNEL_GROUP_ID, "Class alerts")
        )
        manager.createNotificationChannel(
            buildChannel(channelId(profileKey, profile), channelName(profileKey), profile)
        )
    }

    fun post(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        body: String,
        subText: String? = null
    ) {
        if (!hasPostPermission(context)) return

        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(title)
            .setContentText(body)
            .apply { if (subText != null) setSubText(subText) }
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)       // heads-up pre-Oreo
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_ALL)          // sound + vibrate pre-Oreo
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked between the check and the call — nothing to do.
        }
    }

    fun hasPostPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Kept for the pre-existing callers that only needed the channel to exist. */
    fun createChannel(context: Context) = syncChannels(context)
}
