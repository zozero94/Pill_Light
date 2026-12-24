package zero.friends.pilllight.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.model.TakeDoseOutcome
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator

class FakeClockProvider(
    var epochMinutes: Long = 12 * 60L + 20L,
    var hour: Int = 12,
    var minute: Int = 20,
) : ClockProvider {
    override fun nowEpochMinutes(): Long = epochMinutes
    override fun currentHourMinute(): Pair<Int, Int> = hour to minute
}

class FakeAlarmScheduler : AlarmScheduler {
    val scheduledPlans = mutableListOf<Pair<String, DoseAlarmPlan>>()
    val rescheduledAlarms = mutableListOf<Pair<String, Long>>()
    val syncedUnifiedSlots = mutableListOf<List<Long>>()

    override suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan) {
        scheduledPlans += prescriptionId to plan
    }

    override suspend fun rescheduleNextAlarm(prescriptionId: String, newEpochMinute: Long) {
        rescheduledAlarms += prescriptionId to newEpochMinute
    }

    override suspend fun syncUnifiedSlotAlarms(slotEpochMinutes: List<Long>) {
        syncedUnifiedSlots += slotEpochMinutes.distinct().sorted()
    }
}

class FakeDrugCatalogRepository(
    private val drugs: List<DrugSummary> = emptyList(),
    private val contraindications: Set<Pair<String, String>> = emptySet(),
) : DrugCatalogRepository {
    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = contraindications
}

