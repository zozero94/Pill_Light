package zero.pilllight.data

import zero.pilllight.core.model.DoseScheduleRecord
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DoseTimelineWindow
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.data.source.dao.MedicationDao

internal class RoomTimelineWindowReader(
    private val dao: MedicationDao,
) {
    suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow {
        val safePageSize = pageSize.coerceIn(1, MAX_TIMELINE_PAGE_SIZE)
        val pivot = dao.findFirstPendingSlotMinute()
        if (pivot == null) {
            val latestProbe = dao.queryLatestDistinctSlotMinutes(safePageSize + 1)
            if (latestProbe.isEmpty()) {
                return DoseTimelineWindow(emptyList(), hasMoreOlder = false, hasMoreNewer = false)
            }
            val hasMoreOlder = latestProbe.size > safePageSize
            val selectedMinutes = latestProbe.take(safePageSize).reversed()
            return DoseTimelineWindow(
                slots = hydrateSlots(selectedMinutes),
                hasMoreOlder = hasMoreOlder,
                hasMoreNewer = false,
            )
        }
        return loadWindowAroundPivot(pivot, safePageSize)
    }

    suspend fun getSchedulesInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseScheduleRecord> {
        if (endExclusive.value <= startInclusive.value) return emptyList()
        return dao.getSchedulesInRange(startInclusive.value, endExclusive.value).map { it.toDomain() }
    }

    suspend fun loadTimelineSlotsInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseTimelineSlot> {
        if (endExclusive.value <= startInclusive.value) return emptyList()
        return hydrateSlots(dao.queryDistinctSlotMinutesInRange(startInclusive.value, endExclusive.value))
    }

    suspend fun loadTimelineWindowAround(
        pivotMinute: EpochMinute,
        pageSize: Int,
    ): DoseTimelineWindow = loadWindowAroundPivot(pivotMinute.value, pageSize.coerceIn(1, MAX_TIMELINE_PAGE_SIZE))


    private suspend fun loadWindowAroundPivot(pivot: Long, safePageSize: Int): DoseTimelineWindow {
        val halfOlder = safePageSize / 2
        val halfNewer = safePageSize - halfOlder
        var olderProbe = dao.queryDistinctSlotMinutesBefore(pivot, halfOlder + 1)
        var newerProbe = dao.queryDistinctSlotMinutesFrom(pivot, halfNewer + 1)

        var olderBudget = halfOlder
        var newerBudget = halfNewer
        if (olderProbe.size < halfOlder) {
            newerBudget = safePageSize - olderProbe.size
            newerProbe = dao.queryDistinctSlotMinutesFrom(pivot, newerBudget + 1)
        } else if (newerProbe.size < halfNewer) {
            olderBudget = safePageSize - newerProbe.size
            olderProbe = dao.queryDistinctSlotMinutesBefore(pivot, olderBudget + 1)
        }

        val hasMoreOlder = olderProbe.size > olderBudget
        val hasMoreNewer = newerProbe.size > newerBudget
        val selectedMinutes = olderProbe.take(olderBudget).reversed() + newerProbe.take(newerBudget)
        return DoseTimelineWindow(
            slots = hydrateSlots(selectedMinutes),
            hasMoreOlder = hasMoreOlder,
            hasMoreNewer = hasMoreNewer,
        )
    }

    suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceIn(1, MAX_TIMELINE_PAGE_SIZE)
        val probe = dao.queryDistinctSlotMinutesBefore(before.value, safeLimit + 1)
        if (probe.isEmpty()) {
            return DoseTimelineWindow(emptyList(), hasMoreOlder = false, hasMoreNewer = false)
        }
        val hasMoreOlder = probe.size > safeLimit
        val selectedMinutes = probe.take(safeLimit).reversed()
        return DoseTimelineWindow(
            slots = hydrateSlots(selectedMinutes),
            hasMoreOlder = hasMoreOlder,
            hasMoreNewer = false,
        )
    }

    suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceIn(1, MAX_TIMELINE_PAGE_SIZE)
        val probe = dao.queryDistinctSlotMinutesAfter(after.value, safeLimit + 1)
        if (probe.isEmpty()) {
            return DoseTimelineWindow(emptyList(), hasMoreOlder = false, hasMoreNewer = false)
        }
        val hasMoreNewer = probe.size > safeLimit
        val selectedMinutes = probe.take(safeLimit)
        return DoseTimelineWindow(
            slots = hydrateSlots(selectedMinutes),
            hasMoreOlder = false,
            hasMoreNewer = hasMoreNewer,
        )
    }


    private suspend fun hydrateSlots(slotMinutes: List<Long>): List<DoseTimelineSlot> {
        if (slotMinutes.isEmpty()) return emptyList()
        val schedules = slotMinutes
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getSchedulesForSlotMinutes(chunk) }
            .map { it.toDomain() }
        if (schedules.isEmpty()) return emptyList()

        val rxIds = schedules.map { it.prescriptionId.value }.distinct()
        val medsByRx = rxIds
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> dao.getMedicationsForPrescriptions(chunk) }
            .map { it.toDomain() }
            .groupBy { it.effectivePrescriptionId }

        val schedulesByMinute = schedules.groupBy { it.scheduledAt.value }
        return slotMinutes.mapNotNull { minute ->
            val slotSchedules = schedulesByMinute[minute].orEmpty()
            if (slotSchedules.isEmpty()) return@mapNotNull null
            val pendingSchedules = slotSchedules.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleSchedules = if (pendingSchedules.isNotEmpty()) pendingSchedules else slotSchedules
            val seenDrugKeys = HashSet<String>()
            val drugs = mutableListOf<DrugSummary>()
            for (schedule in visibleSchedules) {
                for (med in medsByRx[schedule.prescriptionId].orEmpty()) {
                    val key = "${med.drug.itemSeq}|${med.drug.name}"
                    if (seenDrugKeys.add(key)) {
                        drugs += med.drug
                    }
                }
            }
            DoseTimelineSlot(
                scheduledAt = EpochMinute(minute),
                schedules = slotSchedules,
                drugs = drugs,
            )
        }
    }

}

private const val MAX_TIMELINE_PAGE_SIZE = 100
