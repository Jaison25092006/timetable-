package com.classbell.data.settings

import android.app.NotificationManager
import android.content.Context
import com.classbell.data.model.AlertKind
import com.classbell.data.model.Periods
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How hard the phone buzzes. */
enum class VibrationStyle(val label: String, val pattern: LongArray?) {
    NONE("Silent", null),
    GENTLE("Gentle", longArrayOf(0, 150, 120, 150)),
    STRONG("Strong", longArrayOf(0, 500, 200, 500, 200, 500));

    companion object {
        fun from(raw: String?): VibrationStyle =
            entries.firstOrNull { it.name == raw } ?: GENTLE
    }
}

/** Maps onto NotificationManager importance. */
enum class AlertImportance(val label: String, val platformValue: Int) {
    /** Shows in the shade, no pop-over. */
    QUIET("Quiet (no pop-up)", NotificationManager.IMPORTANCE_DEFAULT),

    /** Heads-up pop-over — the original behaviour. */
    URGENT("Urgent (heads-up)", NotificationManager.IMPORTANCE_HIGH);

    companion object {
        fun from(raw: String?): AlertImportance =
            entries.firstOrNull { it.name == raw } ?: URGENT
    }
}

/**
 * Sound + vibration + importance for one group of classes.
 *
 * A [soundUri] of null means "the system default notification sound";
 * [SILENT_SOUND] means no sound at all.
 */
