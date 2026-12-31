package zero.pilllight.feature.mybags

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase
import zero.pilllight.domain.usecase.resolveDefaultBagTitle

class BagDetailViewModel(
    private val target: BagDetailTarget,
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val durDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<BagDetailUiState, BagDetailIntent, BagDetailEffect>(
    initialState = BagDetailUiState(target = target),
) {
    constructor(
        cardGroupId: CardGroupId,
        medicationRepository: MedicationRepository,
        evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
        clockProvider: ClockProvider,
        alarmScheduler: AlarmScheduler? = null,
        durDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(
        target = BagDetailTarget.ActiveGroup(cardGroupId),
        medicationRepository = medicationRepository,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        clockProvider = clockProvider,
        alarmScheduler = alarmScheduler,
        durDispatcher = durDispatcher,
    )

    private var lastKnownScheduleSpec: CustomScheduleSpec? = null
    private var pendingEmptyAfterMutation: Boolean = false
    private var isNavigatingBack: Boolean = false

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeFolders(),
            ) { meds, folders -> meds to folders }
                .collectLatest { (meds, folders) ->
                    rebuildState(meds, folders)
                }
        }
    }

    override fun onIntent(intent: BagDetailIntent) {
        when (intent) {
            BagDetailIntent.NavigateBack -> {
                if (!currentState.isMutating) {
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }
            BagDetailIntent.DismissFeedbackBanner -> updateState { copy(feedbackBanner = null) }

            BagDetailIntent.OpenRenameSheet -> {
                if (currentState.isMutating) return
                updateState { copy(sheetState = BagDetailSheetState.RenameTitle(input = title)) }
            }

            is BagDetailIntent.UpdateRenameInput -> {
                val clipped = intent.text.replace('\n', ' ').replace('\r', ' ').take(MAX_TITLE_LENGTH)
                updateState {
                    val sheet = sheetState as? BagDetailSheetState.RenameTitle ?: return@updateState this
                    copy(sheetState = sheet.copy(input = clipped))
                }
            }

            BagDetailIntent.SubmitRename -> {
                val sheet = currentState.sheetState as? BagDetailSheetState.RenameTitle ?: return
                val trimmed = sheet.input.trim().take(MAX_TITLE_LENGTH)
                if (trimmed.isEmpty()) return
                launchMutation {
                    medicationRepository.renameBagTarget(target, trimmed)
                    updateState {
                        copy(
                            title = trimmed,
                            sheetState = BagDetailSheetState.Hidden,
                            feedbackBanner = "이름을 바꿨어요",
                        )
                    }
                }
            }

            BagDetailIntent.OpenFolderSheet -> {
                if (currentState.isMutating || currentState.isCompleted) return
                updateState { copy(sheetState = BagDetailSheetState.SelectFolder) }
            }

            is BagDetailIntent.AssignFolder -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                launchMutation {
                    medicationRepository.assignCardGroupFolder(activeGroup.cardGroupId, intent.folderId)
                    val targetName = currentState.folders.firstOrNull { it.id == intent.folderId }?.name
                    val msg = if (targetName != null) "'$targetName' 폴더로 옮겼어요" else "폴더에서 빼서 '전체'로 옮겼어요"
                    updateState {
                        copy(
                            sheetState = BagDetailSheetState.Hidden,
                            feedbackBanner = msg,
                        )
                    }
                }
            }

            is BagDetailIntent.ToggleAlarm -> toggleAlarm(intent.enabled)

            BagDetailIntent.OpenScheduleSheet -> {
                if (currentState.isMutating || currentState.isCompleted) return
                val nowMin = clockProvider.nowEpochMinutes()
                val localHm = clockProvider.currentHourMinute()
                val todayDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, localHm)
                val initialSpec = resolveRestoreScheduleSpec(resetStartOffset = !currentState.alarmEnabled)
                updateState {
                    copy(
                        sheetState = BagDetailSheetState.EditSchedule(initialSpec),
                        todayEpochDay = todayDay,
                        currentMinuteOfDay = localHm.first * 60 + localHm.second,
                    )
                }
            }

            is BagDetailIntent.ApplySchedule -> applyCustomSchedule(intent.spec)

            BagDetailIntent.OpenAddDrugSearch -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                if (currentState.isCompleted || currentState.isMutating) return
                sendEffect(BagDetailEffect.OpenAddDrugSearch(activeGroup.cardGroupId))
            }

            BagDetailIntent.UnmergeGroup -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                launchMutation {
                    medicationRepository.unmergeCardGroup(activeGroup.cardGroupId)
                    isNavigatingBack = true
                    sendEffect(BagDetailEffect.ShowToast("개별 카드로 분리했어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.CompleteGroup -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    withContext(NonCancellable) {
                        medicationRepository.completeCardGroup(activeGroup.cardGroupId, nowMin)
                        syncUpcomingAlarms(nowMin)
                    }
                    isNavigatingBack = true
                    sendEffect(BagDetailEffect.ShowToast("복용 완료 보관함으로 옮겼어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.RestoreCompletedBag -> restoreCompletedBag()

            BagDetailIntent.OpenDeleteConfirm -> {
                if (currentState.isMutating) return
                updateState { copy(sheetState = BagDetailSheetState.ConfirmDelete(isCompleted = isCompleted)) }
            }

            BagDetailIntent.ConfirmDeletePermanently -> {
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    withContext(NonCancellable) {
                        medicationRepository.deleteBagTargetPermanently(target)
                        syncUpcomingAlarms(nowMin)
                    }
                    isNavigatingBack = true
                    updateState { copy(sheetState = BagDetailSheetState.Hidden) }
                    sendEffect(BagDetailEffect.ShowToast("약봉투 기록을 삭제했어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            is BagDetailIntent.OpenRemoveDrugConfirm -> {
                if (currentState.isCompleted || currentState.isMutating || target !is BagDetailTarget.ActiveGroup) return
                val med = currentState.medications.firstOrNull { it.id == intent.medicationId } ?: return
                updateState {
                    copy(
                        sheetState = buildConfirmRemoveDrugSheet(
                            med = med,
                            groupMeds = medications,
                            hasAlarm = alarmEnabled,
                        ),
                    )
                }
            }

            BagDetailIntent.ConfirmRemoveDrug -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                if (currentState.isCompleted) return
                val sheet = currentState.sheetState as? BagDetailSheetState.ConfirmRemoveDrug ?: return
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    val outcome = withContext(NonCancellable) {
                        val result = medicationRepository.removeDrugFromCardGroup(
                            cardGroupId = activeGroup.cardGroupId,
                            medicationId = sheet.medicationId,
                        )
                        val needsAlarmSync = result is RemoveDrugFromBagOutcome.BagDeleted ||
                            (result is RemoveDrugFromBagOutcome.Removed && result.prescriptionEmptied)
                        if (needsAlarmSync) {
                            syncUpcomingAlarms(nowMin)
                        }
                        result
                    }
                    when (outcome) {
                        is RemoveDrugFromBagOutcome.Removed -> {
                            if (outcome.unmergedRemainingBag) {
                                isNavigatingBack = true
                                updateState { copy(sheetState = BagDetailSheetState.Hidden) }
                                sendEffect(
                                    BagDetailEffect.ShowToast(
                                        "'${sheet.drugName}'을(를) 삭제하고 남은 약봉투를 원래 위치로 분리했어요",
                                    ),
                                )
                                sendEffect(BagDetailEffect.NavigateBack)
                            } else {
                                updateState {
                                    copy(
                                        sheetState = BagDetailSheetState.Hidden,
                                        feedbackBanner = "'${sheet.drugName}'을(를) 약봉투에서 삭제했어요",
                                    )
                                }
                            }
                        }

                        RemoveDrugFromBagOutcome.BagDeleted -> {
                            isNavigatingBack = true
                            updateState { copy(sheetState = BagDetailSheetState.Hidden) }
                            sendEffect(BagDetailEffect.ShowToast("약봉투 기록을 삭제했어요"))
                            sendEffect(BagDetailEffect.NavigateBack)
                        }

                        RemoveDrugFromBagOutcome.NotFound -> {
                            updateState {
                                copy(
                                    sheetState = BagDetailSheetState.Hidden,
                                    feedbackBanner = "이미 삭제되었거나 변경된 약이에요",
                                )
                            }
                        }
                    }
                }
            }

            BagDetailIntent.DismissSheet -> {
                if (currentState.isMutating) return
                updateState { copy(sheetState = BagDetailSheetState.Hidden) }
            }
        }
    }

    private fun launchMutation(block: suspend () -> Unit) {
        if (currentState.isMutating) return
        updateState { copy(isMutating = true) }
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (pendingEmptyAfterMutation && !isNavigatingBack) {
                    pendingEmptyAfterMutation = false
                    updateState {
                        copy(
                            isMutating = false,
                            medications = emptyList(),
                            sheetState = BagDetailSheetState.Hidden,
                        )
                    }
                } else {
                    updateState { copy(isMutating = false) }
                }
            }
        }
    }

    private fun restoreCompletedBag() {
        val completedBag = target as? BagDetailTarget.CompletedBag ?: return
        if (!currentState.isCompleted) return
        launchMutation {
            val nowMin = clockProvider.nowEpochMinutes()
            val wasScheduled = currentState.medications.any { it.isScheduled }
            val schedule = if (!wasScheduled) {
                RestoreBagSchedule.AsNeeded(
                    mealRelation = "필요시 복용",
                    scheduleSpec = currentState.savedScheduleSpec ?: lastKnownScheduleSpec,
                )
            } else {
                val restoreSpec = resolveRestoreScheduleSpec(resetStartOffset = true)
                val lastTakenAt = currentState.medications.mapNotNull { it.lastTakenAt }.maxOrNull()
                val earliestSafeMinute = lastTakenAt?.let {
                    it + DoseScheduleCalculator.minIntervalFor(restoreSpec.dailyCount)
                } ?: nowMin
                val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                    spec = restoreSpec,
                    now = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                    earliestAllowed = earliestSafeMinute,
                )
                val takenCount = medicationRepository.countTakenSchedules(completedBag.prescriptionId)
                val originalTotal = currentState.totalDoses.coerceAtLeast(0)
                val (restoredAlarms, restoredTotal, startingDoseNumber) = when {
                    restoreSpec.isUnlimited -> Triple(plan.alarmEpochMinutes, 0, takenCount + 1)
                    takenCount in 1 until originalTotal -> {
                        val needed = (originalTotal - takenCount).coerceAtLeast(1)
                        val alarms = plan.alarmEpochMinutes.take(needed)
                        Triple(alarms, takenCount + alarms.size, takenCount + 1)
                    }
                    takenCount >= originalTotal && takenCount > 0 -> {
                        val alarms = plan.alarmEpochMinutes
                        Triple(alarms, takenCount + alarms.size, takenCount + 1)
                    }
                    else -> {
                        val alarms = plan.alarmEpochMinutes
                        Triple(alarms, alarms.size.coerceAtLeast(1), 1)
                    }
                }
                RestoreBagSchedule.Scheduled(
                    alarmEpochMinutes = restoredAlarms,
                    dailyCount = plan.dailyCount,
                    totalDoses = restoredTotal,
                    startingDoseNumber = startingDoseNumber,
                    mealRelation = resolveScheduledMealRelation(),
                    scheduleSpec = restoreSpec,
                )
            }
            withContext(NonCancellable) {
                medicationRepository.restoreCompletedBag(completedBag.prescriptionId, schedule)
                syncUpcomingAlarms(nowMin)
            }
            isNavigatingBack = true
            sendEffect(BagDetailEffect.ShowToast("복용 중 목록으로 되돌렸어요"))
            sendEffect(BagDetailEffect.NavigateBack)
        }
    }

    private fun resolveRestoreScheduleSpec(resetStartOffset: Boolean): CustomScheduleSpec {
        val existing = currentState.savedScheduleSpec ?: lastKnownScheduleSpec
        if (existing != null) {
            return if (resetStartOffset) existing.copy(startDayOffset = 0) else existing
        }
        val isUnlimitedFallback = currentState.isUnlimited || currentState.medications.any { it.isUnlimitedSchedule }
        val fallbackDaily = currentState.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val fallbackDays = if (!isUnlimitedFallback && currentState.totalDoses > 0) {
            ((currentState.totalDoses + fallbackDaily - 1) / fallbackDaily)
                .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
        } else {
            3
        }
        return CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(fallbackDaily),
            totalDays = fallbackDays,
            duration = if (isUnlimitedFallback) ScheduleDuration.Unlimited else ScheduleDuration.FixedDays(fallbackDays),
        )
    }

    private fun resolveScheduledMealRelation(): String =
        currentState.mealRelation
            .ifBlank { "식후 30분" }
            .let { if (it == "필요시 복용") "식후 30분" else it }

    private fun toggleAlarm(enabled: Boolean) {
        val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
        if (currentState.isCompleted) return
        launchMutation {
            val nowMin = clockProvider.nowEpochMinutes()
            if (!enabled) {
                val preservedSpec = currentState.savedScheduleSpec ?: lastKnownScheduleSpec
                if (preservedSpec != null) {
                    lastKnownScheduleSpec = preservedSpec
                }
                medicationRepository.updateCardGroupAlarmSchedule(
                    cardGroupId = activeGroup.cardGroupId,
                    alarmEnabled = false,
                    alarmEpochMinutes = emptyList(),
                    dailyCount = currentState.dailyCount,
                    totalDoses = currentState.totalDoses,
                    mealRelation = "필요시 복용",
                    scheduleSpec = if (currentState.isMerged) null else preservedSpec,
                )
                syncUpcomingAlarms(nowMin)
                updateState { copy(feedbackBanner = "알람을 껐어요") }
            } else {
                val restoreSpec = resolveRestoreScheduleSpec(resetStartOffset = true)
                lastKnownScheduleSpec = restoreSpec
                val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                    spec = restoreSpec,
                    now = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                )
                medicationRepository.updateCardGroupAlarmSchedule(
                    cardGroupId = activeGroup.cardGroupId,
                    alarmEnabled = true,
                    alarmEpochMinutes = plan.alarmEpochMinutes,
                    dailyCount = plan.dailyCount,
                    totalDoses = if (restoreSpec.isUnlimited) 0 else plan.totalDoses,
                    mealRelation = resolveScheduledMealRelation(),
                    scheduleSpec = restoreSpec,
                )
                syncUpcomingAlarms(nowMin)
                updateState { copy(feedbackBanner = "알람을 다시 켰어요") }
            }
        }
    }

    private fun applyCustomSchedule(spec: CustomScheduleSpec) {
        val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
        if (currentState.isCompleted) return
        val wasAlarmEnabled = currentState.alarmEnabled
        launchMutation {
            lastKnownScheduleSpec = spec
            val nowMin = clockProvider.nowEpochMinutes()
            val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                spec = spec,
                now = nowMin,
                localHourMinute = clockProvider.currentHourMinute(),
            )
            medicationRepository.updateCardGroupAlarmSchedule(
                cardGroupId = activeGroup.cardGroupId,
                alarmEnabled = true,
                alarmEpochMinutes = plan.alarmEpochMinutes,
                dailyCount = plan.dailyCount,
                totalDoses = if (spec.isUnlimited) 0 else plan.totalDoses,
                mealRelation = resolveScheduledMealRelation(),
                scheduleSpec = spec,
            )
            syncUpcomingAlarms(nowMin)
            updateState {
                copy(
                    savedScheduleSpec = spec,
                    sheetState = BagDetailSheetState.Hidden,
                    feedbackBanner = if (wasAlarmEnabled) {
                        "복용 일정을 변경했어요"
                    } else {
                        "복용 일정을 설정하고 알람을 켰어요"
                    },
                )
            }
        }
    }

    private suspend fun syncUpcomingAlarms(nowMin: EpochMinute) {
        val scheduler = alarmScheduler ?: return
        ResyncUpcomingAlarmsUseCase(medicationRepository, scheduler)(
            now = nowMin,
            localHourMinute = clockProvider.currentHourMinute(),
        )
    }

    private suspend fun rebuildState(
        allMeds: List<ActiveMedication>,
        folders: List<BagFolder>,
    ) {
        val groupMeds = allMeds.filter { target.matches(it) }
        if (groupMeds.isEmpty()) {
            if (currentState.isMutating || isNavigatingBack) {
                pendingEmptyAfterMutation = true
                updateState { copy(isLoaded = true, folders = folders) }
            } else {
                pendingEmptyAfterMutation = false
                updateState {
                    copy(
                        isLoaded = true,
                        folders = folders,
                        medications = emptyList(),
                        sheetState = BagDetailSheetState.Hidden,
                    )
                }
            }
            return
        }
        pendingEmptyAfterMutation = false
        val validFolderIds = folders.map { it.id }.toSet()
        val first = groupMeds.first()
        val byRx = groupMeds.groupBy { it.effectivePrescriptionId }
        val distinctRxIds = byRx.keys.toList()
        val isCompleted = target is BagDetailTarget.CompletedBag || groupMeds.all { it.isCompleted }
        val isMerged = !isCompleted && distinctRxIds.size >= 2
        val scheduledMed = groupMeds.firstOrNull { it.isScheduled }
        val hasUnlimitedMed = groupMeds.any { it.isScheduled && it.isUnlimitedSchedule }
        val persistedSpec = if (isMerged) {
            val perRxSpecs = byRx.values.map { rxMeds -> rxMeds.firstNotNullOfOrNull { it.customScheduleSpec } }
            if (perRxSpecs.all { it != null } && perRxSpecs.distinct().size == 1) perRxSpecs.first() else null
        } else {
            groupMeds.firstNotNullOfOrNull { it.customScheduleSpec }
        }
        val alarmEnabled = !isCompleted && scheduledMed != null
        val dailyCount = scheduledMed?.scheduledOrNull?.dailyCount
            ?: persistedSpec?.dailyCount
            ?: lastKnownScheduleSpec?.dailyCount
            ?: 3
        val remainingDoses = scheduledMed?.scheduledOrNull?.remainingDoses ?: 0
        val totalDoses = scheduledMed?.scheduledOrNull?.totalDoses
            ?: persistedSpec?.totalDoses
            ?: lastKnownScheduleSpec?.totalDoses
            ?: 0
        val mealRelation = scheduledMed?.mealRelation?.ifBlank { "식후 30분" } ?: first.mealRelation
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val todayEpochDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, localHm)
        val currentMinuteOfDay = localHm.first * 60 + localHm.second

        val resolvedSpec: CustomScheduleSpec? = when {
            persistedSpec != null && alarmEnabled -> {
                val pendingAlarms = medicationRepository.getPendingAlarmMinutesForPrescriptions(distinctRxIds)
                val liveOffset = DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                    pendingAlarms = pendingAlarms,
                    now = nowMin,
                    localHourMinute = localHm,
                )
                persistedSpec.copy(startDayOffset = liveOffset)
            }
            persistedSpec != null -> persistedSpec.copy(startDayOffset = 0)
            alarmEnabled -> {
                val pendingAlarms = medicationRepository.getPendingAlarmMinutesForPrescriptions(distinctRxIds)
                val inferred = DoseScheduleCalculator.inferSpecFromPendingAlarms(
                    pendingAlarms = pendingAlarms,
                    fallbackDailyCount = dailyCount,
                    fallbackTotalDoses = totalDoses,
                    now = nowMin,
                    localHourMinute = localHm,
                )
                if (hasUnlimitedMed) inferred.copy(duration = ScheduleDuration.Unlimited) else inferred
            }
            else -> lastKnownScheduleSpec
        }
        if (resolvedSpec != null) {
            lastKnownScheduleSpec = resolvedSpec
        }

        val timesSummary = if (alarmEnabled && resolvedSpec != null) {
            DoseScheduleCalculator.formatSpecWithTimesSummary(resolvedSpec)
        } else {
            ""
        }
        val title = if (isMerged) {
            byRx.values.map(::resolveDefaultBagTitle).distinct().joinToString(" + ")
        } else {
            resolveDefaultBagTitle(groupMeds)
        }

        val durAlerts: List<DurAlert> = if (isCompleted) {
            emptyList()
        } else {
            val activeGroupId = (target as? BagDetailTarget.ActiveGroup)?.cardGroupId ?: first.effectiveCardGroupId
            withContext(durDispatcher) {
                val otherActiveDrugs = allMeds
                    .filter { !it.isCompleted && it.effectiveCardGroupId != activeGroupId }
                    .map { it.drug }
                evaluateDurSignalUseCase(
                    newDrugs = groupMeds.map { it.drug },
                    existingDrugs = otherActiveDrugs,
                ).alerts
            }
        }

        updateState {
            val nextSheetState = when (val currentSheet = sheetState) {
                is BagDetailSheetState.ConfirmRemoveDrug -> {
                    val stillPresent = groupMeds.firstOrNull { it.id == currentSheet.medicationId }
                    if (stillPresent == null || isCompleted) {
                        BagDetailSheetState.Hidden
                    } else {
                        buildConfirmRemoveDrugSheet(
                            med = stillPresent,
                            groupMeds = groupMeds,
                            hasAlarm = alarmEnabled,
                        )
                    }
                }
                is BagDetailSheetState.EditSchedule,
                BagDetailSheetState.SelectFolder,
                -> if (isCompleted) BagDetailSheetState.Hidden else currentSheet
                else -> currentSheet
            }
            copy(
                title = title,
                medications = groupMeds,
                folders = folders,
                currentFolderId = first.folderId?.takeIf { it in validFolderIds },
                durAlerts = durAlerts,
                isCompleted = isCompleted,
                isMerged = isMerged,
                alarmEnabled = alarmEnabled,
                dailyCount = dailyCount,
                remainingDoses = remainingDoses,
                totalDoses = totalDoses,
                isUnlimited = alarmEnabled && (hasUnlimitedMed || resolvedSpec?.isUnlimited == true),
                mealRelation = mealRelation,
                alarmTimesSummary = timesSummary,
                savedScheduleSpec = resolvedSpec,
                todayEpochDay = todayEpochDay,
                currentMinuteOfDay = currentMinuteOfDay,
                primaryPrescriptionId = first.effectivePrescriptionId,
                sheetState = nextSheetState,
                isLoaded = true,
            )
        }
    }

    private fun buildConfirmRemoveDrugSheet(
        med: ActiveMedication,
        groupMeds: List<ActiveMedication>,
        hasAlarm: Boolean,
    ): BagDetailSheetState.ConfirmRemoveDrug {
        val isLastDrugInBag = groupMeds.size <= 1
        val distinctRxCount = groupMeds.map { it.effectivePrescriptionId }.distinct().size
        val emptiesSubPrescription = !isLastDrugInBag &&
            groupMeds.count { it.effectivePrescriptionId == med.effectivePrescriptionId } <= 1
        val willUnmergeRemainingBag = emptiesSubPrescription && distinctRxCount == 2
        return BagDetailSheetState.ConfirmRemoveDrug(
            medicationId = med.id,
            drugName = med.drug.name,
            isLastDrugInBag = isLastDrugInBag,
            emptiesSubPrescription = emptiesSubPrescription,
            willUnmergeRemainingBag = willUnmergeRemainingBag,
            hasAlarm = hasAlarm,
        )
    }

    private companion object {
        const val MAX_TITLE_LENGTH = 30
    }
}
