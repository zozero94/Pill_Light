package zero.pilllight.feature.camera

import zero.pilllight.core.mvi.MviViewModel

class CameraViewModel(
    initialErrorMessage: String? = null,
) : MviViewModel<CameraUiState, CameraIntent, CameraEffect>(
    CameraUiState(
        captureState = if (initialErrorMessage.isNullOrBlank()) {
            CameraCaptureState.Idle
        } else {
            CameraCaptureState.Error(initialErrorMessage)
        },
    ),
) {
    override fun onIntent(intent: CameraIntent) {
        when (intent) {
            is CameraIntent.SyncCameraPermission -> {
                updateState {
                    if (intent.granted) {
                        copy(permissionState = CameraPermissionState.Granted)
                    } else {
                        copy(
                            permissionState = CameraPermissionState.Denied(
                                requiresSettingsRedirect = intent.requiresSettingsRedirect,
                            ),
                            flashEnabled = false,
                            captureState = if (captureState is CameraCaptureState.Capturing) {
                                CameraCaptureState.Idle
                            } else {
                                captureState
                            },
                            captureTrigger = CaptureTriggerToken.NONE,
                        )
                    }
                }
            }

            CameraIntent.CaptureBag -> {
                if (!currentState.cameraPermissionGranted) {
                    sendEffect(CameraEffect.RequestCameraPermission)
                    return
                }
                if (currentState.isCapturing) return
                updateState {
                    copy(
                        captureState = CameraCaptureState.Capturing,
                        captureTrigger = captureTrigger.next(),
                    )
                }
            }

            is CameraIntent.OnImageCaptured -> {
                if (currentState.permissionState !is CameraPermissionState.Granted ||
                    currentState.captureState !is CameraCaptureState.Capturing
                ) {
                    return
                }
                if (intent.imageBytes.isEmpty()) {
                    updateState {
                        copy(
                            captureState = CameraCaptureState.Error("사진을 읽지 못했어요. 다시 촬영해 주세요."),
                        )
                    }
                } else {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                    sendEffect(CameraEffect.NavigateToDurResult(intent.imageBytes))
                }
            }

            is CameraIntent.OnGalleryImagePicked -> {
                if (intent.imageBytes.isEmpty()) {
                    updateState {
                        copy(
                            captureState = CameraCaptureState.Error("선택한 사진을 불러오지 못했어요."),
                        )
                    }
                } else {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                    sendEffect(CameraEffect.NavigateToDurResult(intent.imageBytes))
                }
            }

            is CameraIntent.OnCaptureError -> {
                updateState {
                    copy(captureState = CameraCaptureState.Error(intent.message))
                }
            }

            CameraIntent.DismissError -> {
                if (currentState.captureState is CameraCaptureState.Error) {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                }
            }

            CameraIntent.ToggleFlash -> {
                if (!currentState.cameraPermissionGranted) return
                updateState { copy(flashEnabled = !flashEnabled) }
            }

            CameraIntent.OpenGallery -> {
                if (currentState.isCapturing) return
                if (currentState.captureState is CameraCaptureState.Error) {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                }
                sendEffect(CameraEffect.LaunchGalleryPicker)
            }

            CameraIntent.RequestCameraPermission -> {
                sendEffect(CameraEffect.RequestCameraPermission)
            }

            CameraIntent.Close -> {
                updateState {
                    copy(
                        captureState = CameraCaptureState.Idle,
                        flashEnabled = false,
                        captureTrigger = CaptureTriggerToken.NONE,
                    )
                }
                sendEffect(CameraEffect.NavigateBack)
            }
        }
    }
}
