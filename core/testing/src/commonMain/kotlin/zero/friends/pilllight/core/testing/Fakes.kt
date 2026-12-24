package zero.friends.pilllight.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zero.friends.pilllight.core.model.ActiveMedication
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

    override suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan) {
        scheduledPlans += prescriptionId to plan
    }

    override suspend fun rescheduleNextAlarm(prescriptionId: String, newEpochMinute: Long) {
        rescheduledAlarms += prescriptionId to newEpochMinute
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
) : MedicationRepository {
    private val flow = MutableStateFlow(initial.sortedBy { it.nextAlarmEpochMinute })
    private val schedulesFlow = MutableStateFlow(
        if (initialSchedules.isNotEmpty()) initialSchedules else synthesizeSchedules(initial),
    )
    private val timelineVersionFlow = MutableStateFlow(0L)
    private val streakFlow = MutableStateFlow(streak)

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flow.asStateFlow()
    override fun observeTimelineChanges(): Flow<Long> = timelineVersionFlow.asStateFlow()
    override fun observeStreakDays(): Flow<Int> = streakFlow.asStateFlow()
    override suspend fun getActiveMedications(): List<ActiveMedication> = flow.value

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

        schedulesFlow.value = updatedSchedules
        flow.update { list ->
            list.map { med ->
                val rxId = med.effectivePrescriptionId
                if (rxId in affectedRxIds) {
                    med.copy(
                        remainingDoses = remainingCountByRx[rxId] ?: 0,
                        nextAlarmEpochMinute = nextMinuteByRx[rxId] ?: med.nextAlarmEpochMinute,
                    )
                } else {
                    med
                }
            }.sortedBy { it.nextAlarmEpochMinute }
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
