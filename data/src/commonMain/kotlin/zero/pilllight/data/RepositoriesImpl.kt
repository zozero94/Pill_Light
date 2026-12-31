package zero.pilllight.data

import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
import zero.pilllight.core.model.CapturedBagImage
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
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScanClassificationDiagnostics
import zero.pilllight.core.model.ScannedDrugDosage
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.model.ScheduleId
import zero.pilllight.core.model.TakeDoseOutcome
import zero.pilllight.core.model.UntakeDoseOutcome
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.data.local.DrugCatalogLocalDataSource
import zero.pilllight.data.local.SeededDrugCatalogData
import zero.pilllight.data.local.canonicalPairKey
import zero.pilllight.data.remote.BagScanException
import zero.pilllight.data.remote.BagScannerRemoteDataSource
import zero.pilllight.data.remote.DrugCatalogRemoteDataSource
import zero.pilllight.data.remote.RemoteContraindicationRule
import zero.pilllight.data.source.dao.MedicationDao
import zero.pilllight.data.source.entity.ActiveMedicationEntity
import zero.pilllight.data.source.entity.DoseScheduleEntity
import zero.pilllight.data.source.entity.UNSCHEDULED_SORT_KEY
import zero.pilllight.data.source.entity.encodeScheduleSpecJson
import zero.pilllight.data.source.entity.toEntity
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository

class SeededDrugCatalogRepository : DrugCatalogRepository {
    override suspend fun getAllDrugs(): List<DrugSummary> = SeededDrugCatalogData.drugs
    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
        SeededDrugCatalogData.contraindications
}

class HybridDrugCatalogRepository(
    private val localDataSource: DrugCatalogLocalDataSource,
    private val remoteDataSource: DrugCatalogRemoteDataSource,
) : DrugCatalogRepository {

    override suspend fun getAllDrugs(): List<DrugSummary> =
        localDataSource.getSeededAndCachedDrugs()

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
        localDataSource.getContraindicationPairs()

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> =
        localDataSource.getContraindicationReasons()

    override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
        val remote = remoteDataSource.searchDrugs(query)
        if (remote.isNotEmpty()) {
            localDataSource.cacheSearchedDrugs(remote)
        }
        return remote
    }

    override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
        if (!drug.isMfdsVerified) {
            return drug
        }
        val cached = localDataSource.getCachedEnrichedDrug(drug.itemSeq)
        if (cached != null) return cached

        val enriched = withTimeoutOrNull(ENRICH_TIMEOUT) {
            remoteDataSource.enrichDrug(itemSeq = drug.itemSeq, name = drug.name)
        } ?: return drug
        val nextDrug = enriched.drug
        if (!nextDrug.isMfdsVerified) {
            return drug
        }
        val isUnresolvedMfdsFallback = nextDrug.ingredientCode.value.startsWith("MFDS_")
        if (isUnresolvedMfdsFallback) {
            return nextDrug.copy(
                ingredientName = nextDrug.ingredientName.ifBlank { drug.ingredientName },
                efficacyGroup = nextDrug.efficacyGroup.ifBlank { drug.efficacyGroup },
                drugClass = nextDrug.drugClass.ifBlank { drug.drugClass },
                oneLineEfficacy = if (drug.oneLineEfficacy.isNotBlank() && nextDrug.oneLineEfficacy.startsWith("처방약 (")) {
                    drug.oneLineEfficacy
                } else {
                    nextDrug.oneLineEfficacy
                },
                pillImageUrl = nextDrug.pillImageUrl ?: drug.pillImageUrl,
            )
        }
        val verifiedCodes = extractVerifiedDurIngredientCodes(nextDrug.ingredientCode)
        val (pairs, reasons) = toNormalizedPairAndReasonMaps(enriched.contraindicationRules)
        if (verifiedCodes.isNotEmpty() && enriched.contraindicationRules.size < 500) {
            reconcileContraindicationPairsForCodes(verifiedCodes, pairs, reasons)
        } else if (pairs.isNotEmpty()) {
            recordContraindicationPairs(pairs, reasons)
        }
        localDataSource.cacheEnrichedDrug(requestedItemSeq = drug.itemSeq, enrichedDrug = nextDrug)
        return nextDrug
    }

    override suspend fun recordContraindicationPairs(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        localDataSource.saveContraindicationRules(pairs = pairs, reasons = reasons)
    }

    override suspend fun reconcileContraindicationPairsForCodes(
        queriedCodes: Set<IngredientCode>,
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        localDataSource.reconcileContraindicationRulesForCodes(
            queriedCodes = queriedCodes,
            pairs = pairs,
            reasons = reasons,
        )
    }
}

