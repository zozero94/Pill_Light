package zero.friends.pilllight.feature.settings

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.CameraPermissionStatus
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.model.isSafeExternalWebUrl
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository

class SettingsViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(SettingsUiState()) {

    private var themeSaveJob: Job? = null
    private var themeSaveSeq: Long = 0L
    private var pendingThemeMode: AppThemeMode? = null
    private var confirmedThemeMode: AppThemeMode = AppThemeMode.SYSTEM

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
                if (themeSaveJob?.isActive == true) return@collect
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
    }

    override fun onIntent(intent: SettingsIntent) {
        when (intent) {
            SettingsIntent.NavigateBack -> {
                if (!currentState.isResetting) {
                    sendEffect(SettingsEffect.NavigateBack)
                }
            }

            is SettingsIntent.SyncPlatformEnvironment -> {
                updateState {
                    copy(
                        permissions = intent.permissions,
                        appVersionName = intent.appVersionName.ifBlank { appVersionName },
                        privacyPolicyUrl = intent.privacyPolicyUrl.trim(),
                    )
                }
            }

            SettingsIntent.ClickNotificationPermission -> {
                sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS))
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
                updateState { copy(sheetState = SettingsSheetState.Hidden) }
            }

            SettingsIntent.DismissFeedback -> {
                updateState { copy(feedback = null) }
            }
        }
    }

    private fun updateThemeMode(mode: AppThemeMode) {
        if (currentState.themeMode == mode && pendingThemeMode == null) return
        themeSaveJob?.cancel()
        val requestSeq = ++themeSaveSeq
        pendingThemeMode = mode
        updateState { copy(themeMode = mode) }
        themeSaveJob = viewModelScope.launch {
            try {
                medicationRepository.updateThemeMode(mode)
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
                    runCatching { alarmScheduler.syncUnifiedSlotAlarms(emptyList()) }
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
