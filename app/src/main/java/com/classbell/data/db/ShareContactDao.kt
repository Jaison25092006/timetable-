package com.classbell.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** The hand-typed numbers the share sheet offers as quick picks. */
@Dao
interface ShareContactDao {

    @Query("SELECT * FROM share_contacts ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<ShareContactEntity>>

    @Query("SELECT * FROM share_contacts ORDER BY createdAt ASC")
    suspend fun all(): List<ShareContactEntity>

    /** The unique index on `phone` makes re-adding a number update its label. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ShareContactEntity): Long

    @Update
    suspend fun update(contact: ShareContactEntity)

    @Delete
    suspend fun delete(contact: ShareContactEntity)

    @Query("DELETE FROM share_contacts WHERE id = :id")
    suspend fun deleteById(id: Long)
}
