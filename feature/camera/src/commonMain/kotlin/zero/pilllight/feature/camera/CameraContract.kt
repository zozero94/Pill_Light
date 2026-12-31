package zero.pilllight.feature.camera

import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState

sealed interface CameraPermissionState {
    data object Granted : CameraPermissionState
    data class Denied(val requiresSettingsRedirect: Boolean = false) : CameraPermissionState
}

sealed interface CameraCaptureState {
    data object Idle : CameraCaptureState
    data object Capturing : CameraCaptureState
    data class Error(val message: String) : CameraCaptureState
}

@kotlin.jvm.JvmInline
value class CaptureTriggerToken(val sequence: Int = 0) {
    fun next(): CaptureTriggerToken = CaptureTriggerToken(sequence + 1)

    companion object {
        val NONE = CaptureTriggerToken(0)
    }
}

data class CameraUiState(
    val permissionState: CameraPermissionState = CameraPermissionState.Denied(),
    val captureState: CameraCaptureState = CameraCaptureState.Idle,
    val flashEnabled: Boolean = false,
    val captureTrigger: CaptureTriggerToken = CaptureTriggerToken.NONE,
) : UiState {
    val cameraPermissionGranted: Boolean get() = permissionState is CameraPermissionState.Granted
    val requiresSettingsRedirect: Boolean
        get() = (permissionState as? CameraPermissionState.Denied)?.requiresSettingsRedirect == true
    val isCapturing: Boolean get() = captureState is CameraCaptureState.Capturing
    val errorMessage: String? get() = (captureState as? CameraCaptureState.Error)?.message
}

sealed interface CameraIntent : UiIntent {
    data class SyncCameraPermission(
        val granted: Boolean,
        val requiresSettingsRedirect: Boolean = false,
    ) : CameraIntent

    data object CaptureBag : CameraIntent
    data class OnImageCaptured(val imageBytes: ByteArray) : CameraIntent {
        override fun equals(other: Any?): Boolean =
            other is OnImageCaptured && imageBytes.contentEquals(other.imageBytes)

        override fun hashCode(): Int = imageBytes.contentHashCode()
    }

    data class OnGalleryImagePicked(val imageBytes: ByteArray) : CameraIntent {
        override fun equals(other: Any?): Boolean =
            other is OnGalleryImagePicked && imageBytes.contentEquals(other.imageBytes)

        override fun hashCode(): Int = imageBytes.contentHashCode()
    }

    data class OnCaptureError(val message: String) : CameraIntent
    data object DismissError : CameraIntent
    data object ToggleFlash : CameraIntent
    data object OpenGallery : CameraIntent
    data object RequestCameraPermission : CameraIntent
    data object Close : CameraIntent
}

sealed interface CameraEffect : UiEffect {
    data class NavigateToDurResult(val capturedImageBytes: ByteArray? = null) : CameraEffect {
        override fun equals(other: Any?): Boolean =
            other is NavigateToDurResult && (
                (capturedImageBytes == null && other.capturedImageBytes == null) ||
                    (capturedImageBytes != null && other.capturedImageBytes != null &&
                        capturedImageBytes.contentEquals(other.capturedImageBytes))
                )

        override fun hashCode(): Int = capturedImageBytes?.contentHashCode() ?: 0
    }

    data object LaunchGalleryPicker : CameraEffect
    data object RequestCameraPermission : CameraEffect
    data object NavigateBack : CameraEffect
}
