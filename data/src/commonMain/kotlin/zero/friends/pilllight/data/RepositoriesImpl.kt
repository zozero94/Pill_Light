package zero.friends.pilllight.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ScanClassificationDiagnostics
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.model.TakeDoseOutcome
import zero.friends.pilllight.data.remote.BagScanException
import zero.friends.pilllight.data.remote.PillLightEdgeApi
import zero.friends.pilllight.data.source.dao.MedicationDao
import zero.friends.pilllight.data.source.entity.DoseScheduleEntity
import zero.friends.pilllight.data.source.entity.toEntity
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import kotlin.concurrent.Volatile

class SeededDrugCatalogRepository : DrugCatalogRepository {
    private val drugs = listOf(
        DrugSummary("202100001", "타이레놀정 500mg", "INGR_ACET", "아세트아미노펜", "해열진통", "두통·발열 완화", "술 피하기"),
        DrugSummary("202100002", "타이레놀8시간이알서방정", "INGR_ACET", "아세트아미노펜", "해열진통", "8시간 지속 통증 완화", "쪼개 먹기 금지", isExtendedRelease = true),
        DrugSummary("202100003", "어린이타이레놀현탁액", "INGR_ACET", "아세트아미노펜", "해열진통", "어린이 해열·진통 시럽", "정량 계량"),
        DrugSummary("202100004", "록소프로펜나트륨정 60mg", "INGR_LOXO", "록소프로펜", "소염진통", "소염·진통 완화", "술 피하기"),
        DrugSummary("202100005", "레바미피드정 100mg", "INGR_REBA", "레바미피드", "위장보호", "위 점막 보호", "식후 30분"),
        DrugSummary("202100006", "이부프로펜정 400mg", "INGR_IBUP", "이부프로펜", "소염진통", "염증·통증 완화", "식후 복용"),
        DrugSummary("202100007", "아스피린프로텍트정 100mg", "INGR_ASPI", "아스피린", "항혈전", "혈전 생성 예방", "출혈 주의"),
        DrugSummary("202100008", "코대원정", "INGR_ACET", "아세트아미노펜", "감기·진해", "기침·가래·발열 완화", "졸음 주의"),
        DrugSummary("202100009", "오메가3", "INGR_OMEGA3", "오메가3", "영양제", "혈행 개선 보조"),
        DrugSummary("202100010", "비타민D", "INGR_VITD", "비타민D", "영양제", "뼈 건강 보조"),
    )

    private val contraindications = setOf(
        "INGR_IBUP" to "INGR_ASPI",
    )

    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = contraindications
}

