package com.classbell.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.classbell.data.model.DayOfWeek
import kotlinx.coroutines.flow.Flow

/**
 * Mutes: a way to silence a holiday or a single cancelled class without touching
 * the timetable itself. Rows are keyed by epoch day, so they are trivially
 * comparable to the dates the scheduler walks.
 */
@Dao
interface MuteDao {

    /* ---------- whole days ---------- */

    @Query("SELECT epochDay FROM muted_days ORDER BY epochDay")
    fun observeMutedDays(): Flow<List<Long>>

    @Query("SELECT epochDay FROM muted_days ORDER BY epochDay")
    fun mutedDaysNow(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun muteDay(entry: MutedDayEntity)

    @Query("DELETE FROM muted_days WHERE epochDay = :epochDay")
    suspend fun unmuteDay(epochDay: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM muted_days WHERE epochDay = :epochDay)")
    fun observeDayMuted(epochDay: Long): Flow<Boolean>

    /* ---------- single class instances ---------- */

    @Query("SELECT * FROM muted_classes ORDER BY epochDay, timetableId, hour")
    fun observeMutedClasses(): Flow<List<MutedClassEntity>>

    @Query("SELECT * FROM muted_classes ORDER BY epochDay, timetableId, hour")
    fun mutedClassesNow(): List<MutedClassEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun muteClass(entry: MutedClassEntity)

    @Query(
        """
        DELETE FROM muted_classes
        WHERE epochDay = :epochDay AND timetableId = :timetableId
          AND day = :day AND hour = :hour
        """
    )
    suspend fun unmuteClass(epochDay: Long, timetableId: Long, day: DayOfWeek, hour: Int)

    /* ---------- housekeeping ---------- */

    /**
     * Mutes only ever apply to a specific date, so anything before today is dead
     * weight. Cleared on each app start.
     */
    @Query("DELETE FROM muted_days WHERE epochDay < :epochDay")
    suspend fun pruneDaysBefore(epochDay: Long)

    @Query("DELETE FROM muted_classes WHERE epochDay < :epochDay")
    suspend fun pruneClassesBefore(epochDay: Long)
}
