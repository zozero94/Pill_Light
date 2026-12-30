package zero.pilllight.core.testing

import kotlin.math.abs
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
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
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DoseTimelineWindow
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.model.ScheduleId
import zero.pilllight.core.model.TakeDoseOutcome
import zero.pilllight.core.model.UntakeDoseOutcome
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.isDuplicateDrugInBag

class FakeClockProvider(
    var epochMinutes: EpochMinute = EpochMinute(clockTime(12, 20).inWholeMinutes),
    var hour: Int = 12,
    var minute: Int = 20,
) : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute = epochMinutes
    override fun currentHourMinute(): Pair<Int, Int> = hour to minute
}

class FakeAlarmScheduler : AlarmScheduler {
    val scheduledPlans = mutableListOf<Pair<PrescriptionId, DoseAlarmPlan>>()
    val rescheduledAlarms = mutableListOf<Pair<PrescriptionId, EpochMinute>>()
    val syncedUnifiedSlots = mutableListOf<List<EpochMinute>>()
    val snoozedAlarms = mutableListOf<Pair<EpochMinute, EpochMinute>>()
    val cancelledSlots = mutableListOf<EpochMinute>()
    val refreshedForPreferences = mutableListOf<List<EpochMinute>>()
    val activeSlotAlarms = linkedSetOf<EpochMinute>()
    val activeSnoozeAlarms = linkedMapOf<EpochMinute, EpochMinute>()
    var cancelAllCount: Int = 0

    override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) {
        scheduledPlans += prescriptionId to plan
    }

    override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) {
        rescheduledAlarms += prescriptionId to newAlarmAt
    }

    override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) {
        val sorted = slotMinutes.distinct().sorted()
        syncedUnifiedSlots += sorted
        activeSlotAlarms.clear()
        activeSlotAlarms.addAll(sorted)
    }

    override suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) {
        snoozedAlarms += scheduledAt to snoozeUntil
        activeSnoozeAlarms[scheduledAt] = snoozeUntil
    }

    override suspend fun getScheduledSnoozeSlots(): Set<EpochMinute> = activeSnoozeAlarms.keys.toSet()

    override suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) {
        cancelledSlots += scheduledAt
        activeSlotAlarms.remove(scheduledAt)
        activeSnoozeAlarms.remove(scheduledAt)
    }

    override suspend fun cancelAllAlarmsAndNotifications() {
        cancelAllCount += 1
        activeSlotAlarms.clear()
        activeSnoozeAlarms.clear()
    }

    override suspend fun refreshAlarmsForPreferencesChange(slotMinutes: List<EpochMinute>) {
        val sorted = slotMinutes.distinct().sorted()
        refreshedForPreferences += sorted
        syncedUnifiedSlots += sorted
        activeSlotAlarms.clear()
        activeSlotAlarms.addAll(sorted)
    }
}

class FakeAlarmSoundPreviewPlayer : AlarmSoundPreviewPlayer {
    val previews = mutableListOf<Pair<AlarmSound, AlarmMode>>()
    var stopCount: Int = 0

    override fun preview(sound: AlarmSound, mode: AlarmMode) {
        previews += sound to mode
    }

    override fun stopPreview() {
        stopCount += 1
    }
}

class FakeDrugCatalogRepository(
    private val drugs: List<DrugSummary> = emptyList(),
    private val contraindications: Set<Pair<IngredientCode, IngredientCode>> = emptySet(),
) : DrugCatalogRepository {
    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = contraindications
}

