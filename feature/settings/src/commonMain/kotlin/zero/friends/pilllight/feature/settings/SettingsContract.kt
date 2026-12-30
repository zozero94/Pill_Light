package zero.friends.pilllight.feature.settings

import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.AlarmRingBehavior
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.CameraPermissionStatus
import zero.friends.pilllight.core.model.DEFAULT_APP_VERSION_NAME
import zero.friends.pilllight.core.model.DeviceSettingsPermissions
import zero.friends.pilllight.core.model.ExactAlarmPermissionStatus
import zero.friends.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

sealed interface SettingsSection {
    val topBarTitle: String

    data object Root : SettingsSection {
        override val topBarTitle: String = "설정"
    }

    data object Alarm : SettingsSection {
        override val topBarTitle: String = "복약 알람"
    }

    data object Permissions : SettingsSection {
        override val topBarTitle: String = "알림 · 권한 점검"
    }

    data object DisplayAndData : SettingsSection {
        override val topBarTitle: String = "화면 · 데이터"
    }

    data object AppInfo : SettingsSection {
        override val topBarTitle: String = "안내 및 정보"
    }
}

sealed interface SettingsSheetState {
    data object Hidden : SettingsSheetState
    data object BatteryOptimizationGuide : SettingsSheetState
    data object ExactAlarmGuide : SettingsSheetState
    data object FullScreenIntentGuide : SettingsSheetState
    data object AlarmSoundPicker : SettingsSheetState
    data object AlarmSnoozePicker : SettingsSheetState
    data object PrivacyPolicySummary : SettingsSheetState
    data object DataSourceAndDisclaimer : SettingsSheetState
}

sealed interface SettingsDialogState {
    data object Hidden : SettingsDialogState
    data class ConfirmResetAllData(
        val drugCount: Int,
        val folderCount: Int,
    ) : SettingsDialogState
}

sealed interface SettingsMutationState {
    data object Idle : SettingsMutationState
    data object ResettingData : SettingsMutationState
}

sealed interface SettingsFeedback {
    val message: String
    data class Success(override val message: String) : SettingsFeedback
    data class Info(override val message: String) : SettingsFeedback
    data class Error(override val message: String) : SettingsFeedback
}

data class SettingsUiState(
    val currentSection: SettingsSection = SettingsSection.Root,
    val permissions: DeviceSettingsPermissions = DeviceSettingsPermissions(),
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val alarmPreferences: AlarmPreferences = AlarmPreferences(),
    val previewingSound: AlarmSound? = null,
    val storedDrugCount: Int = 0,
    val storedFolderCount: Int = 0,
    val appVersionName: String = DEFAULT_APP_VERSION_NAME,
    val privacyPolicyUrl: String = "",
    val isDebugBuild: Boolean = false,
    val sheetState: SettingsSheetState = SettingsSheetState.Hidden,
    val dialogState: SettingsDialogState = SettingsDialogState.Hidden,
    val mutationState: SettingsMutationState = SettingsMutationState.Idle,
    val feedback: SettingsFeedback? = null,
) : UiState {
    val feedbackMessage: String? get() = feedback?.message
    val hasStoredRecords: Boolean get() = storedDrugCount > 0 || storedFolderCount > 0
    val isResetting: Boolean get() = mutationState is SettingsMutationState.ResettingData
    val hasVisibleOverlay: Boolean
        get() = sheetState !is SettingsSheetState.Hidden || dialogState !is SettingsDialogState.Hidden
    val attentionPermissionCount: Int
        get() = listOf(
            !permissions.notificationGranted,
            permissions.exactAlarm is ExactAlarmPermissionStatus.Denied,
            permissions.fullScreenIntent is FullScreenIntentPermissionStatus.Denied,
            permissions.batteryOptimization is BatteryOptimizationStatus.Restricted,
            permissions.cameraPermission is CameraPermissionStatus.Denied,
        ).count { it }
}

sealed interface SettingsIntent : UiIntent {
    data object NavigateBack : SettingsIntent
    data class OpenSection(val section: SettingsSection) : SettingsIntent
    data class SyncPlatformEnvironment(
        val permissions: DeviceSettingsPermissions,
        val appVersionName: String,
        val privacyPolicyUrl: String,
        val isDebugBuild: Boolean = false,
    ) : SettingsIntent
    data object ClickNotificationPermission : SettingsIntent
    data object ClickBatteryOptimization : SettingsIntent
    data object ConfirmOpenBatteryAppSettings : SettingsIntent
    data object ClickExactAlarmPermission : SettingsIntent
    data object ConfirmOpenExactAlarmSettings : SettingsIntent
    data object ClickFullScreenIntentPermission : SettingsIntent
    data object ConfirmOpenFullScreenIntentSettings : SettingsIntent
    data object ClickCameraPermission : SettingsIntent
    data class SelectThemeMode(val mode: AppThemeMode) : SettingsIntent
    data class SelectAlarmMode(val mode: AlarmMode) : SettingsIntent
    data class SelectAlarmRingBehavior(val behavior: AlarmRingBehavior) : SettingsIntent
    data object ClickAlarmSoundRow : SettingsIntent
    data class SelectAlarmSound(val sound: AlarmSound) : SettingsIntent
    data object ClickPickDeviceRingtone : SettingsIntent
    data class OnDeviceRingtonePicked(val uri: String, val displayName: String) : SettingsIntent
    data object ClickAlarmSnoozeRow : SettingsIntent
    data class SelectAlarmSnoozeMinutes(val minutes: Int) : SettingsIntent
    data class ToggleAlarmVibrate(val enabled: Boolean) : SettingsIntent
    data class ToggleStrongBypassSilentMode(val enabled: Boolean) : SettingsIntent
    data class ToggleShowDrugNamesOnLockScreen(val enabled: Boolean) : SettingsIntent
    data object ClickResetAllData : SettingsIntent
    data object ConfirmResetAllData : SettingsIntent
    data object DismissDialog : SettingsIntent
    data object ClickPrivacyPolicy : SettingsIntent
    data object ClickDataSourceAndDisclaimer : SettingsIntent
    data object DismissSheet : SettingsIntent
    data object DismissFeedback : SettingsIntent
    data object ClickOpenDebugScreen : SettingsIntent
}

sealed interface SettingsEffect : UiEffect {
    data object NavigateBack : SettingsEffect
    data class OpenSystemSettings(val destination: SystemSettingsDestination) : SettingsEffect
    data object RequestCameraPermission : SettingsEffect
    data class LaunchDeviceRingtonePicker(val currentUri: String?) : SettingsEffect
    data class OpenExternalUrl(val url: String) : SettingsEffect
    data object OpenDebugScreen : SettingsEffect
}
