package zero.friends.pilllight.camera

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import zero.friends.pilllight.shared.bridge.CameraPreviewProvider
import java.util.concurrent.Executors

class AndroidCameraPreviewProvider : CameraPreviewProvider {

    @Composable
    override fun CameraPreview(
        flashEnabled: Boolean,
        captureTrigger: Int,
        onCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val currentOnCaptured by rememberUpdatedState(onCaptured)
        val currentOnError by rememberUpdatedState(onError)

        var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
        var boundCamera by remember { mutableStateOf<Camera?>(null) }
        var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

        val imageCapture = remember {
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
        }
        val captureExecutor = remember { Executors.newSingleThreadExecutor() }
        val mainHandler = remember { Handler(Looper.getMainLooper()) }

        LaunchedEffect(lifecycleOwner) {
            try {
                val provider = ProcessCameraProvider.awaitInstance(context)
                cameraProviderRef = provider
                val preview = Preview.Builder().build().apply {
                    setSurfaceProvider { request -> surfaceRequest = request }
                }
                provider.unbindAll()
                boundCamera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture,
                )
            } catch (t: Throwable) {
                Timber.e(t, "Failed to bind CameraX preview")
                currentOnError("카메라를 시작하지 못했어요. 잠시 후 다시 시도해 주세요.")
            }
        }

        LaunchedEffect(boundCamera, flashEnabled) {
            val camera = boundCamera ?: return@LaunchedEffect
            if (camera.cameraInfo.hasFlashUnit()) {
                runCatching { camera.cameraControl.enableTorch(flashEnabled) }
            }
        }

        LaunchedEffect(captureTrigger) {
            if (captureTrigger <= 0) return@LaunchedEffect
            if (boundCamera == null) {
                currentOnError("카메라 준비 중이에요. 잠시 후 다시 눌러주세요.")
                return@LaunchedEffect
            }
            imageCapture.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bytes = try {
                            val buffer = image.planes.firstOrNull()?.buffer
                            if (buffer != null) {
                                ByteArray(buffer.remaining()).also { buffer.get(it) }
                            } else {
                                byteArrayOf()
                            }
                        } catch (t: Throwable) {
                            Timber.e(t, "Failed to read captured image buffer")
                            byteArrayOf()
                        } finally {
                            image.close()
                        }
                        mainHandler.post {
                            if (bytes.isEmpty()) {
                                currentOnError("사진 데이터를 읽지 못했어요. 다시 촬영해 주세요.")
                            } else {
                                currentOnCaptured(bytes)
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Timber.e(exception, "CameraX capture failed")
                        mainHandler.post {
                            currentOnError("촬영에 실패했어요. 다시 시도해 주세요.")
                        }
                    }
                },
            )
        }

        DisposableEffect(Unit) {
            onDispose {
                runCatching {
                    boundCamera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(false)
                    cameraProviderRef?.unbindAll()
                }
                captureExecutor.shutdown()
            }
        }

        surfaceRequest?.let { request ->
            CameraXViewfinder(
                surfaceRequest = request,
                modifier = modifier,
            )
        }
    }

    @Composable
    override fun rememberGalleryLauncher(
        onPicked: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): () -> Unit {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val currentOnPicked by rememberUpdatedState(onPicked)
        val currentOnError by rememberUpdatedState(onError)

        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes == null || bytes.isEmpty()) {
                    currentOnError("선택한 사진을 불러오지 못했어요.")
                } else {
                    currentOnPicked(bytes)
                }
            }
        }

        return remember(launcher) {
            {
                launcher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
        }
    }
}