class HybridDrugCatalogRepository(
    private val edgeApi: PillLightEdgeApi,
    private val seeded: SeededDrugCatalogRepository = SeededDrugCatalogRepository(),
) : DrugCatalogRepository {

    @Volatile
    private var dynamicContraindications: Set<Pair<String, String>> = emptySet()

    @Volatile
    private var dynamicDrugs: Map<String, DrugSummary> = emptyMap()

    override suspend fun getAllDrugs(): List<DrugSummary> {
        val base = seeded.getAllDrugs()
        val extra = dynamicDrugs
        if (extra.isEmpty()) return base
        val merged = LinkedHashMap<String, DrugSummary>(base.size + extra.size)
        base.forEach { merged[it.itemSeq] = it }
        extra.values.forEach { merged[it.itemSeq] = it }
        return merged.values.toList()
    }

    override suspend fun getContraindicationPairs(): Set<Pair<String, String>> =
        seeded.getContraindicationPairs() + dynamicContraindications

    override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
        val remote = edgeApi.searchDrugs(query)
        if (remote.isNotEmpty()) {
            val updated = LinkedHashMap(dynamicDrugs)
            remote.forEach { updated[it.itemSeq] = it }
            dynamicDrugs = updated
        }
        return remote
    }

    override fun recordContraindicationPairs(pairs: Set<Pair<String, String>>) {
        if (pairs.isEmpty()) return
        dynamicContraindications = dynamicContraindications + pairs
    }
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

    override suspend fun getActiveMedications(): List<ActiveMedication> =
        dao.getAll().map { it.toDomain() }

    override suspend fun addMedications(medications: List<ActiveMedication>) {
        if (medications.isEmpty()) return
        dao.upsertAll(medications.map { it.toEntity() })
        val synthesized = synthesizeSchedulesFromMedications(medications)
        if (synthesized.isNotEmpty()) {
            dao.upsertSchedules(synthesized.map { it.toEntity() })
        }
    }

    override suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<Long>,
        mealRelation: String,
    ) {
        if (medications.isEmpty()) return
        val normalizedMeds = medications.map { med ->
            med.copy(
                prescriptionId = med.effectivePrescriptionId,
                mealRelation = mealRelation.ifBlank { med.mealRelation },
            )
        }
        dao.upsertAll(normalizedMeds.map { it.toEntity() })

        val prescriptionIds = normalizedMeds.map { it.effectivePrescriptionId }.distinct()
        val schedules = mutableListOf<DoseScheduleEntity>()
        val safeAlarms = alarmEpochMinutes.ifEmpty {
            listOf(normalizedMeds.first().nextAlarmEpochMinute)
        }
        for (rxId in prescriptionIds) {
            val sample = normalizedMeds.first { it.effectivePrescriptionId == rxId }
            val completedCount = (sample.totalDoses - sample.remainingDoses).coerceIn(0, safeAlarms.size)
            safeAlarms.forEachIndexed { idx, epochMin ->
                val isTaken = idx < completedCount
                schedules += DoseScheduleEntity(
                    id = "$rxId-dose-${idx + 1}",
                    prescriptionId = rxId,
                    doseNumber = idx + 1,
                    totalDoses = safeAlarms.size,
                    dailyCount = sample.dailyCount,
                    mealRelation = mealRelation.ifBlank { sample.mealRelation },
                    scheduledEpochMinute = epochMin,
                    status = if (isTaken) DoseScheduleStatus.TAKEN.name else DoseScheduleStatus.PENDING.name,
                    takenAtEpochMinute = if (isTaken) epochMin else null,
                )
            }
        }
        if (schedules.isNotEmpty()) {
            dao.upsertSchedules(schedules)
        }
    }

    override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow {
        val safePageSize = pageSize.coerceAtLeast(1)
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

    override suspend fun loadOlderTimelinePage(beforeEpochMinute: Long, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceAtLeast(1)
        val probe = dao.queryDistinctSlotMinutesBefore(beforeEpochMinute, safeLimit + 1)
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

    override suspend fun loadNewerTimelinePage(afterEpochMinute: Long, limit: Int): DoseTimelineWindow {
        val safeLimit = limit.coerceAtLeast(1)
        val probe = dao.queryDistinctSlotMinutesAfter(afterEpochMinute, safeLimit + 1)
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
        scheduledEpochMinute: Long,
        takenAtEpochMinute: Long,
    ): TakeDoseOutcome {
        val pendingAtSlot = dao.getPendingSchedulesAt(scheduledEpochMinute)
        if (pendingAtSlot.isEmpty()) {
            return TakeDoseOutcome(
                shiftedAlarm = false,
                adjustedNextEpochMinute = null,
                affectedPrescriptionIds = emptyList(),
            )
        }

        val takenUpdates = pendingAtSlot.map { row ->
            row.copy(
                status = DoseScheduleStatus.TAKEN.name,
                takenAtEpochMinute = takenAtEpochMinute,
            )
        }
        dao.upsertSchedules(takenUpdates)

        val affectedRxIds = pendingAtSlot.map { it.prescriptionId }.distinct()
        val medsByRx = dao.getMedicationsForPrescriptions(affectedRxIds)
            .groupBy { it.prescriptionId.ifBlank { it.id } }

        var anyShifted = false
        var earliestAdjustedNext: Long? = null

        for (rxId in affectedRxIds) {
            val nextPending = dao.findNextPendingSchedule(rxId)
            var nextAlarmMinute = nextPending?.scheduledEpochMinute ?: scheduledEpochMinute
            if (nextPending != null) {
                val adjusted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                    takenAtEpochMinute = takenAtEpochMinute,
                    scheduledNextEpochMinute = nextPending.scheduledEpochMinute,
                    dailyCount = nextPending.dailyCount,
                )
                if (adjusted > nextPending.scheduledEpochMinute) {
                    anyShifted = true
                    nextAlarmMinute = adjusted
                    dao.updateSchedule(nextPending.copy(scheduledEpochMinute = adjusted))
                    earliestAdjustedNext = earliestAdjustedNext?.let { minOf(it, adjusted) } ?: adjusted
                }
            }

            val rxMeds = medsByRx[rxId].orEmpty()
            for (med in rxMeds) {
                dao.update(
                    med.copy(
                        remainingDoses = (med.remainingDoses - 1).coerceAtLeast(0),
                        nextAlarmEpochMinute = nextAlarmMinute,
                    ),
                )
            }
        }

        return TakeDoseOutcome(
            shiftedAlarm = anyShifted,
            adjustedNextEpochMinute = earliestAdjustedNext,
            affectedPrescriptionIds = affectedRxIds,
        )
    }

    override suspend fun updateMedication(medication: ActiveMedication) {
        dao.update(medication.toEntity())
    }

    override suspend fun getStreakDays(): Int =
        dao.getStreakDays() ?: 0

    override suspend fun incrementStreakDays(): Int =
        dao.incrementAndGetStreak()

    private suspend fun hydrateSlots(slotMinutes: List<Long>): List<DoseTimelineSlot> {
        if (slotMinutes.isEmpty()) return emptyList()
        val schedules = dao.getSchedulesForSlotMinutes(slotMinutes).map { it.toDomain() }
        if (schedules.isEmpty()) return emptyList()

        val rxIds = schedules.map { it.prescriptionId }.distinct()
        val medsByRx = dao.getMedicationsForPrescriptions(rxIds)
            .map { it.toDomain() }
            .groupBy { it.effectivePrescriptionId }

        val schedulesByMinute = schedules.groupBy { it.scheduledEpochMinute }
        return slotMinutes.mapNotNull { minute ->
            val slotSchedules = schedulesByMinute[minute].orEmpty()
            if (slotSchedules.isEmpty()) return@mapNotNull null
            val seenDrugKeys = HashSet<String>()
            val drugs = mutableListOf<DrugSummary>()
            for (schedule in slotSchedules) {
                for (med in medsByRx[schedule.prescriptionId].orEmpty()) {
                    val key = "${med.drug.itemSeq}|${med.drug.name}"
                    if (seenDrugKeys.add(key)) {
                        drugs += med.drug
                    }
                }
            }
            DoseTimelineSlot(
                scheduledEpochMinute = minute,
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
            val safeTotal = sample.totalDoses.coerceAtLeast(1)
            val safeRemaining = sample.remainingDoses.coerceIn(0, safeTotal)
            val completedCount = safeTotal - safeRemaining
            val intervalMinutes = when {
                sample.dailyCount >= 3 -> 360L
                sample.dailyCount == 2 -> 630L
                else -> 1440L
            }
            for (i in 0 until safeTotal) {
                val offsetFromPivot = (i - completedCount).toLong()
                val slotMinute = sample.nextAlarmEpochMinute + offsetFromPivot * intervalMinutes
                val isTaken = i < completedCount
                result += DoseScheduleRecord(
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
        return result
    }
}

class LocalDemoBagScannerRepository(
    private val catalog: DrugCatalogRepository,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(): ScannedPrescription {
        val all = catalog.getAllDrugs()
        val picked = all.filter { it.itemSeq == "202100004" || it.itemSeq == "202100005" }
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

    override suspend fun scanLatestCapturedBag(): ScannedPrescription {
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
            return demoFallback.scanLatestCapturedBag()
        }

        val parsed = edgeApi.parseBagImage(
            imageBytes = capture.bytes,
            mimeType = capture.mimeType,
        )

        val pairs = parsed.contraindicationPairs
            .mapNotNull { dto ->
                val a = dto.codeA.trim()
                val b = dto.codeB.trim()
                if (a.isNotEmpty() && b.isNotEmpty()) a to b else null
            }
            .toSet()
        if (pairs.isNotEmpty()) {
            catalogRepository.recordContraindicationPairs(pairs)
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
                latencyMs = d.latencyMs,
            )
        } ?: run {
            val mfdsMatched = parsed.drugs.count { it.isMfdsVerified }
            ScanClassificationDiagnostics(
                acceptedCount = parsed.drugs.size,
                mfdsMatchedCount = mfdsMatched,
                unmatchedFallbackCount = parsed.drugs.size - mfdsMatched,
            )
        }

        return ScannedPrescription(
            drugs = parsed.drugs,
            dailyCount = parsed.dailyCount.coerceIn(1, 4),
            totalDays = parsed.totalDays.coerceIn(1, 90),
            mealRelation = parsed.mealRelation.ifBlank { "식후 30분" },
            diagnostics = diagnostics,
        )
    }

    private fun isNoOpPreviewMarker(bytes: ByteArray): Boolean =
        bytes.size == 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() &&
            bytes[3] == 0xD9.toByte()
}

class NoOpAlarmScheduler : AlarmScheduler {
    override suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan) = Unit
    override suspend fun rescheduleNextAlarm(medicationId: String, newEpochMinute: Long) = Unit
}
