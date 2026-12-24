package zero.friends.pilllight.data.source.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.TakeDoseOutcome
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.AppMetaEntity
import zero.friends.pilllight.data.source.entity.DoseScheduleEntity
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator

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

    @Update
    suspend fun updateMedications(items: List<ActiveMedicationEntity>)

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
            "ORDER BY scheduledEpochMinute ASC, doseNumber ASC, id ASC",
    )
    suspend fun getPendingSchedulesForPrescription(prescriptionId: String): List<DoseScheduleEntity>

    @Query(
        "SELECT * FROM active_medication " +
            "WHERE prescriptionId IN (:prescriptionIds) OR (prescriptionId = '' AND id IN (:prescriptionIds)) " +
            "ORDER BY id ASC",
    )
    suspend fun getMedicationsForPrescriptions(prescriptionIds: List<String>): List<ActiveMedicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedules(items: List<DoseScheduleEntity>)

    @Update
    suspend fun updateSchedules(items: List<DoseScheduleEntity>)

    @Transaction
    suspend fun upsertMedicationsWithSchedules(
        medications: List<ActiveMedicationEntity>,
        schedules: List<DoseScheduleEntity>,
    ) {
        if (medications.isNotEmpty()) {
            upsertAll(medications)
        }
        if (schedules.isNotEmpty()) {
            upsertSchedules(schedules)
        }
    }

    @Transaction
    suspend fun takeTimelineSlotAtomic(
        scheduledEpochMinute: Long,
        takenAtEpochMinute: Long,
    ): TakeDoseOutcome {
        val pendingAtSlot = getPendingSchedulesAt(scheduledEpochMinute)
        if (pendingAtSlot.isEmpty()) {
            return TakeDoseOutcome()
        }

        val takenUpdates = pendingAtSlot.map { row ->
            row.copy(
                status = DoseScheduleStatus.TAKEN.name,
                takenAtEpochMinute = takenAtEpochMinute,
            )
        }
        upsertSchedules(takenUpdates)

        val affectedRxIds = pendingAtSlot.map { it.prescriptionId }.distinct()
        val medsByRx = affectedRxIds
            .chunked(400)
            .flatMap { chunk -> getMedicationsForPrescriptions(chunk) }
            .groupBy { it.prescriptionId.ifBlank { it.id } }

        val shiftedAlarms = LinkedHashMap<String, Long>()
        val shiftedScheduleUpdates = mutableListOf<DoseScheduleEntity>()
        val updatedMedications = mutableListOf<ActiveMedicationEntity>()

        for (rxId in affectedRxIds) {
            val remainingPending = getPendingSchedulesForPrescription(rxId)
            var nextAlarmMinute = scheduledEpochMinute
            var prevTime = takenAtEpochMinute

            remainingPending.forEachIndexed { idx, row ->
                val adjusted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                    takenAtEpochMinute = prevTime,
                    scheduledNextEpochMinute = row.scheduledEpochMinute,
                    dailyCount = row.dailyCount,
                )
                if (idx == 0) {
                    nextAlarmMinute = adjusted
                }
                if (adjusted > row.scheduledEpochMinute) {
                    shiftedScheduleUpdates += row.copy(scheduledEpochMinute = adjusted)
                    if (idx == 0) {
                        shiftedAlarms[rxId] = adjusted
                    }
                }
                prevTime = adjusted
            }

            val exactRemainingCount = remainingPending.size
            for (med in medsByRx[rxId].orEmpty()) {
                updatedMedications += med.copy(
                    remainingDoses = exactRemainingCount,
                    nextAlarmEpochMinute = nextAlarmMinute,
                )
            }
        }

        if (shiftedScheduleUpdates.isNotEmpty()) {
            updateSchedules(shiftedScheduleUpdates)
        }
        if (updatedMedications.isNotEmpty()) {
            updateMedications(updatedMedications)
        }

        return TakeDoseOutcome(
            shiftedAlarms = shiftedAlarms,
            takenScheduleCount = pendingAtSlot.size,
        )
    }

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
