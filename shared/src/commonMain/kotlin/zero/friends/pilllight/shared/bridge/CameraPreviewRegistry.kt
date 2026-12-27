package zero.friends.pilllight.shared.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

interface CameraPreviewProvider {
    val supportsNativeDocumentScanner: Boolean
        get() = false

    @Composable
    fun rememberDocumentScannerLauncher(
        onScanned: (ByteArray) -> Unit,
        onCancelled: () -> Unit,
        onUnavailable: (reason: String) -> Unit,
        onError: (errorCode: String, userMessage: String) -> Unit,
        onLaunched: () -> Unit = {},
    ): () -> Unit = {
        onUnavailable("unsupported_provider")
    }

    @Composable
    fun CameraPreview(
        flashEnabled: Boolean,
        captureTrigger: Int,
        onCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit,
        modifier: Modifier,
    )

    @Composable
    fun rememberGalleryLauncher(
        onPicked: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): () -> Unit
}

object NoOpCameraPreviewProvider : CameraPreviewProvider {
    @Composable
    override fun CameraPreview(
        flashEnabled: Boolean,
        captureTrigger: Int,
        onCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit,
        modifier: Modifier,
    ) {
        var lastHandledTrigger by remember { mutableIntStateOf(captureTrigger) }
        LaunchedEffect(captureTrigger) {
            if (captureTrigger <= 0) {
                lastHandledTrigger = 0
                return@LaunchedEffect
            }
            if (captureTrigger != lastHandledTrigger) {
                lastHandledTrigger = captureTrigger
                // Fallback for previews/tests/non-camera environments
                onCaptured(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            }
        }
    }

    @Composable
    override fun rememberGalleryLauncher(
        onPicked: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): () -> Unit = {
        onError("이 기기에서는 앨범 선택을 아직 지원하지 않아요.")
    }
}

object CameraPreviewRegistry {
    private var delegate by mutableStateOf<CameraPreviewProvider>(NoOpCameraPreviewProvider)

    fun install(provider: CameraPreviewProvider) {
        delegate = provider
    }

    fun reset() {
        delegate = NoOpCameraPreviewProvider
    }

    fun current(): CameraPreviewProvider = delegate
}
