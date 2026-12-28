package zero.friends.pilllight.data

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
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.AddDrugToBagOutcome
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.BagScanStage
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.RestoreBagSchedule
import zero.friends.pilllight.core.model.ScanClassificationDiagnostics
import zero.friends.pilllight.core.model.ScannedDrugDosage
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.model.ScheduleId
import zero.friends.pilllight.core.model.TakeDoseOutcome
import zero.friends.pilllight.core.model.UntakeDoseOutcome
import zero.friends.pilllight.core.model.UtcOffsetMinutes
import zero.friends.pilllight.data.remote.BagScanException
import zero.friends.pilllight.data.remote.PillLightEdgeApi
import zero.friends.pilllight.data.source.dao.MedicationDao
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.DoseScheduleEntity
import zero.friends.pilllight.data.source.entity.UNSCHEDULED_SORT_KEY
import zero.friends.pilllight.data.source.entity.encodeScheduleSpecJson
import zero.friends.pilllight.data.source.entity.toEntity
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository

class SeededDrugCatalogRepository : DrugCatalogRepository {
    private val drugs = listOf(
        DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "두통·발열 완화", "술 피하기"),
        DrugSummary(ItemSeq("202100002"), "타이레놀8시간이알서방정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "8시간 지속 통증 완화", "쪼개 먹기 금지", isExtendedRelease = true),
        DrugSummary(ItemSeq("202100003"), "어린이타이레놀현탁액", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "어린이 해열·진통 시럽", "정량 계량"),
        DrugSummary(ItemSeq("202100004"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "소염·진통 완화", "술 피하기"),
        DrugSummary(ItemSeq("202100005"), "레바미피드정 100mg", IngredientCode("INGR_REBA"), "레바미피드", "위장보호", "위 점막 보호", "식후 30분"),
        DrugSummary(ItemSeq("202100006"), "이부프로펜정 400mg", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "염증·통증 완화", "식후 복용"),
        DrugSummary(ItemSeq("202100007"), "아스피린프로텍트정 100mg", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전 생성 예방", "출혈 주의"),
        DrugSummary(ItemSeq("202100008"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기·진해", "기침·가래·발열 완화", "졸음 주의"),
        DrugSummary(ItemSeq("202100009"), "오메가3", IngredientCode("INGR_OMEGA3"), "오메가3", "영양제", "혈행 개선 보조"),
        DrugSummary(ItemSeq("202100010"), "비타민D", IngredientCode("INGR_VITD"), "비타민D", "영양제", "뼈 건강 보조"),
    )

    private val contraindications = setOf(
        IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI"),
    )

    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = contraindications
}

class HybridDrugCatalogRepository(
    private val edgeApi: PillLightEdgeApi,
    private val seeded: SeededDrugCatalogRepository = SeededDrugCatalogRepository(),
) : DrugCatalogRepository {

    private val cacheMutex = Mutex()

    @Volatile
    private var dynamicContraindications: Set<Pair<IngredientCode, IngredientCode>> = emptySet()

    @Volatile
    private var dynamicContraindicationReasons: Map<Pair<IngredientCode, IngredientCode>, String> = emptyMap()

    @Volatile
    private var dynamicDrugs: Map<ItemSeq, DrugSummary> = emptyMap()

    @Volatile
    private var enrichedByItemSeq: Map<ItemSeq, DrugSummary> = emptyMap()

    private fun <K, V> putWithLimit(
        current: Map<K, V>,
        entries: Map<K, V>,
        maxSize: Int,
    ): Map<K, V> {
        val next = LinkedHashMap<K, V>(current.size + entries.size)
        next.putAll(current)
        entries.forEach { (k, v) ->
            next.remove(k)
            next[k] = v
        }
        val iterator = next.entries.iterator()
        while (next.size > maxSize && iterator.hasNext()) {
            iterator.next()
            iterator.remove()
        }
        return next
    }

    override suspend fun getAllDrugs(): List<DrugSummary> {
        val base = seeded.getAllDrugs()
        val extra = dynamicDrugs
        if (extra.isEmpty()) return base
        val merged = LinkedHashMap<ItemSeq, DrugSummary>(base.size + extra.size)
        base.forEach { merged[it.itemSeq] = it }
        extra.values.forEach { merged[it.itemSeq] = it }
        return merged.values.toList()
    }

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
        seeded.getContraindicationPairs() + dynamicContraindications

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> =
        dynamicContraindicationReasons

    override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
        val remote = edgeApi.searchDrugs(query)
        if (remote.isNotEmpty()) {
            cacheMutex.withLock {
                dynamicDrugs = putWithLimit(
                    current = dynamicDrugs,
                    entries = remote.associateBy { it.itemSeq },
                    maxSize = MAX_DYNAMIC_DRUGS_CACHE,
                )
            }
        }
        return remote
    }

    override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
        if (!drug.isMfdsVerified) {
            return drug
        }
        cacheMutex.withLock {
            enrichedByItemSeq[drug.itemSeq]?.let { return it }
        }

        val enriched = withTimeoutOrNull(ENRICH_TIMEOUT) {
            edgeApi.enrichDrug(itemSeq = drug.itemSeq, name = drug.name)
        } ?: return drug
        val nextDrug = enriched.drug
        if (!nextDrug.isMfdsVerified) {
            return drug
        }
        if (enriched.contraindicationPairs.isNotEmpty()) {
            val validDtos = enriched.contraindicationPairs.filter { it.codeA.isNotBlank() && it.codeB.isNotBlank() }
            val pairs = validDtos.map { it.codeA to it.codeB }.toSet()
            val reasons = buildNormalizedReasons(validDtos.map { Triple(it.codeA, it.codeB, it.reason) })
            recordContraindicationPairs(pairs, reasons)
        }
        cacheMutex.withLock {
            dynamicDrugs = putWithLimit(
                current = dynamicDrugs,
                entries = mapOf(nextDrug.itemSeq to nextDrug),
                maxSize = MAX_DYNAMIC_DRUGS_CACHE,
            )
            enrichedByItemSeq = putWithLimit(
                current = enrichedByItemSeq,
                entries = mapOf(drug.itemSeq to nextDrug, nextDrug.itemSeq to nextDrug),
                maxSize = MAX_ENRICHED_CACHE,
            )
        }
        return nextDrug
    }

    override fun recordContraindicationPairs(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        if (pairs.isNotEmpty()) {
            dynamicContraindications = (dynamicContraindications + pairs).let { combined ->
                if (combined.size > MAX_CONTRAINDICATION_CACHE) {
                    combined.drop(combined.size - MAX_CONTRAINDICATION_CACHE).toSet()
                } else {
                    combined
                }
            }
        }
        if (reasons.isNotEmpty()) {
            dynamicContraindicationReasons = putWithLimit(
                current = dynamicContraindicationReasons,
                entries = reasons,
                maxSize = MAX_CONTRAINDICATION_REASON_CACHE,
            )
        }
    }

    private companion object {
        const val MAX_DYNAMIC_DRUGS_CACHE = 200
        const val MAX_ENRICHED_CACHE = 100
        const val MAX_CONTRAINDICATION_CACHE = 500
        const val MAX_CONTRAINDICATION_REASON_CACHE = 2_000
    }
}

private fun buildNormalizedReasons(
    entries: List<Triple<IngredientCode, IngredientCode, String>>,
): Map<Pair<IngredientCode, IngredientCode>, String> {
    val map = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()
    for ((rawA, rawB, rawReason) in entries) {
        val a = rawA.value.trim()
        val b = rawB.value.trim()
        val reason = rawReason.trim()
        if (a.isEmpty() || b.isEmpty() || reason.isEmpty()) continue
        val key = if (a <= b) IngredientCode(a) to IngredientCode(b) else IngredientCode(b) to IngredientCode(a)
        map[key] = reason
    }
    return map
}

class RoomMedicationRepository(
    private val dao: MedicationDao,
) : MedicationRepository {

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeTimelineChanges(): Flow<Long> =
        dao.observeTimelineVersion()

    override fun observeStreakDays(): Flow<Int> =
        dao.observeStreakDays().map { it ?: 0 }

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
        val safeTotal = totalDoses.coerceAtLeast(safeAlarms.size).coerceAtLeast(1)
        val nextAlarm = safeAlarms.firstOrNull()?.value ?: UNSCHEDULED_SORT_KEY
        val resolvedMeal = mealRelation.ifBlank { "식후 30분" }
        val newSchedules = buildPendingScheduleEntities(
            rxIds = rxIds,
            alarmEpochMinutes = safeAlarms,
            dailyCount = safeDaily,
            totalDoses = safeTotal,
            startingDoseNumber = 1,
            mealRelation = resolvedMeal,
            idPrefix = "custom",
        )
        dao.updateCardGroupAlarmScheduleAtomic(
            prescriptionIds = rxIds,
            newPendingSchedules = newSchedules,
            medications = groupMeds.map { med ->
                med.copy(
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
                val safeTotal = (safeStart - 1 + safeAlarms.size).coerceAtLeast(1)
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
                    .filter { it.totalDoses != safeTotal }
                    .map { it.copy(totalDoses = safeTotal) }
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
        val activeTarget = BagDetailTarget.ActiveGroup(cardGroupId)
        val hasActive = dao.getAll().any { activeTarget.matches(it.toDomain()) }
        val target = if (hasActive) activeTarget else BagDetailTarget.CompletedBag(PrescriptionId(cardGroupId.value))
        deleteBagTargetPermanently(target)
    }

    override suspend fun deleteBagTargetPermanently(target: BagDetailTarget) {
        val groupMeds = dao.getAll()
            .map { it to it.toDomain() }
            .filter { target.matches(it.second) }
            .map { it.first }
        if (groupMeds.isEmpty()) return
        val rxIds = groupMeds.map { it.prescriptionId.ifBlank { it.id } }.distinct()
        val medIds = groupMeds.map { it.id }
        dao.deleteCardGroupPermanentlyAtomic(
            prescriptionIds = rxIds,
            medicationIds = medIds,
        )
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
        for (rxId in prescriptionIds) {
            val sampleSchedule = normalizedMeds.first { it.effectivePrescriptionId == rxId }.scheduledOrNull
            val totalDoses = sampleSchedule?.totalDoses ?: 0
            val remainingDoses = sampleSchedule?.remainingDoses ?: 0
            val dailyCount = sampleSchedule?.dailyCount ?: 1
            val completedCount = (totalDoses - remainingDoses).coerceIn(0, safeAlarms.size)
            safeAlarms.forEachIndexed { idx, epochMin ->
                val isTaken = idx < completedCount
                schedules += DoseScheduleEntity(
                    id = "$rxId-dose-${idx + 1}",
                    prescriptionId = rxId.value,
                    doseNumber = idx + 1,
                    totalDoses = safeAlarms.size,
                    dailyCount = dailyCount,
                    mealRelation = mealRelation.ifBlank {
                        normalizedMeds.first { it.effectivePrescriptionId == rxId }.mealRelation
                    },
                    scheduledEpochMinute = epochMin.value,
                    status = if (isTaken) DoseScheduleStatus.TAKEN.name else DoseScheduleStatus.PENDING.name,
                    takenAtEpochMinute = if (isTaken) epochMin.value else null,
                )
            }
        }
        dao.upsertMedicationsWithSchedules(
            medications = normalizedMeds.map { it.toEntity() },
            schedules = schedules,
        )
    }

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

    override fun observeStoredMedicationCount(): Flow<Int> =
        dao.observeTotalMedicationCount().distinctUntilChanged()

    override fun observeStoredFolderCount(): Flow<Int> =
        dao.observeFolderCount().distinctUntilChanged()

    override suspend fun clearAllMedicationData() {
        dao.clearAllMedicationDataAtomic()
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
            val safeTotal = scheduled.totalDoses.coerceIn(1, MAX_SYNTHESIZED_DOSES)
            val safeRemaining = scheduled.remainingDoses.coerceIn(0, safeTotal)
            val completedCount = safeTotal - safeRemaining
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
                    totalDoses = safeTotal,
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
    private val edgeApi: PillLightEdgeApi,
    private val catalogRepository: DrugCatalogRepository,
    private val demoFallback: LocalDemoBagScannerRepository,
) : BagScannerRepository {

    private data class StagedCapture(
        val bytes: ByteArray,
        val mimeType: String,
    )

    @Volatile
    private var stagedCapture: StagedCapture? = null

    override fun stageCapturedBag(imageBytes: ByteArray, mimeType: String) {
        stagedCapture = StagedCapture(bytes = imageBytes, mimeType = mimeType)
    }

    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        // Consume and immediately clear staged bytes so prescription images never linger in RAM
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

        val parsed = edgeApi.parseBagImage(
            imageBytes = capture.bytes,
            mimeType = capture.mimeType,
            onStageChanged = onStageChanged,
        )

        val validDtos = parsed.contraindicationPairs.filter {
            it.codeA.value.isNotBlank() && it.codeB.value.isNotBlank()
        }
        val pairs = validDtos
            .map { IngredientCode(it.codeA.value.trim()) to IngredientCode(it.codeB.value.trim()) }
            .toSet()
        val reasons = buildNormalizedReasons(
            validDtos.map { Triple(it.codeA, it.codeB, it.reason) },
        )
        if (pairs.isNotEmpty()) {
            catalogRepository.recordContraindicationPairs(pairs, reasons)
        }

        val diagnostics = parsed.diagnostics?.let { d ->
            ScanClassificationDiagnostics(
                modelUsed = d.modelUsed,
                rawCandidateCount = d.rawCandidateCount,
                acceptedCount = d.acceptedCount,
                droppedCautionCount = d.droppedCautionCount,
                droppedUngroundedCount = d.droppedUngroundedCount,
                mfdsMatchedCount = d.mfdsMatchedCount,
                unmatchedFallbackCount = d.unmatchedFallbackCount,
                mfdsBrandMismatchBlockedCount = d.mfdsBrandMismatchBlockedCount,
                pillImageCount = d.pillImageCount,
                nonPillFormCount = d.nonPillFormCount,
                mfdsTimeoutCount = d.mfdsTimeoutCount,
                latencyMs = d.latencyMs,
            )
        } ?: run {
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
            .mapNotNull { dto ->
                ScannedDrugDosage(
                    itemSeq = dto.itemSeq,
                    dailyCount = dto.dailyCount,
                    totalDays = dto.totalDays,
                ).normalizedOrNull()
            }
            .filter { it.itemSeq in validSeqs }
            .distinctBy { it.itemSeq }
            .take(parsed.drugs.size)
            .toList()

        return ScannedPrescription(
            drugs = parsed.drugs,
            dailyCount = parsed.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT),
            totalDays = parsed.totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
            mealRelation = parsed.mealRelation.trim().take(30).ifBlank { "식후 30분" },
            diagnostics = diagnostics,
            drugDosages = drugDosages,
        )
    }

    override suspend fun reportManualCorrection(
        rawName: String,
        correctedDrug: DrugSummary,
    ) {
        if (!correctedDrug.isCatalogVerified) return
        withTimeoutOrNull(CORRECTION_REPORT_TIMEOUT) {
            edgeApi.reportOcrCorrection(
                rawName = rawName,
                matchedItemSeq = correctedDrug.itemSeq,
                matchedName = correctedDrug.name,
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

private val ENRICH_TIMEOUT: Duration = 4.seconds
private val CORRECTION_REPORT_TIMEOUT: Duration = 3.seconds
