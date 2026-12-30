package zero.pilllight.data.source.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlin.random.Random
import kotlinx.coroutines.flow.Flow
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.TakeDoseOutcome
import zero.pilllight.core.model.UntakeDoseOutcome
import zero.pilllight.data.source.entity.ActiveMedicationEntity
import zero.pilllight.data.source.entity.AppMetaEntity
import zero.pilllight.data.source.entity.BagFolderEntity
import zero.pilllight.data.source.entity.DoseScheduleEntity
import zero.pilllight.data.source.entity.decodeScheduleSpecJson
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.isDuplicateDrugFields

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
        "SELECT prescriptionId, " +
            "SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END) AS pendingCount, " +
            "MIN(CASE WHEN status = 'PENDING' THEN scheduledEpochMinute ELSE NULL END) AS minPendingEpochMinute, " +
            "MAX(scheduledEpochMinute) AS maxScheduledEpochMinute, " +
            "MAX(doseNumber) AS maxDoseNumber, " +
            "MAX(CASE WHEN status = 'TAKEN' THEN COALESCE(takenAtEpochMinute, scheduledEpochMinute) ELSE NULL END) AS maxTakenAtEpochMinute " +
            "FROM dose_schedule " +
            "WHERE prescriptionId IN (:prescriptionIds) " +
            "GROUP BY prescriptionId",
    )
    suspend fun getScheduleStatsForPrescriptions(
        prescriptionIds: List<String>,
    ): List<PrescriptionScheduleStats>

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
        "SELECT * FROM dose_schedule " +
            "WHERE scheduledEpochMinute >= :startInclusive AND scheduledEpochMinute < :endExclusive " +
            "ORDER BY scheduledEpochMinute ASC, doseNumber ASC, id ASC",
    )
    suspend fun getSchedulesInRange(startInclusive: Long, endExclusive: Long): List<DoseScheduleEntity>

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "WHERE scheduledEpochMinute >= :startInclusive AND scheduledEpochMinute < :endExclusive " +
            "ORDER BY scheduledEpochMinute ASC",
    )
    suspend fun queryDistinctSlotMinutesInRange(startInclusive: Long, endExclusive: Long): List<Long>

    @Query(
        "SELECT * FROM dose_schedule WHERE scheduledEpochMinute = :slotMinute AND status = 'PENDING' " +
            "ORDER BY id ASC",
    )
    suspend fun getPendingSchedulesAt(slotMinute: Long): List<DoseScheduleEntity>

    @Query(
        "SELECT * FROM dose_schedule WHERE scheduledEpochMinute = :slotMinute AND status = 'TAKEN' " +
            "ORDER BY id ASC",
    )
    suspend fun getTakenSchedulesAt(slotMinute: Long): List<DoseScheduleEntity>

    @Query(
        "SELECT * FROM dose_schedule WHERE prescriptionId = :prescriptionId AND status = 'PENDING' " +
            "ORDER BY scheduledEpochMinute ASC, doseNumber ASC, id ASC",
    )
    suspend fun getPendingSchedulesForPrescription(prescriptionId: String): List<DoseScheduleEntity>

    @Query(
        "SELECT * FROM dose_schedule WHERE prescriptionId IN (:prescriptionIds) AND status = 'PENDING' " +
            "ORDER BY scheduledEpochMinute ASC, doseNumber ASC, id ASC",
    )
    suspend fun getPendingSchedulesForPrescriptions(prescriptionIds: List<String>): List<DoseScheduleEntity>

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "WHERE prescriptionId IN (:prescriptionIds) AND status = 'PENDING' " +
            "ORDER BY scheduledEpochMinute ASC",
    )
    suspend fun getDistinctPendingSlotMinutesForPrescriptions(prescriptionIds: List<String>): List<Long>

    @Query(
        "SELECT * FROM dose_schedule WHERE prescriptionId IN (:prescriptionIds) AND status = 'TAKEN' " +
            "ORDER BY scheduledEpochMinute ASC, doseNumber ASC, id ASC",
    )
    suspend fun getTakenSchedulesForPrescriptions(prescriptionIds: List<String>): List<DoseScheduleEntity>

    @Query(
        "SELECT DISTINCT scheduledEpochMinute FROM dose_schedule " +
            "WHERE status = 'PENDING' AND scheduledEpochMinute >= :fromMinute " +
            "ORDER BY scheduledEpochMinute ASC LIMIT :limit",
    )
    suspend fun getUpcomingPendingSlotMinutes(fromMinute: Long, limit: Int): List<Long>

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

        val pendingByRx = affectedRxIds
            .chunked(400)
            .flatMap { chunk -> getPendingSchedulesForPrescriptions(chunk) }
            .groupBy { it.prescriptionId }

        val shiftedAlarms = LinkedHashMap<PrescriptionId, EpochMinute>()
        val shiftedScheduleUpdates = mutableListOf<DoseScheduleEntity>()
        val updatedMedications = mutableListOf<ActiveMedicationEntity>()

        for (rxId in affectedRxIds) {
            val remainingPending = pendingByRx[rxId].orEmpty()
            var nextAlarmMinute = scheduledEpochMinute
            var prevTime = takenAtEpochMinute

            for ((idx, row) in remainingPending.withIndex()) {
                val adjusted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                    takenAt = EpochMinute(prevTime),
                    scheduledNext = EpochMinute(row.scheduledEpochMinute),
                    dailyCount = row.dailyCount,
                ).value
                if (idx == 0) {
                    nextAlarmMinute = adjusted
                }
                if (adjusted <= row.scheduledEpochMinute) {
                    break
                }
                shiftedScheduleUpdates += row.copy(scheduledEpochMinute = adjusted)
                if (idx == 0) {
                    shiftedAlarms[PrescriptionId(rxId)] = EpochMinute(adjusted)
                }
                prevTime = adjusted
            }

            val exactRemainingCount = remainingPending.size
            for (med in medsByRx[rxId].orEmpty()) {
                val isUnlimited = med.isUnlimitedEntity()
                val justCompleted = exactRemainingCount == 0 && med.alarmEnabled && !isUnlimited
                updatedMedications += med.copy(
                    remainingDoses = exactRemainingCount,
                    nextAlarmEpochMinute = nextAlarmMinute,
                    lastTakenAtEpochMinute = takenAtEpochMinute,
                    completedAtEpochMinute = if (justCompleted) {
                        med.completedAtEpochMinute ?: takenAtEpochMinute
                    } else {
                        med.completedAtEpochMinute
                    },
                    cardGroupId = if (justCompleted) "" else med.cardGroupId,
                )
            }
        }

        if (shiftedScheduleUpdates.isNotEmpty()) {
            updateSchedules(shiftedScheduleUpdates)
        }
        if (updatedMedications.isNotEmpty()) {
            updateMedications(updatedMedications)
        }

        // Auto-graduate surviving single prescription in a merged card back to its originalFolderId
        val completedOldGroups = medsByRx.values
            .flatten()
            .filter { med ->
                val updated = updatedMedications.firstOrNull { it.id == med.id }
                updated?.completedAtEpochMinute != null && med.cardGroupId.isNotBlank()
            }
            .map { it.cardGroupId }
            .distinct()

        if (completedOldGroups.isNotEmpty()) {
            val validFolderIds = getFolders().map { it.id }.toSet()
            val allMeds = getAll()
            val autoRestored = mutableListOf<ActiveMedicationEntity>()
            for (groupId in completedOldGroups) {
                val survivingActive = allMeds.filter { med ->
                    med.cardGroupId == groupId && !med.toDomain().isCompleted
                }
                val distinctSurvivingRx = survivingActive.map { it.prescriptionId.ifBlank { it.id } }.distinct()
                if (distinctSurvivingRx.size == 1) {
                    for (med in survivingActive) {
                        autoRestored += med.copy(
                            cardGroupId = "",
                            folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                            originalFolderId = null,
                        )
                    }
                }
            }
            if (autoRestored.isNotEmpty()) {
                updateMedications(autoRestored)
            }
        }

        return TakeDoseOutcome(
            shiftedAlarms = shiftedAlarms,
            takenScheduleCount = pendingAtSlot.size,
        )
    }

    @Transaction
    suspend fun untakeTimelineSlotAtomic(
        scheduledEpochMinute: Long,
        nowEpochMinute: Long = scheduledEpochMinute,
    ): UntakeDoseOutcome {
        val takenAtSlot = getTakenSchedulesAt(scheduledEpochMinute)
        if (takenAtSlot.isEmpty()) {
            return UntakeDoseOutcome()
        }

        val revertedUpdates = takenAtSlot.map { row ->
            row.copy(
                status = DoseScheduleStatus.PENDING.name,
                takenAtEpochMinute = null,
            )
        }
        updateSchedules(revertedUpdates)

        val affectedRxIds = takenAtSlot.map { it.prescriptionId }.distinct()
        val medsByRx = affectedRxIds
            .chunked(400)
            .flatMap { chunk -> getMedicationsForPrescriptions(chunk) }
            .groupBy { it.prescriptionId.ifBlank { it.id } }

        val pendingByRx = affectedRxIds
            .chunked(400)
            .flatMap { chunk -> getPendingSchedulesForPrescriptions(chunk) }
            .groupBy { it.prescriptionId }

        val takenByRx = affectedRxIds
            .chunked(400)
            .flatMap { chunk -> getTakenSchedulesForPrescriptions(chunk) }
            .groupBy { it.prescriptionId }

        val validFolderIds = getFolders().map { it.id }.toSet()
        val restoredNextAlarms = LinkedHashMap<PrescriptionId, EpochMinute>()
        val renumberedScheduleUpdates = mutableListOf<DoseScheduleEntity>()
        val updatedMedications = mutableListOf<ActiveMedicationEntity>()

        for (rxId in affectedRxIds) {
            val remainingPending = pendingByRx[rxId].orEmpty()
            val exactRemainingCount = remainingPending.size
            val earliestPendingMinute = remainingPending.firstOrNull()?.scheduledEpochMinute ?: scheduledEpochMinute
            val nextFuturePendingMinute = remainingPending
                .firstOrNull { it.scheduledEpochMinute >= nowEpochMinute }
                ?.scheduledEpochMinute
            val remainingTaken = takenByRx[rxId].orEmpty()
            val latestTakenMinute = remainingTaken.maxOfOrNull { it.takenAtEpochMinute ?: it.scheduledEpochMinute }
            val rxMeds = medsByRx[rxId].orEmpty()
            val isUnlimitedRx = rxMeds.any { it.isUnlimitedEntity() }
            val exactTotalDoses = if (isUnlimitedRx) 0 else remainingTaken.size + exactRemainingCount
            if (nextFuturePendingMinute != null) {
                restoredNextAlarms[PrescriptionId(rxId)] = EpochMinute(nextFuturePendingMinute)
            }

            // Reconcile doseNumber/totalDoses when prior schedule truncation (early complete / alarm off) shrank rows
            if (isUnlimitedRx || exactTotalDoses > 0) {
                val orderedAll = (remainingTaken + remainingPending)
                    .sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))
                orderedAll.forEachIndexed { idx, row ->
                    val expectedDoseNumber = idx + 1
                    if (row.totalDoses != exactTotalDoses || row.doseNumber != expectedDoseNumber) {
                        renumberedScheduleUpdates += row.copy(
                            doseNumber = expectedDoseNumber,
                            totalDoses = exactTotalDoses,
                        )
                    }
                }
            }

            val restoredMealRelation = (remainingPending.firstOrNull() ?: remainingTaken.lastOrNull())
                ?.mealRelation
                ?.takeIf { it.isNotBlank() && it != "필요시 복용" }
                ?: "식후 30분"

            for (med in rxMeds) {
                val wasCompleted = med.completedAtEpochMinute != null ||
                    (med.alarmEnabled && med.totalDoses > 0 && med.remainingDoses <= 0)
                val nextMealRelation = if (!med.alarmEnabled && med.mealRelation == "필요시 복용") {
                    restoredMealRelation
                } else {
                    med.mealRelation
                }
                updatedMedications += med.copy(
                    alarmEnabled = true,
                    remainingDoses = exactRemainingCount,
                    totalDoses = exactTotalDoses,
                    nextAlarmEpochMinute = earliestPendingMinute,
                    lastTakenAtEpochMinute = latestTakenMinute,
                    completedAtEpochMinute = null,
                    mealRelation = nextMealRelation,
                    folderId = if (wasCompleted && med.originalFolderId != null) {
                        med.originalFolderId.takeIf { it in validFolderIds }
                    } else {
                        med.folderId
                    },
                    originalFolderId = if (wasCompleted) null else med.originalFolderId,
                )
            }
        }

        if (renumberedScheduleUpdates.isNotEmpty()) {
            updateSchedules(renumberedScheduleUpdates)
        }
        if (updatedMedications.isNotEmpty()) {
            updateMedications(updatedMedications)
        }

        return UntakeDoseOutcome(
            restoredNextAlarms = restoredNextAlarms,
            revertedScheduleCount = takenAtSlot.size,
        )
    }

    @Query("SELECT * FROM bag_folder ORDER BY sortOrder ASC, createdAtEpochMinute ASC")
    fun observeFolders(): Flow<List<BagFolderEntity>>

    @Query("SELECT * FROM bag_folder ORDER BY sortOrder ASC, createdAtEpochMinute ASC")
    suspend fun getFolders(): List<BagFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: BagFolderEntity)

    @Query("UPDATE bag_folder SET name = :newName WHERE id = :folderId")
    suspend fun renameFolder(folderId: String, newName: String)

    @Query("DELETE FROM bag_folder WHERE id = :folderId")
    suspend fun deleteFolderById(folderId: String)

    @Query("UPDATE active_medication SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderId(folderId: String)

    @Query("UPDATE active_medication SET originalFolderId = NULL WHERE originalFolderId = :folderId")
    suspend fun clearOriginalFolderId(folderId: String)

    @Query("DELETE FROM dose_schedule WHERE prescriptionId IN (:prescriptionIds) AND status = 'PENDING'")
    suspend fun deletePendingSchedulesForPrescriptions(prescriptionIds: List<String>)

    @Query("DELETE FROM dose_schedule WHERE prescriptionId IN (:prescriptionIds)")
    suspend fun deleteAllSchedulesForPrescriptions(prescriptionIds: List<String>)

    @Query("DELETE FROM active_medication WHERE id IN (:medicationIds)")
    suspend fun deleteMedicationsByIds(medicationIds: List<String>)

    @Transaction
    suspend fun updateCardGroupAlarmScheduleAtomic(
        prescriptionIds: List<String>,
        newPendingSchedules: List<DoseScheduleEntity>,
        updatedTakenSchedules: List<DoseScheduleEntity> = emptyList(),
        medications: List<ActiveMedicationEntity>,
    ) {
        if (prescriptionIds.isNotEmpty()) {
            prescriptionIds.chunked(400).forEach { chunk ->
                deletePendingSchedulesForPrescriptions(chunk)
            }
        }
        if (updatedTakenSchedules.isNotEmpty()) {
            updateSchedules(updatedTakenSchedules)
        }
        if (newPendingSchedules.isNotEmpty()) {
            newPendingSchedules.chunked(500).forEach { chunk ->
                upsertSchedules(chunk)
            }
        }
        if (medications.isNotEmpty()) {
            updateMedications(medications)
        }
    }

    @Transaction
    suspend fun deleteCardGroupPermanentlyByIdAtomic(cardGroupId: CardGroupId) {
        val allMeds = getAll()
        val activeTarget = BagDetailTarget.ActiveGroup(cardGroupId)
        val hasActive = allMeds.any { activeTarget.matches(it.toDomain()) }
        val target = if (hasActive) activeTarget else BagDetailTarget.CompletedBag(PrescriptionId(cardGroupId.value))
        val groupMeds = allMeds
            .map { it to it.toDomain() }
            .filter { target.matches(it.second) }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        deleteCardGroupPermanentlyAtomic(
            prescriptionIds = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct(),
            medicationIds = groupMeds.map { it.id },
        )
    }

    @Transaction
    suspend fun deleteBagTargetPermanentlyAtomic(target: BagDetailTarget) {
        val groupMeds = getAll()
            .map { it to it.toDomain() }
            .filter { target.matches(it.second) }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        val rxIds = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val medIds = groupMeds.map { it.id }
        deleteCardGroupPermanentlyAtomic(
            prescriptionIds = rxIds,
            medicationIds = medIds,
        )
    }

    @Transaction
    suspend fun deleteCardGroupPermanentlyAtomic(
        prescriptionIds: List<String>,
        medicationIds: List<String>,
    ) {
        if (prescriptionIds.isNotEmpty()) {
            prescriptionIds.chunked(400).forEach { chunk ->
                deleteAllSchedulesForPrescriptions(chunk)
            }
        }
        if (medicationIds.isNotEmpty()) {
            medicationIds.chunked(400).forEach { chunk ->
                deleteMedicationsByIds(chunk)
            }
        }
    }

    @Transaction
    suspend fun deleteFolderSafe(folderId: String) {
        deleteFolderById(folderId)
        clearFolderId(folderId)
        clearOriginalFolderId(folderId)
    }

    @Transaction
    suspend fun upsertFolderAndUpdateMedications(
        folder: BagFolderEntity,
        medications: List<ActiveMedicationEntity>,
    ) {
        upsertFolder(folder)
        if (medications.isNotEmpty()) {
            updateMedications(medications)
        }
    }

    @Transaction
    suspend fun updateSchedulesAndMedications(
        schedules: List<DoseScheduleEntity>,
        medications: List<ActiveMedicationEntity>,
    ) {
        if (schedules.isNotEmpty()) {
            updateSchedules(schedules)
        }
        if (medications.isNotEmpty()) {
            updateMedications(medications)
        }
    }

    @Transaction
    suspend fun completeCardGroupAtomic(
        prescriptionIds: List<String>,
        medications: List<ActiveMedicationEntity>,
    ) {
        if (prescriptionIds.isNotEmpty()) {
            prescriptionIds.chunked(400).forEach { chunk ->
                deletePendingSchedulesForPrescriptions(chunk)
            }
        }
        if (medications.isNotEmpty()) {
            updateMedications(medications)
        }
    }

    @Query("SELECT COUNT(*) FROM active_medication")
    fun observeTotalMedicationCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM bag_folder")
    fun observeFolderCount(): Flow<Int>

    @Query("SELECT * FROM app_meta WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}' LIMIT 1")
    fun observeAppMeta(): Flow<AppMetaEntity?>

    @Query("SELECT * FROM app_meta WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}' LIMIT 1")
    suspend fun getAppMeta(): AppMetaEntity?

    @Transaction
    suspend fun upsertAlarmPreferencesAtomic(preferences: AlarmPreferences) {
        val current = getAppMeta() ?: AppMetaEntity()
        upsertMeta(current.withAlarmPreferences(preferences))
    }

    @Query("SELECT streakDays FROM app_meta WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}' LIMIT 1")
    fun observeStreakDays(): Flow<Int?>

    @Query("SELECT streakDays FROM app_meta WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}' LIMIT 1")
    suspend fun getStreakDays(): Int?

    @Transaction
    suspend fun incrementStreakAtomic() {
        val current = getAppMeta() ?: AppMetaEntity()
        upsertMeta(current.copy(streakDays = current.streakDays + 1))
    }

    @Query("SELECT themeMode FROM app_meta WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}' LIMIT 1")
    fun observeThemeModeRaw(): Flow<String?>

    @Query("SELECT themeMode FROM app_meta WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}' LIMIT 1")
    suspend fun getThemeModeRaw(): String?

    @Transaction
    suspend fun upsertThemeModeAtomic(themeMode: String) {
        val current = getAppMeta() ?: AppMetaEntity()
        upsertMeta(current.copy(themeMode = themeMode))
    }

    @Query("DELETE FROM dose_schedule")
    suspend fun deleteAllSchedules()

    @Query("DELETE FROM active_medication")
    suspend fun deleteAllMedications()

    @Query("DELETE FROM bag_folder")
    suspend fun deleteAllFolders()

    @Query("DELETE FROM dur_contraindication_rule")
    suspend fun deleteAllDurRules()

    @Query("UPDATE app_meta SET streakDays = 0 WHERE `key` = '${AppMetaEntity.SINGLETON_KEY}'")
    suspend fun resetStreakDaysAtomic()

    @Transaction
    suspend fun clearAllMedicationDataAtomic() {
        deleteAllSchedules()
        deleteAllMedications()
        deleteAllFolders()
        deleteAllDurRules()
        resetStreakDaysAtomic()
    }

    @Transaction
    suspend fun incrementAndGetStreak(): Int {
        incrementStreakAtomic()
        return getStreakDays() ?: 1
    }

    @Query(
        "SELECT * FROM active_medication " +
            "WHERE completedAtEpochMinute IS NULL " +
            "AND NOT (alarmEnabled = 1 AND totalDoses > 0 AND remainingDoses <= 0) " +
            "AND (cardGroupId = :cardGroupId " +
            "OR (cardGroupId = '' AND (prescriptionId = :cardGroupId OR (prescriptionId = '' AND id = :cardGroupId)))) " +
            "ORDER BY alarmEnabled DESC, sortOrder ASC, nextAlarmEpochMinute ASC, " +
            "CASE WHEN prescriptionId = '' THEN id ELSE prescriptionId END ASC, id ASC",
    )
    suspend fun getActiveMedicationsInCardGroup(cardGroupId: String): List<ActiveMedicationEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM active_medication WHERE id = :id)")
    suspend fun existsMedicationId(id: String): Boolean

    @Query(
        "SELECT COUNT(*) FROM dose_schedule " +
            "WHERE prescriptionId = :prescriptionId AND status = 'TAKEN'",
    )
    suspend fun countTakenSchedules(prescriptionId: String): Int

    @Transaction
    suspend fun addDrugToCardGroupAtomic(
        cardGroupId: String,
        drug: DrugSummary,
    ): AddDrugToBagOutcome {
        if (cardGroupId.isBlank() || drug.name.isBlank()) return AddDrugToBagOutcome.BagNotFound
        val groupMeds = getActiveMedicationsInCardGroup(cardGroupId)
        if (groupMeds.isEmpty()) return AddDrugToBagOutcome.BagNotFound

        val isDuplicate = isDuplicateDrugFields(
            existingPairs = groupMeds.map { it.itemSeq to it.name },
            candidateItemSeq = drug.itemSeq.value,
            candidateName = drug.name,
        )
        if (isDuplicate) return AddDrugToBagOutcome.AlreadyExists

        val anchor = groupMeds.first()
        val anchorRxId = anchor.prescriptionId.ifBlank { anchor.id }
        val existingIds = groupMeds.map { it.id }.toSet()
        val itemToken = drug.itemSeq.value.trim().ifBlank { "drug" }
        var newId = ""
        var attempts = 0
        do {
            val randomToken = Random.nextLong(0L, Long.MAX_VALUE).toString(36)
            newId = "$anchorRxId-added-$itemToken-$randomToken"
            attempts += 1
        } while (attempts < 32 && (newId in existingIds || existsMedicationId(newId)))
        if (newId in existingIds || existsMedicationId(newId)) {
            return AddDrugToBagOutcome.BagNotFound
        }

        val newEntity = anchor.copy(
            id = newId,
            itemSeq = drug.itemSeq.value,
            name = drug.name,
            ingredientCode = drug.ingredientCode.value,
            ingredientName = drug.ingredientName,
            efficacyGroup = drug.efficacyGroup,
            oneLineEfficacy = drug.oneLineEfficacy,
            cautionTag = drug.cautionTag,
            isExtendedRelease = drug.isExtendedRelease,
            pillImageUrl = drug.pillImageUrl,
            catalogRevision = drug.catalogRevision,
            drugClass = drug.drugClass,
            prescriptionId = anchorRxId,
        )
        upsertAll(listOf(newEntity))
        return AddDrugToBagOutcome.Added
    }

    @Transaction
    suspend fun removeDrugFromCardGroupAtomic(
        cardGroupId: String,
        medicationId: String,
    ): RemoveDrugFromBagOutcome {
        if (cardGroupId.isBlank() || medicationId.isBlank()) return RemoveDrugFromBagOutcome.NotFound
        val groupMeds = getActiveMedicationsInCardGroup(cardGroupId)
        if (groupMeds.isEmpty()) return RemoveDrugFromBagOutcome.NotFound
        val target = groupMeds.firstOrNull { it.id == medicationId } ?: return RemoveDrugFromBagOutcome.NotFound
        val targetRxId = target.prescriptionId.ifBlank { target.id }
        val distinctRxBefore = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val remainingInGroup = groupMeds.filterNot { it.id == medicationId }
        deleteMedicationsByIds(listOf(target.id))
        val prescriptionEmptied = getMedicationsForPrescriptions(listOf(targetRxId)).isEmpty()
        if (prescriptionEmptied) {
            deleteAllSchedulesForPrescriptions(listOf(targetRxId))
        }
        if (remainingInGroup.isEmpty()) {
            if (!prescriptionEmptied) {
                deletePendingSchedulesForPrescriptions(listOf(targetRxId))
            }
            return RemoveDrugFromBagOutcome.BagDeleted
        }
        val remainingDistinctRx = remainingInGroup.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val unmergedRemainingBag = distinctRxBefore.size >= 2 && remainingDistinctRx.size == 1
        if (unmergedRemainingBag) {
            val validFolderIds = getFolders().map { it.id }.toSet()
            val graduated = remainingInGroup.map { med ->
                med.copy(
                    cardGroupId = "",
                    folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                    originalFolderId = null,
                )
            }
            updateMedications(graduated)
        }
        return RemoveDrugFromBagOutcome.Removed(
            prescriptionEmptied = prescriptionEmptied,
            unmergedRemainingBag = unmergedRemainingBag,
        )
    }

    @Transaction
    suspend fun refillUnlimitedSchedulesAtomic(
        nowEpochMinute: Long,
        localHour: Int,
        localMinute: Int,
    ): Int {
        val localHm = localHour to localMinute
        val candidatesWithSpec = getAll().mapNotNull { med ->
            if (!med.alarmEnabled || med.completedAtEpochMinute != null) return@mapNotNull null
            val spec = decodeScheduleSpecJson(med.scheduleSpecJson)?.takeIf { it.isUnlimited }
                ?: return@mapNotNull null
            med to spec
        }
        if (candidatesWithSpec.isEmpty()) return 0
        val byRx = candidatesWithSpec.groupBy { (med, _) -> med.prescriptionId.ifBlank { med.id } }
        val statsByRx = byRx.keys.toList()
            .chunked(400)
            .flatMap { chunk -> getScheduleStatsForPrescriptions(chunk) }
            .associateBy { it.prescriptionId }
        val allNewRows = mutableListOf<DoseScheduleEntity>()
        val allUpdatedMeds = mutableListOf<ActiveMedicationEntity>()
        val batchToken = Random.nextLong(0L, Long.MAX_VALUE).toString(36)

        for ((rxId, pairs) in byRx) {
            val meds = pairs.map { it.first }
            val spec = pairs.first().second
            val stats = statsByRx[rxId]
            val pendingCount = stats?.pendingCount ?: 0
            val lastScheduledAt = stats?.maxScheduledEpochMinute?.let(::EpochMinute)
            val lastTakenAt = if (pendingCount == 0) {
                stats?.maxTakenAtEpochMinute?.let(::EpochMinute)
            } else {
                null
            }
            val maxDoseNumber = stats?.maxDoseNumber ?: 0
            val newAlarms = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
                spec = spec,
                lastScheduledAt = lastScheduledAt,
                now = EpochMinute(nowEpochMinute),
                localHourMinute = localHm,
                lastTakenAt = lastTakenAt,
            )
            if (newAlarms.isEmpty()) continue
            val mealRelation = meds.first().mealRelation.ifBlank { "식후 30분" }
            val safeDaily = spec.dailyCount
            newAlarms.forEachIndexed { idx, min ->
                val doseNum = maxDoseNumber + idx + 1
                allNewRows += DoseScheduleEntity(
                    id = "$rxId-refill-$batchToken-${min.value}-$doseNum",
                    prescriptionId = rxId,
                    doseNumber = doseNum,
                    totalDoses = 0,
                    dailyCount = safeDaily,
                    mealRelation = mealRelation,
                    scheduledEpochMinute = min.value,
                    status = DoseScheduleStatus.PENDING.name,
                )
            }
            val nextRemaining = pendingCount + newAlarms.size
            val nextAlarm = listOfNotNull(
                stats?.minPendingEpochMinute,
                newAlarms.first().value,
            ).minOrNull() ?: newAlarms.first().value
            meds.forEach { med ->
                allUpdatedMeds += med.copy(
                    dailyCount = safeDaily,
                    remainingDoses = nextRemaining,
                    totalDoses = 0,
                    nextAlarmEpochMinute = nextAlarm,
                )
            }
        }
        if (allNewRows.isNotEmpty()) {
            upsertSchedules(allNewRows)
            updateMedications(allUpdatedMeds)
        }
        return allNewRows.size
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: AppMetaEntity)
}

data class PrescriptionScheduleStats(
    val prescriptionId: String,
    val pendingCount: Int,
    val minPendingEpochMinute: Long?,
    val maxScheduledEpochMinute: Long?,
    val maxDoseNumber: Int?,
    val maxTakenAtEpochMinute: Long?,
)

private fun ActiveMedicationEntity.isUnlimitedEntity(): Boolean =
    (alarmEnabled && totalDoses <= 0) || decodeScheduleSpecJson(scheduleSpecJson)?.isUnlimited == true
