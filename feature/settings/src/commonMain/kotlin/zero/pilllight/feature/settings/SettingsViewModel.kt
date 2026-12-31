package zero.pilllight.feature.settings

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.pilllight.core.model.NotificationPermissionStatus
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.core.model.isSafeExternalWebUrl
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.MedicationRepository

private object DefaultNoOpAlarmSoundPreviewPlayer : AlarmSoundPreviewPlayer {
    override fun preview(sound: AlarmSound, mode: AlarmMode) = Unit
    override fun stopPreview() = Unit
}

class SettingsViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val alarmSoundPreviewPlayer: AlarmSoundPreviewPlayer = DefaultNoOpAlarmSoundPreviewPlayer,
    private val clockProvider: ClockProvider? = null,
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(SettingsUiState()) {

    private val themeSaveMutex = Mutex()
    private var themeSaveSeq: Long = 0L
    private var pendingThemeMode: AppThemeMode? = null
    private var confirmedThemeMode: AppThemeMode = AppThemeMode.SYSTEM

    private val alarmPrefsSaveMutex = Mutex()
    private var alarmPrefsSaveSeq: Long = 0L
    private var pendingAlarmPrefs: AlarmPreferences? = null
    private var confirmedAlarmPrefs: AlarmPreferences = AlarmPreferences()

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeStoredMedicationCount(),
                medicationRepository.observeStoredFolderCount(),
            ) { drugCount, folderCount ->
                drugCount to folderCount
            }.collect { (drugCount, folderCount) ->
                updateState {
                    copy(
                        storedDrugCount = drugCount,
                        storedFolderCount = folderCount,
                    )
                }
            }
        }
        viewModelScope.launch {
            medicationRepository.observeThemeMode().collect { dbThemeMode ->
                if (themeSaveMutex.isLocked) return@collect
                confirmedThemeMode = dbThemeMode
                val pending = pendingThemeMode
                val resolvedThemeMode = when {
                    pending == null -> dbThemeMode
                    dbThemeMode == pending -> {
                        pendingThemeMode = null
                        dbThemeMode
                    }
                    else -> pending
                }
                updateState { copy(themeMode = resolvedThemeMode) }
            }
        }
        viewModelScope.launch {
            medicationRepository.observeAlarmPreferences().collect { dbPrefs ->
                if (alarmPrefsSaveMutex.isLocked) return@collect
                confirmedAlarmPrefs = dbPrefs
                val pending = pendingAlarmPrefs
                val resolved = when {
                    pending == null -> dbPrefs
                    dbPrefs == pending -> {
                        pendingAlarmPrefs = null
                        dbPrefs
                    }
                    else -> pending
                }
                updateState { copy(alarmPreferences = resolved) }
            }
        }
    }

    override fun onCleared() {
        alarmSoundPreviewPlayer.stopPreview()
        super.onCleared()
    }

    override fun onIntent(intent: SettingsIntent) {
        when (intent) {
            SettingsIntent.NavigateBack -> {
                if (!currentState.isResetting) {
                    stopSoundPreview()
                    if (currentState.currentSection != SettingsSection.Root) {
                        updateState {
                            copy(
                                currentSection = SettingsSection.Root,
                                sheetState = SettingsSheetState.Hidden,
                                dialogState = SettingsDialogState.Hidden,
                            )
                        }
                    } else {
                        sendEffect(SettingsEffect.NavigateBack)
                    }
                }
            }

            is SettingsIntent.OpenSection -> {
                if (!currentState.isResetting) {
                    stopSoundPreview()
                    updateState {
                        copy(
                            currentSection = intent.section,
                            feedback = null,
                        )
                    }
                }
            }

            is SettingsIntent.SyncPlatformEnvironment -> {
                updateState {
                    copy(
                        permissions = intent.permissions,
                        appVersionName = intent.appVersionName.ifBlank { appVersionName },
                        privacyPolicyUrl = intent.privacyPolicyUrl.trim(),
                        isDebugBuild = intent.isDebugBuild,
                    )
                }
            }

            SettingsIntent.ClickNotificationPermission -> {
                if (currentState.permissions.notificationPermission is NotificationPermissionStatus.NotDetermined) {
                    sendEffect(SettingsEffect.RequestNotificationPermission)
                } else {
                    sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS))
                }
            }

            SettingsIntent.ClickBatteryOptimization -> {
                if (currentState.permissions.batteryOptimization !is BatteryOptimizationStatus.NotApplicable) {
                    updateState {
                        copy(
                            sheetState = SettingsSheetState.BatteryOptimizationGuide,
                            dialogState = SettingsDialogState.Hidden,
                        )
                    }
                }
            }

            SettingsIntent.ConfirmOpenBatteryAppSettings -> {
                updateState { copy(sheetState = SettingsSheetState.Hidden) }
                sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS))
            }

            SettingsIntent.ClickExactAlarmPermission -> {
                if (currentState.permissions.exactAlarm !is ExactAlarmPermissionStatus.NotApplicable) {
                    updateState {
                        copy(
                            sheetState = SettingsSheetState.ExactAlarmGuide,
                            dialogState = SettingsDialogState.Hidden,
                        )
                    }
                }
            }

            SettingsIntent.ConfirmOpenExactAlarmSettings -> {
                updateState { copy(sheetState = SettingsSheetState.Hidden) }
                sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.EXACT_ALARM_SETTINGS))
            }

            SettingsIntent.ClickFullScreenIntentPermission -> {
                if (currentState.permissions.fullScreenIntent !is FullScreenIntentPermissionStatus.NotApplicable) {
                    updateState {
                        copy(
                            sheetState = SettingsSheetState.FullScreenIntentGuide,
                            dialogState = SettingsDialogState.Hidden,
                        )
                    }
                }
            }

            SettingsIntent.ConfirmOpenFullScreenIntentSettings -> {
                updateState { copy(sheetState = SettingsSheetState.Hidden) }
                sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.FULL_SCREEN_INTENT_SETTINGS))
            }

            SettingsIntent.ClickCameraPermission -> {
                when (currentState.permissions.cameraPermission) {
                    CameraPermissionStatus.NotApplicable -> Unit
                    CameraPermissionStatus.NotDetermined ->
                        sendEffect(SettingsEffect.RequestCameraPermission)
                    CameraPermissionStatus.Granted,
                    CameraPermissionStatus.Denied,
                    -> sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS))
                }
            }

            is SettingsIntent.SelectThemeMode -> updateThemeMode(intent.mode)

            is SettingsIntent.SelectAlarmMode -> {
                val shouldGuideFullScreen = intent.mode == AlarmMode.STRONG &&
                    currentState.permissions.fullScreenIntent is FullScreenIntentPermissionStatus.Denied
                updateAlarmPreferences(
                    resyncOsAlarms = true,
                    transform = { it.copy(mode = intent.mode) },
                )
                if (shouldGuideFullScreen) {
                    updateState {
                        copy(
                            sheetState = SettingsSheetState.FullScreenIntentGuide,
                            dialogState = SettingsDialogState.Hidden,
                        )
                    }
                }
            }

            is SettingsIntent.SelectAlarmRingBehavior -> {
                updateAlarmPreferences(
                    resyncOsAlarms = true,
                    transform = { it.copy(ringBehavior = intent.behavior) },
                )
            }

            SettingsIntent.ClickAlarmSoundRow -> {
                updateState {
                    copy(
                        sheetState = SettingsSheetState.AlarmSoundPicker,
                        dialogState = SettingsDialogState.Hidden,
                    )
                }
            }

            is SettingsIntent.SelectAlarmSound -> {
                // Save immediately for preview UX; resync OS alarms once the sheet is dismissed to avoid burst IPCs.
                updateAlarmPreferences(
                    resyncOsAlarms = false,
                    transform = { it.copy(sound = intent.sound) },
                )
                updateState { copy(previewingSound = intent.sound) }
                alarmSoundPreviewPlayer.preview(
                    sound = intent.sound,
                    mode = currentState.alarmPreferences.mode,
                )
            }

            SettingsIntent.ClickPickDeviceRingtone -> {
                stopSoundPreview()
                val currentUri = when (val sound = currentState.alarmPreferences.sound) {
                    is AlarmSound.DeviceUri -> sound.uri
                    else -> null
                }
                sendEffect(SettingsEffect.LaunchDeviceRingtonePicker(currentUri))
            }

            is SettingsIntent.OnDeviceRingtonePicked -> {
                val picked = AlarmSound.DeviceUri(
                    uri = intent.uri,
                    displayName = intent.displayName,
                ).normalized()
                if (picked is AlarmSound.DeviceUri) {
                    updateAlarmPreferences(
                        resyncOsAlarms = true,
                        transform = { it.copy(sound = picked) },
                    )
                    updateState { copy(previewingSound = picked) }
                    alarmSoundPreviewPlayer.preview(
                        sound = picked,
                        mode = currentState.alarmPreferences.mode,
                    )
                }
            }

            SettingsIntent.ClickAlarmSnoozeRow -> {
                updateState {
                    copy(
                        sheetState = SettingsSheetState.AlarmSnoozePicker,
                        dialogState = SettingsDialogState.Hidden,
                    )
                }
            }

            is SettingsIntent.SelectAlarmSnoozeMinutes -> {
                updateAlarmPreferences(
                    resyncOsAlarms = true,
                    transform = { it.copy(snoozeMinutes = intent.minutes.coerceIn(1, 120)) },
                )
                updateState { copy(sheetState = SettingsSheetState.Hidden) }
            }

            is SettingsIntent.ToggleAlarmVibrate -> {
                updateAlarmPreferences(
                    resyncOsAlarms = false,
                    transform = { it.copy(vibrateEnabled = intent.enabled) },
                )
            }

            is SettingsIntent.ToggleStrongBypassSilentMode -> {
                updateAlarmPreferences(
                    resyncOsAlarms = false,
                    transform = { it.copy(strongBypassSilentMode = intent.enabled) },
                )
            }

            is SettingsIntent.ToggleShowDrugNamesOnLockScreen -> {
                updateAlarmPreferences(
                    resyncOsAlarms = false,
                    transform = { it.copy(showDrugNamesOnLockScreen = intent.enabled) },
                )
            }

            SettingsIntent.ClickResetAllData -> {
                if (currentState.isResetting) return
                if (!currentState.hasStoredRecords) {
                    updateState {
                        copy(feedback = SettingsFeedback.Info("초기화할 복약 기록이 없어요"))
                    }
                } else {
                    updateState {
                        copy(
                            sheetState = SettingsSheetState.Hidden,
                            dialogState = SettingsDialogState.ConfirmResetAllData(
                                drugCount = storedDrugCount,
                                folderCount = storedFolderCount,
                            ),
                        )
                    }
                }
            }

            SettingsIntent.ConfirmResetAllData -> resetAllMedicationData()

            SettingsIntent.DismissDialog -> {
                if (!currentState.isResetting) {
                    updateState { copy(dialogState = SettingsDialogState.Hidden) }
                }
            }

            SettingsIntent.ClickPrivacyPolicy -> {
                val url = currentState.privacyPolicyUrl
                if (isSafeExternalWebUrl(url)) {
                    sendEffect(SettingsEffect.OpenExternalUrl(url))
                } else {
                    updateState {
                        copy(
                            sheetState = SettingsSheetState.PrivacyPolicySummary,
                            dialogState = SettingsDialogState.Hidden,
                        )
                    }
                }
            }

            SettingsIntent.ClickDataSourceAndDisclaimer -> {
                updateState {
                    copy(
                        sheetState = SettingsSheetState.DataSourceAndDisclaimer,
                        dialogState = SettingsDialogState.Hidden,
                    )
                }
            }

            SettingsIntent.DismissSheet -> {
                val wasSoundPicker = currentState.sheetState is SettingsSheetState.AlarmSoundPicker
                stopSoundPreview()
                updateState { copy(sheetState = SettingsSheetState.Hidden) }
                if (wasSoundPicker) {
                    resyncAlarmsAfterSoundPickerClosed()
                }
            }

            SettingsIntent.DismissFeedback -> {
                updateState { copy(feedback = null) }
            }

            SettingsIntent.ClickOpenDebugScreen -> {
                if (currentState.isDebugBuild) {
                    stopSoundPreview()
                    sendEffect(SettingsEffect.OpenDebugScreen)
                }
            }
        }
    }

    private fun stopSoundPreview() {
        alarmSoundPreviewPlayer.stopPreview()
        if (currentState.previewingSound != null) {
            updateState { copy(previewingSound = null) }
        }
    }

    private fun resyncAlarmsAfterSoundPickerClosed() {
        val nowMin = clockProvider?.nowEpochMinutes() ?: return
        viewModelScope.launch {
            alarmPrefsSaveMutex.withLock {
                withContext(NonCancellable) {
                    val upcoming = runCatching {
                        medicationRepository.getUpcomingPendingAlarmMinutes(nowMin)
                    }.getOrNull() ?: return@withContext
                    runCatching { alarmScheduler.refreshAlarmsForPreferencesChange(upcoming) }
                }
            }
        }
    }

    private fun updateThemeMode(mode: AppThemeMode) {
        if (currentState.themeMode == mode && pendingThemeMode == null) return
        val requestSeq = ++themeSaveSeq
        pendingThemeMode = mode
        updateState { copy(themeMode = mode) }
        viewModelScope.launch {
            themeSaveMutex.withLock {
                if (themeSaveSeq != requestSeq) return@withLock
                try {
                    withContext(NonCancellable) {
                        medicationRepository.updateThemeMode(mode)
                    }
                    if (themeSaveSeq == requestSeq) {
                        confirmedThemeMode = mode
                        pendingThemeMode = null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    if (themeSaveSeq == requestSeq) {
                        pendingThemeMode = null
                        updateState {
                            copy(
                                themeMode = confirmedThemeMode,
                                feedback = SettingsFeedback.Error("화면 테마를 저장하지 못했어요. 다시 시도해 주세요."),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun updateAlarmPreferences(
        resyncOsAlarms: Boolean,
        transform: (AlarmPreferences) -> AlarmPreferences,
    ) {
        val next = transform(currentState.alarmPreferences).normalized()
        if (currentState.alarmPreferences == next && pendingAlarmPrefs == null) return
        val requestSeq = ++alarmPrefsSaveSeq
        pendingAlarmPrefs = next
        updateState { copy(alarmPreferences = next) }
        viewModelScope.launch {
            alarmPrefsSaveMutex.withLock {
                val isLatest = alarmPrefsSaveSeq == requestSeq
                if (!isLatest && !resyncOsAlarms) return@withLock
                try {
                    val snapshot = pendingAlarmPrefs ?: next
                    withContext(NonCancellable) {
                        medicationRepository.updateAlarmPreferences(snapshot)
                        if (resyncOsAlarms) {
                            val nowMin = clockProvider?.nowEpochMinutes()
                            if (nowMin != null) {
                                val upcoming = medicationRepository.getUpcomingPendingAlarmMinutes(nowMin)
                                runCatching { alarmScheduler.refreshAlarmsForPreferencesChange(upcoming) }
                            }
                        }
                    }
                    if (alarmPrefsSaveSeq == requestSeq) {
                        confirmedAlarmPrefs = snapshot
                        pendingAlarmPrefs = null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    if (alarmPrefsSaveSeq == requestSeq) {
                        pendingAlarmPrefs = null
                        updateState {
                            copy(
                                alarmPreferences = confirmedAlarmPrefs,
                                feedback = SettingsFeedback.Error("알람 설정을 저장하지 못했어요. 다시 시도해 주세요."),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun resetAllMedicationData() {
        if (currentState.isResetting) return
        updateState {
            copy(
                mutationState = SettingsMutationState.ResettingData,
                feedback = null,
            )
        }
        viewModelScope.launch {
            try {
                val alarmSyncResult = withContext(NonCancellable) {
                    medicationRepository.clearAllMedicationData()
                    runCatching {
                        alarmScheduler.cancelAllAlarmsAndNotifications()
                        alarmScheduler.syncUnifiedSlotAlarms(emptyList())
                    }
                }
                val resultFeedback = if (alarmSyncResult.isSuccess) {
                    SettingsFeedback.Success("모든 복약 기록을 초기화했어요")
                } else {
                    SettingsFeedback.Error("복약 기록은 지웠지만 예약 알림 해제 중 문제가 생겼어요.")
                }
                updateState {
                    copy(
                        dialogState = SettingsDialogState.Hidden,
                        mutationState = SettingsMutationState.Idle,
                        feedback = resultFeedback,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                updateState {
                    copy(
                        dialogState = SettingsDialogState.Hidden,
                        mutationState = SettingsMutationState.Idle,
                        feedback = SettingsFeedback.Error("기록 초기화 중 문제가 생겼어요. 다시 시도해 주세요."),
                    )
                }
            }
        }
    }
}
