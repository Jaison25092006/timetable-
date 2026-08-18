package com.classbell.data

import android.content.Context
import com.classbell.data.db.AppDatabase
import com.classbell.data.db.ClassSlotEntity
import com.classbell.data.db.MuteDao
import com.classbell.data.db.MutedClassEntity
import com.classbell.data.db.MutedDayEntity
import com.classbell.data.db.TimetableDao
import com.classbell.data.db.encodePeriodStarts
import com.classbell.data.db.decodePeriodStarts
import com.classbell.data.db.toEntity
import com.classbell.data.db.toInfo
import com.classbell.data.db.toModel
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.FullTimetable
import com.classbell.data.model.MutedEntry
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import com.classbell.data.model.TimetableSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime

/**
 * Single point of access to timetable data. Held as a process-wide singleton by
 * [ServiceLocator]; screens collect its flows directly, receivers use the
 * blocking snapshot helpers.
 */
class TimetableRepository(
    private val dao: TimetableDao,
    private val muteDao: MuteDao
) {

    /* ---------------- reads ---------------- */

    fun observeSummaries(): Flow<List<TimetableSummary>> =
        dao.observeTimetablesWithCounts().map { rows ->
            rows.map { row ->
                TimetableSummary(
                    info = TimetableInfo(
                        id = row.id,
                        name = row.name,
                        ownerLabel = row.ownerLabel,
                        colorSeed = row.colorSeed,
                        alarmsEnabled = row.alarmsEnabled,
                        createdAt = row.createdAt,
                        periodStarts = decodePeriodStarts(row.periodStarts),
                        leadMinutesOverride = row.leadMinutes,
                        soundUri = row.soundUri
                    ),
                    slotCount = row.slotCount
                )
            }
        }

    fun observeTimetable(id: Long): Flow<TimetableInfo?> =
        dao.observeTimetable(id).map { it?.toInfo() }

    fun observeSlots(id: Long): Flow<List<ClassSlot>> =
        dao.observeSlots(id).map { list -> list.map { it.toModel() } }

    fun observeFull(id: Long): Flow<FullTimetable?> =
        combine(observeTimetable(id), observeSlots(id)) { info, slots ->
            info?.let { FullTimetable(it, slots) }
        }

    /** Every timetable with alarms on, plus its slots — what Home and Week render. */
    fun observeEnabled(): Flow<List<FullTimetable>> =
        combine(
            dao.observeEnabledTimetables(),
            dao.observeEnabledSlots()
        ) { timetables, slots ->
            val byId = slots.groupBy { it.timetableId }
            timetables.map { entity ->
                FullTimetable(
                    info = entity.toInfo(),
                    slots = byId[entity.id].orEmpty().map { it.toModel() }
                )
            }
        }

    /** Blocking snapshot for BroadcastReceivers, which have no coroutine scope. */
    fun enabledTimetablesNow(): List<FullTimetable> {
        val timetables = dao.enabledTimetablesNow()
        if (timetables.isEmpty()) return emptyList()
        val byId = dao.enabledSlotsNow().groupBy { it.timetableId }
        return timetables.map { entity ->
            FullTimetable(
                info = entity.toInfo(),
                slots = byId[entity.id].orEmpty().map { it.toModel() }
            )
        }
    }

    fun timetableCountNow(): Int = dao.timetableCountNow()

    suspend fun fullTimetable(id: Long): FullTimetable? {
        val entity = dao.timetableById(id) ?: return null
        return FullTimetable(entity.toInfo(), dao.slotsOf(id).map { it.toModel() })
    }

    /* ---------------- writes ---------------- */

    suspend fun createTimetable(
        name: String,
        ownerLabel: String = "",
        alarmsEnabled: Boolean = false
    ): Long = dao.insertTimetable(
        TimetableInfo(
            name = name,
            ownerLabel = ownerLabel,
            colorSeed = name.hashCode(),
            alarmsEnabled = alarmsEnabled,
            createdAt = System.currentTimeMillis()
        ).toEntity().copy(id = 0L)
    )

    suspend fun insertFull(
        info: TimetableInfo,
        slots: List<ClassSlot>
    ): Long = dao.insertFull(
        info.toEntity().copy(id = 0L),
        slots.map { it.toEntity().copy(id = 0L) }
    )

    suspend fun rename(id: Long, name: String) = dao.rename(id, name)

    suspend fun setAlarmsEnabled(id: Long, enabled: Boolean) = dao.setAlarmsEnabled(id, enabled)

    suspend fun updateInfo(info: TimetableInfo) = dao.updateTimetable(info.toEntity())

    suspend fun updatePeriodStarts(id: Long, starts: Map<Int, LocalTime>) =
        dao.updatePeriodStarts(id, encodePeriodStarts(starts))

    suspend fun resetPeriodStarts(id: Long) =
        dao.updatePeriodStarts(id, encodePeriodStarts(Periods.DEFAULT_STARTS))

    suspend fun delete(id: Long) = dao.deleteTimetableById(id)

    /** Copies a timetable and all of its slots; the copy starts with alarms off. */
    suspend fun duplicate(id: Long, newName: String): Long? {
        val full = fullTimetable(id) ?: return null
        return insertFull(
            full.info.copy(
                id = 0L,
                name = newName,
                alarmsEnabled = false,
                createdAt = System.currentTimeMillis()
            ),
            full.slots
        )
    }

    suspend fun upsertSlot(slot: ClassSlot) {
        // The unique (timetableId, day, hour) index makes REPLACE an upsert:
        // editing an existing hour overwrites it rather than duplicating.
        dao.upsertSlot(
            ClassSlotEntity(
                id = slot.id,
                timetableId = slot.timetableId,
                day = slot.day,
                hour = slot.hour,
                course = slot.course.trim(),
                batch = slot.batch.trim(),
                room = slot.room.trim(),
                // Must be carried through, or editing a class silently resets its
                // Lecture/Lab override back to AUTO.
                type = slot.type
            )
        )
    }

    /** Outcome of "copy to next hour", so the UI can explain what happened. */
    enum class CopyResult { COPIED, NO_SUCH_HOUR, HOUR_TAKEN }

    /**
     * "Copy to next hour" — the one-tap way to build a 2-hour lab block.
     * Refuses when the next hour is already occupied rather than silently
     * overwriting whatever is there.
     */
    suspend fun copyToNextHour(slot: ClassSlot): CopyResult {
        val nextHour = slot.hour + 1
        if (nextHour !in Periods.HOURS) return CopyResult.NO_SUCH_HOUR
        if (dao.slotAt(slot.timetableId, slot.day, nextHour) != null) {
            return CopyResult.HOUR_TAKEN
        }
        upsertSlot(slot.copy(id = 0L, hour = nextHour))
        return CopyResult.COPIED
    }

    suspend fun deleteSlot(timetableId: Long, day: DayOfWeek, hour: Int) =
        dao.deleteSlot(timetableId, day, hour)

    suspend fun deleteSlotById(slotId: Long) = dao.deleteSlotById(slotId)

    /* ---------------- lead time ---------------- */

    /** null clears the override, so the timetable follows the global default. */
    suspend fun setLeadMinutesOverride(id: Long, minutes: Int?) {
        val clamped = minutes?.coerceIn(Periods.MIN_LEAD_MINUTES, Periods.MAX_LEAD_MINUTES)
        dao.updateLeadMinutes(id, clamped)
    }

    /** null clears the override, so the timetable uses its profile's sound. */
    suspend fun setSoundUri(id: Long, uri: String?) = dao.updateSoundUri(id, uri)

    /* ---------------- mutes ---------------- */

    fun observeMutedDays(): Flow<Set<LocalDate>> =
        muteDao.observeMutedDays().map { days -> days.map(LocalDate::ofEpochDay).toSet() }

    fun observeMutedClasses(): Flow<Set<MutedEntry>> =
        muteDao.observeMutedClasses().map { rows -> rows.map { it.toModel() }.toSet() }

    /** Everything the scheduler and the UI need to know about what is silenced. */
    fun observeMuteState(): Flow<MuteState> =
        combine(observeMutedDays(), observeMutedClasses()) { days, classes ->
            MuteState(days, classes)
        }

    fun observeDayMuted(date: LocalDate): Flow<Boolean> =
        muteDao.observeDayMuted(date.toEpochDay())

    /** Blocking snapshot for the scheduler and the widget. */
    fun muteStateNow(): MuteState = MuteState(
        mutedDays = muteDao.mutedDaysNow().map(LocalDate::ofEpochDay).toSet(),
        mutedClasses = muteDao.mutedClassesNow().map { it.toModel() }.toSet()
    )

    suspend fun setDayMuted(date: LocalDate, muted: Boolean) {
        if (muted) {
            muteDao.muteDay(MutedDayEntity(date.toEpochDay()))
        } else {
            muteDao.unmuteDay(date.toEpochDay())
        }
    }

    suspend fun setClassMuted(
        date: LocalDate,
        timetableId: Long,
        day: DayOfWeek,
        hour: Int,
        muted: Boolean
    ) {
        if (muted) {
            muteDao.muteClass(MutedClassEntity(date.toEpochDay(), timetableId, day, hour))
        } else {
            muteDao.unmuteClass(date.toEpochDay(), timetableId, day, hour)
        }
    }

    /** Mutes only apply to a date, so past ones are dead weight. */
    suspend fun pruneOldMutes(today: LocalDate = LocalDate.now()) {
        muteDao.pruneDaysBefore(today.toEpochDay())
        muteDao.pruneClassesBefore(today.toEpochDay())
    }
}

