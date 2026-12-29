package zero.friends.pilllight.feature.debug

import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.BuiltInAlarmSound
import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DebugDurPreviewScenario
import zero.friends.pilllight.core.model.DebugEnvironmentInfo
import zero.friends.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.friends.pilllight.core.model.DebugSeedPreset
import zero.friends.pilllight.core.model.DeviceSettingsPermissions
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

sealed interface DebugActionState {
    data object Idle : DebugActionState
    data class Busy(val label: String) : DebugActionState
}

sealed interface DebugFeedback {
    val message: String

    data class Success(override val message: String) : DebugFeedback
    data class Info(override val message: String) : DebugFeedback
    data class Error(override val message: String) : DebugFeedback
}

data class DebugUiState(
    val permissions: DeviceSettingsPermissions = DeviceSettingsPermissions(),
    val environmentInfo: DebugEnvironmentInfo = DebugEnvironmentInfo(),
    val alarmPreferences: AlarmPreferences = AlarmPreferences(),
    val selectedAlarmOverride: DebugAlarmFireOverride = DebugAlarmFireOverride.CURRENT_PREFERENCES,
    val scheduledSnapshot: DebugScheduledAlarmsSnapshot = DebugScheduledAlarmsSnapshot(),
    val formattedScheduledSlots: List<String> = emptyList(),
    val formattedSnoozedSlots: List<String> = emptyList(),
    val previewingSound: BuiltInAlarmSound? = null,
    val storedDrugCount: Int = 0,
    val storedFolderCount: Int = 0,
    val crashArmed: Boolean = false,
    val actionState: DebugActionState = DebugActionState.Idle,
    val feedback: DebugFeedback? = null,
) : UiState {
    val isBusy: Boolean get() = actionState is DebugActionState.Busy
}

sealed interface DebugIntent : UiIntent {
    data object NavigateBack : DebugIntent
    data class SyncPlatformPermissions(val permissions: DeviceSettingsPermissions) : DebugIntent
    data class SelectAlarmOverride(val override: DebugAlarmFireOverride) : DebugIntent
    data object FireAlarmNow : DebugIntent
    data object ScheduleDelayedAlarm5s : DebugIntent
    data class OpenAlarmAlertPreview(val forceLocked: Boolean) : DebugIntent
    data class PreviewBuiltInSound(val preset: BuiltInAlarmSound) : DebugIntent
    data object StopSoundPreview : DebugIntent
    data object RefreshScheduledAlarms : DebugIntent
    data object ResyncUpcomingAlarms : DebugIntent
    data object StopAllAlarmsAndNotifications : DebugIntent
    data class SeedPreset(val preset: DebugSeedPreset) : DebugIntent
    data object ClearAllMedicationData : DebugIntent
    data class PreviewDurScenario(val scenario: DebugDurPreviewScenario) : DebugIntent
    data object ReplaySplash : DebugIntent
    data object ReplayOnboarding : DebugIntent
    data class ClickPermissionRow(val destination: SystemSettingsDestination) : DebugIntent
    data object ClickCameraPermission : DebugIntent
    data object SendTestNonFatalLog : DebugIntent
    data object ClickTriggerTestCrash : DebugIntent
    data object DismissFeedback : DebugIntent
}

sealed interface DebugEffect : UiEffect {
    data object NavigateBack : DebugEffect
    data object NavigateToDurPreview : DebugEffect
    data object ReplaySplash : DebugEffect
    data object ReplayOnboarding : DebugEffect
    data class OpenSystemSettings(val destination: SystemSettingsDestination) : DebugEffect
    data object RequestCameraPermission : DebugEffect
}
