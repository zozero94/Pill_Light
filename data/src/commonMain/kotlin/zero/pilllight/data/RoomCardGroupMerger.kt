package zero.pilllight.data

import kotlin.math.abs
import kotlin.random.Random
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.data.source.dao.MedicationDao
import zero.pilllight.data.source.entity.ActiveMedicationEntity
import zero.pilllight.data.source.entity.DoseScheduleEntity
import zero.pilllight.data.source.entity.UNSCHEDULED_SORT_KEY
import zero.pilllight.data.source.entity.encodeScheduleSpecJson

internal class RoomCardGroupMerger(
    private val dao: MedicationDao,
) {
    suspend fun mergeCardGroups(
        sourceGroupId: CardGroupId,
        targetGroupId: CardGroupId,
        localUtcOffset: UtcOffsetMinutes,
    ) {
        if (sourceGroupId == targetGroupId) return
        val activePairs = dao.getAll().map { it to it.toDomain() }.filter { !it.second.isCompleted }
        val sourceMeds = activePairs.filter { it.second.effectiveCardGroupId == sourceGroupId }.map { it.first }
        val targetMeds = activePairs.filter { it.second.effectiveCardGroupId == targetGroupId }.map { it.first }
        if (sourceMeds.isEmpty() || targetMeds.isEmpty()) return

        // Never merge alarm-enabled prescriptions with alarm-free PRN OTC cards
        val sourceHasAlarm = sourceMeds.any { it.alarmEnabled }
        val targetHasAlarm = targetMeds.any { it.alarmEnabled }
        if (sourceHasAlarm != targetHasAlarm) return

        val targetRxIds = targetMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val sourceRxIds = sourceMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        if ((targetRxIds + sourceRxIds).distinct().size > MAX_MERGED_PRESCRIPTIONS_PER_CARD) return

        val existingGroupId = targetMeds.first().cardGroupId
        val mergedGroupId = existingGroupId.ifBlank {
            val anchorRx = targetMeds.first().prescriptionId.ifBlank { targetMeds.first().id }
            "grp-$anchorRx"
        }
        val targetFolderId = targetMeds.first().folderId
        val targetSortOrder = targetMeds.minOf { it.sortOrder }

        val sourceStandalone = isSinglePrescriptionGroup(sourceMeds)
        val targetStandalone = isSinglePrescriptionGroup(targetMeds)

        val updatedMeds = mutableListOf<ActiveMedicationEntity>()
        sourceMeds.forEach { med ->
            updatedMeds += med.copy(
                cardGroupId = mergedGroupId,
                folderId = targetFolderId,
                originalFolderId = if (sourceStandalone) med.folderId else med.originalFolderId,
                sortOrder = targetSortOrder,
            )
        }
        targetMeds.forEach { med ->
            updatedMeds += med.copy(
                cardGroupId = mergedGroupId,
                folderId = targetFolderId,
                originalFolderId = if (targetStandalone) med.folderId else med.originalFolderId,
                sortOrder = targetSortOrder,
            )
        }

        // Align overlapping local meal-window pending schedules (1:1 within 90m) so 4~6x/day extra slots never collapse
        val targetPending = if (targetRxIds.isNotEmpty()) {
            targetRxIds.chunked(SQLITE_IN_CHUNK_SIZE).flatMap { dao.getPendingSchedulesForPrescriptions(it) }
        } else {
            emptyList()
        }
        val targetSlotByDayMeal = HashMap<Pair<Long, Int>, Long>()
        for (row in targetPending) {
            val key = localDayMealKey(row.scheduledEpochMinute, localUtcOffset.value)
            if (key !in targetSlotByDayMeal) {
                targetSlotByDayMeal[key] = row.scheduledEpochMinute
            }
        }

        val sourcePendingByRx = if (sourceRxIds.isNotEmpty()) {
            sourceRxIds.chunked(SQLITE_IN_CHUNK_SIZE)
                .flatMap { dao.getPendingSchedulesForPrescriptions(it) }
                .groupBy { it.prescriptionId }
        } else {
            emptyMap()
        }
        val scheduleUpdates = mutableListOf<DoseScheduleEntity>()
        val alignedNextByRx = HashMap<String, Long>()
        for (rxId in sourceRxIds) {
            val pending = sourcePendingByRx[rxId].orEmpty()
            val usedBuckets = HashSet<Pair<Long, Int>>()
            var earliest: Long? = null
            for (row in pending) {
                val key = localDayMealKey(row.scheduledEpochMinute, localUtcOffset.value)
                val targetSlot = targetSlotByDayMeal[key]
                val canAlign = targetSlot != null &&
                    key !in usedBuckets &&
                    abs(targetSlot - row.scheduledEpochMinute) <= MAX_MERGE_SLOT_ALIGN_DIFF_MINUTES
                val finalSlot = if (canAlign) {
                    usedBuckets += key
                    if (targetSlot != row.scheduledEpochMinute) {
                        scheduleUpdates += row.copy(scheduledEpochMinute = targetSlot)
                    }
                    targetSlot
                } else {
                    row.scheduledEpochMinute
                }
                if (earliest == null || finalSlot < earliest) {
                    earliest = finalSlot
                }
            }
            if (earliest != null) {
                alignedNextByRx[rxId] = earliest
            }
        }

        val finalMedUpdates = updatedMeds.map { med ->
            val rxId = med.prescriptionId.ifBlank { med.id }
            val alignedNext = alignedNextByRx[rxId]
            if (alignedNext != null) med.copy(nextAlarmEpochMinute = alignedNext) else med
        }
        dao.updateSchedulesAndMedications(
            schedules = scheduleUpdates,
            medications = finalMedUpdates,
        )
    }

    suspend fun unmergeCardGroup(cardGroupId: CardGroupId) {
        val validFolderIds = dao.getFolders().map { it.id }.toSet()
        val groupMeds = dao.getAll()
            .map { it to it.toDomain() }
            .filter { !it.second.isCompleted && it.second.effectiveCardGroupId == cardGroupId }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        dao.updateMedications(
            groupMeds.map { med ->
                med.copy(
                    cardGroupId = "",
                    folderId = med.originalFolderId?.takeIf { it in validFolderIds },
                    originalFolderId = null,
                )
            },
        )
    }

    suspend fun reorderCardGroups(orderedCardGroupIds: List<CardGroupId>) {
        if (orderedCardGroupIds.isEmpty()) return
        val orderMap = orderedCardGroupIds.withIndex().associate { (index, groupId) -> groupId to index }
        val activePairs = dao.getAll().map { it to it.toDomain() }.filter { !it.second.isCompleted }
        val updates = activePairs.mapNotNull { (med, domain) ->
            val newOrder = orderMap[domain.effectiveCardGroupId] ?: return@mapNotNull null
            if (med.sortOrder != newOrder) med.copy(sortOrder = newOrder) else null
        }
        if (updates.isNotEmpty()) {
            dao.updateMedications(updates)
        }
    }

    suspend fun completeCardGroup(cardGroupId: CardGroupId, completedAt: EpochMinute) {
        val groupMeds = dao.getAll()
            .map { it to it.toDomain() }
            .filter { !it.second.isCompleted && it.second.effectiveCardGroupId == cardGroupId }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        val rxIds = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        dao.completeCardGroupAtomic(
            prescriptionIds = rxIds,
            medications = groupMeds.map { med ->
                med.copy(
                    remainingDoses = 0,
                    cardGroupId = "",
                    completedAtEpochMinute = completedAt.value,
                )
            },
        )
    }


    suspend fun updateCardGroupAlarmSchedule(
        cardGroupId: CardGroupId,
        alarmEnabled: Boolean,
        alarmEpochMinutes: List<EpochMinute>,
        dailyCount: Int,
        totalDoses: Int,
        mealRelation: String,
        scheduleSpec: CustomScheduleSpec?,
    ) {
        val groupMeds = dao.getAll()
            .map { it to it.toDomain() }
            .filter { !it.second.isCompleted && it.second.effectiveCardGroupId == cardGroupId }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        val rxIds = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val encodedSpec = scheduleSpec?.let(::encodeScheduleSpecJson)?.takeIf { it.isNotBlank() }
        if (!alarmEnabled) {
            dao.updateCardGroupAlarmScheduleAtomic(
                prescriptionIds = rxIds,
                newPendingSchedules = emptyList(),
                medications = groupMeds.map { med ->
                    med.copy(
                        alarmEnabled = false,
                        remainingDoses = 0,
                        nextAlarmEpochMinute = UNSCHEDULED_SORT_KEY,
                        mealRelation = mealRelation.ifBlank { "필요시 복용" },
                        scheduleSpecJson = encodedSpec ?: med.scheduleSpecJson,
                    )
                },
            )
            return
        }
        val safeDaily = dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val safeAlarms = alarmEpochMinutes.distinct().sorted()
        val resolvedMeal = mealRelation.ifBlank { "식후 30분" }
        val isUnlimited = totalDoses <= 0 || scheduleSpec?.isUnlimited == true
        val takenByRx = rxIds
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { dao.getTakenSchedulesForPrescriptions(it) }
            .groupBy { it.prescriptionId }

        val allNewPending = mutableListOf<DoseScheduleEntity>()
        val allUpdatedTaken = mutableListOf<DoseScheduleEntity>()
        val summaryByRx = LinkedHashMap<String, Triple<Int, Int, Long>>()

        for (rxId in rxIds) {
            val takenRows = takenByRx[rxId]
                .orEmpty()
                .sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))
            val takenCount = takenRows.size
            val pendingAlarmsForRx = if (!isUnlimited && takenCount in 1 until safeAlarms.size) {
                safeAlarms.take((safeAlarms.size - takenCount).coerceAtLeast(1))
            } else {
                safeAlarms
            }
            val exactTotalForRx = if (isUnlimited) 0 else (takenCount + pendingAlarmsForRx.size).coerceAtLeast(1)

            takenRows.forEachIndexed { idx, row ->
                val expectedDoseNumber = idx + 1
                if (row.doseNumber != expectedDoseNumber || row.totalDoses != exactTotalForRx) {
                    allUpdatedTaken += row.copy(
                        doseNumber = expectedDoseNumber,
                        totalDoses = exactTotalForRx,
                    )
                }
            }
            allNewPending += buildPendingScheduleEntities(
                rxIds = listOf(rxId),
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
                pendingAlarmsForRx.firstOrNull()?.value ?: UNSCHEDULED_SORT_KEY,
            )
        }

        dao.updateCardGroupAlarmScheduleAtomic(
            prescriptionIds = rxIds,
            newPendingSchedules = allNewPending,
            updatedTakenSchedules = allUpdatedTaken,
            medications = groupMeds.map { med ->
                val rxId = med.prescriptionId.ifBlank { med.id }
                val (remainingCount, exactTotal, nextAlarm) =
                    summaryByRx[rxId] ?: Triple(0, 1, UNSCHEDULED_SORT_KEY)
                med.copy(
                    alarmEnabled = true,
                    dailyCount = safeDaily,
                    remainingDoses = remainingCount,
                    totalDoses = exactTotal,
                    nextAlarmEpochMinute = nextAlarm,
                    mealRelation = resolvedMeal,
                    scheduleSpecJson = encodedSpec ?: med.scheduleSpecJson,
                )
            },
        )
    }


    suspend fun restoreCompletedBag(
        prescriptionId: PrescriptionId,
        schedule: RestoreBagSchedule,
    ) {
        val target = BagDetailTarget.CompletedBag(prescriptionId)
        val groupMeds = dao.getMedicationsForPrescriptions(listOf(prescriptionId.value))
            .filter { target.matches(it.toDomain()) }
        if (groupMeds.isEmpty()) return
        val rxIds = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val validFolderIds = dao.getFolders().map { it.id }.toSet()
        val encodedSpec = schedule.scheduleSpec?.let(::encodeScheduleSpecJson)?.takeIf { it.isNotBlank() }

        when {
            schedule is RestoreBagSchedule.AsNeeded ||
                (schedule is RestoreBagSchedule.Scheduled && schedule.alarmEpochMinutes.isEmpty()) -> {
                dao.updateCardGroupAlarmScheduleAtomic(
                    prescriptionIds = rxIds,
                    newPendingSchedules = emptyList(),
                    medications = groupMeds.map { med ->
                        med.copy(
                            completedAtEpochMinute = null,
                            cardGroupId = "",
                            folderId = (med.originalFolderId ?: med.folderId)?.takeIf { it in validFolderIds },
                            originalFolderId = null,
                            alarmEnabled = false,
                            remainingDoses = 0,
                            nextAlarmEpochMinute = UNSCHEDULED_SORT_KEY,
                            mealRelation = schedule.mealRelation.ifBlank { "필요시 복용" },
                            scheduleSpecJson = encodedSpec ?: med.scheduleSpecJson,
                        )
                    },
                )
            }

            schedule is RestoreBagSchedule.Scheduled -> {
                val safeAlarms = schedule.alarmEpochMinutes.distinct().sorted()
                val safeDaily = schedule.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
                val safeStart = schedule.startingDoseNumber.coerceAtLeast(1)
                val isUnlimited = schedule.totalDoses <= 0 || schedule.scheduleSpec?.isUnlimited == true
                val safeTotal = if (isUnlimited) 0 else (safeStart - 1 + safeAlarms.size).coerceAtLeast(1)
                val nextAlarm = safeAlarms.first().value
                val resolvedMeal = schedule.mealRelation.ifBlank { "식후 30분" }
                val newSchedules = buildPendingScheduleEntities(
                    rxIds = rxIds,
                    alarmEpochMinutes = safeAlarms,
                    dailyCount = safeDaily,
                    totalDoses = safeTotal,
                    startingDoseNumber = safeStart,
                    mealRelation = resolvedMeal,
                    idPrefix = "restore",
                )
                val updatedTaken = rxIds.chunked(SQLITE_IN_CHUNK_SIZE)
                    .flatMap { dao.getTakenSchedulesForPrescriptions(it) }
                    .groupBy { it.prescriptionId }
                    .values
                    .flatMap { rows ->
                        rows.sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))
                            .mapIndexedNotNull { idx, row ->
                                val expectedDoseNumber = idx + 1
                                if (row.doseNumber != expectedDoseNumber || row.totalDoses != safeTotal) {
                                    row.copy(doseNumber = expectedDoseNumber, totalDoses = safeTotal)
                                } else {
                                    null
                                }
                            }
                    }
                dao.updateCardGroupAlarmScheduleAtomic(
                    prescriptionIds = rxIds,
                    newPendingSchedules = newSchedules,
                    updatedTakenSchedules = updatedTaken,
                    medications = groupMeds.map { med ->
                        med.copy(
                            completedAtEpochMinute = null,
                            cardGroupId = "",
                            folderId = (med.originalFolderId ?: med.folderId)?.takeIf { it in validFolderIds },
                            originalFolderId = null,
                            alarmEnabled = true,
                            dailyCount = safeDaily,
                            remainingDoses = safeAlarms.size,
                            totalDoses = safeTotal,
                            nextAlarmEpochMinute = nextAlarm,
                            mealRelation = resolvedMeal,
                            scheduleSpecJson = encodedSpec ?: med.scheduleSpecJson,
                        )
                    },
                )
            }
        }
    }

    private fun buildPendingScheduleEntities(
        rxIds: List<String>,
        alarmEpochMinutes: List<EpochMinute>,
        dailyCount: Int,
        totalDoses: Int,
        startingDoseNumber: Int,
        mealRelation: String,
        idPrefix: String,
    ): List<DoseScheduleEntity> {
        val batchToken = Random.nextLong(0L, Long.MAX_VALUE).toString(36)
        val result = ArrayList<DoseScheduleEntity>(rxIds.size * alarmEpochMinutes.size)
        for (rxId in rxIds) {
            alarmEpochMinutes.forEachIndexed { idx, epochMin ->
                val doseNumber = startingDoseNumber + idx
                result += DoseScheduleEntity(
                    id = "$rxId-$idPrefix-$batchToken-${epochMin.value}-$doseNumber",
                    prescriptionId = rxId,
                    doseNumber = doseNumber,
                    totalDoses = totalDoses,
                    dailyCount = dailyCount,
                    mealRelation = mealRelation,
                    scheduledEpochMinute = epochMin.value,
                    status = DoseScheduleStatus.PENDING.name,
                    takenAtEpochMinute = null,
                )
            }
        }
        return result
    }


    private fun localDayMealKey(
        epochMinute: Long,
        localUtcOffsetMinutes: Long,
    ): Pair<Long, Int> {
        val localEpoch = epochMinute + localUtcOffsetMinutes
        val localDay = localEpoch.floorDiv(MINUTES_PER_DAY)
        return localDay to mealBucketOf(localEpoch)
    }

    private fun mealBucketOf(localEpochMinute: Long): Int {
        val minuteOfDay = ((localEpochMinute % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return when {
            minuteOfDay < MORNING_BUCKET_END_MINUTES -> 0
            minuteOfDay < LUNCH_BUCKET_END_MINUTES -> 1
            else -> 2
        }
    }

    private companion object {
        const val MAX_MERGED_PRESCRIPTIONS_PER_CARD = 8
        val MINUTES_PER_DAY: Long = 1.days.inWholeMinutes
        val MORNING_BUCKET_END_MINUTES: Long = 11.hours.inWholeMinutes
        val LUNCH_BUCKET_END_MINUTES: Long = 16.hours.inWholeMinutes
        val MAX_MERGE_SLOT_ALIGN_DIFF_MINUTES: Long = 90.minutes.inWholeMinutes
    }
}

internal fun isSinglePrescriptionGroup(meds: List<ActiveMedicationEntity>): Boolean =
        meds.map { it.prescriptionId.ifBlank { it.id } }.distinct().size == 1

internal const val SQLITE_IN_CHUNK_SIZE = 400