/**
 * Which dates and which individual class instances are silenced.
 * Passed around by value so the scheduler, Home and the widget all agree.
 */
data class MuteState(
    val mutedDays: Set<LocalDate> = emptySet(),
    val mutedClasses: Set<MutedEntry> = emptySet()
) {
    fun isDayMuted(date: LocalDate): Boolean = date in mutedDays

    fun isClassMuted(date: LocalDate, timetableId: Long, day: DayOfWeek, hour: Int): Boolean =
        MutedEntry(date, timetableId, day, hour) in mutedClasses

    /** True when this specific class should not fire — whole day or single instance. */
    fun isSilenced(date: LocalDate, timetableId: Long, day: DayOfWeek, hour: Int): Boolean =
        isDayMuted(date) || isClassMuted(date, timetableId, day, hour)

    val hasAny: Boolean get() = mutedDays.isNotEmpty() || mutedClasses.isNotEmpty()
}

/** Poor man's DI — one database, two repositories, no framework. */
object ServiceLocator {
    @Volatile
    private var repo: TimetableRepository? = null

    @Volatile
    private var contacts: ShareContactsRepository? = null

    fun repository(context: Context): TimetableRepository =
        repo ?: synchronized(this) {
            repo ?: AppDatabase.get(context).let { db ->
                TimetableRepository(db.timetableDao(), db.muteDao())
            }.also { repo = it }
        }

    fun shareContacts(context: Context): ShareContactsRepository =
        contacts ?: synchronized(this) {
            contacts ?: ShareContactsRepository(
                AppDatabase.get(context).shareContactDao()
            ).also { contacts = it }
        }
}
