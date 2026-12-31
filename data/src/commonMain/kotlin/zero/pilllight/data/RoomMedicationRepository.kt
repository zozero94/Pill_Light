package zero.pilllight.data

import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DoseScheduleRecord
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DoseTimelineWindow
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScheduleId
import zero.pilllight.core.model.TakeDoseOutcome
import zero.pilllight.core.model.UntakeDoseOutcome
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.data.source.dao.MedicationDao
import zero.pilllight.data.source.entity.ActiveMedicationEntity
import zero.pilllight.data.source.entity.DoseScheduleEntity
import zero.pilllight.data.source.entity.toEntity
import zero.pilllight.domain.repository.MedicationRepository

class RoomMedicationRepository(
    private val dao: MedicationDao,
    private val onMedicationDataCleared: (suspend () -> Unit)? = null,
) : MedicationRepository {

    private val cardGroupMerger = RoomCardGroupMerger(dao)
    private val timelineWindowReader = RoomTimelineWindowReader(dao)

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeTimelineChanges(): Flow<Long> =
        dao.observeTimelineVersion()

    override fun observeStreakDays(): Flow<Int> =
        dao.observeStreakDays().map { it ?: 0 }.distinctUntilChanged()

    override fun observeFolders(): Flow<List<BagFolder>> =
        dao.observeFolders().map { entities -> entities.map { it.toDomain() } }

    override suspend fun getFolders(): List<BagFolder> =
        dao.getFolders().map { it.toDomain() }

    override suspend fun getActiveMedications(): List<ActiveMedication> =
        dao.getAll().map { it.toDomain() }

    override suspend fun registerPrnMedication(medication: ActiveMedication) {
        val normalized = medication.copy(
            prescriptionId = medication.effectivePrescriptionId,
            schedule = DosageSchedule.AsNeeded,
            completedAt = null,
        )
        dao.upsertAll(listOf(normalized.toEntity()))
    }

    override suspend fun createFolder(
        name: String,
        assignCardGroupIds: List<CardGroupId>,
        now: EpochMinute,
    ): BagFolder {
        val trimmed = name.trim().take(MAX_FOLDER_NAME_LENGTH).ifBlank { "새 폴더" }
        val existing = dao.getFolders()
        val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val folder = BagFolder(
            id = FolderId("folder-$now-${Random.nextInt(1000, 10000)}"),
            name = trimmed,
            sortOrder = nextSort,
            createdAt = now,
        )
        val updates = mutableListOf<ActiveMedicationEntity>()
        if (assignCardGroupIds.isNotEmpty()) {
            val groupSet = assignCardGroupIds.toSet()
            val activePairs = dao.getAll().map { it to it.toDomain() }.filter { !it.second.isCompleted }
            val byGroup = activePairs.groupBy { it.second.effectiveCardGroupId }
            for (groupId in groupSet) {
                val meds = byGroup[groupId].orEmpty().map { it.first }
                if (meds.isEmpty()) continue
                val isStandalone = isSinglePrescriptionGroup(meds)
                meds.forEach { med ->
                    updates += med.copy(
                        folderId = folder.id.value,
                        originalFolderId = if (isStandalone) null else med.originalFolderId,
                    )
                }
            }
        }
        dao.upsertFolderAndUpdateMedications(folder.toEntity(), updates)
        return folder
    }

    override suspend fun renameFolder(folderId: FolderId, newName: String) {
        val trimmed = newName.trim().take(MAX_FOLDER_NAME_LENGTH)
        if (trimmed.isBlank()) return
        dao.renameFolder(folderId.value, trimmed)
    }

    override suspend fun deleteFolder(folderId: FolderId) {
        dao.deleteFolderSafe(folderId.value)
    }

    override suspend fun assignCardGroupFolder(cardGroupId: CardGroupId, folderId: FolderId?) {
        val validatedFolderId = if (folderId != null) {
            if (dao.getFolders().any { it.id == folderId.value }) folderId.value else return
        } else {
            null
        }
        val meds = dao.getAll()
            .map { it to it.toDomain() }
            .filter { !it.second.isCompleted && it.second.effectiveCardGroupId == cardGroupId }
            .map { it.first }
        if (meds.isEmpty()) return
        val isStandalone = isSinglePrescriptionGroup(meds)
        dao.updateMedications(
            meds.map { med ->
                med.copy(
                    folderId = validatedFolderId,
                    originalFolderId = if (isStandalone) null else med.originalFolderId,
                )
            },
        )
    }


    override suspend fun mergeCardGroups(
        sourceGroupId: CardGroupId,
        targetGroupId: CardGroupId,
        localUtcOffset: UtcOffsetMinutes,
    ) = cardGroupMerger.mergeCardGroups(
        sourceGroupId = sourceGroupId,
        targetGroupId = targetGroupId,
        localUtcOffset = localUtcOffset,
    )

    override suspend fun unmergeCardGroup(cardGroupId: CardGroupId) =
        cardGroupMerger.unmergeCardGroup(cardGroupId)

    override suspend fun reorderCardGroups(orderedCardGroupIds: List<CardGroupId>) =
        cardGroupMerger.reorderCardGroups(orderedCardGroupIds)

    override suspend fun completeCardGroup(cardGroupId: CardGroupId, completedAt: EpochMinute) =
        cardGroupMerger.completeCardGroup(cardGroupId, completedAt)

    override suspend fun renameCardGroup(cardGroupId: CardGroupId, newTitle: String) {
        val activeTarget = BagDetailTarget.ActiveGroup(cardGroupId)
        val hasActive = dao.getAll().any { activeTarget.matches(it.toDomain()) }
        val target = if (hasActive) activeTarget else BagDetailTarget.CompletedBag(PrescriptionId(cardGroupId.value))
        renameBagTarget(target, newTitle)
    }

    override suspend fun renameBagTarget(target: BagDetailTarget, newTitle: String) {
        val trimmed = newTitle.trim().take(MAX_BAG_TITLE_LENGTH)
        if (trimmed.isEmpty()) return
        val groupMeds = dao.getAll()
            .map { it to it.toDomain() }
            .filter { target.matches(it.second) }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        dao.updateMedications(groupMeds.map { it.copy(bagTitle = trimmed) })
    }


    override suspend fun updateCardGroupAlarmSchedule(
        cardGroupId: CardGroupId,
        alarmEnabled: Boolean,
        alarmEpochMinutes: List<EpochMinute>,
        dailyCount: Int,
        totalDoses: Int,
        mealRelation: String,
        scheduleSpec: CustomScheduleSpec?,
    ) = cardGroupMerger.updateCardGroupAlarmSchedule(
        cardGroupId = cardGroupId,
        alarmEnabled = alarmEnabled,
        alarmEpochMinutes = alarmEpochMinutes,
        dailyCount = dailyCount,
        totalDoses = totalDoses,
        mealRelation = mealRelation,
        scheduleSpec = scheduleSpec,
    )

    override suspend fun countTakenSchedules(prescriptionId: PrescriptionId): Int =
        dao.countTakenSchedules(prescriptionId.value)


    override suspend fun restoreCompletedBag(
        prescriptionId: PrescriptionId,
        schedule: RestoreBagSchedule,
    ) = cardGroupMerger.restoreCompletedBag(
        prescriptionId = prescriptionId,
        schedule = schedule,
    )

    override suspend fun deleteCardGroupPermanently(cardGroupId: CardGroupId) {
        dao.deleteCardGroupPermanentlyByIdAtomic(cardGroupId)
    }

    override suspend fun deleteBagTargetPermanently(target: BagDetailTarget) {
        dao.deleteBagTargetPermanentlyAtomic(target)
    }

    override suspend fun getPendingAlarmMinutesForPrescriptions(
        prescriptionIds: List<PrescriptionId>,
    ): List<EpochMinute> {
        if (prescriptionIds.isEmpty()) return emptyList()
        return prescriptionIds
            .map { it.value }
            .distinct()
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getDistinctPendingSlotMinutesForPrescriptions(chunk) }
            .distinct()
            .sorted()
            .map(::EpochMinute)
    }

    override suspend fun getUpcomingPendingAlarmMinutes(
        from: EpochMinute,
        limit: Int,
    ): List<EpochMinute> = dao.getUpcomingPendingSlotMinutes(
        fromMinute = from.value,
        limit = limit.coerceIn(1, 60),
    ).map(::EpochMinute)

    override suspend fun addMedications(medications: List<ActiveMedication>) {
        if (medications.isEmpty()) return
        val synthesized = synthesizeSchedulesFromMedications(medications)
        dao.upsertMedicationsWithSchedules(
            medications = medications.map { it.toEntity() },
            schedules = synthesized.map { it.toEntity() },
        )
    }

    override suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<EpochMinute>,
        mealRelation: String,
    ) {
        if (medications.isEmpty()) return
        val normalizedMeds = medications.map { med ->
            med.copy(
                prescriptionId = med.effectivePrescriptionId,
                mealRelation = mealRelation.ifBlank { med.mealRelation },
            )
        }

        val prescriptionIds = normalizedMeds.map { it.effectivePrescriptionId }.distinct()
        val schedules = mutableListOf<DoseScheduleEntity>()
        val fallbackAlarm = normalizedMeds.first().scheduledOrNull?.nextAlarmAt ?: EpochMinute(0L)
        val safeAlarms = alarmEpochMinutes.ifEmpty { listOf(fallbackAlarm) }
        val medEntities = mutableListOf<ActiveMedicationEntity>()
        for (rxId in prescriptionIds) {
            val rxMeds = normalizedMeds.filter { it.effectivePrescriptionId == rxId }
            val sampleMed = rxMeds.first()
            val sampleSchedule = sampleMed.scheduledOrNull
            val isUnlimited = rxMeds.any { it.isUnlimitedSchedule }
            val totalDoses = sampleSchedule?.totalDoses ?: 0
            val remainingDoses = sampleSchedule?.remainingDoses ?: 0
            val dailyCount = sampleSchedule?.dailyCount ?: 1
            val completedCount = if (isUnlimited) 0 else (totalDoses - remainingDoses).coerceIn(0, safeAlarms.size)
            val scheduleTotalDoses = if (isUnlimited) 0 else safeAlarms.size
            safeAlarms.forEachIndexed { idx, epochMin ->
                val isTaken = idx < completedCount
                schedules += DoseScheduleEntity(
                    id = "$rxId-dose-${idx + 1}",
                    prescriptionId = rxId.value,
                    doseNumber = idx + 1,
                    totalDoses = scheduleTotalDoses,
                    dailyCount = dailyCount,
                    mealRelation = mealRelation.ifBlank { sampleMed.mealRelation },
                    scheduledEpochMinute = epochMin.value,
                    status = if (isTaken) DoseScheduleStatus.TAKEN.name else DoseScheduleStatus.PENDING.name,
                    takenAtEpochMinute = if (isTaken) epochMin.value else null,
                )
            }
            rxMeds.forEach { med ->
                val entity = med.toEntity()
                medEntities += if (isUnlimited) {
                    entity.copy(remainingDoses = safeAlarms.size, totalDoses = 0)
                } else {
                    entity
                }
            }
        }
        dao.upsertMedicationsWithSchedules(
            medications = medEntities,
            schedules = schedules,
        )
    }

    override suspend fun refillUnlimitedSchedulesIfNeeded(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): Int = dao.refillUnlimitedSchedulesAtomic(
        nowEpochMinute = now.value,
        localHour = localHourMinute.first,
        localMinute = localHourMinute.second,
    )


    override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow =
        timelineWindowReader.loadInitialTimelineWindow(pageSize)

    override suspend fun getSchedulesInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseScheduleRecord> = timelineWindowReader.getSchedulesInRange(startInclusive, endExclusive)

    override suspend fun loadTimelineSlotsInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseTimelineSlot> = timelineWindowReader.loadTimelineSlotsInRange(startInclusive, endExclusive)

    override suspend fun loadTimelineWindowAround(
        pivotMinute: EpochMinute,
        pageSize: Int,
    ): DoseTimelineWindow = timelineWindowReader.loadTimelineWindowAround(pivotMinute, pageSize)

    override suspend fun getFirstPendingSlotMinute(): EpochMinute? =
        dao.findFirstPendingSlotMinute()?.let(::EpochMinute)


    override suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int): DoseTimelineWindow =
        timelineWindowReader.loadOlderTimelinePage(before, limit)

    override suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int): DoseTimelineWindow =
        timelineWindowReader.loadNewerTimelinePage(after, limit)

    override suspend fun takeTimelineSlot(
        scheduledAt: EpochMinute,
        takenAt: EpochMinute,
    ): TakeDoseOutcome = dao.takeTimelineSlotAtomic(
        scheduledEpochMinute = scheduledAt.value,
        takenAtEpochMinute = takenAt.value,
    )

    override suspend fun untakeTimelineSlot(
        scheduledAt: EpochMinute,
        now: EpochMinute,
    ): UntakeDoseOutcome = dao.untakeTimelineSlotAtomic(
        scheduledEpochMinute = scheduledAt.value,
        nowEpochMinute = now.value,
    )

    override suspend fun updateMedication(medication: ActiveMedication) {
        dao.update(medication.toEntity())
    }

    override suspend fun addDrugToCardGroup(
        cardGroupId: CardGroupId,
        drug: DrugSummary,
    ): AddDrugToBagOutcome = dao.addDrugToCardGroupAtomic(
        cardGroupId = cardGroupId.value,
        drug = drug,
    )

    override suspend fun removeDrugFromCardGroup(
        cardGroupId: CardGroupId,
        medicationId: MedicationId,
    ): RemoveDrugFromBagOutcome = dao.removeDrugFromCardGroupAtomic(
        cardGroupId = cardGroupId.value,
        medicationId = medicationId.value,
    )

    override suspend fun getStreakDays(): Int =
        dao.getStreakDays() ?: 0

    override suspend fun incrementStreakDays(): Int =
        dao.incrementAndGetStreak()

    override fun observeThemeMode(): Flow<AppThemeMode> =
        dao.observeThemeModeRaw().map(AppThemeMode::fromRaw).distinctUntilChanged()

    override suspend fun getThemeMode(): AppThemeMode =
        AppThemeMode.fromRaw(dao.getThemeModeRaw())

    override suspend fun updateThemeMode(mode: AppThemeMode) {
        dao.upsertThemeModeAtomic(mode.name)
    }

    override fun observeAlarmPreferences(): Flow<AlarmPreferences> =
        dao.observeAppMeta()
            .map { meta -> meta?.toAlarmPreferences() ?: AlarmPreferences() }
            .distinctUntilChanged()

    override suspend fun getAlarmPreferences(): AlarmPreferences =
        dao.getAppMeta()?.toAlarmPreferences() ?: AlarmPreferences()

    override suspend fun updateAlarmPreferences(preferences: AlarmPreferences) {
        dao.upsertAlarmPreferencesAtomic(preferences)
    }

    override fun observeStoredMedicationCount(): Flow<Int> =
        dao.observeTotalMedicationCount().distinctUntilChanged()

    override fun observeStoredFolderCount(): Flow<Int> =
        dao.observeFolderCount().distinctUntilChanged()

    override suspend fun clearAllMedicationData() {
        dao.clearAllMedicationDataAtomic()
        onMedicationDataCleared?.invoke()
    }


    private fun synthesizeSchedulesFromMedications(
        medications: List<ActiveMedication>,
    ): List<DoseScheduleRecord> {
        val grouped = medications.groupBy { it.effectivePrescriptionId }
        val result = mutableListOf<DoseScheduleRecord>()
        for ((rxId, group) in grouped) {
            val sample = group.first()
            val scheduled = sample.scheduledOrNull ?: continue
            val isUnlimited = sample.isUnlimitedSchedule
            val safeTotal = if (isUnlimited) {
                scheduled.remainingDoses.coerceIn(1, MAX_SYNTHESIZED_DOSES)
            } else {
                scheduled.totalDoses.coerceIn(1, MAX_SYNTHESIZED_DOSES)
            }
            val safeRemaining = scheduled.remainingDoses.coerceIn(0, safeTotal)
            val completedCount = if (isUnlimited) 0 else safeTotal - safeRemaining
            val recordTotalDoses = if (isUnlimited) 0 else safeTotal
            val interval: Duration = when {
                scheduled.dailyCount >= 3 -> 6.hours
                scheduled.dailyCount == 2 -> 10.hours + 30.minutes
                else -> 1.days
            }
            for (i in 0 until safeTotal) {
                val offsetFromPivot = i - completedCount
                val slotMinute = scheduled.nextAlarmAt + (interval * offsetFromPivot)
                val isTaken = i < completedCount
                result += DoseScheduleRecord(
                    id = ScheduleId("$rxId-dose-${i + 1}"),
                    prescriptionId = rxId,
                    doseNumber = i + 1,
                    totalDoses = recordTotalDoses,
                    dailyCount = scheduled.dailyCount,
                    mealRelation = sample.mealRelation,
                    scheduledAt = slotMinute,
                    status = if (isTaken) DoseScheduleStatus.TAKEN else DoseScheduleStatus.PENDING,
                    takenAt = if (isTaken) slotMinute else null,
                )
            }
        }
        return result
    }

}

private const val MAX_FOLDER_NAME_LENGTH = 8
private const val MAX_BAG_TITLE_LENGTH = 30
private const val MAX_SYNTHESIZED_DOSES = CustomScheduleSpec.MAX_DAILY_COUNT * CustomScheduleSpec.MAX_TOTAL_DAYS
