package zero.pilllight.feature.onboarding

import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState

sealed interface PermissionPromptState {
    data object NotRequestedYet : PermissionPromptState
    data object DeniedDialogVisible : PermissionPromptState
    data object DeniedDialogDismissed : PermissionPromptState
}

sealed interface OnboardingStep {
    data object Splash : OnboardingStep
    data class Permissions(
        val promptState: PermissionPromptState = PermissionPromptState.NotRequestedYet,
        val isDebugPreview: Boolean = false,
    ) : OnboardingStep
    data object Completed : OnboardingStep
}

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.Splash,
    val notificationGranted: Boolean = false,
) : UiState {
    val splashCompleted: Boolean get() = step !is OnboardingStep.Splash
    val allRequiredGranted: Boolean get() = notificationGranted
    val hasRequestedPermissions: Boolean
        get() = when (val s = step) {
            is OnboardingStep.Permissions -> s.promptState != PermissionPromptState.NotRequestedYet
            OnboardingStep.Splash, OnboardingStep.Completed -> false
        }
    val showSettingsDialog: Boolean
        get() = (step as? OnboardingStep.Permissions)?.promptState == PermissionPromptState.DeniedDialogVisible
    val canEnterMainApp: Boolean get() = step is OnboardingStep.Completed
}

sealed interface OnboardingIntent : UiIntent {
    data object CompleteSplash : OnboardingIntent

    data class SyncInitialPermissions(
        val notificationGranted: Boolean,
    ) : OnboardingIntent

    data object ClickAllowAll : OnboardingIntent

    data object ClickSkip : OnboardingIntent

    data object DismissSettingsDialog : OnboardingIntent

    data object ConfirmOpenSettings : OnboardingIntent

    data class OnPermissionsResult(
        val notificationGranted: Boolean,
    ) : OnboardingIntent

    data object DebugReplaySplash : OnboardingIntent

    data object DebugReplayOnboarding : OnboardingIntent
}

sealed interface OnboardingEffect : UiEffect {
    data object RequestNotificationPermission : OnboardingEffect
    data object OpenNotificationSettings : OnboardingEffect
    data object ContinueToHome : OnboardingEffect
}
