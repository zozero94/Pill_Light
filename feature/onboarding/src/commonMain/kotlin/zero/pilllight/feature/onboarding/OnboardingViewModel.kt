package zero.pilllight.feature.onboarding

import zero.pilllight.core.mvi.MviViewModel

class OnboardingViewModel : MviViewModel<OnboardingUiState, OnboardingIntent, OnboardingEffect>(
    initialState = OnboardingUiState(),
) {
    override fun onIntent(intent: OnboardingIntent) {
        when (intent) {
            OnboardingIntent.CompleteSplash -> {
                if (currentState.step is OnboardingStep.Splash) {
                    val nextStep = if (currentState.allRequiredGranted) {
                        OnboardingStep.Completed
                    } else {
                        OnboardingStep.Permissions(PermissionPromptState.NotRequestedYet)
                    }
                    updateState { copy(step = nextStep) }
                }
            }

            is OnboardingIntent.SyncInitialPermissions -> {
                updateState {
                    val nextStep = if (
                        step is OnboardingStep.Permissions &&
                        !step.isDebugPreview &&
                        intent.notificationGranted
                    ) {
                        OnboardingStep.Completed
                    } else {
                        step
                    }
                    copy(step = nextStep, notificationGranted = intent.notificationGranted)
                }
            }

            OnboardingIntent.ClickAllowAll -> {
                if (currentState.allRequiredGranted) {
                    updateState { copy(step = OnboardingStep.Completed) }
                    sendEffect(OnboardingEffect.ContinueToHome)
                } else {
                    sendEffect(OnboardingEffect.RequestNotificationPermission)
                }
            }

            OnboardingIntent.ClickSkip -> {
                updateState { copy(step = OnboardingStep.Completed) }
                sendEffect(OnboardingEffect.ContinueToHome)
            }

            OnboardingIntent.DismissSettingsDialog -> dismissSettingsDialog()

            OnboardingIntent.ConfirmOpenSettings -> {
                dismissSettingsDialog()
                sendEffect(OnboardingEffect.OpenNotificationSettings)
            }

            is OnboardingIntent.OnPermissionsResult -> {
                var enteredMainNow = false
                updateState {
                    val nextStep = when (step) {
                        is OnboardingStep.Splash, OnboardingStep.Completed -> step
                        is OnboardingStep.Permissions -> {
                            if (intent.notificationGranted) {
                                enteredMainNow = true
                                OnboardingStep.Completed
                            } else {
                                OnboardingStep.Permissions(PermissionPromptState.DeniedDialogVisible)
                            }
                        }
                    }
                    copy(step = nextStep, notificationGranted = intent.notificationGranted)
                }
                if (enteredMainNow) {
                    sendEffect(OnboardingEffect.ContinueToHome)
                }
            }

            OnboardingIntent.DebugReplaySplash -> {
                updateState { copy(step = OnboardingStep.Splash) }
            }

            OnboardingIntent.DebugReplayOnboarding -> {
                updateState {
                    copy(
                        step = OnboardingStep.Permissions(
                            promptState = PermissionPromptState.NotRequestedYet,
                            isDebugPreview = true,
                        ),
                    )
                }
            }
        }
    }

    private fun dismissSettingsDialog() {
        updateState {
            val p = step
            if (p is OnboardingStep.Permissions && p.promptState == PermissionPromptState.DeniedDialogVisible) {
                copy(step = OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed))
            } else {
                this
            }
        }
    }
}
