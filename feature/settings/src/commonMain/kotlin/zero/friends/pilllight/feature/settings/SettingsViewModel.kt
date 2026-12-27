package zero.friends.pilllight.feature.settings

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository

class SettingsViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(SettingsUiState()) {

    private var isResettingInFlight = false

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeFolders(),
                medicationRepository.observeThemeMode(),
            ) { meds, folders, themeMode ->
                Triple(meds.size, folders.size, themeMode)
            }.collect { (drugCount, folderCount, themeMode) ->
                updateState {
                    copy(
                        storedDrugCount = drugCount,
                        storedFolderCount = folderCount,
                        themeMode = themeMode,
                    )
                }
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
                sendEffect(SettingsEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS))
            }

            is SettingsIntent.SelectThemeMode -> updateThemeMode(intent.mode)

            SettingsIntent.ClickResetAllData -> {
                if (currentState.isResetting) return
                if (!currentState.hasStoredRecords) {
                    updateState { copy(feedbackMessage = "초기화할 복약 기록이 없어요") }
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
                if (url.isNotBlank()) {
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
                updateState { copy(feedbackMessage = null) }
            }
        }
    }

    private fun updateThemeMode(mode: AppThemeMode) {
        if (currentState.themeMode == mode) return
        val previous = currentState.themeMode
        updateState { copy(themeMode = mode) }
        viewModelScope.launch {
            try {
                medicationRepository.updateThemeMode(mode)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                updateState {
                    copy(
                        themeMode = previous,
                        feedbackMessage = "화면 테마를 저장하지 못했어요. 다시 시도해 주세요.",
                    )
                }
            }
        }
    }

    private fun resetAllMedicationData() {
        if (isResettingInFlight || currentState.isResetting) return
        isResettingInFlight = true
        updateState {
            copy(
                mutationState = SettingsMutationState.ResettingData,
                feedbackMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                medicationRepository.clearAllMedicationData()
                withContext(NonCancellable) {
                    runCatching { alarmScheduler.syncUnifiedSlotAlarms(emptyList()) }
                }
                updateState {
                    copy(
                        dialogState = SettingsDialogState.Hidden,
                        mutationState = SettingsMutationState.Idle,
                        feedbackMessage = "모든 복약 기록을 초기화했어요",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                updateState {
                    copy(
                        dialogState = SettingsDialogState.Hidden,
                        mutationState = SettingsMutationState.Idle,
                        feedbackMessage = "기록 초기화 중 문제가 생겼어요. 다시 시도해 주세요.",
                    )
                }
            } finally {
                isResettingInFlight = false
            }
        }
    }
}
