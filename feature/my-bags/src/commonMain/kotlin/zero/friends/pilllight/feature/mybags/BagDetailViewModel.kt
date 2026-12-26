package zero.friends.pilllight.feature.mybags

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DurAlert
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase

class BagDetailViewModel(
    private val cardGroupId: CardGroupId,
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val durDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<BagDetailUiState, BagDetailIntent, BagDetailEffect>(
    initialState = BagDetailUiState(cardGroupId = cardGroupId),
) {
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
                updateState { copy(sheetState = BagDetailSheetState.RenameTitle(input = title)) }
            }

            is BagDetailIntent.UpdateRenameInput -> {
                val clipped = intent.text.take(MAX_TITLE_LENGTH)
                updateState {
                    val sheet = sheetState as? BagDetailSheetState.RenameTitle ?: return@updateState this
                    copy(sheetState = sheet.copy(input = clipped))
                }
            }

            BagDetailIntent.SubmitRename -> {
                val sheet = currentState.sheetState as? BagDetailSheetState.RenameTitle ?: return
                val trimmed = sheet.input.trim().take(MAX_TITLE_LENGTH)
                if (trimmed.isEmpty()) return
                viewModelScope.launch {
                    medicationRepository.renameCardGroup(cardGroupId, trimmed)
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
                updateState { copy(sheetState = BagDetailSheetState.SelectFolder) }
            }

            is BagDetailIntent.AssignFolder -> {
                viewModelScope.launch {
                    medicationRepository.assignCardGroupFolder(cardGroupId, intent.folderId)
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
                updateState { copy(sheetState = BagDetailSheetState.EditSchedule) }
            }

            is BagDetailIntent.ApplySchedule -> applyCustomSchedule(intent.spec)

            BagDetailIntent.TakePrnDose -> {
                val rxId = currentState.primaryPrescriptionId
                if (rxId.isBlank()) return
                viewModelScope.launch {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.recordPrnDoseTaken(rxId, nowMin)
                    updateState { copy(feedbackBanner = "1회 복용 기록을 저장했어요") }
                }
            }

            BagDetailIntent.UnmergeGroup -> {
                viewModelScope.launch {
                    medicationRepository.unmergeCardGroup(cardGroupId)
                    sendEffect(BagDetailEffect.ShowToast("개별 카드로 분리했어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.CompleteGroup -> {
                viewModelScope.launch {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.completeCardGroup(cardGroupId, nowMin)
                    syncUpcomingAlarms(nowMin)
                    sendEffect(BagDetailEffect.ShowToast("복용 완료 보관함으로 옮겼어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.OpenDeleteConfirm -> {
                updateState { copy(sheetState = BagDetailSheetState.ConfirmDelete) }
            }

            BagDetailIntent.ConfirmDeletePermanently -> {
                viewModelScope.launch {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.deleteCardGroupPermanently(cardGroupId)
                    syncUpcomingAlarms(nowMin)
                    sendEffect(BagDetailEffect.ShowToast("약봉투 기록을 삭제했어요"))
                    sendEffect(BagDetailEffect.NavigateBack)
                }
            }

            BagDetailIntent.DismissSheet -> {
                updateState { copy(sheetState = BagDetailSheetState.Hidden) }
            }
        }
    }

    private fun toggleAlarm(enabled: Boolean) {
        if (currentState.isCompleted) return
        viewModelScope.launch {
            val nowMin = clockProvider.nowEpochMinutes()
            if (!enabled) {
                medicationRepository.updateCardGroupAlarmSchedule(
                    cardGroupId = cardGroupId,
                    alarmEnabled = false,
                    alarmEpochMinutes = emptyList(),
                    dailyCount = currentState.dailyCount,
                    totalDoses = 0,
                    mealRelation = "필요시 복용",
                )
                syncUpcomingAlarms(nowMin)
                updateState { copy(feedbackBanner = "알람을 끄고 필요시 복용으로 바꿨어요") }
            } else {
                val safeDaily = currentState.dailyCount.coerceIn(1, 3)
                val defaultTimes = defaultTimesForDaily(safeDaily)
                val totalDays = (currentState.totalDoses / safeDaily).coerceIn(1, 90)
                val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                    spec = CustomScheduleSpec(
                        startDayOffset = 0,
                        dailyTimesMinuteOfDay = defaultTimes,
                        totalDays = totalDays,
                    ),
                    now = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                )
                medicationRepository.updateCardGroupAlarmSchedule(
                    cardGroupId = cardGroupId,
                    alarmEnabled = true,
                    alarmEpochMinutes = plan.alarmEpochMinutes,
                    dailyCount = plan.dailyCount,
                    totalDoses = plan.totalDoses,
                    mealRelation = "식후 30분",
                )
                syncUpcomingAlarms(nowMin)
                updateState { copy(feedbackBanner = "알람을 다시 켰어요") }
            }
        }
    }

    private fun applyCustomSchedule(spec: CustomScheduleSpec) {
        if (currentState.isCompleted) return
        viewModelScope.launch {
            val nowMin = clockProvider.nowEpochMinutes()
            val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
                spec = spec,
                now = nowMin,
                localHourMinute = clockProvider.currentHourMinute(),
            )
            medicationRepository.updateCardGroupAlarmSchedule(
                cardGroupId = cardGroupId,
                alarmEnabled = true,
                alarmEpochMinutes = plan.alarmEpochMinutes,
                dailyCount = plan.dailyCount,
                totalDoses = plan.totalDoses,
                mealRelation = currentState.mealRelation.ifBlank { "식후 30분" }
                    .let { if (it == "필요시 복용") "식후 30분" else it },
            )
            syncUpcomingAlarms(nowMin)
            updateState {
                copy(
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
        val groupMeds = allMeds.filter { it.effectiveCardGroupId == cardGroupId }
        if (groupMeds.isEmpty()) {
            updateState { copy(isLoaded = true, folders = folders, medications = emptyList()) }
            return
        }
        val validFolderIds = folders.map { it.id }.toSet()
        val first = groupMeds.first()
        val distinctRxIds = groupMeds.map { it.effectivePrescriptionId }.distinct()
        val isMerged = distinctRxIds.size >= 2
        val isCompleted = groupMeds.all { it.isCompleted }
        val scheduledMed = groupMeds.firstOrNull { it.isScheduled }
        val alarmEnabled = !isCompleted && scheduledMed != null
        val dailyCount = scheduledMed?.scheduledOrNull?.dailyCount ?: first.scheduledOrNull?.dailyCount ?: 3
        val remainingDoses = scheduledMed?.scheduledOrNull?.remainingDoses ?: 0
        val totalDoses = scheduledMed?.scheduledOrNull?.totalDoses ?: 0
        val mealRelation = scheduledMed?.mealRelation?.ifBlank { "식후 30분" } ?: first.mealRelation
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val localOffset = DoseScheduleCalculator.computeLocalUtcOffsetMinutes(nowMin, localHm)
        val todayEpochDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, localHm)

        val pendingAlarms = if (alarmEnabled) {
            medicationRepository.getPendingAlarmMinutesForPrescriptions(distinctRxIds)
        } else {
            emptyList()
        }
        val customTimes = if (alarmEnabled && pendingAlarms.isNotEmpty()) {
            pendingAlarms
                .map { epochMin ->
                    val localEpoch = (epochMin + localOffset).value
                    (((localEpoch % 1440L) + 1440L) % 1440L).toInt()
                }
                .distinct()
                .sorted()
                .take(dailyCount.coerceIn(1, 3))
        } else {
            emptyList()
        }
        val startDayOffset = if (alarmEnabled && pendingAlarms.isNotEmpty()) {
            val firstLocalDay = (pendingAlarms.first() + localOffset).value.floorDiv(1440L)
            (firstLocalDay - todayEpochDay).toInt().coerceIn(0, 60)
        } else {
            0
        }
        val displayTimes = customTimes.ifEmpty { defaultTimesForDaily(dailyCount) }
        val timesSummary = if (alarmEnabled) {
            val timesText = displayTimes
                .joinToString(" · ") { DoseScheduleCalculator.formatMinuteOfDayKorean(it) }
            "하루 ${dailyCount}번 ($timesText)"
        } else {
            ""
        }
        val lastTakenAt = groupMeds.mapNotNull { it.lastTakenAt }.maxOrNull()
        val lastTakenLabel = lastTakenAt?.let {
            DoseScheduleCalculator.formatTakenTimeLabel(it, nowMin, localHm)
        }
        val title = first.bagTitle.trim().ifBlank {
            if (groupMeds.size == 1) first.drug.name else "${first.drug.efficacyGroup.ifBlank { "처방" }} 약봉투"
        }

        val durAlerts: List<DurAlert> = if (isCompleted) {
            emptyList()
        } else {
            withContext(durDispatcher) {
                val otherActiveDrugs = allMeds
                    .filter { !it.isCompleted && it.effectiveCardGroupId != cardGroupId }
                    .map { it.drug }
                if (otherActiveDrugs.isEmpty()) {
                    emptyList()
                } else {
                    evaluateDurSignalUseCase(
                        newDrugs = groupMeds.map { it.drug },
                        existingDrugs = otherActiveDrugs,
                    ).alerts
                }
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
                customDailyTimesMinuteOfDay = customTimes,
                startDayOffset = startDayOffset,
                todayEpochDay = todayEpochDay,
                lastTakenLabel = lastTakenLabel,
                primaryPrescriptionId = first.effectivePrescriptionId,
                isLoaded = true,
            )
        }
    }

    private fun defaultTimesForDaily(dailyCount: Int): List<Int> = when (dailyCount.coerceIn(1, 3)) {
        1 -> listOf(8 * 60)
        2 -> listOf(8 * 60, 18 * 60 + 30)
        else -> listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30)
    }

    private companion object {
        const val MAX_TITLE_LENGTH = 30
    }
}
