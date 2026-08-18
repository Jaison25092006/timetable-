package com.classbell.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.MutedEntry
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import java.time.LocalDate
import java.time.LocalTime

@Entity(tableName = "timetables")
data class TimetableEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val ownerLabel: String = "",
    val colorSeed: Int = 0,
    val alarmsEnabled: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * Per-timetable period start times, serialised as "1=08:45;2=09:00;...".
     * Kept on the row rather than in a side table: it is always read and written
     * together with the timetable, and it keeps the repository to one flow.
     */
    @ColumnInfo(defaultValue = "")
    val periodStarts: String = encodePeriodStarts(Periods.DEFAULT_STARTS),
    /** NULL = follow the global default lead time from Settings. */
    @ColumnInfo(defaultValue = "NULL")
    val leadMinutes: Int? = null,
    /** Per-timetable alert sound (content URI). NULL = use the profile's sound. */
    @ColumnInfo(defaultValue = "NULL")
    val soundUri: String? = null
)

@Entity(
    tableName = "class_slots",
    foreignKeys = [
        ForeignKey(
            entity = TimetableEntity::class,
            parentColumns = ["id"],
            childColumns = ["timetableId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("timetableId"),
        // One class per (timetable, day, hour). Re-adding an hour replaces it.
        Index(value = ["timetableId", "day", "hour"], unique = true)
    ]
)
data class ClassSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timetableId: Long,
    val day: DayOfWeek,
    val hour: Int,
    val course: String,
    val batch: String = "",
    val room: String = "",
    /** AUTO / LECTURE / LAB — picks the alert profile. */
    @ColumnInfo(defaultValue = "AUTO")
    val type: ClassType = ClassType.AUTO
)

/**
 * A manually-entered number to share classes with — a class group, a friend, a
 * parent. Typed by hand on purpose: no READ_CONTACTS permission, so the app
 * never sees the address book.
 */
@Entity(
    tableName = "share_contacts",
    indices = [Index(value = ["phone"], unique = true)]
)
data class ShareContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    /** Normalised digits only, no '+' — ready for a wa.me link. */
    val phone: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** A whole day silenced (holiday, strike, exam leave) without deleting anything. */
@Entity(tableName = "muted_days")
data class MutedDayEntity(
    @PrimaryKey val epochDay: Long
)

/** A single class instance cancelled on one date only. */
@Entity(
    tableName = "muted_classes",
    primaryKeys = ["epochDay", "timetableId", "day", "hour"],
    indices = [Index("epochDay")]
)
data class MutedClassEntity(
    val epochDay: Long,
    val timetableId: Long,
    val day: DayOfWeek,
    val hour: Int
)

/* ---------------- mapping ---------------- */

fun TimetableEntity.toInfo(): TimetableInfo = TimetableInfo(
    id = id,
    name = name,
    ownerLabel = ownerLabel,
    colorSeed = colorSeed,
    alarmsEnabled = alarmsEnabled,
    createdAt = createdAt,
    periodStarts = decodePeriodStarts(periodStarts),
    leadMinutesOverride = leadMinutes,
    soundUri = soundUri
)

fun TimetableInfo.toEntity(): TimetableEntity = TimetableEntity(
    id = id,
    name = name,
    ownerLabel = ownerLabel,
    colorSeed = colorSeed,
    alarmsEnabled = alarmsEnabled,
    createdAt = createdAt,
    periodStarts = encodePeriodStarts(periodStarts),
    leadMinutes = leadMinutesOverride,
    soundUri = soundUri
)

fun ClassSlotEntity.toModel(): ClassSlot = ClassSlot(
    id = id,
    timetableId = timetableId,
    day = day,
    hour = hour,
    course = course,
    batch = batch,
    room = room,
    type = type
)

fun ClassSlot.toEntity(): ClassSlotEntity = ClassSlotEntity(
    id = id,
    timetableId = timetableId,
    day = day,
    hour = hour,
    course = course,
    batch = batch,
    room = room,
    type = type
)

fun MutedDayEntity.toModel(): MutedEntry = MutedEntry(date = LocalDate.ofEpochDay(epochDay))

fun MutedClassEntity.toModel(): MutedEntry = MutedEntry(
    date = LocalDate.ofEpochDay(epochDay),
    timetableId = timetableId,
    day = day,
    hour = hour
)

/* ---------------- period-start (de)serialisation ---------------- */

fun encodePeriodStarts(map: Map<Int, LocalTime>): String =
    map.toSortedMap().entries.joinToString(";") { (hour, time) ->
        "$hour=%02d:%02d".format(time.hour, time.minute)
    }

fun decodePeriodStarts(raw: String): Map<Int, LocalTime> {
    if (raw.isBlank()) return Periods.DEFAULT_STARTS
    val parsed = raw.split(';').mapNotNull { part ->
        val (hourText, timeText) = part.split('=', limit = 2).takeIf { it.size == 2 }
            ?: return@mapNotNull null
        val hour = hourText.trim().toIntOrNull() ?: return@mapNotNull null
        val (h, m) = timeText.trim().split(':', limit = 2).takeIf { it.size == 2 }
            ?: return@mapNotNull null
        val time = runCatching { LocalTime.of(h.toInt(), m.toInt()) }.getOrNull()
            ?: return@mapNotNull null
        hour to time
    }.toMap()
    // Any hour the stored string is missing falls back to the default.
    return Periods.DEFAULT_STARTS + parsed
}