class FakeMedicationRepository(
    initial: List<ActiveMedication> = emptyList(),
    streak: Int = 3,
    initialSchedules: List<DoseScheduleRecord> = emptyList(),
    initialFolders: List<BagFolder> = emptyList(),
) : MedicationRepository {
    private val flow = MutableStateFlow(initial.sortedBy { it.nextAlarmEpochMinute })
    private val schedulesFlow = MutableStateFlow(
        if (initialSchedules.isNotEmpty()) initialSchedules else synthesizeSchedules(initial),
    )
    private val foldersFlow = MutableStateFlow(initialFolders.sortedBy { it.sortOrder })
    private val timelineVersionFlow = MutableStateFlow(0L)
    private val streakFlow = MutableStateFlow(streak)
    private var folderSeq = 0

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flow.asStateFlow()
    override fun observeTimelineChanges(): Flow<Long> = timelineVersionFlow.asStateFlow()
    override fun observeStreakDays(): Flow<Int> = streakFlow.asStateFlow()
    override fun observeFolders(): Flow<List<BagFolder>> = foldersFlow.asStateFlow()
    override suspend fun getFolders(): List<BagFolder> = foldersFlow.value
    override suspend fun getActiveMedications(): List<ActiveMedication> = flow.value

    override suspend fun registerPrnMedication(medication: ActiveMedication) {
        val normalized = medication.copy(
            prescriptionId = medication.effectivePrescriptionId,
            alarmEnabled = false,
            remainingDoses = 0,
            totalDoses = 0,
            dailyCount = 0,
            completedAtEpochMinute = null,
        )
        flow.update { existing ->
            val byId = LinkedHashMap<String, ActiveMedication>(existing.size + 1)
            existing.forEach { byId[it.id] = it }
            byId[normalized.id] = normalized
            byId.values.sortedBy { it.nextAlarmEpochMinute }
        }
    }

    override suspend fun recordPrnDoseTaken(prescriptionId: String, takenAtEpochMinute: Long) {
        flow.update { list ->
            list.map { med ->
                if (med.effectivePrescriptionId == prescriptionId) {
                    med.copy(lastTakenAtEpochMinute = takenAtEpochMinute)
                } else {
                    med
                }
            }
        }
    }

    override suspend fun createFolder(
        name: String,
        assignCardGroupIds: List<String>,
        nowEpochMinute: Long,
    ): BagFolder {
        val trimmed = name.trim().take(8).ifBlank { "새 폴더" }
        val nextOrder = (foldersFlow.value.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val folder = BagFolder(
            id = "folder-${++folderSeq}-$nowEpochMinute",
            name = trimmed,
            sortOrder = nextOrder,
            createdAtEpochMinute = nowEpochMinute,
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

    override suspend fun renameFolder(folderId: String, newName: String) {
        val trimmed = newName.trim().take(8)
        if (trimmed.isBlank()) return
        foldersFlow.update { list -> list.map { if (it.id == folderId) it.copy(name = trimmed) else it } }
    }

    override suspend fun deleteFolder(folderId: String) {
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

    override suspend fun assignCardGroupFolder(cardGroupId: String, folderId: String?) {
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
        sourceGroupId: String,
        targetGroupId: String,
        localUtcOffsetMinutes: Long,
    ) {
        if (sourceGroupId == targetGroupId) return
        val allActive = flow.value.filter { !it.isCompleted }
        val sourceMeds = allActive.filter { it.effectiveCardGroupId == sourceGroupId }
        val targetMeds = allActive.filter { it.effectiveCardGroupId == targetGroupId }
        if (sourceMeds.isEmpty() || targetMeds.isEmpty()) return
        if (sourceMeds.any { it.alarmEnabled } != targetMeds.any { it.alarmEnabled }) return

        val mergedGroupId = targetMeds.first().effectiveCardGroupId
        val targetFolderId = targetMeds.first().folderId
        val targetSortOrder = targetMeds.minOf { it.sortOrder }
        val sourceStandalone = sourceMeds.map { it.effectivePrescriptionId }.distinct().size == 1
        val targetStandalone = targetMeds.map { it.effectivePrescriptionId }.distinct().size == 1

        val targetRxIds = targetMeds.map { it.effectivePrescriptionId }.toSet()
        val sourceRxIds = sourceMeds.map { it.effectivePrescriptionId }.toSet()
        fun dayMealKey(epochMin: Long): Pair<Long, Int> {
            val localEpoch = epochMin + localUtcOffsetMinutes
            val localDay = localEpoch.floorDiv(1440L)
            val minuteOfDay = ((localEpoch % 1440L) + 1440L) % 1440L
            val bucket = when {
                minuteOfDay < 11 * 60L -> 0
                minuteOfDay < 16 * 60L -> 1
                else -> 2
            }
            return localDay to bucket
        }

        val targetSlotByDayMeal = HashMap<Pair<Long, Int>, Long>()
        schedulesFlow.value
            .filter { it.prescriptionId in targetRxIds && it.status == DoseScheduleStatus.PENDING }
            .sortedBy { it.scheduledEpochMinute }
            .forEach { row ->
                val key = dayMealKey(row.scheduledEpochMinute)
                if (key !in targetSlotByDayMeal) targetSlotByDayMeal[key] = row.scheduledEpochMinute
            }

        val alignedNextByRx = HashMap<String, Long>()
        schedulesFlow.update { rows ->
            rows.map { row ->
                if (row.prescriptionId in sourceRxIds && row.status == DoseScheduleStatus.PENDING) {
                    val targetSlot = targetSlotByDayMeal[dayMealKey(row.scheduledEpochMinute)]
                    val finalSlot = targetSlot ?: row.scheduledEpochMinute
                    val prev = alignedNextByRx[row.prescriptionId]
                    if (prev == null || finalSlot < prev) alignedNextByRx[row.prescriptionId] = finalSlot
                    if (targetSlot != null) row.copy(scheduledEpochMinute = targetSlot) else row
                } else {
                    row
                }
            }
        }

        flow.update { list ->
            list.map { med ->
                val alignedNext = alignedNextByRx[med.effectivePrescriptionId]
                when {
                    !med.isCompleted && med.effectiveCardGroupId == sourceGroupId -> med.copy(
                        cardGroupId = mergedGroupId,
                        folderId = targetFolderId,
                        originalFolderId = if (sourceStandalone) med.folderId else med.originalFolderId,
                        sortOrder = targetSortOrder,
                        nextAlarmEpochMinute = alignedNext ?: med.nextAlarmEpochMinute,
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

    override suspend fun unmergeCardGroup(cardGroupId: String) {
        val validFolderIds = foldersFlow.value.map { it.id }.toSet()
        flow.update { list ->
            list.map { med ->
                if (!med.isCompleted && med.effectiveCardGroupId == cardGroupId) {
                    med.copy(
                        cardGroupId = "",
                        folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                        originalFolderId = null,
                    )
                } else {
                    med
                }
            }
        }
    }

    override suspend fun reorderCardGroups(orderedCardGroupIds: List<String>) {
        val orderMap = orderedCardGroupIds.withIndex().associate { (idx, id) -> id to idx }
        flow.update { list ->
            list.map { med ->
                val newOrder = orderMap[med.effectiveCardGroupId]
                if (!med.isCompleted && newOrder != null) med.copy(sortOrder = newOrder) else med
            }
        }
    }

    override suspend fun completeCardGroup(cardGroupId: String, completedAtEpochMinute: Long) {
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
                    med.copy(
                        remainingDoses = 0,
                        cardGroupId = "",
                        completedAtEpochMinute = completedAtEpochMinute,
                    )
                } else {
                    med
                }
            }
        }
        timelineVersionFlow.update { it + 1 }
    }

    override suspend fun addMedications(medications: List<ActiveMedication>) {
        if (medications.isEmpty()) return
        flow.update { existing ->
            val byId = LinkedHashMap<String, ActiveMedication>(existing.size + medications.size)
            existing.forEach { byId[it.id] = it }
            medications.forEach { byId[it.id] = it }
            byId.values.sortedBy { it.nextAlarmEpochMinute }
        }
        upsertSchedules(synthesizeSchedules(medications))
    }

    override suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<Long>,
        mealRelation: String,
    ) {
        if (medications.isEmpty()) return
        val normalized = medications.map {
            it.copy(
                prescriptionId = it.effectivePrescriptionId,
                mealRelation = mealRelation.ifBlank { it.mealRelation },
            )
        }
        flow.update { existing ->
            val byId = LinkedHashMap<String, ActiveMedication>(existing.size + normalized.size)
            existing.forEach { byId[it.id] = it }
            normalized.forEach { byId[it.id] = it }
            byId.values.sortedBy { it.nextAlarmEpochMinute }
        }
        val alarms = alarmEpochMinutes.ifEmpty { listOf(normalized.first().nextAlarmEpochMinute) }
        val records = mutableListOf<DoseScheduleRecord>()
        for (rxId in normalized.map { it.effectivePrescriptionId }.distinct()) {
            val sample = normalized.first { it.effectivePrescriptionId == rxId }
            val completedCount = (sample.totalDoses - sample.remainingDoses).coerceIn(0, alarms.size)
            alarms.forEachIndexed { idx, epochMin ->
                val isTaken = idx < completedCount
                records += DoseScheduleRecord(
                    id = "$rxId-dose-${idx + 1}",
                    prescriptionId = rxId,
                    doseNumber = idx + 1,
                    totalDoses = alarms.size,
                    dailyCount = sample.dailyCount,
                    mealRelation = mealRelation.ifBlank { sample.mealRelation },
                    scheduledEpochMinute = epochMin,
                    status = if (isTaken) DoseScheduleStatus.TAKEN else DoseScheduleStatus.PENDING,
                    takenAtEpochMinute = if (isTaken) epochMin else null,
                )
            }
        }
        upsertSchedules(records)
    }

    override suspend fun getUpcomingPendingAlarmMinutes(
        fromEpochMinute: Long,
        limit: Int,
    ): List<Long> = schedulesFlow.value
        .filter { it.status == DoseScheduleStatus.PENDING && it.scheduledEpochMinute >= fromEpochMinute }
        .map { it.scheduledEpochMinute }
        .distinct()
        .sorted()
        .take(limit)

    override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow {
        val safePageSize = pageSize.coerceIn(1, 100)
        val allSchedules = schedulesFlow.value
        val distinctMinutes = allSchedules.map { it.scheduledEpochMinute }.distinct().sorted()
        if (distinctMinutes.isEmpty()) {
            return DoseTimelineWindow(emptyList(), hasMoreOlder = false, hasMoreNewer = false)
        }
        val pivot = allSchedules
            .filter { it.status == DoseScheduleStatus.PENDING }
            .minOfOrNull { it.scheduledEpochMinute }

        if (pivot == null) {
            val selected = distinctMinutes.takeLast(safePageSize)
            return DoseTimelineWindow(
                slots = buildSlots(selected),
                hasMoreOlder = distinctMinutes.size > safePageSize,
                hasMoreNewer = false,
            )
        }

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

    override suspend fun loadOlderTimelinePage(beforeEpochMinute: Long, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceIn(1, 100)
        val olderAll = schedulesFlow.value
            .map { it.scheduledEpochMinute }
            .distinct()
            .filter { it < beforeEpochMinute }
            .sorted()
        val selected = olderAll.takeLast(safeLimit)
        return DoseTimelineWindow(
            slots = buildSlots(selected),
            hasMoreOlder = olderAll.size > safeLimit,
            hasMoreNewer = false,
        )
    }

    override suspend fun loadNewerTimelinePage(afterEpochMinute: Long, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceIn(1, 100)
        val newerAll = schedulesFlow.value
            .map { it.scheduledEpochMinute }
            .distinct()
            .filter { it > afterEpochMinute }
            .sorted()
        val selected = newerAll.take(safeLimit)
        return DoseTimelineWindow(
            slots = buildSlots(selected),
            hasMoreOlder = false,
            hasMoreNewer = newerAll.size > safeLimit,
        )
    }

    override suspend fun takeTimelineSlot(
        scheduledEpochMinute: Long,
        takenAtEpochMinute: Long,
    ): TakeDoseOutcome {
        val pendingAtSlot = schedulesFlow.value.filter {
            it.scheduledEpochMinute == scheduledEpochMinute && it.status == DoseScheduleStatus.PENDING
        }
        if (pendingAtSlot.isEmpty()) {
            return TakeDoseOutcome()
        }
        val pendingIds = pendingAtSlot.map { it.id }.toSet()
        val affectedRxIds = pendingAtSlot.map { it.prescriptionId }.distinct()
        val shiftedAlarms = LinkedHashMap<String, Long>()

        val updatedSchedules = schedulesFlow.value.map { row ->
            if (row.id in pendingIds) {
                row.copy(status = DoseScheduleStatus.TAKEN, takenAtEpochMinute = takenAtEpochMinute)
            } else {
                row
            }
        }.toMutableList()

        val nextMinuteByRx = mutableMapOf<String, Long>()
        val remainingCountByRx = mutableMapOf<String, Int>()
        for (rxId in affectedRxIds) {
            val pendingIndices = updatedSchedules.withIndex()
                .filter { it.value.prescriptionId == rxId && it.value.status == DoseScheduleStatus.PENDING }
                .sortedWith(compareBy({ it.value.scheduledEpochMinute }, { it.value.doseNumber }, { it.value.id }))
                .map { it.index }

            remainingCountByRx[rxId] = pendingIndices.size
            var nextAlarmMinute = scheduledEpochMinute
            var prevTime = takenAtEpochMinute

            pendingIndices.forEachIndexed { idx, listIdx ->
                val row = updatedSchedules[listIdx]
                val adjusted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                    takenAtEpochMinute = prevTime,
                    scheduledNextEpochMinute = row.scheduledEpochMinute,
                    dailyCount = row.dailyCount,
                )
                if (idx == 0) {
                    nextAlarmMinute = adjusted
                }
                if (adjusted > row.scheduledEpochMinute) {
                    updatedSchedules[listIdx] = row.copy(scheduledEpochMinute = adjusted)
                    if (idx == 0) {
                        shiftedAlarms[rxId] = adjusted
                    }
                }
                prevTime = adjusted
            }
            nextMinuteByRx[rxId] = nextAlarmMinute
        }

        val validFolderIds = foldersFlow.value.map { it.id }.toSet()
        val oldCompletedGroups = mutableSetOf<String>()
        schedulesFlow.value = updatedSchedules
        flow.update { list ->
            val firstPass = list.map { med ->
                val rxId = med.effectivePrescriptionId
                if (rxId in affectedRxIds) {
                    val rem = remainingCountByRx[rxId] ?: 0
                    val justCompleted = rem == 0 && med.alarmEnabled
                    if (justCompleted && med.cardGroupId.isNotBlank()) {
                        oldCompletedGroups += med.cardGroupId
                    }
                    med.copy(
                        remainingDoses = rem,
                        nextAlarmEpochMinute = nextMinuteByRx[rxId] ?: med.nextAlarmEpochMinute,
                        lastTakenAtEpochMinute = takenAtEpochMinute,
                        completedAtEpochMinute = if (justCompleted) {
                            med.completedAtEpochMinute ?: takenAtEpochMinute
                        } else {
                            med.completedAtEpochMinute
                        },
                        cardGroupId = if (justCompleted) "" else med.cardGroupId,
                    )
                } else {
                    med
                }
            }
            if (oldCompletedGroups.isEmpty()) {
                firstPass.sortedBy { it.nextAlarmEpochMinute }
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
                            cardGroupId = "",
                            folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                            originalFolderId = null,
                        )
                    } else {
                        med
                    }
                }.sortedBy { it.nextAlarmEpochMinute }
            }
        }
        timelineVersionFlow.update { it + 1 }
        return TakeDoseOutcome(
            shiftedAlarms = shiftedAlarms,
            takenScheduleCount = pendingAtSlot.size,
        )
    }

    override suspend fun updateMedication(medication: ActiveMedication) {
        flow.update { list ->
            list.map { if (it.id == medication.id) medication else it }
                .sortedBy { it.nextAlarmEpochMinute }
        }
    }

    override suspend fun getStreakDays(): Int = streakFlow.value
    override suspend fun incrementStreakDays(): Int {
        val next = streakFlow.value + 1
        streakFlow.value = next
        return next
    }

    private fun upsertSchedules(records: List<DoseScheduleRecord>) {
        if (records.isEmpty()) return
        schedulesFlow.update { existing ->
            val byId = LinkedHashMap<String, DoseScheduleRecord>(existing.size + records.size)
            existing.forEach { byId[it.id] = it }
            records.forEach { byId[it.id] = it }
            byId.values.toList()
        }
        timelineVersionFlow.update { it + 1 }
    }

    private fun buildSlots(slotMinutes: List<Long>): List<DoseTimelineSlot> {
        val byMinute = schedulesFlow.value.groupBy { it.scheduledEpochMinute }
        val medsByRx = flow.value.groupBy { it.effectivePrescriptionId }
        return slotMinutes.mapNotNull { minute ->
            val rows = byMinute[minute].orEmpty().sortedWith(compareBy({ it.doseNumber }, { it.id }))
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
            val safeTotal = sample.totalDoses.coerceIn(1, 180)
            val safeRemaining = sample.remainingDoses.coerceIn(0, safeTotal)
            val completedCount = safeTotal - safeRemaining
            val interval = when {
                sample.dailyCount >= 3 -> 360L
                sample.dailyCount == 2 -> 630L
                else -> 1440L
            }
            for (i in 0 until safeTotal) {
                val slotMinute = sample.nextAlarmEpochMinute + (i - completedCount).toLong() * interval
                val isTaken = i < completedCount
                out += DoseScheduleRecord(
                    id = "$rxId-dose-${i + 1}",
                    prescriptionId = rxId,
                    doseNumber = i + 1,
                    totalDoses = safeTotal,
                    dailyCount = sample.dailyCount,
                    mealRelation = sample.mealRelation,
                    scheduledEpochMinute = slotMinute,
                    status = if (isTaken) DoseScheduleStatus.TAKEN else DoseScheduleStatus.PENDING,
                    takenAtEpochMinute = if (isTaken) slotMinute else null,
                )
            }
        }
        return out
    }
}

class FakeBagScannerRepository(
    var nextResult: ScannedPrescription,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(): ScannedPrescription = nextResult
}
