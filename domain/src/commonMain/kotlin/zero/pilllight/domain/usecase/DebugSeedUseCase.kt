package zero.pilllight.domain.usecase

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DebugSeedPreset
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository

class DebugSeedUseCase(
    private val medicationRepository: MedicationRepository,
    private val drugCatalogRepository: DrugCatalogRepository,
    private val alarmScheduler: AlarmScheduler,
    private val resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase,
) {
    suspend fun ensurePendingSlotForAlarmTest(now: EpochMinute): EpochMinute {
        val existingPending = medicationRepository.getFirstPendingSlotMinute()
        if (existingPending != null) {
            val slot = medicationRepository.loadTimelineSlotAt(existingPending)
            if (slot != null && !slot.isAllTaken) {
                return existingPending
            }
        }
        val catalog = drugCatalogRepository.getAllDrugs()
        val sampleDrugs = catalog.take(2).ifEmpty { fallbackAlarmTestDrugs() }
        val targetMinute = EpochMinute(now.value + 1L)
        val rxId = PrescriptionId("debug-alarm-test-${now.value}")
        val groupId = CardGroupId(rxId.value)
        val medications = sampleDrugs.mapIndexed { index, drug ->
            ActiveMedication(
                id = MedicationId("${rxId.value}-$index"),
                drug = drug,
                schedule = DosageSchedule.Scheduled(
                    dailyCount = 1,
                    remainingDoses = 1,
                    totalDoses = 1,
                    nextAlarmAt = targetMinute,
                ),
                syncedAt = now,
                prescriptionId = rxId,
                mealRelation = "식후 30분",
                bagTitle = "알람 테스트 약봉투",
                cardGroupId = groupId,
            )
        }
        medicationRepository.registerPrescriptionSchedule(
            medications = medications,
            alarmEpochMinutes = listOf(targetMinute),
            mealRelation = "식후 30분",
        )
        return targetMinute
    }

    suspend fun seedPreset(
        preset: DebugSeedPreset,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String = when (preset) {
        DebugSeedPreset.BASIC_DAILY -> seedBasicDaily(now, localHourMinute)
        DebugSeedPreset.DUR_CONFLICT -> seedDurConflict(now, localHourMinute)
        DebugSeedPreset.THIRTY_DAY_HISTORY -> seedThirtyDayHistory(now, localHourMinute)
    }

    suspend fun clearAllAndCancelAlarms() {
        medicationRepository.clearAllMedicationData()
        alarmScheduler.cancelAllAlarmsAndNotifications()
        alarmScheduler.syncUnifiedSlotAlarms(emptyList())
    }

    private suspend fun seedBasicDaily(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        clearAllAndCancelAlarms()
        val catalog = drugCatalogRepository.getAllDrugs()
        val tylenol = findOrFallback(catalog, "202100001", FALLBACK_TYLENOL)
        val rebamipide = findOrFallback(catalog, "202100005", FALLBACK_REBAMIPIDE)
        val loxoprofen = findOrFallback(catalog, "202100004", FALLBACK_LOXOPROFEN)
        val omega3 = findOrFallback(catalog, "202100009", FALLBACK_OMEGA3)

        val todayMidnight = EpochMinute(now.value - (localHourMinute.first * 60L + localHourMinute.second))
        val morningSlot = todayMidnight + 8.hours
        val lunchSlot = todayMidnight + 12.hours + 30.minutes
        val dinnerSlot = todayMidnight + 18.hours + 30.minutes
        val upcomingDebugSlot = now + 60.minutes
        val pastSlot = minOf(morningSlot, now - 90.minutes)
        val coldAlarmMinutes = buildList {
            add(pastSlot)
            add(lunchSlot)
            add(dinnerSlot)
            add(upcomingDebugSlot)
            for (dayOffset in 1..2) {
                val base = todayMidnight + (dayOffset * MINUTES_PER_DAY)
                add(base + 8.hours)
                add(base + 12.hours + 30.minutes)
                add(base + 18.hours + 30.minutes)
            }
        }.distinct().sorted()

        val coldRxId = PrescriptionId("debug-basic-cold-${now.value}")
        val coldGroupId = CardGroupId(coldRxId.value)
        val coldNextAlarm = coldAlarmMinutes.firstOrNull { it > now } ?: upcomingDebugSlot
        val coldMeds = listOf(tylenol, rebamipide).mapIndexed { index, drug ->
            ActiveMedication(
                id = MedicationId("${coldRxId.value}-$index"),
                drug = drug,
                schedule = DosageSchedule.Scheduled(
                    dailyCount = 3,
                    remainingDoses = coldAlarmMinutes.size,
                    totalDoses = coldAlarmMinutes.size,
                    nextAlarmAt = coldNextAlarm,
                ),
                syncedAt = now,
                prescriptionId = coldRxId,
                mealRelation = "식후 30분",
                bagTitle = "감기 처방약",
                cardGroupId = coldGroupId,
            )
        }
        medicationRepository.registerPrescriptionSchedule(
            medications = coldMeds,
            alarmEpochMinutes = coldAlarmMinutes,
            mealRelation = "식후 30분",
        )
        // Mark the past slot as taken so home timeline shows taken + upcoming + overdue mix.
        medicationRepository.takeTimelineSlot(
            scheduledAt = pastSlot,
            takenAt = pastSlot + 10.minutes,
        )

        val nightRxId = PrescriptionId("debug-basic-night-${now.value}")
        val nightGroupId = CardGroupId(nightRxId.value)
        val nightAlarmMinutes = (0..4).map { dayOffset ->
            todayMidnight + (dayOffset * MINUTES_PER_DAY) + 20.hours
        }
        val nightNextAlarm = nightAlarmMinutes.firstOrNull { it > now } ?: (now + 120.minutes)
        medicationRepository.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("${nightRxId.value}-0"),
                    drug = loxoprofen,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = 1,
                        remainingDoses = nightAlarmMinutes.size,
                        totalDoses = nightAlarmMinutes.size,
                        nextAlarmAt = nightNextAlarm,
                    ),
                    syncedAt = now,
                    prescriptionId = nightRxId,
                    mealRelation = "저녁 식후",
                    bagTitle = "저녁 소염제",
                    cardGroupId = nightGroupId,
                ),
            ),
            alarmEpochMinutes = nightAlarmMinutes,
            mealRelation = "저녁 식후",
        )

        val prnRxId = PrescriptionId("debug-basic-omega3-${now.value}")
        val prnGroupId = CardGroupId(prnRxId.value)
        medicationRepository.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("${prnRxId.value}-0"),
                drug = omega3,
                schedule = DosageSchedule.AsNeeded,
                syncedAt = now,
                prescriptionId = prnRxId,
                mealRelation = "필요시 복용",
                bagTitle = "오메가3",
                cardGroupId = prnGroupId,
            ),
        )

        medicationRepository.createFolder(
            name = "처방약",
            assignCardGroupIds = listOf(coldGroupId, nightGroupId),
            now = now,
        )
        medicationRepository.createFolder(
            name = "영양제",
            assignCardGroupIds = listOf(prnGroupId),
            now = now,
        )

        resyncUpcomingAlarmsUseCase(
            now = EpochMinute(now.value + 1L),
            localHourMinute = localHourMinute,
            refillNow = now,
        )
        return "기본 복약 세트를 주입했어요 (약봉투 2 · PRN 1 · 폴더 2)"
    }

    private suspend fun seedDurConflict(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        val catalog = drugCatalogRepository.getAllDrugs()
        val aspirin = findOrFallback(catalog, "202100007", FALLBACK_ASPIRIN)
        val tylenol = findOrFallback(catalog, "202100001", FALLBACK_TYLENOL)
        val slot1 = now + 120.minutes
        val slot2 = now + 600.minutes
        val rxId = PrescriptionId("debug-dur-conflict-${now.value}")
        val groupId = CardGroupId(rxId.value)
        val meds = listOf(aspirin, tylenol).mapIndexed { index, drug ->
            ActiveMedication(
                id = MedicationId("${rxId.value}-$index"),
                drug = drug,
                schedule = DosageSchedule.Scheduled(
                    dailyCount = 2,
                    remainingDoses = 2,
                    totalDoses = 2,
                    nextAlarmAt = slot1,
                ),
                syncedAt = now,
                prescriptionId = rxId,
                mealRelation = "식후 30분",
                bagTitle = "기존 복용약 (DUR 테스트)",
                cardGroupId = groupId,
            )
        }
        medicationRepository.registerPrescriptionSchedule(
            medications = meds,
            alarmEpochMinutes = listOf(slot1, slot2),
            mealRelation = "식후 30분",
        )
        resyncUpcomingAlarmsUseCase(
            now = EpochMinute(now.value + 1L),
            localHourMinute = localHourMinute,
            refillNow = now,
        )
        return "아스피린·타이레놀 등록 완료 (이부프로펜=빨강, 코대원=노랑)"
    }

    private suspend fun seedThirtyDayHistory(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        clearAllAndCancelAlarms()
        val catalog = drugCatalogRepository.getAllDrugs()
        val tylenol = findOrFallback(catalog, "202100001", FALLBACK_TYLENOL)
        val rebamipide = findOrFallback(catalog, "202100005", FALLBACK_REBAMIPIDE)
        val todayMidnight = EpochMinute(now.value - (localHourMinute.first * 60L + localHourMinute.second))

        // 24 slots across the last 29 days..today (skip every 5th day to show missed dots).
        val historySlots = (29 downTo 0)
            .filter { dayAgo -> dayAgo == 0 || dayAgo % 5 != 0 }
            .take(24)
            .map { dayAgo -> todayMidnight - (dayAgo * MINUTES_PER_DAY) + 9.hours }
            .distinct()
            .sorted()

        val historyRxId = PrescriptionId("debug-history-${now.value}")
        val historyGroupId = CardGroupId(historyRxId.value)
        val nextAlarm = historySlots.firstOrNull { it > now } ?: (now + 180.minutes)
        medicationRepository.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("${historyRxId.value}-0"),
                    drug = tylenol,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = 1,
                        remainingDoses = historySlots.size,
                        totalDoses = historySlots.size,
                        nextAlarmAt = nextAlarm,
                    ),
                    syncedAt = now - (29L * MINUTES_PER_DAY),
                    prescriptionId = historyRxId,
                    mealRelation = "아침 식후",
                    bagTitle = "30일 복약 기록",
                    cardGroupId = historyGroupId,
                ),
            ),
            alarmEpochMinutes = historySlots,
            mealRelation = "아침 식후",
        )
        historySlots
            .filter { it < todayMidnight }
            .take(23)
            .forEach { slot ->
                medicationRepository.takeTimelineSlot(
                    scheduledAt = slot,
                    takenAt = slot + 10.minutes,
                )
            }

        val completedRxId = PrescriptionId("debug-completed-${now.value}")
        val completedGroupId = CardGroupId(completedRxId.value)
        val completedSlot = todayMidnight - (10L * MINUTES_PER_DAY) + 12.hours
        medicationRepository.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("${completedRxId.value}-0"),
                    drug = rebamipide,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = 1,
                        remainingDoses = 1,
                        totalDoses = 1,
                        nextAlarmAt = completedSlot,
                    ),
                    syncedAt = completedSlot,
                    prescriptionId = completedRxId,
                    mealRelation = "식후 30분",
                    bagTitle = "지난 감기약",
                    cardGroupId = completedGroupId,
                ),
            ),
            alarmEpochMinutes = listOf(completedSlot),
            mealRelation = "식후 30분",
        )
        medicationRepository.completeCardGroup(
            cardGroupId = completedGroupId,
            completedAt = EpochMinute(now.value - (5L * MINUTES_PER_DAY)),
        )

        resyncUpcomingAlarmsUseCase(
            now = EpochMinute(now.value + 1L),
            localHourMinute = localHourMinute,
            refillNow = now,
        )
        return "30일 캘린더 이력을 주입했어요 (완료 약봉투 1개 포함)"
    }

    private fun findOrFallback(
        catalog: List<DrugSummary>,
        itemSeq: String,
        fallback: DrugSummary,
    ): DrugSummary = catalog.firstOrNull { it.itemSeq.value == itemSeq } ?: fallback

    private fun fallbackAlarmTestDrugs(): List<DrugSummary> = listOf(
        FALLBACK_TYLENOL,
        FALLBACK_REBAMIPIDE,
    )

    private companion object {
        const val MINUTES_PER_DAY = 1_440L

        val FALLBACK_TYLENOL = DrugSummary(
            itemSeq = ItemSeq("202100001"),
            name = "타이레놀정 500mg",
            ingredientCode = IngredientCode("INGR_ACET"),
            ingredientName = "아세트아미노펜",
            efficacyGroup = "해열진통",
            oneLineEfficacy = "두통·발열 완화",
            cautionTag = "술 피하기",
        )
        val FALLBACK_REBAMIPIDE = DrugSummary(
            itemSeq = ItemSeq("202100005"),
            name = "레바미피드정 100mg",
            ingredientCode = IngredientCode("INGR_REBA"),
            ingredientName = "레바미피드",
            efficacyGroup = "위장보호",
            oneLineEfficacy = "위 점막 보호",
            cautionTag = "식후 30분",
        )
        val FALLBACK_LOXOPROFEN = DrugSummary(
            itemSeq = ItemSeq("202100004"),
            name = "록소프로펜나트륨정 60mg",
            ingredientCode = IngredientCode("INGR_LOXO"),
            ingredientName = "록소프로펜",
            efficacyGroup = "소염진통",
            oneLineEfficacy = "소염·진통 완화",
            cautionTag = "술 피하기",
        )
        val FALLBACK_ASPIRIN = DrugSummary(
            itemSeq = ItemSeq("202100007"),
            name = "아스피린프로텍트정 100mg",
            ingredientCode = IngredientCode("INGR_ASPI"),
            ingredientName = "아스피린",
            efficacyGroup = "항혈전",
            oneLineEfficacy = "혈전 생성 예방",
            cautionTag = "출혈 주의",
        )
        val FALLBACK_OMEGA3 = DrugSummary(
            itemSeq = ItemSeq("202100009"),
            name = "오메가3",
            ingredientCode = IngredientCode("INGR_OMEGA3"),
            ingredientName = "오메가3",
            efficacyGroup = "영양제",
            oneLineEfficacy = "혈행 개선 보조",
        )
    }
}
