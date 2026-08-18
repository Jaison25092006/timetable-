package com.classbell.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Lightweight projection for the timetable list screen. */
data class TimetableWithCount(
    val id: Long,
    val name: String,
    val ownerLabel: String,
    val colorSeed: Int,
    val alarmsEnabled: Boolean,
    val createdAt: Long,
    val periodStarts: String,
    val leadMinutes: Int?,
    val soundUri: String?,
    val slotCount: Int
)

@Dao
interface TimetableDao {

    /* ---------- reactive reads (UI) ---------- */

    @Query(
        """
        SELECT t.id, t.name, t.ownerLabel, t.colorSeed, t.alarmsEnabled, t.createdAt,
               t.periodStarts, t.leadMinutes, t.soundUri,
               (SELECT COUNT(*) FROM class_slots s WHERE s.timetableId = t.id) AS slotCount
        FROM timetables t
        ORDER BY t.createdAt ASC
        """
    )
    fun observeTimetablesWithCounts(): Flow<List<TimetableWithCount>>

    @Query("SELECT * FROM timetables WHERE id = :id")
    fun observeTimetable(id: Long): Flow<TimetableEntity?>

    @Query("SELECT * FROM class_slots WHERE timetableId = :timetableId ORDER BY day, hour")
    fun observeSlots(timetableId: Long): Flow<List<ClassSlotEntity>>

    @Query("SELECT * FROM timetables WHERE alarmsEnabled = 1 ORDER BY id")
    fun observeEnabledTimetables(): Flow<List<TimetableEntity>>

    @Query(
        """
        SELECT s.* FROM class_slots s
        INNER JOIN timetables t ON t.id = s.timetableId
        WHERE t.alarmsEnabled = 1
        ORDER BY s.timetableId, s.day, s.hour
        """
    )
    fun observeEnabledSlots(): Flow<List<ClassSlotEntity>>

    /* ---------- blocking snapshots (broadcast receivers) ---------- */

    @Query("SELECT * FROM timetables WHERE alarmsEnabled = 1 ORDER BY id")
    fun enabledTimetablesNow(): List<TimetableEntity>

    @Query(
        """
        SELECT s.* FROM class_slots s
        INNER JOIN timetables t ON t.id = s.timetableId
        WHERE t.alarmsEnabled = 1
        ORDER BY s.timetableId, s.day, s.hour
        """
    )
    fun enabledSlotsNow(): List<ClassSlotEntity>

    @Query("SELECT COUNT(*) FROM timetables")
    fun timetableCountNow(): Int

    @Query("SELECT * FROM timetables WHERE id = :id")
    suspend fun timetableById(id: Long): TimetableEntity?

    @Query("SELECT * FROM class_slots WHERE timetableId = :timetableId ORDER BY day, hour")
    suspend fun slotsOf(timetableId: Long): List<ClassSlotEntity>

    @Query(
        "SELECT * FROM class_slots " +
            "WHERE timetableId = :timetableId AND day = :day AND hour = :hour"
    )
    suspend fun slotAt(
        timetableId: Long,
        day: com.classbell.data.model.DayOfWeek,
        hour: Int
    ): ClassSlotEntity?

    /* ---------- writes ---------- */

    @Insert
    suspend fun insertTimetable(timetable: TimetableEntity): Long

    @Update
    suspend fun updateTimetable(timetable: TimetableEntity)

    @Delete
    suspend fun deleteTimetable(timetable: TimetableEntity)

    @Query("DELETE FROM timetables WHERE id = :id")
    suspend fun deleteTimetableById(id: Long)

    @Query("UPDATE timetables SET alarmsEnabled = :enabled WHERE id = :id")
    suspend fun setAlarmsEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE timetables SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE timetables SET periodStarts = :encoded WHERE id = :id")
    suspend fun updatePeriodStarts(id: Long, encoded: String)

    /** NULL means "follow the global default". */
    @Query("UPDATE timetables SET leadMinutes = :minutes WHERE id = :id")
    suspend fun updateLeadMinutes(id: Long, minutes: Int?)

    /** NULL means "use the lecture/lab profile's sound". */
    @Query("UPDATE timetables SET soundUri = :uri WHERE id = :id")
    suspend fun updateSoundUri(id: Long, uri: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSlot(slot: ClassSlotEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSlots(slots: List<ClassSlotEntity>)

    @Query("DELETE FROM class_slots WHERE timetableId = :timetableId AND day = :day AND hour = :hour")
    suspend fun deleteSlot(timetableId: Long, day: com.classbell.data.model.DayOfWeek, hour: Int)

    @Query("DELETE FROM class_slots WHERE id = :slotId")
    suspend fun deleteSlotById(slotId: Long)

    /* ---------- compound ---------- */

    /**
     * Inserts a timetable together with its slots. Used by the first-launch seed
     * and by the importer.
     */
    @Transaction
    suspend fun insertFull(timetable: TimetableEntity, slots: List<ClassSlotEntity>): Long {
        val newId = insertTimetable(timetable.copy(id = 0L))
        upsertSlots(slots.map { it.copy(id = 0L, timetableId = newId) })
        return newId
    }
}
