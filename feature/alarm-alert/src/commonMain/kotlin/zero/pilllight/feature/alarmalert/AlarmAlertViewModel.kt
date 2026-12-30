package zero.pilllight.feature.alarmalert

import androidx.lifecycle.viewModelScope
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.AlarmAlertLaunch
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.SnoozeAlarmSlotUseCase

class AlarmAlertViewModel(
    initialLaunch: AlarmAlertLaunch,
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val completeAlarmSlotUseCase: CompleteAlarmSlotUseCase,
    private val snoozeAlarmSlotUseCase: SnoozeAlarmSlotUseCase,
    private val clockProvider: ClockProvider,
    private val completionCloseDelay: Duration = DEFAULT_COMPLETION_CLOSE_DELAY,
    private val snoozeCloseDelay: Duration = DEFAULT_SNOOZE_CLOSE_DELAY,
) : MviViewModel<AlarmAlertUiState, AlarmAlertIntent, AlarmAlertEffect>(
    AlarmAlertUiState(
        scheduledAt = initialLaunch.scheduledAt,
        formattedTime = DoseScheduleCalculator.formatSlotScheduleLabel(
            slotAt = initialLaunch.scheduledAt,
            now = clockProvider.nowEpochMinutes(),
            localHourMinute = clockProvider.currentHourMinute(),
        ),
        isSnoozeTrigger = initialLaunch.isSnoozeTrigger,
        isLockedDevice = initialLaunch.isLockedDevice,
    ),
) {
    private var activeScheduledAt: EpochMinute = initialLaunch.scheduledAt
    private var activeIsLockedDevice: Boolean = initialLaunch.isLockedDevice
    private var loadJob: Job? = null
    private var loadSeq: Long = 0L
    private var isClosing: Boolean = false

    constructor(
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
        isLockedDevice: Boolean,
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
        completeAlarmSlotUseCase: CompleteAlarmSlotUseCase,
        snoozeAlarmSlotUseCase: SnoozeAlarmSlotUseCase,
        clockProvider: ClockProvider,
        completionCloseDelay: Duration = DEFAULT_COMPLETION_CLOSE_DELAY,
        snoozeCloseDelay: Duration = DEFAULT_SNOOZE_CLOSE_DELAY,
    ) : this(
        initialLaunch = AlarmAlertLaunch(
            scheduledAt = scheduledAt,
            isSnoozeTrigger = isSnoozeTrigger,
            isLockedDevice = isLockedDevice,
        ),
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
        completeAlarmSlotUseCase = completeAlarmSlotUseCase,
        snoozeAlarmSlotUseCase = snoozeAlarmSlotUseCase,
        clockProvider = clockProvider,
        completionCloseDelay = completionCloseDelay,
        snoozeCloseDelay = snoozeCloseDelay,
    )

    init {
        startLoad(initialLaunch)
        viewModelScope.launch {
            medicationRepository.observeTimelineChanges()
                .drop(1)
                .collect {
                    if (isClosing) return@collect
                    val currentPhase = currentState.phase
                    if (currentPhase is AlarmAlertPhase.Submitting ||
                        currentPhase is AlarmAlertPhase.Completed ||
                        currentPhase is AlarmAlertPhase.Snoozed ||
                        currentPhase is AlarmAlertPhase.AlreadyTaken
                    ) {
                        return@collect
                    }
                    val targetSlot = activeScheduledAt
                    val slot = medicationRepository.loadTimelineSlotAt(targetSlot)
                    if (targetSlot == activeScheduledAt && (slot == null || slot.isAllTaken)) {
                        finishAsAlreadyTaken()
                    }
                }
        }
    }

    fun rebind(launch: AlarmAlertLaunch) {
        if (launch.scheduledAt == activeScheduledAt &&
            launch.isSnoozeTrigger == currentState.isSnoozeTrigger &&
            launch.isLockedDevice == activeIsLockedDevice &&
            currentState.phase !is AlarmAlertPhase.Error
        ) {
            return
        }
        startLoad(launch)
    }

    private fun startLoad(launch: AlarmAlertLaunch) {
        activeScheduledAt = launch.scheduledAt
        activeIsLockedDevice = launch.isLockedDevice
        isClosing = false
        loadJob?.cancel()
        val requestSeq = ++loadSeq
        updateState {
            copy(
                scheduledAt = launch.scheduledAt,
                formattedTime = DoseScheduleCalculator.formatSlotScheduleLabel(
                    slotAt = launch.scheduledAt,
                    now = clockProvider.nowEpochMinutes(),
                    localHourMinute = clockProvider.currentHourMinute(),
                ),
                isSnoozeTrigger = launch.isSnoozeTrigger,
                isLockedDevice = launch.isLockedDevice,
                phase = AlarmAlertPhase.Loading,
            )
        }
        loadJob = viewModelScope.launch {
            loadInitialSlot(launch.scheduledAt, launch.isLockedDevice, requestSeq)
        }
    }

    override fun onIntent(intent: AlarmAlertIntent) {
        when (intent) {
            AlarmAlertIntent.ClickTakeNow -> handleTakeNow()
            is AlarmAlertIntent.ClickSnooze -> handleSnooze(intent.overrideMinutes)
            AlarmAlertIntent.ClickDismiss -> handleDismiss()
            AlarmAlertIntent.ClickToggleDrugVisibility -> handleToggleDrugVisibility()
            AlarmAlertIntent.OnDeviceUnlockedForReveal -> handleUnlockedForReveal()
        }
    }

    private suspend fun loadInitialSlot(
        scheduledAt: EpochMinute,
        isLockedDevice: Boolean,
        requestSeq: Long,
    ) {
        try {
            val prefs = medicationRepository.getAlarmPreferences()
            val slot = medicationRepository.loadTimelineSlotAt(scheduledAt)
            if (requestSeq != loadSeq) return
            if (slot == null || slot.isAllTaken) {
                finishAsAlreadyTaken()
                return
            }
            val pendingSchedules = slot.schedules.filter { it.status == DoseScheduleStatus.PENDING }
            val firstSchedule = pendingSchedules.firstOrNull() ?: slot.schedules.first()
            val remainingDoseLabel = if (firstSchedule.totalDoses <= 0) {
                "${firstSchedule.doseNumber}회차"
            } else {
                "${firstSchedule.doseNumber}/${firstSchedule.totalDoses}회차"
            }
            val mealRelation = firstSchedule.mealRelation.ifBlank { "복약 시간" }
            val showDrugNames = !isLockedDevice || prefs.showDrugNamesOnLockScreen
            val nowMin = clockProvider.nowEpochMinutes()
            val localHm = clockProvider.currentHourMinute()

            updateState {
                copy(
                    formattedTime = DoseScheduleCalculator.formatSlotScheduleLabel(
                        slotAt = scheduledAt,
                        now = nowMin,
                        localHourMinute = localHm,
                    ),
                    defaultSnoozeMinutes = prefs.snoozeMinutes,
                    snoozeChoices = buildSnoozeChoices(prefs.snoozeMinutes),
                    phase = AlarmAlertPhase.Ringing(
                        drugs = slot.drugs,
                        mealRelation = mealRelation,
                        remainingDoseLabel = remainingDoseLabel,
                        showDrugNames = showDrugNames,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (requestSeq == loadSeq) {
                updateState {
                    copy(phase = AlarmAlertPhase.Error("복약 정보를 불러오지 못했어요. 다시 시도해 주세요."))
                }
            }
        }
    }

    private fun handleTakeNow() {
        val ringing = when (val phase = currentState.phase) {
            is AlarmAlertPhase.Ringing -> phase
            else -> return
        }
        if (isClosing) return
        val targetSlot = activeScheduledAt
        updateState {
            copy(
                phase = AlarmAlertPhase.Submitting(
                    drugs = ringing.drugs,
                    mealRelation = ringing.mealRelation,
                    remainingDoseLabel = ringing.remainingDoseLabel,
                    showDrugNames = ringing.showDrugNames,
                ),
            )
        }
        viewModelScope.launch {
            try {
                val nowMin = clockProvider.nowEpochMinutes()
                val outcome = completeAlarmSlotUseCase(
                    scheduledAt = targetSlot,
                    takenAt = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                )
                isClosing = true
                sendEffect(AlarmAlertEffect.StopRinging)
                if (outcome.takenScheduleCount > 0) {
                    updateState {
                        copy(phase = AlarmAlertPhase.Completed(shiftedAlarm = outcome.shiftedAlarm))
                    }
                    if (completionCloseDelay > Duration.ZERO) {
                        delay(completionCloseDelay)
                    }
                } else {
                    updateState { copy(phase = AlarmAlertPhase.AlreadyTaken) }
                }
                sendEffect(AlarmAlertEffect.CloseScreen)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                updateState { copy(phase = ringing) }
            }
        }
    }

    private fun handleSnooze(overrideMinutes: Int?) {
        val ringing = when (val phase = currentState.phase) {
            is AlarmAlertPhase.Ringing -> phase
            else -> return
        }
        if (isClosing) return
        val targetSlot = activeScheduledAt
        val minutes = (overrideMinutes ?: currentState.defaultSnoozeMinutes).coerceIn(1, 120)
        updateState {
            copy(
                phase = AlarmAlertPhase.Submitting(
                    drugs = ringing.drugs,
                    mealRelation = ringing.mealRelation,
                    remainingDoseLabel = ringing.remainingDoseLabel,
                    showDrugNames = ringing.showDrugNames,
                ),
            )
        }
        viewModelScope.launch {
            try {
                val nowMin = clockProvider.nowEpochMinutes()
                snoozeAlarmSlotUseCase(
                    scheduledAt = targetSlot,
                    now = nowMin,
                    overrideMinutes = minutes,
                )
                isClosing = true
                sendEffect(AlarmAlertEffect.StopRinging)
                updateState { copy(phase = AlarmAlertPhase.Snoozed(minutes = minutes)) }
                if (snoozeCloseDelay > Duration.ZERO) {
                    delay(snoozeCloseDelay)
                }
                sendEffect(AlarmAlertEffect.CloseScreen)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                updateState { copy(phase = ringing) }
            }
        }
    }

    private fun handleDismiss() {
        if (isClosing || currentState.isBusy) return
        isClosing = true
        val targetSlot = activeScheduledAt
        viewModelScope.launch {
            withContext(NonCancellable) {
                runCatching { alarmScheduler.cancelSlotAlarmAndNotification(targetSlot) }
            }
            sendEffect(AlarmAlertEffect.StopRinging)
            sendEffect(AlarmAlertEffect.CloseScreen)
        }
    }

    private fun handleToggleDrugVisibility() {
        val ringing = when (val phase = currentState.phase) {
            is AlarmAlertPhase.Ringing -> phase
            else -> return
        }
        if (!ringing.showDrugNames && activeIsLockedDevice) {
            sendEffect(AlarmAlertEffect.RequestUnlockToRevealDrugs)
            return
        }
        updateState {
            copy(phase = ringing.copy(showDrugNames = !ringing.showDrugNames))
        }
    }

    private fun handleUnlockedForReveal() {
        activeIsLockedDevice = false
        val ringing = when (val phase = currentState.phase) {
            is AlarmAlertPhase.Ringing -> phase
            else -> return
        }
        updateState {
            copy(
                isLockedDevice = false,
                phase = ringing.copy(showDrugNames = true),
            )
        }
    }

    private fun finishAsAlreadyTaken() {
        if (isClosing) return
        isClosing = true
        updateState { copy(phase = AlarmAlertPhase.AlreadyTaken) }
        sendEffect(AlarmAlertEffect.StopRinging)
        sendEffect(AlarmAlertEffect.CloseScreen)
    }

    private fun buildSnoozeChoices(defaultMinutes: Int): List<Int> {
        val base = listOf(5, 10, 30)
        return if (defaultMinutes in base) {
            base
        } else {
            (base + defaultMinutes).distinct().sorted()
        }
    }

    companion object {
        val DEFAULT_COMPLETION_CLOSE_DELAY: Duration = 1100.milliseconds
        val DEFAULT_SNOOZE_CLOSE_DELAY: Duration = 800.milliseconds
    }
}