data class AlertProfile(
    val soundUri: String? = null,
    val vibration: VibrationStyle = VibrationStyle.GENTLE,
    val importance: AlertImportance = AlertImportance.URGENT
) {
    companion object {
        const val SILENT_SOUND = "silent"
    }

    val isSilent: Boolean get() = soundUri == SILENT_SOUND

    /**
     * Android fixes a channel's sound and vibration at creation time and ignores
     * later edits, so the channel id has to encode the profile. Change any field
     * and you get a brand-new channel instead of a silently-stale one.
     */
    fun fingerprint(): String {
        var hash = -2128831035
        for (ch in "${soundUri ?: "default"}|${vibration.name}|${importance.name}") {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return Integer.toHexString(hash).takeLast(6)
    }
}

/** Immutable snapshot the UI and the scheduler read. */
data class SettingsSnapshot(
    val defaultLeadMinutes: Int = Periods.DEFAULT_LEAD_MINUTES,
    val lectureProfile: AlertProfile = AlertProfile(vibration = VibrationStyle.GENTLE),
    val labProfile: AlertProfile = AlertProfile(vibration = VibrationStyle.STRONG),
    /** Optional per-subject overrides, keyed by the leading course code. */
    val subjectProfiles: Map<String, AlertProfile> = emptyMap(),
    /**
     * Disables tilt, parallax, entrance animation and decorative blur.
     * An accessibility control first, a low-end-device escape hatch second.
     */
    val reduceMotion: Boolean = false
) {
    fun profileFor(kind: AlertKind): AlertProfile =
        if (kind == AlertKind.LAB) labProfile else lectureProfile

    /** Per-subject override wins, otherwise the lecture/lab profile. */
    fun profileFor(course: String, kind: AlertKind): AlertProfile =
        subjectProfiles[subjectKeyOf(course)] ?: profileFor(kind)

    /** Which profile *name* applies — used for channel ids and the settings UI. */
    fun profileKeyFor(course: String, kind: AlertKind): String {
        val subject = subjectKeyOf(course)
        return if (subjectProfiles.containsKey(subject)) "subject-$subject" else kind.name
    }

    /** Every profile currently in play, keyed the same way as [profileKeyFor]. */
    fun allProfiles(): Map<String, AlertProfile> = buildMap {
        put(AlertKind.LECTURE.name, lectureProfile)
        put(AlertKind.LAB.name, labProfile)
        subjectProfiles.forEach { (subject, profile) -> put("subject-$subject", profile) }
    }
}

/**
 * The leading course code, lowercased: "23CS2046 Theory of Computation" -> "23cs2046".
 * Stable across title edits, same key the subject colours use.
 */
fun subjectKeyOf(course: String): String =
    course.trim().substringBefore(' ').ifBlank { course.trim() }.lowercase()

/**
 * SharedPreferences-backed app settings. Every write republishes [state], which
 * the Compose screens collect and the scheduler reads synchronously.
 */
class AppSettings private constructor(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(read())
    val state: StateFlow<SettingsSnapshot> = _state.asStateFlow()

    /** Synchronous read for the scheduler / receivers. */
    fun current(): SettingsSnapshot = _state.value

    /* ---------------- lead time ---------------- */

    fun setDefaultLeadMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(Periods.MIN_LEAD_MINUTES, Periods.MAX_LEAD_MINUTES)
        prefs.edit().putInt(KEY_LEAD, clamped).apply()
        republish()
    }

    fun setReduceMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCE_MOTION, enabled).apply()
        republish()
    }

    /* ---------------- profiles ---------------- */

    fun setLectureProfile(profile: AlertProfile) = writeProfile(PREFIX_LECTURE, profile)

    fun setLabProfile(profile: AlertProfile) = writeProfile(PREFIX_LAB, profile)

    fun setSubjectProfile(course: String, profile: AlertProfile?) {
        val key = subjectKeyOf(course)
        val updated = _state.value.subjectProfiles.toMutableMap()
        if (profile == null) updated.remove(key) else updated[key] = profile
        prefs.edit().putString(KEY_SUBJECTS, encodeSubjects(updated)).apply()
        republish()
    }

    private fun writeProfile(prefix: String, profile: AlertProfile) {
        prefs.edit()
            .putString(prefix + SUFFIX_SOUND, profile.soundUri ?: "")
            .putString(prefix + SUFFIX_VIBRATION, profile.vibration.name)
            .putString(prefix + SUFFIX_IMPORTANCE, profile.importance.name)
            .apply()
        republish()
    }

    private fun republish() {
        _state.value = read()
    }

    private fun read(): SettingsSnapshot = SettingsSnapshot(
        defaultLeadMinutes = prefs.getInt(KEY_LEAD, Periods.DEFAULT_LEAD_MINUTES),
        lectureProfile = readProfile(PREFIX_LECTURE, VibrationStyle.GENTLE),
        labProfile = readProfile(PREFIX_LAB, VibrationStyle.STRONG),
        subjectProfiles = decodeSubjects(prefs.getString(KEY_SUBJECTS, "").orEmpty()),
        reduceMotion = prefs.getBoolean(KEY_REDUCE_MOTION, false)
    )

    private fun readProfile(prefix: String, defaultVibration: VibrationStyle): AlertProfile {
        val sound = prefs.getString(prefix + SUFFIX_SOUND, null)
        return AlertProfile(
            soundUri = sound?.takeIf { it.isNotBlank() },
            vibration = prefs.getString(prefix + SUFFIX_VIBRATION, null)
                ?.let { VibrationStyle.from(it) } ?: defaultVibration,
            importance = AlertImportance.from(prefs.getString(prefix + SUFFIX_IMPORTANCE, null))
        )
    }

    /* ---------------- per-subject (de)serialisation ---------------- */

    private fun encodeSubjects(map: Map<String, AlertProfile>): String =
        map.entries.joinToString(";") { (key, profile) ->
            // Sound URIs can contain most characters but never these separators.
            listOf(
                key,
                profile.soundUri ?: "",
                profile.vibration.name,
                profile.importance.name
            ).joinToString("|")
        }

    private fun decodeSubjects(raw: String): Map<String, AlertProfile> {
        if (raw.isBlank()) return emptyMap()
        return raw.split(';').mapNotNull { part ->
            val fields = part.split('|')
            if (fields.size < 4) return@mapNotNull null
            val key = fields[0].takeIf { it.isNotBlank() } ?: return@mapNotNull null
            key to AlertProfile(
                soundUri = fields[1].takeIf { it.isNotBlank() },
                vibration = VibrationStyle.from(fields[2]),
                importance = AlertImportance.from(fields[3])
            )
        }.toMap()
    }

    companion object {
        private const val PREFS = "classbell_settings"
        private const val KEY_LEAD = "default_lead_minutes"
        private const val KEY_SUBJECTS = "subject_profiles"
        private const val KEY_REDUCE_MOTION = "reduce_motion"

        private const val PREFIX_LECTURE = "profile_lecture_"
        private const val PREFIX_LAB = "profile_lab_"
        private const val SUFFIX_SOUND = "sound"
        private const val SUFFIX_VIBRATION = "vibration"
        private const val SUFFIX_IMPORTANCE = "importance"

        @Volatile
        private var instance: AppSettings? = null

        fun get(context: Context): AppSettings =
            instance ?: synchronized(this) {
                instance ?: AppSettings(context).also { instance = it }
            }
    }
}
