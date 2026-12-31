package zero.pilllight.domain.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DoseScheduleRecord
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DoseTimelineWindow
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.model.TakeDoseOutcome
import zero.pilllight.core.model.UntakeDoseOutcome
import zero.pilllight.core.model.UtcOffsetMinutes

interface DrugCatalogRepository {
    suspend fun getAllDrugs(): List<DrugSummary>
    suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>>
    suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> = emptyMap()
    suspend fun searchRemoteDrugs(query: String): List<DrugSummary> = emptyList()
    suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary = drug
    suspend fun recordContraindicationPairs(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String> = emptyMap(),
    ) = Unit
    suspend fun reconcileContraindicationPairsForCodes(
        queriedCodes: Set<IngredientCode>,
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String> = emptyMap(),
    ) {
        recordContraindicationPairs(pairs, reasons)
    }
}

interface MedicationRepository {
    fun observeActiveMedications(): Flow<List<ActiveMedication>>
    fun observeTimelineChanges(): Flow<Long>
    fun observeStreakDays(): Flow<Int>
    fun observeFolders(): Flow<List<BagFolder>> = flowOf(emptyList())
    suspend fun getFolders(): List<BagFolder> = emptyList()
    suspend fun getActiveMedications(): List<ActiveMedication>
    suspend fun addMedications(medications: List<ActiveMedication>)
    suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<EpochMinute>,
        mealRelation: String = "식후 30분",
    ) {
        addMedications(medications)
    }

    suspend fun registerPrnMedication(medication: ActiveMedication) {
        addMedications(listOf(medication.copy(schedule = DosageSchedule.AsNeeded, completedAt = null)))
    }

    suspend fun createFolder(
        name: String,
        assignCardGroupIds: List<CardGroupId>,
        now: EpochMinute,
    ): BagFolder = BagFolder(id = FolderId("folder-$now"), name = name.trim().take(8), createdAt = now)

    suspend fun renameFolder(folderId: FolderId, newName: String) = Unit
    suspend fun deleteFolder(folderId: FolderId) = Unit
    suspend fun assignCardGroupFolder(cardGroupId: CardGroupId, folderId: FolderId?) = Unit
    suspend fun mergeCardGroups(
        sourceGroupId: CardGroupId,
        targetGroupId: CardGroupId,
        localUtcOffset: UtcOffsetMinutes = UtcOffsetMinutes(0L),
    ) = Unit
    suspend fun unmergeCardGroup(cardGroupId: CardGroupId) = Unit
    suspend fun reorderCardGroups(orderedCardGroupIds: List<CardGroupId>) = Unit
    suspend fun completeCardGroup(cardGroupId: CardGroupId, completedAt: EpochMinute) = Unit
    suspend fun renameCardGroup(cardGroupId: CardGroupId, newTitle: String) = Unit
    suspend fun renameBagTarget(target: BagDetailTarget, newTitle: String) {
        when (target) {
            is BagDetailTarget.ActiveGroup -> renameCardGroup(target.cardGroupId, newTitle)
            is BagDetailTarget.CompletedBag -> renameCardGroup(CardGroupId(target.prescriptionId.value), newTitle)
        }
    }
    suspend fun updateCardGroupAlarmSchedule(
        cardGroupId: CardGroupId,
        alarmEnabled: Boolean,
        alarmEpochMinutes: List<EpochMinute>,
        dailyCount: Int,
        totalDoses: Int,
        mealRelation: String,
        scheduleSpec: CustomScheduleSpec? = null,
    ) = Unit
    suspend fun countTakenSchedules(prescriptionId: PrescriptionId): Int = 0
    suspend fun restoreCompletedBag(
        prescriptionId: PrescriptionId,
        schedule: RestoreBagSchedule,
    ) = Unit
    suspend fun deleteCardGroupPermanently(cardGroupId: CardGroupId) = Unit
    suspend fun deleteBagTargetPermanently(target: BagDetailTarget) {
        when (target) {
            is BagDetailTarget.ActiveGroup -> deleteCardGroupPermanently(target.cardGroupId)
            is BagDetailTarget.CompletedBag -> deleteCardGroupPermanently(CardGroupId(target.prescriptionId.value))
        }
    }
    suspend fun getPendingAlarmMinutesForPrescriptions(
        prescriptionIds: List<PrescriptionId>,
    ): List<EpochMinute> = emptyList()
    suspend fun getUpcomingPendingAlarmMinutes(from: EpochMinute, limit: Int = 30): List<EpochMinute> = emptyList()
    suspend fun refillUnlimitedSchedulesIfNeeded(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): Int = 0

    suspend fun loadInitialTimelineWindow(pageSize: Int = 20): DoseTimelineWindow
    suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int = 20): DoseTimelineWindow
    suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int = 20): DoseTimelineWindow
    suspend fun getSchedulesInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseScheduleRecord> = emptyList()
    suspend fun loadTimelineSlotsInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseTimelineSlot> = emptyList()
    suspend fun loadTimelineWindowAround(
        pivotMinute: EpochMinute,
        pageSize: Int = 20,
    ): DoseTimelineWindow = loadInitialTimelineWindow(pageSize)
    suspend fun getFirstPendingSlotMinute(): EpochMinute? = null
    suspend fun takeTimelineSlot(
        scheduledAt: EpochMinute,
        takenAt: EpochMinute,
    ): TakeDoseOutcome

    suspend fun untakeTimelineSlot(
        scheduledAt: EpochMinute,
        now: EpochMinute = scheduledAt,
    ): UntakeDoseOutcome = UntakeDoseOutcome()

    suspend fun updateMedication(medication: ActiveMedication)
    suspend fun addDrugToCardGroup(
        cardGroupId: CardGroupId,
        drug: DrugSummary,
    ): AddDrugToBagOutcome = AddDrugToBagOutcome.BagNotFound
    suspend fun removeDrugFromCardGroup(
        cardGroupId: CardGroupId,
        medicationId: MedicationId,
    ): RemoveDrugFromBagOutcome = RemoveDrugFromBagOutcome.NotFound
    suspend fun getStreakDays(): Int
    suspend fun incrementStreakDays(): Int
    fun observeThemeMode(): Flow<AppThemeMode> = flowOf(AppThemeMode.SYSTEM)
    suspend fun getThemeMode(): AppThemeMode = AppThemeMode.SYSTEM
    suspend fun updateThemeMode(mode: AppThemeMode) = Unit
    fun observeAlarmPreferences(): Flow<AlarmPreferences> = flowOf(AlarmPreferences())
    suspend fun getAlarmPreferences(): AlarmPreferences = AlarmPreferences()
    suspend fun updateAlarmPreferences(preferences: AlarmPreferences) = Unit
    suspend fun loadTimelineSlotAt(scheduledAt: EpochMinute): DoseTimelineSlot? =
        loadTimelineSlotsInRange(scheduledAt, EpochMinute(scheduledAt.value + 1L)).firstOrNull()
    fun observeStoredMedicationCount(): Flow<Int> =
        observeActiveMedications().map { it.size }.distinctUntilChanged()
    fun observeStoredFolderCount(): Flow<Int> =
        observeFolders().map { it.size }.distinctUntilChanged()
    suspend fun clearAllMedicationData() = Unit
}

interface BagScannerRepository {
    fun stageCapturedBag(imageBytes: ByteArray, mimeType: String = "image/jpeg") = Unit
    suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit = {},
    ): ScannedPrescription
    suspend fun reportManualCorrection(
        rawName: String,
        correctedDrug: DrugSummary,
    ) = Unit
}

interface AlarmScheduler {
    suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan)
    suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute)
    suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) = Unit
    suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) = Unit
    suspend fun getScheduledSnoozeSlots(): Set<EpochMinute> = emptySet()
    suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) = Unit
    suspend fun cancelAllAlarmsAndNotifications() = Unit
    suspend fun refreshAlarmsForPreferencesChange(slotMinutes: List<EpochMinute>) =
        syncUnifiedSlotAlarms(slotMinutes)
}

interface AlarmSoundPreviewPlayer {
    fun preview(sound: AlarmSound, mode: AlarmMode)
    fun stopPreview()
}
