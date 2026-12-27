package zero.friends.pilllight.feature.mybags

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DurAlert
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.friends.pilllight.domain.usecase.resolveDefaultBagTitle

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
            BagDetailIntent.NavigateBack -> sendEffect(BagDetailEffect.NavigateBack)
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
                updateState { copy(sheetState = BagDetailSheetState.EditSchedule) }
            }

            is BagDetailIntent.ApplySchedule -> applyCustomSchedule(intent.spec)

            BagDetailIntent.OpenAddDrugSearch -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                if (currentState.isCompleted || currentState.isMutating) return
                sendEffect(BagDetailEffect.OpenAddDrugSearch(activeGroup.cardGroupId))
            }

            BagDetailIntent.TakePrnDose -> {
                val rxIds = currentState.medications
                    .map { it.effectivePrescriptionId }
                    .filter { it.isNotBlank() }
                    .distinct()
                if (rxIds.isEmpty()) return
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    for (rxId in rxIds) {
                        medicationRepository.recordPrnDoseTaken(rxId, nowMin)
                    }
                    updateState { copy(feedbackBanner = "1회 복용 기록을 저장했어요") }
                }
            }

            BagDetailIntent.UnmergeGroup -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                launchMutation {
                    medicationRepository.unmergeCardGroup(activeGroup.cardGroupId)
                    sendEffect(BagDetailEffect.ShowToast("개별 카드로 분리했어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.CompleteGroup -> {
                val activeGroup = target as? BagDetailTarget.ActiveGroup ?: return
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.completeCardGroup(activeGroup.cardGroupId, nowMin)
                    syncUpcomingAlarms(nowMin)
                    sendEffect(BagDetailEffect.ShowToast("복용 완료 보관함으로 옮겼어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.RestoreCompletedBag -> {
                val completedBag = target as? BagDetailTarget.CompletedBag ?: return
                if (!currentState.isCompleted) return
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    val wasScheduled = currentState.medications.any { it.isScheduled }
                    if (!wasScheduled) {
                        medicationRepository.restoreCompletedBag(
                            prescriptionId = completedBag.prescriptionId,
                            alarmEnabled = false,
                            alarmEpochMinutes = emptyList(),
                            dailyCount = currentState.dailyCount,
                            totalDoses = 0,
                            mealRelation = "필요시 복용",
                            scheduleSpec = currentState.savedScheduleSpec ?: lastKnownScheduleSpec,
                        )
                    } else {
                        val fallbackDaily = currentState.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
                        val originalTotal = currentState.totalDoses.coerceAtLeast(0)
                        val fallbackDays = if (originalTotal > 0) {
                            ((originalTotal + fallbackDaily - 1) / fallbackDaily).coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
                        } else {
                            3
                        }
                        val restoreSpec = (currentState.savedScheduleSpec ?: lastKnownScheduleSpec)
                            ?.copy(startDayOffset = 0)
                            ?: CustomScheduleSpec(
                                startDayOffset = 0,
                                dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(fallbackDaily),
                                totalDays = fallbackDays,
                            )
                        val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                            spec = restoreSpec,
                            now = nowMin,
                            localHourMinute = clockProvider.currentHourMinute(),
                        )
                        val takenCount = medicationRepository.countTakenSchedules(completedBag.prescriptionId)
                        val (restoredAlarms, restoredTotal, startingDoseNumber) =
                            if (takenCount in 1 until originalTotal) {
                                val needed = (originalTotal - takenCount).coerceAtLeast(1)
                                val alarms = plan.alarmEpochMinutes.take(needed)
                                Triple(
                                    alarms,
                                    (takenCount + alarms.size).coerceAtLeast(originalTotal),
                                    takenCount + 1,
                                )
                            } else {
                                val alarms = plan.alarmEpochMinutes
                                Triple(alarms, alarms.size.coerceAtLeast(1), 1)
                            }
                        val resolvedMeal = currentState.mealRelation
                            .ifBlank { "식후 30분" }
                            .let { if (it == "필요시 복용") "식후 30분" else it }
                        medicationRepository.restoreCompletedBag(
                            prescriptionId = completedBag.prescriptionId,
                            alarmEnabled = true,
                            alarmEpochMinutes = restoredAlarms,
                            dailyCount = plan.dailyCount,
                            totalDoses = restoredTotal,
                            startingDoseNumber = startingDoseNumber,
                            mealRelation = resolvedMeal,
                            scheduleSpec = restoreSpec,
                        )
                    }
                    syncUpcomingAlarms(nowMin)
                    sendEffect(BagDetailEffect.ShowToast("복용 중 목록으로 되돌렸어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.OpenDeleteConfirm -> {
                if (currentState.isMutating) return
                updateState { copy(sheetState = BagDetailSheetState.ConfirmDelete) }
            }

            BagDetailIntent.ConfirmDeletePermanently -> {
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.deleteBagTargetPermanently(target)
                    syncUpcomingAlarms(nowMin)
                    updateState { copy(sheetState = BagDetailSheetState.Hidden) }
                    sendEffect(BagDetailEffect.ShowToast("약봉투 기록을 삭제했어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.DismissSheet -> {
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
                updateState { copy(isMutating = false) }
            }
        }
    }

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
                    scheduleSpec = preservedSpec,
                )
                syncUpcomingAlarms(nowMin)
                updateState { copy(feedbackBanner = "알람을 끄고 필요시 복용으로 바꿨어요") }
            } else {
                val fallbackDaily = currentState.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
                val fallbackDays = if (currentState.totalDoses > 0) {
                    (currentState.totalDoses / fallbackDaily).coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
                } else {
                    3
                }
                val restoreSpec = currentState.savedScheduleSpec
                    ?: lastKnownScheduleSpec
                    ?: CustomScheduleSpec(
                        startDayOffset = 0,
                        dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(fallbackDaily),
                        totalDays = fallbackDays,
                    )
                lastKnownScheduleSpec = restoreSpec
                val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                    spec = restoreSpec,
                    now = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                )
                val restoredMeal = currentState.mealRelation
                    .ifBlank { "식후 30분" }
                    .let { if (it == "필요시 복용") "식후 30분" else it }
                medicationRepository.updateCardGroupAlarmSchedule(
                    cardGroupId = activeGroup.cardGroupId,
                    alarmEnabled = true,
                    alarmEpochMinutes = plan.alarmEpochMinutes,
                    dailyCount = plan.dailyCount,
                    totalDoses = plan.totalDoses,
                    mealRelation = restoredMeal,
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
        launchMutation {
            lastKnownScheduleSpec = spec
            val nowMin = clockProvider.nowEpochMinutes()
            val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                spec = spec,
                now = nowMin,
                localHourMinute = clockProvider.currentHourMinute(),
            )
            val resolvedMeal = currentState.mealRelation
                .ifBlank { "식후 30분" }
                .let { if (it == "필요시 복용") "식후 30분" else it }
            medicationRepository.updateCardGroupAlarmSchedule(
                cardGroupId = activeGroup.cardGroupId,
                alarmEnabled = true,
                alarmEpochMinutes = plan.alarmEpochMinutes,
                dailyCount = plan.dailyCount,
                totalDoses = plan.totalDoses,
                mealRelation = resolvedMeal,
                scheduleSpec = spec,
            )
            syncUpcomingAlarms(nowMin)
            updateState {
                copy(
                    savedScheduleSpec = spec,
                    sheetState = BagDetailSheetState.Hidden,
                    feedbackBanner = "복용 일정을 변경했어요",
                )
            }
        }
    }

    private suspend fun syncUpcomingAlarms(nowMin: EpochMinute) {
        val scheduler = alarmScheduler ?: return
        val upcoming = medicationRepository.getUpcomingPendingAlarmMinutes(nowMin)
        scheduler.syncUnifiedSlotAlarms(upcoming)
    }

    private suspend fun rebuildState(
        allMeds: List<ActiveMedication>,
        folders: List<BagFolder>,
    ) {
        val groupMeds = allMeds.filter { target.matches(it) }
        if (groupMeds.isEmpty()) {
            updateState { copy(isLoaded = true, folders = folders, medications = emptyList()) }
            return
        }
        val validFolderIds = folders.map { it.id }.toSet()
        val first = groupMeds.first()
        val byRx = groupMeds.groupBy { it.effectivePrescriptionId }
        val distinctRxIds = byRx.keys.toList()
        val isCompleted = target is BagDetailTarget.CompletedBag || groupMeds.all { it.isCompleted }
        val isMerged = !isCompleted && distinctRxIds.size >= 2
        val scheduledMed = groupMeds.firstOrNull { it.isScheduled }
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

        val resolvedSpec: CustomScheduleSpec? = when {
            persistedSpec != null -> persistedSpec
            alarmEnabled -> {
                val pendingAlarms = medicationRepository.getPendingAlarmMinutesForPrescriptions(distinctRxIds)
                DoseScheduleCalculator.inferSpecFromPendingAlarms(
                    pendingAlarms = pendingAlarms,
                    fallbackDailyCount = dailyCount,
                    fallbackTotalDoses = totalDoses,
                    now = nowMin,
                    localHourMinute = localHm,
                )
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
        val lastTakenAt = groupMeds.mapNotNull { it.lastTakenAt }.maxOrNull()
        val lastTakenLabel = lastTakenAt?.let {
            DoseScheduleCalculator.formatTakenTimeLabel(it, nowMin, localHm)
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
                mealRelation = mealRelation,
                alarmTimesSummary = timesSummary,
                savedScheduleSpec = resolvedSpec,
                todayEpochDay = todayEpochDay,
                lastTakenLabel = lastTakenLabel,
                primaryPrescriptionId = first.effectivePrescriptionId,
                isLoaded = true,
            )
        }
    }

    private companion object {
        const val MAX_TITLE_LENGTH = 30
    }
}
