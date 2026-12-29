package zero.friends.pilllight.feature.debug

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.BuiltInAlarmSound
import zero.friends.pilllight.core.model.CameraPermissionStatus
import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DebugSeedPreset
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.friends.pilllight.domain.repository.DebugToolsController
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DebugSeedUseCase
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase

class DebugViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val alarmSoundPreviewPlayer: AlarmSoundPreviewPlayer,
    private val debugToolsController: DebugToolsController,
    private val debugSeedUseCase: DebugSeedUseCase,
    private val resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase,
    private val clockProvider: ClockProvider,
) : MviViewModel<DebugUiState, DebugIntent, DebugEffect>(
    DebugUiState(environmentInfo = debugToolsController.getEnvironmentInfo()),
) {
    init {
        viewModelScope.launch {
            medicationRepository.observeAlarmPreferences().collect { prefs ->
                updateState { copy(alarmPreferences = prefs) }
            }
        }
        viewModelScope.launch {
            combine(
                medicationRepository.observeStoredMedicationCount(),
                medicationRepository.observeStoredFolderCount(),
            ) { drugs, folders -> drugs to folders }.collect { (drugs, folders) ->
                updateState { copy(storedDrugCount = drugs, storedFolderCount = folders) }
            }
        }
        refreshScheduledAlarmsInternal()
    }

    override fun onCleared() {
        alarmSoundPreviewPlayer.stopPreview()
        super.onCleared()
    }

    override fun onIntent(intent: DebugIntent) {
        if (intent != DebugIntent.ClickTriggerTestCrash && currentState.crashArmed) {
            updateState { copy(crashArmed = false) }
        }

        when (intent) {
            DebugIntent.NavigateBack -> {
                stopPreviewInternal()
                sendEffect(DebugEffect.NavigateBack)
            }

            is DebugIntent.SyncPlatformPermissions -> {
                updateState {
                    copy(
                        permissions = intent.permissions,
                        environmentInfo = debugToolsController.getEnvironmentInfo(),
                    )
                }
            }

            is DebugIntent.SelectAlarmOverride -> {
                updateState { copy(selectedAlarmOverride = intent.override) }
            }

            DebugIntent.FireAlarmNow -> fireAlarmNow()
            DebugIntent.ScheduleDelayedAlarm5s -> scheduleDelayedAlarm5s()
            is DebugIntent.OpenAlarmAlertPreview -> openAlarmAlertPreview(intent.forceLocked)
            is DebugIntent.PreviewBuiltInSound -> previewSound(intent.preset)
            DebugIntent.StopSoundPreview -> stopPreviewInternal()
            DebugIntent.RefreshScheduledAlarms -> refreshScheduledAlarmsInternal(showFeedback = true)
            DebugIntent.ResyncUpcomingAlarms -> resyncUpcomingAlarms()
            DebugIntent.StopAllAlarmsAndNotifications -> stopAllAlarmsAndNotifications()
            is DebugIntent.SeedPreset -> seedPreset(intent.preset)
            DebugIntent.ClearAllMedicationData -> clearAllMedicationData()
            is DebugIntent.PreviewDurScenario -> {
                stopPreviewInternal()
                debugToolsController.stageDurScanPreview(intent.scenario)
                sendEffect(DebugEffect.NavigateToDurPreview)
            }

            DebugIntent.ReplaySplash -> {
                stopPreviewInternal()
                sendEffect(DebugEffect.ReplaySplash)
            }

            DebugIntent.ReplayOnboarding -> {
                stopPreviewInternal()
                sendEffect(DebugEffect.ReplayOnboarding)
            }

            is DebugIntent.ClickPermissionRow -> {
                sendEffect(DebugEffect.OpenSystemSettings(intent.destination))
            }

            DebugIntent.ClickCameraPermission -> {
                if (currentState.permissions.cameraPermission == CameraPermissionStatus.NotDetermined) {
                    sendEffect(DebugEffect.RequestCameraPermission)
                } else {
                    sendEffect(DebugEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS))
                }
            }

            DebugIntent.SendTestNonFatalLog -> {
                val sent = debugToolsController.sendTestNonFatalLog()
                updateState {
                    copy(
                        feedback = if (sent) {
                            DebugFeedback.Success("비치명 테스트 로그를 전송했어요")
                        } else {
                            DebugFeedback.Info("이 환경에서는 비치명 로그 전송을 지원하지 않아요")
                        },
                    )
                }
            }

            DebugIntent.ClickTriggerTestCrash -> {
                if (!currentState.crashArmed) {
                    updateState {
                        copy(
                            crashArmed = true,
                            feedback = DebugFeedback.Info("한 번 더 누르면 앱이 강제 종료돼요"),
                        )
                    }
                } else {
                    updateState { copy(crashArmed = false) }
                    debugToolsController.triggerTestCrash()
                }
            }

            DebugIntent.DismissFeedback -> {
                updateState { copy(feedback = null) }
            }
        }
    }

    private fun fireAlarmNow() {
        if (currentState.isBusy) return
        val override = currentState.selectedAlarmOverride
        runBusy("알람 발화 중...") {
            val slot = debugSeedUseCase.ensurePendingSlotForAlarmTest(clockProvider.nowEpochMinutes())
            val ok = debugToolsController.fireAlarmNow(scheduledAt = slot, override = override)
            loadSnapshotIntoState()
            if (ok) {
                DebugFeedback.Success("지금 알람을 울렸어요 (${override.label})")
            } else {
                DebugFeedback.Error("알람을 울리지 못했어요. 알림 권한을 확인해 주세요.")
            }
        }
    }

    private fun scheduleDelayedAlarm5s() {
        if (currentState.isBusy) return
        val override = currentState.selectedAlarmOverride
        runBusy("5초 뒤 알람 예약 중...") {
            val slot = debugSeedUseCase.ensurePendingSlotForAlarmTest(clockProvider.nowEpochMinutes())
            val ok = debugToolsController.scheduleDelayedAlarm(
                scheduledAt = slot,
                delaySeconds = DELAYED_ALARM_SECONDS,
                override = override,
            )
            loadSnapshotIntoState()
            if (ok) {
                DebugFeedback.Success("5초 뒤 알람 예약 완료 (${override.label}) — 화면을 꺼서 확인하세요")
            } else {
                DebugFeedback.Error("5초 뒤 알람을 예약하지 못했어요")
            }
        }
    }

    private fun openAlarmAlertPreview(forceLocked: Boolean) {
        if (currentState.isBusy) return
        val isSnooze = currentState.selectedAlarmOverride == DebugAlarmFireOverride.SNOOZE
        runBusy("전면 화면 여는 중...") {
            val slot = debugSeedUseCase.ensurePendingSlotForAlarmTest(clockProvider.nowEpochMinutes())
            val ok = debugToolsController.openAlarmAlertPreview(
                scheduledAt = slot,
                isSnoozeTrigger = isSnooze,
                forceLockedPreview = forceLocked,
            )
            if (ok) {
                DebugFeedback.Success(
                    if (forceLocked) "잠금 숨김 프리뷰 화면을 열었어요" else "전면 알람 화면을 열었어요",
                )
            } else {
                DebugFeedback.Error("전면 알람 화면을 열지 못했어요")
            }
        }
    }

    private fun previewSound(preset: BuiltInAlarmSound) {
        val mode = when (currentState.selectedAlarmOverride) {
            DebugAlarmFireOverride.STANDARD -> AlarmMode.STANDARD
            DebugAlarmFireOverride.STRONG -> AlarmMode.STRONG
            DebugAlarmFireOverride.CURRENT_PREFERENCES,
            DebugAlarmFireOverride.SNOOZE,
            -> currentState.alarmPreferences.mode
        }
        updateState { copy(previewingSound = preset) }
        alarmSoundPreviewPlayer.preview(sound = AlarmSound.BuiltIn(preset), mode = mode)
    }

    private fun stopPreviewInternal() {
        alarmSoundPreviewPlayer.stopPreview()
        if (currentState.previewingSound != null) {
            updateState { copy(previewingSound = null) }
        }
    }

    private fun refreshScheduledAlarmsInternal(showFeedback: Boolean = false) {
        viewModelScope.launch {
            try {
                loadSnapshotIntoState()
                if (showFeedback) {
                    updateState { copy(feedback = DebugFeedback.Info("예약 현황을 새로고침했어요")) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                if (showFeedback) {
                    updateState { copy(feedback = DebugFeedback.Error("예약 현황을 불러오지 못했어요")) }
                }
            }
        }
    }

    private fun resyncUpcomingAlarms() {
        if (currentState.isBusy) return
        runBusy("예약 재동기화 중...") {
            val now = clockProvider.nowEpochMinutes()
            val synced = resyncUpcomingAlarmsUseCase(EpochMinute(now.value + 1L))
            loadSnapshotIntoState()
            DebugFeedback.Success("예약 알람 ${synced.size}건을 재동기화했어요")
        }
    }

    private fun stopAllAlarmsAndNotifications() {
        if (currentState.isBusy) return
        runBusy("알람 전체 중지 중...") {
            stopPreviewInternal()
            debugToolsController.stopActiveAlarmRinging()
            alarmScheduler.cancelAllAlarmsAndNotifications()
            loadSnapshotIntoState()
            DebugFeedback.Success("울리는 알람과 예약 알림을 모두 중지했어요")
        }
    }

    private fun seedPreset(preset: DebugSeedPreset) {
        if (currentState.isBusy) return
        runBusy("${preset.label} 주입 중...") {
            val message = debugSeedUseCase.seedPreset(
                preset = preset,
                now = clockProvider.nowEpochMinutes(),
                localHourMinute = clockProvider.currentHourMinute(),
            )
            loadSnapshotIntoState()
            DebugFeedback.Success(message)
        }
    }

    private fun clearAllMedicationData() {
        if (currentState.isBusy) return
        runBusy("전체 데이터 삭제 중...") {
            stopPreviewInternal()
            debugToolsController.stopActiveAlarmRinging()
            debugSeedUseCase.clearAllAndCancelAlarms()
            loadSnapshotIntoState()
            DebugFeedback.Success("복약 데이터와 예약 알람을 모두 초기화했어요")
        }
    }

    private suspend fun loadSnapshotIntoState() {
        val snapshot = debugToolsController.loadScheduledAlarmsSnapshot()
        val now = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val scheduledLabels = snapshot.scheduledSlots.map { slot ->
            DoseScheduleCalculator.formatSlotScheduleLabel(slotAt = slot, now = now, localHourMinute = localHm)
        }
        val snoozedLabels = snapshot.snoozedSlots.map { slot ->
            DoseScheduleCalculator.formatSlotScheduleLabel(slotAt = slot, now = now, localHourMinute = localHm)
        }
        updateState {
            copy(
                scheduledSnapshot = snapshot,
                formattedScheduledSlots = scheduledLabels,
                formattedSnoozedSlots = snoozedLabels,
            )
        }
    }

    private fun runBusy(
        label: String,
        block: suspend () -> DebugFeedback,
    ) {
        updateState { copy(actionState = DebugActionState.Busy(label)) }
        viewModelScope.launch {
            try {
                val result = block()
                updateState {
                    copy(
                        actionState = DebugActionState.Idle,
                        feedback = result,
                    )
                }
            } catch (ce: CancellationException) {
                updateState { copy(actionState = DebugActionState.Idle) }
                throw ce
            } catch (e: Exception) {
                updateState {
                    copy(
                        actionState = DebugActionState.Idle,
                        feedback = DebugFeedback.Error("실행 중 오류가 났어요: ${e.message ?: e::class.simpleName}"),
                    )
                }
            }
        }
    }

    private companion object {
        const val DELAYED_ALARM_SECONDS = 5
    }
}
