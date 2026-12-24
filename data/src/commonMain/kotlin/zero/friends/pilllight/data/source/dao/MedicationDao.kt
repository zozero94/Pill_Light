package zero.friends.pilllight.data.source.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.AppMetaEntity
import zero.friends.pilllight.data.source.entity.DoseScheduleEntity

@Dao
interface MedicationDao {
    @Query("SELECT * FROM active_medication ORDER BY nextAlarmEpochMinute ASC")
    fun observeAll(): Flow<List<ActiveMedicationEntity>>

    @Query("SELECT * FROM active_medication ORDER BY nextAlarmEpochMinute ASC")
    suspend fun getAll(): List<ActiveMedicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ActiveMedicationEntity>)

    @Update
    suspend fun update(item: ActiveMedicationEntity)

    @Query(
        "SELECT COUNT(*) * 31 + COALESCE(SUM(CASE WHEN status = 'TAKEN' THEN 17 ELSE 3 END), 0) + " +
            "COALESCE(MAX(scheduledEpochMinute), 0) FROM dose_schedule",
    )
    fun observeTimelineVersion(): Flow<Long>

    @Query("SELECT MIN(scheduledEpochMinute) FROM dose_schedule WHERE status = 'PENDING'")
    suspend fun findFirstPendingSlotMinute(): Long?

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "WHERE scheduledEpochMinute < :beforeMinute ORDER BY scheduledEpochMinute DESC LIMIT :limit",
    )
    suspend fun queryDistinctSlotMinutesBefore(beforeMinute: Long, limit: Int): List<Long>

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "WHERE scheduledEpochMinute >= :fromMinute ORDER BY scheduledEpochMinute ASC LIMIT :limit",
    )
    suspend fun queryDistinctSlotMinutesFrom(fromMinute: Long, limit: Int): List<Long>

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "WHERE scheduledEpochMinute > :afterMinute ORDER BY scheduledEpochMinute ASC LIMIT :limit",
    )
    suspend fun queryDistinctSlotMinutesAfter(afterMinute: Long, limit: Int): List<Long>

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "ORDER BY scheduledEpochMinute DESC LIMIT :limit",
    )
    suspend fun queryLatestDistinctSlotMinutes(limit: Int): List<Long>

    @Query(
        "SELECT * FROM dose_schedule WHERE scheduledEpochMinute IN (:slotMinutes) " +
            "ORDER BY scheduledEpochMinute ASC, doseNumber ASC, id ASC",
    )
    suspend fun getSchedulesForSlotMinutes(slotMinutes: List<Long>): List<DoseScheduleEntity>

    @Query(
        "SELECT * FROM dose_schedule WHERE scheduledEpochMinute = :slotMinute AND status = 'PENDING' " +
            "ORDER BY id ASC",
    )
    suspend fun getPendingSchedulesAt(slotMinute: Long): List<DoseScheduleEntity>

    @Query(
        "SELECT * FROM dose_schedule WHERE prescriptionId = :prescriptionId AND status = 'PENDING' " +
            "ORDER BY scheduledEpochMinute ASC LIMIT 1",
    )
    suspend fun findNextPendingSchedule(prescriptionId: String): DoseScheduleEntity?

    @Query(
        "SELECT * FROM active_medication WHERE prescriptionId IN (:prescriptionIds) OR id IN (:prescriptionIds) " +
            "ORDER BY id ASC",
    )
    suspend fun getMedicationsForPrescriptions(prescriptionIds: List<String>): List<ActiveMedicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedules(items: List<DoseScheduleEntity>)

    @Update
    suspend fun updateSchedule(item: DoseScheduleEntity)

    @Query("SELECT streakDays FROM app_meta WHERE `key` = 'singleton' LIMIT 1")
    fun observeStreakDays(): Flow<Int?>

    @Query("SELECT streakDays FROM app_meta WHERE `key` = 'singleton' LIMIT 1")
    suspend fun getStreakDays(): Int?

    @Query(
        "INSERT INTO app_meta(`key`, streakDays) VALUES ('singleton', 1) " +
            "ON CONFLICT(`key`) DO UPDATE SET streakDays = streakDays + 1",
    )
    suspend fun incrementStreakAtomic()

    @Transaction
    suspend fun incrementAndGetStreak(): Int {
        incrementStreakAtomic()
        return getStreakDays() ?: 1
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: AppMetaEntity)
}