private fun extractVerifiedDurIngredientCodes(rawCode: IngredientCode): Set<IngredientCode> {
    val syntheticPrefixes = listOf("MFDS_", "OCR_", "DUR_NONE_", "HTFS_", "MANUAL_")
    return rawCode.value
        .split('|', ',', ';')
        .map(String::trim)
        .filter { code -> code.isNotEmpty() && syntheticPrefixes.none { code.startsWith(it, ignoreCase = true) } }
        .map(::IngredientCode)
        .toSet()
}

private fun toNormalizedPairAndReasonMaps(
    rules: List<RemoteContraindicationRule>,
): Pair<Set<Pair<IngredientCode, IngredientCode>>, Map<Pair<IngredientCode, IngredientCode>, String>> {
    val pairs = LinkedHashSet<Pair<IngredientCode, IngredientCode>>(rules.size)
    val reasons = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>(rules.size)
    for (rule in rules) {
        val key = canonicalPairKey(rule.codeA, rule.codeB) ?: continue
        pairs.add(key)
        val cleanReason = rule.reason.trim()
        if (cleanReason.isNotEmpty()) {
            reasons[key] = cleanReason
        }
    }
    return pairs to reasons
}

class RoomMedicationRepository(
    private val dao: MedicationDao,
    private val onMedicationDataCleared: (suspend () -> Unit)? = null,
) : MedicationRepository {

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

    override suspend fun unmergeCardGroup(cardGroupId: CardGroupId) {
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

    override suspend fun reorderCardGroups(orderedCardGroupIds: List<CardGroupId>) {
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

    override suspend fun completeCardGroup(cardGroupId: CardGroupId, completedAt: EpochMinute) {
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

    override suspend fun countTakenSchedules(prescriptionId: PrescriptionId): Int =
        dao.countTakenSchedules(prescriptionId.value)

    override suspend fun restoreCompletedBag(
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

    override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow {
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

    override suspend fun getSchedulesInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseScheduleRecord> {
        if (endExclusive.value <= startInclusive.value) return emptyList()
        return dao.getSchedulesInRange(startInclusive.value, endExclusive.value).map { it.toDomain() }
    }

    override suspend fun loadTimelineSlotsInRange(
        startInclusive: EpochMinute,
        endExclusive: EpochMinute,
    ): List<DoseTimelineSlot> {
        if (endExclusive.value <= startInclusive.value) return emptyList()
        return hydrateSlots(dao.queryDistinctSlotMinutesInRange(startInclusive.value, endExclusive.value))
    }

    override suspend fun loadTimelineWindowAround(
        pivotMinute: EpochMinute,
        pageSize: Int,
    ): DoseTimelineWindow = loadWindowAroundPivot(pivotMinute.value, pageSize.coerceIn(1, MAX_TIMELINE_PAGE_SIZE))

    override suspend fun getFirstPendingSlotMinute(): EpochMinute? =
        dao.findFirstPendingSlotMinute()?.let(::EpochMinute)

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

    override suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int): DoseTimelineWindow {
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

    override suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int): DoseTimelineWindow {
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

    private fun isSinglePrescriptionGroup(meds: List<ActiveMedicationEntity>): Boolean =
        meds.map { it.prescriptionId.ifBlank { it.id } }.distinct().size == 1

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
        const val MAX_FOLDER_NAME_LENGTH = 8
        const val MAX_BAG_TITLE_LENGTH = 30
        const val MAX_MERGED_PRESCRIPTIONS_PER_CARD = 8
        val MINUTES_PER_DAY: Long = 1.days.inWholeMinutes
        val MORNING_BUCKET_END_MINUTES: Long = 11.hours.inWholeMinutes
        val LUNCH_BUCKET_END_MINUTES: Long = 16.hours.inWholeMinutes
        val MAX_MERGE_SLOT_ALIGN_DIFF_MINUTES: Long = 90.minutes.inWholeMinutes
        const val MAX_TIMELINE_PAGE_SIZE = 100
        const val MAX_SYNTHESIZED_DOSES = CustomScheduleSpec.MAX_DAILY_COUNT * CustomScheduleSpec.MAX_TOTAL_DAYS
        const val SQLITE_IN_CHUNK_SIZE = 400
    }
}

class LocalDemoBagScannerRepository(
    private val catalog: DrugCatalogRepository,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        val all = catalog.getAllDrugs()
        val picked = all.filter {
            it.itemSeq == ItemSeq("202100004") || it.itemSeq == ItemSeq("202100005")
        }
        return ScannedPrescription(
            drugs = picked,
            dailyCount = 3,
            totalDays = 3,
            mealRelation = "식후 30분",
        )
    }
}

class EdgeBagScannerRepository(
    private val remoteDataSource: BagScannerRemoteDataSource,
    private val catalogRepository: DrugCatalogRepository,
    private val demoFallback: LocalDemoBagScannerRepository,
) : BagScannerRepository {

    private data class StagedCapture(
        val bytes: ByteArray,
        val mimeType: String,
    )

    @Volatile
    private var stagedCapture: StagedCapture? = null

    private val correctionTokenMutex = Mutex()
    private val correctionTokensByDrugName = LinkedHashMap<String, String>()

    override fun stageCapturedBag(imageBytes: ByteArray, mimeType: String) {
        stagedCapture = StagedCapture(bytes = imageBytes, mimeType = mimeType)
    }

    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        // Consume and clear staged bytes immediately from the singleton repository; preview bytes live only in the route-scoped DurResultViewModel
        val capture = stagedCapture
        stagedCapture = null

        if (capture == null) {
            throw BagScanException(
                errorCode = "missing_image",
                userMessage = "촬영된 약봉투 사진이 없어요. 다시 촬영해 주세요.",
                isSystemFailure = false,
            )
        }
        if (isNoOpPreviewMarker(capture.bytes)) {
            return demoFallback.scanLatestCapturedBag(onStageChanged)
        }

        val parsed = remoteDataSource.parseBagImage(
            imageBytes = capture.bytes,
            mimeType = capture.mimeType,
            onStageChanged = onStageChanged,
        )

        if (parsed.contraindicationRules.isNotEmpty()) {
            val (pairs, reasons) = toNormalizedPairAndReasonMaps(parsed.contraindicationRules)
            if (pairs.isNotEmpty()) {
                catalogRepository.recordContraindicationPairs(pairs, reasons)
            }
        }

        val diagnostics = parsed.diagnostics ?: run {
            val catalogMatched = parsed.drugs.count { it.isCatalogVerified }
            ScanClassificationDiagnostics(
                acceptedCount = parsed.drugs.size,
                mfdsMatchedCount = catalogMatched,
                unmatchedFallbackCount = parsed.drugs.size - catalogMatched,
                pillImageCount = parsed.drugs.count { !it.pillImageUrl.isNullOrBlank() },
                nonPillFormCount = parsed.drugs.count { it.isNonPillDosageForm },
            )
        }

        val validSeqs = parsed.drugs.mapTo(HashSet()) { it.itemSeq }
        val drugDosages = parsed.drugDosages
            .asSequence()
            .mapNotNull { it.normalizedOrNull() }
            .filter { it.itemSeq in validSeqs }
            .distinctBy { it.itemSeq }
            .take(parsed.drugs.size)
            .toList()

        val token = parsed.correctionToken?.trim()?.takeIf { it.isNotEmpty() }
        correctionTokenMutex.withLock {
            correctionTokensByDrugName.clear()
            if (token != null) {
                for (drug in parsed.drugs) {
                    val key = drug.name.trim()
                    if (key.isEmpty()) continue
                    correctionTokensByDrugName[key] = token
                    while (correctionTokensByDrugName.size > MAX_CACHED_CORRECTION_TOKENS) {
                        val oldestKey = correctionTokensByDrugName.entries.firstOrNull()?.key ?: break
                        correctionTokensByDrugName.remove(oldestKey)
                    }
                }
            }
        }

        return ScannedPrescription(
            drugs = parsed.drugs,
            dailyCount = parsed.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT),
            totalDays = parsed.totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
            mealRelation = parsed.mealRelation.trim().take(30).ifBlank { "식후 30분" },
            diagnostics = diagnostics,
            drugDosages = drugDosages,
            capturedBagImage = CapturedBagImage(capture.bytes),
        )
    }

    override suspend fun reportManualCorrection(
        rawName: String,
        correctedDrug: DrugSummary,
    ) {
        if (!correctedDrug.isCatalogVerified) return
        val token = correctionTokenMutex.withLock {
            correctionTokensByDrugName[rawName.trim()]
        }
        if (token.isNullOrBlank()) return
        withTimeoutOrNull(CORRECTION_REPORT_TIMEOUT) {
            remoteDataSource.reportOcrCorrection(
                rawName = rawName,
                matchedItemSeq = correctedDrug.itemSeq,
                matchedName = correctedDrug.name,
                correctionToken = token,
            )
        }
    }

    private fun isNoOpPreviewMarker(bytes: ByteArray): Boolean =
        bytes.size == 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() &&
            bytes[3] == 0xD9.toByte()
}

class NoOpAlarmScheduler : AlarmScheduler {
    override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) = Unit
    override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) = Unit
}

object NoOpAlarmSoundPreviewPlayer : AlarmSoundPreviewPlayer {
    override fun preview(sound: AlarmSound, mode: AlarmMode) = Unit
    override fun stopPreview() = Unit
}

private val ENRICH_TIMEOUT: Duration = 6.seconds
private val CORRECTION_REPORT_TIMEOUT: Duration = 3.seconds
private const val MAX_CACHED_CORRECTION_TOKENS = 32