class FakeMedicationRepository(
    initial: List<ActiveMedication> = emptyList(),
    streak: Int = 3,
    initialSchedules: List<DoseScheduleRecord> = emptyList(),
    initialFolders: List<BagFolder> = emptyList(),
    initialThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    initialAlarmPreferences: AlarmPreferences = AlarmPreferences(),
) : MedicationRepository {
    private val alarmOrder = compareBy<ActiveMedication, EpochMinute?>(nullsLast()) {
        it.scheduledOrNull?.nextAlarmAt
    }
    private val flow = MutableStateFlow(initial.sortedWith(alarmOrder))
    private val schedulesFlow = MutableStateFlow(
        if (initialSchedules.isNotEmpty()) initialSchedules else synthesizeSchedules(initial),
    )
    private val foldersFlow = MutableStateFlow(initialFolders.sortedBy { it.sortOrder })
    private val timelineVersionFlow = MutableStateFlow(0L)
    private val streakFlow = MutableStateFlow(streak)
    private val themeModeFlow = MutableStateFlow(initialThemeMode)
    private val alarmPreferencesFlow = MutableStateFlow(initialAlarmPreferences.normalized())
    private var folderSeq = 0
    private var addedMedSeq = 0L

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flow.asStateFlow()
    override fun observeTimelineChanges(): Flow<Long> = timelineVersionFlow.asStateFlow()
    override fun observeStreakDays(): Flow<Int> = streakFlow.asStateFlow()
    override fun observeFolders(): Flow<List<BagFolder>> = foldersFlow.asStateFlow()
    override suspend fun getFolders(): List<BagFolder> = foldersFlow.value
    override suspend fun getActiveMedications(): List<ActiveMedication> = flow.value

    override suspend fun registerPrnMedication(medication: ActiveMedication) {
        val normalized = medication.copy(
            prescriptionId = medication.effectivePrescriptionId,
            schedule = DosageSchedule.AsNeeded,
            completedAt = null,
        )
        flow.update { existing ->
            val byId = LinkedHashMap<MedicationId, ActiveMedication>(existing.size + 1)
            existing.forEach { byId[it.id] = it }
            byId[normalized.id] = normalized
            byId.values.sortedWith(alarmOrder)
        }
    }

    override suspend fun createFolder(
        name: String,
        assignCardGroupIds: List<CardGroupId>,
        now: EpochMinute,
    ): BagFolder {
        val trimmed = name.trim().take(8).ifBlank { "새 폴더" }
        val nextOrder = (foldersFlow.value.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val folder = BagFolder(
            id = FolderId("folder-${++folderSeq}-$now"),
            name = trimmed,
            sortOrder = nextOrder,
            createdAt = now,
        )
        foldersFlow.update { (it + folder).sortedBy { f -> f.sortOrder } }
        if (assignCardGroupIds.isNotEmpty()) {
            val groupSet = assignCardGroupIds.toSet()
            flow.update { list ->
                val byGroup = list.filter { !it.isCompleted }.groupBy { it.effectiveCardGroupId }
                list.map { med ->
                    if (!med.isCompleted && med.effectiveCardGroupId in groupSet) {
                        val isStandalone = byGroup[med.effectiveCardGroupId]
                            .orEmpty()
                            .map { it.effectivePrescriptionId }
                            .distinct().size == 1
                        med.copy(
                            folderId = folder.id,
                            originalFolderId = if (isStandalone) null else med.originalFolderId,
                        )
                    } else {
                        med
                    }
                }
            }
        }
        return folder
    }

    override suspend fun renameFolder(folderId: FolderId, newName: String) {
        val trimmed = newName.trim().take(8)
        if (trimmed.isBlank()) return
        foldersFlow.update { list -> list.map { if (it.id == folderId) it.copy(name = trimmed) else it } }
    }

    override suspend fun deleteFolder(folderId: FolderId) {
        foldersFlow.update { list -> list.filterNot { it.id == folderId } }
        flow.update { list ->
            list.map { med ->
                med.copy(
                    folderId = if (med.folderId == folderId) null else med.folderId,
                    originalFolderId = if (med.originalFolderId == folderId) null else med.originalFolderId,
                )
            }
        }
    }

    override suspend fun assignCardGroupFolder(cardGroupId: CardGroupId, folderId: FolderId?) {
        flow.update { list ->
            val groupMeds = list.filter { !it.isCompleted && it.effectiveCardGroupId == cardGroupId }
            val isStandalone = groupMeds.map { it.effectivePrescriptionId }.distinct().size == 1
            list.map { med ->
                if (!med.isCompleted && med.effectiveCardGroupId == cardGroupId) {
                    med.copy(
                        folderId = folderId,
                        originalFolderId = if (isStandalone) null else med.originalFolderId,
                    )
                } else {
                    med
                }
            }
        }
    }

    override suspend fun mergeCardGroups(
        sourceGroupId: CardGroupId,
        targetGroupId: CardGroupId,
        localUtcOffset: UtcOffsetMinutes,
    ) {
        if (sourceGroupId == targetGroupId) return
        val allActive = flow.value.filter { !it.isCompleted }
        val sourceMeds = allActive.filter { it.effectiveCardGroupId == sourceGroupId }
        val targetMeds = allActive.filter { it.effectiveCardGroupId == targetGroupId }
        if (sourceMeds.isEmpty() || targetMeds.isEmpty()) return
        if (sourceMeds.any { it.isScheduled } != targetMeds.any { it.isScheduled }) return

        val targetRxIds = targetMeds.map { it.effectivePrescriptionId }.toSet()
        val sourceRxIds = sourceMeds.map { it.effectivePrescriptionId }.toSet()
        if ((targetRxIds + sourceRxIds).size > 8) return

        val mergedGroupId = if (targetMeds.first().cardGroupId.isNotBlank()) {
            targetMeds.first().cardGroupId
        } else {
            CardGroupId("grp-${targetMeds.first().effectivePrescriptionId.value}")
        }
        val targetFolderId = targetMeds.first().folderId
        val targetSortOrder = targetMeds.minOf { it.sortOrder }
        val sourceStandalone = sourceMeds.map { it.effectivePrescriptionId }.distinct().size == 1
        val targetStandalone = targetMeds.map { it.effectivePrescriptionId }.distinct().size == 1

        val minutesPerDay = 1.days.inWholeMinutes
        val morningBucketEnd = 11.hours.inWholeMinutes
        val lunchBucketEnd = 16.hours.inWholeMinutes
        val maxAlignDiff = 90.minutes.inWholeMinutes
        fun dayMealKey(epochMin: EpochMinute): Pair<Long, Int> {
            val localEpoch = (epochMin + localUtcOffset).value
            val localDay = localEpoch.floorDiv(minutesPerDay)
            val minuteOfDay = ((localEpoch % minutesPerDay) + minutesPerDay) % minutesPerDay
            val bucket = when {
                minuteOfDay < morningBucketEnd -> 0
                minuteOfDay < lunchBucketEnd -> 1
                else -> 2
            }
            return localDay to bucket
        }

        val targetSlotByDayMeal = HashMap<Pair<Long, Int>, EpochMinute>()
        schedulesFlow.value
            .filter { it.prescriptionId in targetRxIds && it.status == DoseScheduleStatus.PENDING }
            .sortedBy { it.scheduledAt }
            .forEach { row ->
                val key = dayMealKey(row.scheduledAt)
                if (key !in targetSlotByDayMeal) targetSlotByDayMeal[key] = row.scheduledAt
            }

        val alignedNextByRx = HashMap<PrescriptionId, EpochMinute>()
        schedulesFlow.update { rows ->
            val usedBucketsByRx = HashMap<PrescriptionId, MutableSet<Pair<Long, Int>>>()
            rows.sortedWith(compareBy({ it.scheduledAt }, { it.doseNumber }, { it.id.value })).map { row ->
                if (row.prescriptionId in sourceRxIds && row.status == DoseScheduleStatus.PENDING) {
                    val key = dayMealKey(row.scheduledAt)
                    val targetSlot = targetSlotByDayMeal[key]
                    val usedSet = usedBucketsByRx.getOrPut(row.prescriptionId) { HashSet() }
                    val canAlign = targetSlot != null &&
                        key !in usedSet &&
                        abs(targetSlot.value - row.scheduledAt.value) <= maxAlignDiff
                    val finalSlot = if (canAlign) {
                        usedSet += key
                        targetSlot
                    } else {
                        row.scheduledAt
                    }
                    val prev = alignedNextByRx[row.prescriptionId]
                    if (prev == null || finalSlot < prev) alignedNextByRx[row.prescriptionId] = finalSlot
                    if (finalSlot != row.scheduledAt) row.copy(scheduledAt = finalSlot) else row
                } else {
                    row
                }
            }
        }

        flow.update { list ->
            list.map { med ->
                val alignedNext = alignedNextByRx[med.effectivePrescriptionId]
                val nextSchedule = when (val s = med.schedule) {
                    is DosageSchedule.Scheduled -> if (alignedNext != null) s.copy(nextAlarmAt = alignedNext) else s
                    DosageSchedule.AsNeeded -> s
                }
                when {
                    !med.isCompleted && med.effectiveCardGroupId == sourceGroupId -> med.copy(
                        cardGroupId = mergedGroupId,
                        folderId = targetFolderId,
                        originalFolderId = if (sourceStandalone) med.folderId else med.originalFolderId,
                        sortOrder = targetSortOrder,
                        schedule = nextSchedule,
                    )

                    !med.isCompleted && med.effectiveCardGroupId == targetGroupId -> med.copy(
                        cardGroupId = mergedGroupId,
                        folderId = targetFolderId,
                        originalFolderId = if (targetStandalone) med.folderId else med.originalFolderId,
                        sortOrder = targetSortOrder,
                    )

                    else -> med
                }
            }
        }
        timelineVersionFlow.update { it + 1 }
    }

    override suspend fun unmergeCardGroup(cardGroupId: CardGroupId) {
        val validFolderIds = foldersFlow.value.map { it.id }.toSet()
        flow.update { list ->
            list.map { med ->
                if (!med.isCompleted && med.effectiveCardGroupId == cardGroupId) {
                    med.copy(
                        cardGroupId = CardGroupId(""),
                        folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                        originalFolderId = null,
                    )
                } else {
                    med
                }
            }
        }
    }

    override suspend fun reorderCardGroups(orderedCardGroupIds: List<CardGroupId>) {
        val orderMap = orderedCardGroupIds.withIndex().associate { (idx, id) -> id to idx }
        flow.update { list ->
            list.map { med ->
                val newOrder = orderMap[med.effectiveCardGroupId]
                if (!med.isCompleted && newOrder != null) med.copy(sortOrder = newOrder) else med
            }
        }
    }

    override suspend fun completeCardGroup(cardGroupId: CardGroupId, completedAt: EpochMinute) {
        val rxIds = flow.value
            .filter { !it.isCompleted && it.effectiveCardGroupId == cardGroupId }
            .map { it.effectivePrescriptionId }
            .toSet()
        schedulesFlow.update { rows ->
            rows.filterNot { it.prescriptionId in rxIds && it.status == DoseScheduleStatus.PENDING }
        }
        flow.update { list ->
            list.map { med ->
                if (!med.isCompleted && med.effectiveCardGroupId == cardGroupId) {
                    val completedSchedule = when (val s = med.schedule) {
                        is DosageSchedule.Scheduled -> s.copy(remainingDoses = 0)
                        DosageSchedule.AsNeeded -> s
                    }
                    med.copy(
                        schedule = completedSchedule,
                        cardGroupId = CardGroupId(""),
                        completedAt = completedAt,
                    )
                } else {
                    med
                }
            }
        }
        timelineVersionFlow.update { it + 1 }
    }

    override suspend fun countTakenSchedules(prescriptionId: PrescriptionId): Int =
        schedulesFlow.value.count {
            it.prescriptionId == prescriptionId && it.status == DoseScheduleStatus.TAKEN
        }

    override suspend fun restoreCompletedBag(
        prescriptionId: PrescriptionId,
        schedule: RestoreBagSchedule,
    ) {
        val target = BagDetailTarget.CompletedBag(prescriptionId)
        val targetMeds = flow.value.filter { target.matches(it) }
        if (targetMeds.isEmpty()) return
        val rxIds = targetMeds.map { it.effectivePrescriptionId }.toSet()
        val validFolderIds = foldersFlow.value.map { it.id }.toSet()

        when {
            schedule is RestoreBagSchedule.AsNeeded ||
                (schedule is RestoreBagSchedule.Scheduled && schedule.alarmEpochMinutes.isEmpty()) -> {
                schedulesFlow.update { existing ->
                    existing.filterNot { it.prescriptionId in rxIds && it.status == DoseScheduleStatus.PENDING }
                }
                flow.update { list ->
                    list.map { med ->
                        if (!target.matches(med)) {
                            med
                        } else {
                            med.copy(
                                completedAt = null,
                                cardGroupId = CardGroupId(""),
                                folderId = (med.originalFolderId ?: med.folderId)?.takeIf { it in validFolderIds },
                                originalFolderId = null,
                                schedule = DosageSchedule.AsNeeded,
                                mealRelation = schedule.mealRelation.ifBlank { "필요시 복용" },
                                customScheduleSpec = schedule.scheduleSpec ?: med.customScheduleSpec,
                            )
                        }
                    }
                }
            }

            schedule is RestoreBagSchedule.Scheduled -> {
                val safeAlarms = schedule.alarmEpochMinutes.distinct().sorted()
                val safeDaily = schedule.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
                val safeStart = schedule.startingDoseNumber.coerceAtLeast(1)
                val isUnlimited = schedule.totalDoses <= 0 || schedule.scheduleSpec?.isUnlimited == true
                val safeTotal = if (isUnlimited) 0 else (safeStart - 1 + safeAlarms.size).coerceAtLeast(1)
                val resolvedMeal = schedule.mealRelation.ifBlank { "식후 30분" }
                val added = buildPendingScheduleRecords(
                    rxIds = rxIds,
                    alarmEpochMinutes = safeAlarms,
                    dailyCount = safeDaily,
                    totalDoses = safeTotal,
                    startingDoseNumber = safeStart,
                    mealRelation = resolvedMeal,
                    idPrefix = "restore",
                )
                schedulesFlow.update { existing ->
                    val kept = existing
                        .filterNot { it.prescriptionId in rxIds && it.status == DoseScheduleStatus.PENDING }
                    val renumberedTakenById = HashMap<ScheduleId, DoseScheduleRecord>()
                    kept.filter { it.prescriptionId in rxIds && it.status == DoseScheduleStatus.TAKEN }
                        .groupBy { it.prescriptionId }
                        .values
                        .forEach { rxTaken ->
                            rxTaken
                                .sortedWith(compareBy({ it.scheduledAt }, { it.doseNumber }, { it.id.value }))
                                .forEachIndexed { idx, row ->
                                    val expectedDoseNumber = idx + 1
                                    if (row.totalDoses != safeTotal || row.doseNumber != expectedDoseNumber) {
                                        renumberedTakenById[row.id] = row.copy(
                                            doseNumber = expectedDoseNumber,
                                            totalDoses = safeTotal,
                                        )
                                    }
                                }
                        }
                    kept.map { row -> renumberedTakenById[row.id] ?: row } + added
                }
                flow.update { list ->
                    list.map { med ->
                        if (!target.matches(med)) {
                            med
                        } else {
                            med.copy(
                                completedAt = null,
                                cardGroupId = CardGroupId(""),
                                folderId = (med.originalFolderId ?: med.folderId)?.takeIf { it in validFolderIds },
                                originalFolderId = null,
                                schedule = DosageSchedule.Scheduled(
                                    dailyCount = safeDaily,
                                    remainingDoses = safeAlarms.size,
                                    totalDoses = safeTotal,
                                    nextAlarmAt = safeAlarms.first(),
                                ),
                                mealRelation = resolvedMeal,
                                customScheduleSpec = schedule.scheduleSpec ?: med.customScheduleSpec,
                            )
                        }
                    }
                }
            }
        }
        timelineVersionFlow.update { it + 1 }
    }

    override suspend fun renameCardGroup(cardGroupId: CardGroupId, newTitle: String) {
        val activeTarget = BagDetailTarget.ActiveGroup(cardGroupId)
        val hasActive = flow.value.any { activeTarget.matches(it) }
        val target = if (hasActive) activeTarget else BagDetailTarget.CompletedBag(PrescriptionId(cardGroupId.value))
        renameBagTarget(target, newTitle)
    }

    override suspend fun renameBagTarget(target: BagDetailTarget, newTitle: String) {
        val trimmed = newTitle.trim().take(30)
        if (trimmed.isEmpty()) return
        flow.update { list ->
            list.map { med ->
                if (target.matches(med)) med.copy(bagTitle = trimmed) else med
            }
        }
    }

    override suspend fun updateCardGroupAlarmSchedule(
        cardGroupId: CardGroupId,
        alarmEnabled: Boolean,
        alarmEpochMinutes: List<EpochMinute>,
        dailyCount: Int,
        totalDoses: Int,
        mealRelation: String,
        scheduleSpec: CustomScheduleSpec?,
    ) {
        val targetMeds = flow.value.filter { !it.isCompleted && it.effectiveCardGroupId == cardGroupId }
        if (targetMeds.isEmpty()) return
        val rxIds = targetMeds.map { it.effectivePrescriptionId }.toSet()
        val safeDaily = dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val safeAlarms = alarmEpochMinutes.distinct().sorted()
        val resolvedMeal = mealRelation.ifBlank { "식후 30분" }
        val isUnlimited = totalDoses <= 0 || scheduleSpec?.isUnlimited == true
        val summaryByRx = LinkedHashMap<PrescriptionId, Triple<Int, Int, EpochMinute>>()

        schedulesFlow.update { existing ->
            val keptNonGroupPending = existing.filterNot {
                it.prescriptionId in rxIds && it.status == DoseScheduleStatus.PENDING
            }
            if (!alarmEnabled) {
                keptNonGroupPending
            } else {
                val otherRecords = keptNonGroupPending.filterNot {
                    it.prescriptionId in rxIds && it.status == DoseScheduleStatus.TAKEN
                }
                val rebuiltTaken = mutableListOf<DoseScheduleRecord>()
                val rebuiltPending = mutableListOf<DoseScheduleRecord>()

                for (rxId in rxIds) {
                    val takenRows = keptNonGroupPending
                        .filter { it.prescriptionId == rxId && it.status == DoseScheduleStatus.TAKEN }
                        .sortedWith(compareBy({ it.scheduledAt }, { it.doseNumber }, { it.id.value }))
                    val takenCount = takenRows.size
                    val pendingAlarmsForRx = if (!isUnlimited && takenCount in 1 until safeAlarms.size) {
                        safeAlarms.take((safeAlarms.size - takenCount).coerceAtLeast(1))
                    } else {
                        safeAlarms
                    }
                    val exactTotalForRx = if (isUnlimited) 0 else (takenCount + pendingAlarmsForRx.size).coerceAtLeast(1)

                    takenRows.forEachIndexed { idx, row ->
                        rebuiltTaken += row.copy(doseNumber = idx + 1, totalDoses = exactTotalForRx)
                    }
                    rebuiltPending += buildPendingScheduleRecords(
                        rxIds = setOf(rxId),
                        alarmEpochMinutes = pendingAlarmsForRx,
                        dailyCount = safeDaily,
                        totalDoses = exactTotalForRx,
                        startingDoseNumber = takenCount + 1,
                        mealRelation = resolvedMeal,
                        idPrefix = "custom",
                    )
                    summaryByRx[rxId] = Triple(
                        pendingAlarmsForRx.size,
                        exactTotalForRx,
                        pendingAlarmsForRx.firstOrNull() ?: EpochMinute(0L),
                    )
                }
                otherRecords + rebuiltTaken + rebuiltPending
            }
        }
        flow.update { list ->
            list.map { med ->
                if (!med.isCompleted && med.effectiveCardGroupId == cardGroupId) {
                    if (!alarmEnabled) {
                        med.copy(
                            schedule = DosageSchedule.AsNeeded,
                            mealRelation = mealRelation.ifBlank { "필요시 복용" },
                            customScheduleSpec = scheduleSpec ?: med.customScheduleSpec,
                        )
                    } else {
                        val (remainingCount, exactTotal, nextAlarm) =
                            summaryByRx[med.effectivePrescriptionId] ?: Triple(0, 1, EpochMinute(0L))
                        med.copy(
                            schedule = DosageSchedule.Scheduled(
                                dailyCount = safeDaily,
                                remainingDoses = remainingCount,
                                totalDoses = exactTotal,
                                nextAlarmAt = nextAlarm,
                            ),
                            mealRelation = resolvedMeal,
                            customScheduleSpec = scheduleSpec ?: med.customScheduleSpec,
                        )
                    }
                } else {
                    med
                }
            }
        }
        timelineVersionFlow.update { it + 1 }
    }

    private fun buildPendingScheduleRecords(
        rxIds: Set<PrescriptionId>,
        alarmEpochMinutes: List<EpochMinute>,
        dailyCount: Int,
        totalDoses: Int,
        startingDoseNumber: Int,
        mealRelation: String,
        idPrefix: String,
    ): List<DoseScheduleRecord> {
        val batchToken = Random.nextLong(0L, Long.MAX_VALUE).toString(36)
        return rxIds.flatMap { rxId ->
            alarmEpochMinutes.mapIndexed { idx, min ->
                val doseNum = startingDoseNumber + idx
                DoseScheduleRecord(
                    id = ScheduleId("$rxId-$idPrefix-$batchToken-${min.value}-$doseNum"),
                    prescriptionId = rxId,
                    doseNumber = doseNum,
                    totalDoses = totalDoses,
                    dailyCount = dailyCount,
                    mealRelation = mealRelation,
                    scheduledAt = min,
                    status = DoseScheduleStatus.PENDING,
                )
            }
        }
    }

    override suspend fun deleteCardGroupPermanently(cardGroupId: CardGroupId) {
        val activeTarget = BagDetailTarget.ActiveGroup(cardGroupId)
        val hasActive = flow.value.any { activeTarget.matches(it) }
        val target = if (hasActive) activeTarget else BagDetailTarget.CompletedBag(PrescriptionId(cardGroupId.value))
        deleteBagTargetPermanently(target)
    }

    override suspend fun deleteBagTargetPermanently(target: BagDetailTarget) {
        val targetMeds = flow.value.filter { target.matches(it) }
        if (targetMeds.isEmpty()) return
        val rxIds = targetMeds.map { it.effectivePrescriptionId }.toSet()
        val medIds = targetMeds.map { it.id }.toSet()
        schedulesFlow.update { list -> list.filterNot { it.prescriptionId in rxIds } }
        flow.update { list -> list.filterNot { it.id in medIds } }
        timelineVersionFlow.update { it + 1 }
    }

    override suspend fun addMedications(medications: List<ActiveMedication>) {
        if (medications.isEmpty()) return
        flow.update { existing ->
            val byId = LinkedHashMap<MedicationId, ActiveMedication>(existing.size + medications.size)
            existing.forEach { byId[it.id] = it }
            medications.forEach { byId[it.id] = it }
            byId.values.sortedWith(alarmOrder)
        }
        upsertSchedules(synthesizeSchedules(medications))
    }

    override suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<EpochMinute>,
        mealRelation: String,
    ) {
        if (medications.isEmpty()) return
        val normalized = medications.map {
            it.copy(
                prescriptionId = it.effectivePrescriptionId,
                mealRelation = mealRelation.ifBlank { it.mealRelation },
            )
        }
        val fallback = normalized.first().scheduledOrNull?.nextAlarmAt ?: EpochMinute(0L)
        val alarms = alarmEpochMinutes.ifEmpty { listOf(fallback) }
        val adjustedNormalized = normalized.map { med ->
            val currentSchedule = med.schedule
            if (med.isUnlimitedSchedule && currentSchedule is DosageSchedule.Scheduled) {
                med.copy(schedule = currentSchedule.copy(remainingDoses = alarms.size, totalDoses = 0))
            } else {
                med
            }
        }
        flow.update { existing ->
            val byId = LinkedHashMap<MedicationId, ActiveMedication>(existing.size + adjustedNormalized.size)
            existing.forEach { byId[it.id] = it }
            adjustedNormalized.forEach { byId[it.id] = it }
            byId.values.sortedWith(alarmOrder)
        }
        val records = mutableListOf<DoseScheduleRecord>()
        for (rxId in adjustedNormalized.map { it.effectivePrescriptionId }.distinct()) {
            val sample = adjustedNormalized.first { it.effectivePrescriptionId == rxId }
            val scheduled = sample.scheduledOrNull
            val isUnlimited = sample.isUnlimitedSchedule
            val totalDoses = scheduled?.totalDoses ?: 0
            val remainingDoses = scheduled?.remainingDoses ?: 0
            val dailyCount = scheduled?.dailyCount ?: 1
            val completedCount = if (isUnlimited) 0 else (totalDoses - remainingDoses).coerceIn(0, alarms.size)
            val recordTotalDoses = if (isUnlimited) 0 else alarms.size
            alarms.forEachIndexed { idx, epochMin ->
                val isTaken = idx < completedCount
                records += DoseScheduleRecord(
                    id = ScheduleId("$rxId-dose-${idx + 1}"),
                    prescriptionId = rxId,
                    doseNumber = idx + 1,
                    totalDoses = recordTotalDoses,
                    dailyCount = dailyCount,
                    mealRelation = mealRelation.ifBlank { sample.mealRelation },
                    scheduledAt = epochMin,
                    status = if (isTaken) DoseScheduleStatus.TAKEN else DoseScheduleStatus.PENDING,
                    takenAt = if (isTaken) epochMin else null,
                )
            }
        }
        upsertSchedules(records)
    }

    override suspend fun refillUnlimitedSchedulesIfNeeded(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): Int {
        val candidates = flow.value.filter { !it.isCompleted && it.isUnlimitedSchedule }
        if (candidates.isEmpty()) return 0
        val byRx = candidates.groupBy { it.effectivePrescriptionId }
        val newRows = mutableListOf<DoseScheduleRecord>()
        val remainingUpdates = HashMap<PrescriptionId, Triple<Int, EpochMinute, Int>>()
        val batchToken = Random.nextLong(0L, Long.MAX_VALUE).toString(36)

        for ((rxId, meds) in byRx) {
            val spec = meds.firstNotNullOfOrNull { it.customScheduleSpec }?.takeIf { it.isUnlimited } ?: continue
            val rxRows = schedulesFlow.value.filter { it.prescriptionId == rxId }
            val pendingRows = rxRows.filter { it.status == DoseScheduleStatus.PENDING }
            val lastScheduledAt = rxRows.maxOfOrNull { it.scheduledAt }
            val lastTakenAt = if (pendingRows.isEmpty()) {
                rxRows.filter { it.status == DoseScheduleStatus.TAKEN }
                    .maxOfOrNull { it.takenAt ?: it.scheduledAt }
            } else {
                null
            }
            val maxDoseNumber = rxRows.maxOfOrNull { it.doseNumber } ?: 0
            val newAlarms = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
                spec = spec,
                lastScheduledAt = lastScheduledAt,
                now = now,
                localHourMinute = localHourMinute,
                lastTakenAt = lastTakenAt,
            )
            if (newAlarms.isEmpty()) continue
            val mealRelation = meds.first().mealRelation.ifBlank { "식후 30분" }
            val safeDaily = spec.dailyCount
            newAlarms.forEachIndexed { idx, min ->
                val doseNum = maxDoseNumber + idx + 1
                newRows += DoseScheduleRecord(
                    id = ScheduleId("$rxId-refill-$batchToken-${min.value}-$doseNum"),
                    prescriptionId = rxId,
                    doseNumber = doseNum,
                    totalDoses = 0,
                    dailyCount = safeDaily,
                    mealRelation = mealRelation,
                    scheduledAt = min,
                    status = DoseScheduleStatus.PENDING,
                )
            }
            val nextRem = pendingRows.size + newAlarms.size
            val nextAlarm = listOfNotNull(
                pendingRows.minOfOrNull { it.scheduledAt },
                newAlarms.first(),
            ).minOrNull() ?: newAlarms.first()
            remainingUpdates[rxId] = Triple(nextRem, nextAlarm, safeDaily)
        }
        if (newRows.isNotEmpty()) {
            schedulesFlow.update { it + newRows }
            flow.update { list ->
                list.map { med ->
                    val upd = remainingUpdates[med.effectivePrescriptionId]
                    val currentSchedule = med.schedule
                    if (upd != null && currentSchedule is DosageSchedule.Scheduled) {
                        med.copy(
                            schedule = currentSchedule.copy(
                                dailyCount = upd.third,
                                remainingDoses = upd.first,
                                totalDoses = 0,
                                nextAlarmAt = upd.second,
                            ),
                        )
                    } else {
                        med
                    }
                }.sortedWith(alarmOrder)
            }
            timelineVersionFlow.update { it + 1 }
        }
        return newRows.size
    }

    override suspend fun getPendingAlarmMinutesForPrescriptions(
        prescriptionIds: List<PrescriptionId>,
    ): List<EpochMinute> {
        if (prescriptionIds.isEmpty()) return emptyList()
        val idSet = prescriptionIds.toSet()
        return schedulesFlow.value
            .filter { it.prescriptionId in idSet && it.status == DoseScheduleStatus.PENDING }
            .map { it.scheduledAt }
            .distinct()
            .sorted()
    }

    override suspend fun getUpcomingPendingAlarmMinutes(
        from: EpochMinute,
        limit: Int,
    ): List<EpochMinute> = schedulesFlow.value
        .filter { it.status == DoseScheduleStatus.PENDING && it.scheduledAt >= from }
        .map { it.scheduledAt }
        .distinct()
        .sorted()
        .take(limit)

    override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow {
        val safePageSize = pageSize.coerceIn(1, 100)
        val allSchedules = schedulesFlow.value
        val distinctMinutes = allSchedules.map { it.scheduledAt }.distinct().sorted()
        if (distinctMinutes.isEmpty()) {
            return DoseTimelineWindow(emptyList(), hasMoreOlder = false, hasMoreNewer = false)
        }
        val pivot = allSchedules
            .filter { it.status == DoseScheduleStatus.PENDING }
            .minOfOrNull { it.scheduledAt }

        if (pivot == null) {
            val selected = distinctMinutes.takeLast(safePageSize)
            return DoseTimelineWindow(
                slots = buildSlots(selected),
                hasMoreOlder = distinctMinutes.size > safePageSize,
                hasMoreNewer = false,
            )
        }
        return buildWindowAround(distinctMinutes, pivot, safePageSize)
    }

    override suspend fun getSchedulesInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseScheduleRecord> {
        if (endExclusive <= startInclusive) return emptyList()
        return schedulesFlow.value
            .filter { it.scheduledAt >= startInclusive && it.scheduledAt < endExclusive }
            .sortedWith(compareBy({ it.scheduledAt }, { it.doseNumber }, { it.id.value }))
    }

    override suspend fun loadTimelineSlotsInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseTimelineSlot> {
        if (endExclusive <= startInclusive) return emptyList()
        val minutes = schedulesFlow.value
            .filter { it.scheduledAt >= startInclusive && it.scheduledAt < endExclusive }
            .map { it.scheduledAt }
            .distinct()
            .sorted()
        return buildSlots(minutes)
    }

    override suspend fun loadTimelineWindowAround(
        pivotMinute: EpochMinute,
        pageSize: Int,
    ): DoseTimelineWindow {
        val safePageSize = pageSize.coerceIn(1, 100)
        val distinctMinutes = schedulesFlow.value.map { it.scheduledAt }.distinct().sorted()
        if (distinctMinutes.isEmpty()) {
            return DoseTimelineWindow(emptyList(), hasMoreOlder = false, hasMoreNewer = false)
        }
        return buildWindowAround(distinctMinutes, pivotMinute, safePageSize)
    }

    override suspend fun getFirstPendingSlotMinute(): EpochMinute? =
        schedulesFlow.value
            .filter { it.status == DoseScheduleStatus.PENDING }
            .minOfOrNull { it.scheduledAt }

    private fun buildWindowAround(
        distinctMinutes: List<EpochMinute>,
        pivot: EpochMinute,
        safePageSize: Int,
    ): DoseTimelineWindow {
        val olderAll = distinctMinutes.filter { it < pivot }
        val newerAll = distinctMinutes.filter { it >= pivot }
        val halfOlder = safePageSize / 2
        val halfNewer = safePageSize - halfOlder
        val olderTake = when {
            newerAll.size < halfNewer -> (safePageSize - newerAll.size).coerceAtMost(olderAll.size)
            else -> halfOlder.coerceAtMost(olderAll.size)
        }
        val newerTake = (safePageSize - olderTake).coerceAtMost(newerAll.size)
        val selected = olderAll.takeLast(olderTake) + newerAll.take(newerTake)
        return DoseTimelineWindow(
            slots = buildSlots(selected),
            hasMoreOlder = olderAll.size > olderTake,
            hasMoreNewer = newerAll.size > newerTake,
        )
    }

    override suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceIn(1, 100)
        val olderAll = schedulesFlow.value
            .map { it.scheduledAt }
            .distinct()
            .filter { it < before }
            .sorted()
        val selected = olderAll.takeLast(safeLimit)
        return DoseTimelineWindow(
            slots = buildSlots(selected),
            hasMoreOlder = olderAll.size > safeLimit,
            hasMoreNewer = false,
        )
    }

    override suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceIn(1, 100)
        val newerAll = schedulesFlow.value
            .map { it.scheduledAt }
            .distinct()
            .filter { it > after }
            .sorted()
        val selected = newerAll.take(safeLimit)
        return DoseTimelineWindow(
            slots = buildSlots(selected),
            hasMoreOlder = false,
            hasMoreNewer = newerAll.size > safeLimit,
        )
    }

    override suspend fun takeTimelineSlot(
        scheduledAt: EpochMinute,
        takenAt: EpochMinute,
    ): TakeDoseOutcome {
        val pendingAtSlot = schedulesFlow.value.filter {
            it.scheduledAt == scheduledAt && it.status == DoseScheduleStatus.PENDING
        }
        if (pendingAtSlot.isEmpty()) {
            return TakeDoseOutcome()
        }
        val pendingIds = pendingAtSlot.map { it.id }.toSet()
        val affectedRxIds = pendingAtSlot.map { it.prescriptionId }.distinct()
        val shiftedAlarms = LinkedHashMap<PrescriptionId, EpochMinute>()

        val updatedSchedules = schedulesFlow.value.map { row ->
            if (row.id in pendingIds) {
                row.copy(status = DoseScheduleStatus.TAKEN, takenAt = takenAt)
            } else {
                row
            }
        }.toMutableList()

        val nextMinuteByRx = mutableMapOf<PrescriptionId, EpochMinute>()
        val remainingCountByRx = mutableMapOf<PrescriptionId, Int>()
        for (rxId in affectedRxIds) {
            val pendingIndices = updatedSchedules.withIndex()
                .filter { it.value.prescriptionId == rxId && it.value.status == DoseScheduleStatus.PENDING }
                .sortedWith(compareBy({ it.value.scheduledAt }, { it.value.doseNumber }, { it.value.id.value }))
                .map { it.index }

            remainingCountByRx[rxId] = pendingIndices.size
            var nextAlarmMinute = scheduledAt
            var prevTime = takenAt

            pendingIndices.forEachIndexed { idx, listIdx ->
                val row = updatedSchedules[listIdx]
                val adjusted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                    takenAt = prevTime,
                    scheduledNext = row.scheduledAt,
                    dailyCount = row.dailyCount,
                )
                if (idx == 0) {
                    nextAlarmMinute = adjusted
                }
                if (adjusted > row.scheduledAt) {
                    updatedSchedules[listIdx] = row.copy(scheduledAt = adjusted)
                    if (idx == 0) {
                        shiftedAlarms[rxId] = adjusted
                    }
                }
                prevTime = adjusted
            }
            nextMinuteByRx[rxId] = nextAlarmMinute
        }

        val validFolderIds = foldersFlow.value.map { it.id }.toSet()
        val oldCompletedGroups = mutableSetOf<CardGroupId>()
        schedulesFlow.value = updatedSchedules
        flow.update { list ->
            val firstPass = list.map { med ->
                val rxId = med.effectivePrescriptionId
                if (rxId in affectedRxIds) {
                    val rem = remainingCountByRx[rxId] ?: 0
                    val justCompleted = rem == 0 && med.isScheduled && !med.isUnlimitedSchedule
                    if (justCompleted && med.cardGroupId.isNotBlank()) {
                        oldCompletedGroups += med.cardGroupId
                    }
                    val updatedSchedule = when (val s = med.schedule) {
                        is DosageSchedule.Scheduled -> s.copy(
                            remainingDoses = rem,
                            nextAlarmAt = nextMinuteByRx[rxId] ?: s.nextAlarmAt,
                        )
                        DosageSchedule.AsNeeded -> s
                    }
                    med.copy(
                        schedule = updatedSchedule,
                        lastTakenAt = takenAt,
                        completedAt = if (justCompleted) med.completedAt ?: takenAt else med.completedAt,
                        cardGroupId = if (justCompleted) CardGroupId("") else med.cardGroupId,
                    )
                } else {
                    med
                }
            }
            if (oldCompletedGroups.isEmpty()) {
                firstPass.sortedWith(alarmOrder)
            } else {
                val graduateGroups = oldCompletedGroups.filter { grp ->
                    firstPass
                        .filter { !it.isCompleted && it.cardGroupId == grp }
                        .map { it.effectivePrescriptionId }
                        .distinct().size == 1
                }.toSet()
                firstPass.map { med ->
                    if (!med.isCompleted && med.cardGroupId in graduateGroups) {
                        med.copy(
                            cardGroupId = CardGroupId(""),
                            folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                            originalFolderId = null,
                        )
                    } else {
                        med
                    }
                }.sortedWith(alarmOrder)
            }
        }
        timelineVersionFlow.update { it + 1 }
        return TakeDoseOutcome(
            shiftedAlarms = shiftedAlarms,
            takenScheduleCount = pendingAtSlot.size,
        )
    }

    override suspend fun untakeTimelineSlot(
        scheduledAt: EpochMinute,
        now: EpochMinute,
    ): UntakeDoseOutcome {
        val takenAtSlot = schedulesFlow.value.filter {
            it.scheduledAt == scheduledAt && it.status == DoseScheduleStatus.TAKEN
        }
        if (takenAtSlot.isEmpty()) {
            return UntakeDoseOutcome()
        }
        val takenIds = takenAtSlot.map { it.id }.toSet()
        val affectedRxIds = takenAtSlot.map { it.prescriptionId }.distinct()
        var updatedSchedules = schedulesFlow.value.map { row ->
            if (row.id in takenIds) {
                row.copy(status = DoseScheduleStatus.PENDING, takenAt = null)
            } else {
                row
            }
        }

        val validFolderIds = foldersFlow.value.map { it.id }.toSet()
        val restoredNextAlarms = LinkedHashMap<PrescriptionId, EpochMinute>()
        val pendingCountByRx = HashMap<PrescriptionId, Int>()
        val totalCountByRx = HashMap<PrescriptionId, Int>()
        val earliestPendingByRx = HashMap<PrescriptionId, EpochMinute>()
        val latestTakenByRx = HashMap<PrescriptionId, EpochMinute?>()
        val restoredMealByRx = HashMap<PrescriptionId, String>()
        val scheduleFixMap = HashMap<ScheduleId, DoseScheduleRecord>()

        for (rxId in affectedRxIds) {
            val pendingRows = updatedSchedules
                .filter { it.prescriptionId == rxId && it.status == DoseScheduleStatus.PENDING }
                .sortedWith(compareBy({ it.scheduledAt }, { it.doseNumber }, { it.id.value }))
            val takenRows = updatedSchedules
                .filter { it.prescriptionId == rxId && it.status == DoseScheduleStatus.TAKEN }
            val isUnlimitedRx = flow.value.any {
                it.effectivePrescriptionId == rxId &&
                    (it.isUnlimitedSchedule || it.customScheduleSpec?.isUnlimited == true)
            }
            val exactTotalDoses = if (isUnlimitedRx) 0 else pendingRows.size + takenRows.size
            pendingCountByRx[rxId] = pendingRows.size
            totalCountByRx[rxId] = exactTotalDoses
            earliestPendingByRx[rxId] = pendingRows.firstOrNull()?.scheduledAt ?: scheduledAt
            pendingRows.firstOrNull { it.scheduledAt >= now }?.scheduledAt?.let { futureMinute ->
                restoredNextAlarms[rxId] = futureMinute
            }
            latestTakenByRx[rxId] = takenRows.maxOfOrNull { it.takenAt ?: it.scheduledAt }

            if (isUnlimitedRx || exactTotalDoses > 0) {
                val orderedAll = (takenRows + pendingRows)
                    .sortedWith(compareBy({ it.scheduledAt }, { it.doseNumber }, { it.id.value }))
                orderedAll.forEachIndexed { idx, row ->
                    val expectedDoseNumber = idx + 1
                    if (row.totalDoses != exactTotalDoses || row.doseNumber != expectedDoseNumber) {
                        scheduleFixMap[row.id] = row.copy(
                            doseNumber = expectedDoseNumber,
                            totalDoses = exactTotalDoses,
                        )
                    }
                }
            }

            restoredMealByRx[rxId] = (pendingRows.firstOrNull() ?: takenRows.lastOrNull())
                ?.mealRelation
                ?.takeIf { it.isNotBlank() && it != "필요시 복용" }
                ?: "식후 30분"
        }

        if (scheduleFixMap.isNotEmpty()) {
            updatedSchedules = updatedSchedules.map { row -> scheduleFixMap[row.id] ?: row }
        }
        schedulesFlow.value = updatedSchedules

        flow.update { list ->
            list.map { med ->
                val rxId = med.effectivePrescriptionId
                if (rxId in affectedRxIds) {
                    val wasCompleted = med.isCompleted
                    val rem = pendingCountByRx[rxId] ?: 0
                    val exactTotal = totalCountByRx[rxId] ?: rem
                    val nextAlarm = earliestPendingByRx[rxId] ?: scheduledAt
                    val priorDaily = med.scheduledOrNull?.dailyCount ?: med.customScheduleSpec?.dailyCount ?: 1
                    val nextMealRelation = if (!med.isScheduled && med.mealRelation == "필요시 복용") {
                        restoredMealByRx[rxId] ?: med.mealRelation
                    } else {
                        med.mealRelation
                    }
                    med.copy(
                        schedule = DosageSchedule.Scheduled(
                            dailyCount = priorDaily,
                            remainingDoses = rem,
                            totalDoses = exactTotal,
                            nextAlarmAt = nextAlarm,
                        ),
                        mealRelation = nextMealRelation,
                        lastTakenAt = latestTakenByRx[rxId],
                        completedAt = null,
                        folderId = if (wasCompleted && med.originalFolderId != null) {
                            med.originalFolderId?.takeIf { it in validFolderIds }
                        } else {
                            med.folderId
                        },
                        originalFolderId = if (wasCompleted) null else med.originalFolderId,
                    )
                } else {
                    med
                }
            }.sortedWith(alarmOrder)
        }
        timelineVersionFlow.update { it + 1 }
        return UntakeDoseOutcome(
            restoredNextAlarms = restoredNextAlarms,
            revertedScheduleCount = takenAtSlot.size,
        )
    }

    override suspend fun updateMedication(medication: ActiveMedication) {
        flow.update { list ->
            list.map { if (it.id == medication.id) medication else it }
                .sortedWith(alarmOrder)
        }
    }

    override suspend fun addDrugToCardGroup(
        cardGroupId: CardGroupId,
        drug: DrugSummary,
    ): AddDrugToBagOutcome {
        if (cardGroupId.value.isBlank() || drug.name.isBlank()) return AddDrugToBagOutcome.BagNotFound
        val groupMeds = flow.value
            .filter { !it.isCompleted && it.effectiveCardGroupId == cardGroupId }
            .sortedWith(
                compareByDescending<ActiveMedication> { it.isScheduled }
                    .thenBy { it.sortOrder }
                    .thenBy { it.scheduledOrNull?.nextAlarmAt?.value ?: Long.MAX_VALUE }
                    .thenBy { it.effectivePrescriptionId.value }
                    .thenBy { it.id.value },
            )
        if (groupMeds.isEmpty()) return AddDrugToBagOutcome.BagNotFound

        if (isDuplicateDrugInBag(groupMeds.map { it.drug }, drug)) {
            return AddDrugToBagOutcome.AlreadyExists
        }

        val anchor = groupMeds.first()
        val anchorRxId = anchor.effectivePrescriptionId
        val newMed = anchor.copy(
            id = MedicationId("${anchorRxId.value}-added-${drug.itemSeq.value.ifBlank { "drug" }}-${++addedMedSeq}"),
            drug = drug,
            prescriptionId = anchorRxId,
        )
        flow.update { list -> (list + newMed).sortedWith(alarmOrder) }
        return AddDrugToBagOutcome.Added
    }

    override suspend fun removeDrugFromCardGroup(
        cardGroupId: CardGroupId,
        medicationId: MedicationId,
    ): RemoveDrugFromBagOutcome {
        if (cardGroupId.value.isBlank() || medicationId.value.isBlank()) return RemoveDrugFromBagOutcome.NotFound
        val activeTarget = BagDetailTarget.ActiveGroup(cardGroupId)
        val groupMeds = flow.value.filter { !it.isCompleted && activeTarget.matches(it) }
        if (groupMeds.isEmpty()) return RemoveDrugFromBagOutcome.NotFound
        val target = groupMeds.firstOrNull { it.id == medicationId } ?: return RemoveDrugFromBagOutcome.NotFound
        val targetRxId = target.effectivePrescriptionId
        val distinctRxBefore = groupMeds.map { it.effectivePrescriptionId }.distinct()
        val remainingInGroup = groupMeds.filterNot { it.id == medicationId }
        val afterDelete = flow.value.filterNot { it.id == target.id }
        val prescriptionEmptied = afterDelete.none { it.effectivePrescriptionId == targetRxId }
        val remainingDistinctRx = remainingInGroup.map { it.effectivePrescriptionId }.distinct()
        val unmergedRemainingBag = remainingInGroup.isNotEmpty() &&
            distinctRxBefore.size >= 2 &&
            remainingDistinctRx.size == 1
        val nextList = if (unmergedRemainingBag) {
            val validFolderIds = foldersFlow.value.map { it.id }.toSet()
            val remainingIds = remainingInGroup.map { it.id }.toSet()
            afterDelete.map { med ->
                if (med.id in remainingIds) {
                    med.copy(
                        cardGroupId = CardGroupId(""),
                        folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                        originalFolderId = null,
                    )
                } else {
                    med
                }
            }
        } else {
            afterDelete
        }
        flow.value = nextList
        if (prescriptionEmptied) {
            schedulesFlow.update { list -> list.filterNot { it.prescriptionId == targetRxId } }
            timelineVersionFlow.update { it + 1 }
        }
        return if (remainingInGroup.isEmpty()) {
            RemoveDrugFromBagOutcome.BagDeleted
        } else {
            RemoveDrugFromBagOutcome.Removed(
                prescriptionEmptied = prescriptionEmptied,
                unmergedRemainingBag = unmergedRemainingBag,
            )
        }
    }

    override suspend fun getStreakDays(): Int = streakFlow.value
    override suspend fun incrementStreakDays(): Int {
        val next = streakFlow.value + 1
        streakFlow.value = next
        return next
    }

    override fun observeThemeMode(): Flow<AppThemeMode> = themeModeFlow.asStateFlow()
    override suspend fun getThemeMode(): AppThemeMode = themeModeFlow.value
    override suspend fun updateThemeMode(mode: AppThemeMode) {
        themeModeFlow.value = mode
    }

    override fun observeAlarmPreferences(): Flow<AlarmPreferences> = alarmPreferencesFlow.asStateFlow()
    override suspend fun getAlarmPreferences(): AlarmPreferences = alarmPreferencesFlow.value
    override suspend fun updateAlarmPreferences(preferences: AlarmPreferences) {
        alarmPreferencesFlow.value = preferences.normalized()
    }

    override suspend fun clearAllMedicationData() {
        schedulesFlow.value = emptyList()
        flow.value = emptyList()
        foldersFlow.value = emptyList()
        streakFlow.value = 0
        timelineVersionFlow.update { it + 1L }
    }

    private fun upsertSchedules(records: List<DoseScheduleRecord>) {
        if (records.isEmpty()) return
        schedulesFlow.update { existing ->
            val byId = LinkedHashMap<ScheduleId, DoseScheduleRecord>(existing.size + records.size)
            existing.forEach { byId[it.id] = it }
            records.forEach { byId[it.id] = it }
            byId.values.toList()
        }
        timelineVersionFlow.update { it + 1 }
    }

    private fun buildSlots(slotMinutes: List<EpochMinute>): List<DoseTimelineSlot> {
        val byMinute = schedulesFlow.value.groupBy { it.scheduledAt }
        val medsByRx = flow.value.groupBy { it.effectivePrescriptionId }
        return slotMinutes.mapNotNull { minute ->
            val rows = byMinute[minute].orEmpty().sortedWith(compareBy({ it.doseNumber }, { it.id.value }))
            if (rows.isEmpty()) return@mapNotNull null
            val pendingRows = rows.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleRows = if (pendingRows.isNotEmpty()) pendingRows else rows
            val seen = HashSet<String>()
            val drugs = mutableListOf<DrugSummary>()
            for (row in visibleRows) {
                for (med in medsByRx[row.prescriptionId].orEmpty()) {
                    val key = "${med.drug.itemSeq}|${med.drug.name}"
                    if (seen.add(key)) drugs += med.drug
                }
            }
            DoseTimelineSlot(minute, rows, drugs)
        }
    }

    private fun synthesizeSchedules(medications: List<ActiveMedication>): List<DoseScheduleRecord> {
        val grouped = medications.groupBy { it.effectivePrescriptionId }
        val out = mutableListOf<DoseScheduleRecord>()
        for ((rxId, group) in grouped) {
            val sample = group.first()
            val scheduled = sample.scheduledOrNull ?: continue
            val isUnlimited = sample.isUnlimitedSchedule
            val safeTotal = if (isUnlimited) {
                scheduled.remainingDoses.coerceIn(
                    1,
                    CustomScheduleSpec.MAX_DAILY_COUNT * CustomScheduleSpec.MAX_TOTAL_DAYS,
                )
            } else {
                scheduled.totalDoses.coerceIn(
                    1,
                    CustomScheduleSpec.MAX_DAILY_COUNT * CustomScheduleSpec.MAX_TOTAL_DAYS,
                )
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
                val slotMinute = scheduled.nextAlarmAt + (interval * (i - completedCount))
                val isTaken = i < completedCount
                out += DoseScheduleRecord(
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
        return out
    }
}

class FakeBagScannerRepository(
    var nextResult: ScannedPrescription,
    var stagesToEmit: List<BagScanStage> = emptyList(),
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        stagesToEmit.forEach(onStageChanged)
        return nextResult
    }
}
