package zero.pilllight.feature.home

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.domain.usecase.CalendarStatsCalculator
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.formatCombinedBagTitle

internal class HomeDoseCardBuilder(
    private val clockProvider: ClockProvider,
    private val calendarDispatcher: CoroutineDispatcher,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase?,
) {
    private var lastDurCacheKey: List<String>? = null
    private var lastDurBannerValue: HomeDurBannerUi? = null

    suspend fun computeHomeDurBanner(medications: List<ActiveMedication>): HomeDurBannerUi? {
        val evaluator = evaluateDurSignalUseCase ?: return null
        val activeMeds = medications.filter { !it.isCompleted }
        if (activeMeds.size < 2) {
            lastDurCacheKey = null
            lastDurBannerValue = null
            return null
        }
        val cacheKey = activeMeds.map { med ->
            "${med.effectiveCardGroupId.value}|${med.drug.itemSeq.value}|${med.drug.ingredientCode.value}|${med.drug.ingredientName}|${med.drug.efficacyGroup}"
        }.sorted()
        if (cacheKey == lastDurCacheKey) return lastDurBannerValue

        val computed = withContext(calendarDispatcher) {
            val grouped = activeMeds
                .groupBy(ActiveMedication::effectiveCardGroupId)
                .mapValues { (_, meds) -> meds.map(ActiveMedication::drug) }
            val summary = evaluator.evaluateActiveGroups(grouped)
            val topGroupId = summary.topAlertGroupId ?: return@withContext null
            val topAlert = summary.topAlert ?: return@withContext null
            val target = BagDetailTarget.ActiveGroup(topGroupId)
            val title = when {
                topAlert.severity == DurSignal.DANGER -> "함께 드시면 안 되는 약이 있어요"
                topAlert.type == DurAlertType.EFFICACY_DUPLICATE -> "같은 계열 약이 겹쳐요"
                else -> "성분이 겹치는 약이 있어요"
            }
            HomeDurBannerUi(
                severity = topAlert.severity,
                title = title,
                targetBag = target,
            )
        }
        lastDurCacheKey = cacheKey
        lastDurBannerValue = computed
        return computed
    }

    fun mergeSlotsChronologically(
        first: List<DoseTimelineSlot>,
        second: List<DoseTimelineSlot>,
    ): List<DoseTimelineSlot> {
        val byMinute = LinkedHashMap<EpochMinute, DoseTimelineSlot>(first.size + second.size)
        first.forEach { byMinute[it.scheduledAt] = it }
        second.forEach { byMinute[it.scheduledAt] = it }
        return byMinute.values.sortedBy { it.scheduledAt }
    }

    fun resolveDefaultCardIndex(cards: List<HomeDoseCard>, todayEpochDay: EpochDay): Int {
        if (cards.isEmpty()) return 0
        val activeTodayIdx = cards.indexOfFirst {
            it.localEpochDay == todayEpochDay && it.status == DoseCardStatus.ACTIVE
        }
        if (activeTodayIdx >= 0) return activeTodayIdx

        val activeIdx = cards.indexOfFirst { it.status == DoseCardStatus.ACTIVE }
        if (activeIdx >= 0) {
            val activeDay = cards[activeIdx].localEpochDay
            if (activeDay != null && activeDay > todayEpochDay) {
                val lastTodayIdx = cards.indexOfLast { it.localEpochDay == todayEpochDay }
                if (lastTodayIdx >= 0) return lastTodayIdx
            }
            return activeIdx
        }

        val lastTodayIdx = cards.indexOfLast { it.localEpochDay == todayEpochDay }
        return if (lastTodayIdx >= 0) lastTodayIdx else cards.lastIndex
    }

    fun buildCardsFromSlots(
        slots: List<DoseTimelineSlot>,
        activeMedications: List<ActiveMedication>,
        globalFirstPendingMinute: EpochMinute?,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): List<HomeDoseCard> {
        if (slots.isEmpty()) return emptyList()
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val medsByRx = activeMedications.groupBy { it.effectivePrescriptionId }
        val sortedActiveMeds = activeMedications.sortedBy { it.isCompleted }
        val effectiveFirstPending = globalFirstPendingMinute
            ?: slots.firstOrNull { !it.isAllTaken }?.scheduledAt

        return slots.mapIndexed { idx, slot ->
            val status = when {
                slot.isAllTaken -> DoseCardStatus.PAST
                effectiveFirstPending != null && slot.scheduledAt == effectiveFirstPending -> DoseCardStatus.ACTIVE
                else -> DoseCardStatus.UPCOMING
            }
            val pendingSchedules = slot.schedules.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleSchedules = if (pendingSchedules.isNotEmpty()) pendingSchedules else slot.schedules
            val primarySchedule = visibleSchedules.first()
            val distinctRxIds = visibleSchedules.map { it.prescriptionId }.distinct()
            val distinctRxCount = distinctRxIds.size
            val isUnlimitedSlot = primarySchedule.totalDoses <= 0
            val totalDoses = if (isUnlimitedSlot) 0 else primarySchedule.totalDoses.coerceAtLeast(1)
            val remainingAtSlot = when {
                slot.isAllTaken -> 0
                isUnlimitedSlot -> 1
                else -> (totalDoses - primarySchedule.doseNumber + 1).coerceAtLeast(1)
            }
            val doseLabel = if (isUnlimitedSlot) {
                "${primarySchedule.doseNumber}회차"
            } else {
                "${primarySchedule.doseNumber}/${totalDoses}회"
            }
            val slotTimeLabel = DoseScheduleCalculator.formatSlotScheduleLabel(
                slotAt = slot.scheduledAt,
                now = nowMin,
                localHourMinute = localHm,
            )
            val mealRelation = primarySchedule.mealRelation.ifBlank { "식후 30분" }

            val title = when (status) {
                DoseCardStatus.PAST -> {
                    if (effectiveFirstPending == null && idx == slots.lastIndex) {
                        "모든 약 복용 완료 ✓"
                    } else {
                        "이전 약 복용 완료 ✓"
                    }
                }
                DoseCardStatus.ACTIVE -> "다음 약 복용 예정"
                DoseCardStatus.UPCOMING -> "다음 예정 약"
            }

            val subtitle = when (status) {
                DoseCardStatus.PAST -> {
                    val takenMin = slot.latestTakenAt ?: slot.scheduledAt
                    val takenLabel = DoseScheduleCalculator.formatTakenTimeLabel(takenMin, nowMin, localHm)
                    if (distinctRxCount > 1) {
                        "$takenLabel · 총 ${slot.drugs.size}종"
                    } else {
                        "$takenLabel · $doseLabel"
                    }
                }
                DoseCardStatus.ACTIVE, DoseCardStatus.UPCOMING -> {
                    if (distinctRxCount > 1) {
                        "$slotTimeLabel · $mealRelation · 총 ${slot.drugs.size}종"
                    } else {
                        "$slotTimeLabel · $mealRelation · $doseLabel"
                    }
                }
            }

            val ctaLabel = when (status) {
                DoseCardStatus.PAST -> "복용 완료 ✓"
                DoseCardStatus.ACTIVE -> if (distinctRxCount > 1) {
                    "이번 약 ${slot.drugs.size}종 모두 먹었어요 ✓"
                } else {
                    "방금 먹었어요 ✓"
                }
                DoseCardStatus.UPCOMING -> "다음 복용 시간에 알림이 울려요"
            }

            val orderedDrugs = orderSlotDrugsAcrossPrescriptions(
                slot = slot,
                prescriptionOrder = distinctRxIds,
                activeMedications = sortedActiveMeds,
                medsByRx = medsByRx,
            )
            val cardDetailTarget = orderedDrugs.firstNotNullOfOrNull { it.bagDetailTarget }
                ?: distinctRxIds.firstNotNullOfOrNull { rxId ->
                    medsByRx[rxId]?.firstOrNull()?.let(::resolveMedicationDetailTarget)
                }
            val formattedBagTitle = formatCombinedBagTitle(
                prescriptionIds = distinctRxIds,
                medsByPrescription = medsByRx,
            )
            val bagGroups = buildDoseBagGroups(
                slot = slot,
                prescriptionOrder = distinctRxIds,
                medsByRx = medsByRx,
            )

            HomeDoseCard(
                id = DoseCardId("slot-${slot.scheduledAt}"),
                status = status,
                title = title,
                subtitle = subtitle,
                drugs = orderedDrugs,
                ctaLabel = ctaLabel,
                remainingDoses = remainingAtSlot,
                totalDoses = totalDoses,
                scheduledAt = slot.scheduledAt,
                bagDetailTarget = cardDetailTarget,
                bagTitle = formattedBagTitle,
                localEpochDay = CalendarStatsCalculator.epochDayForSlot(
                    slotAt = slot.scheduledAt,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                ),
                bagGroups = bagGroups,
            )
        }
    }
}
