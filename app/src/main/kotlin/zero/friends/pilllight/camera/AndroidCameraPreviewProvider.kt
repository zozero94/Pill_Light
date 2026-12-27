package zero.friends.pilllight.camera

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.annotation.RequiresApi
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import zero.friends.pilllight.shared.bridge.CameraPreviewProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private const val MAX_IMAGE_DIMENSION_PX = 2048
private const val JPEG_OUTPUT_QUALITY = 90
private const val JPEG_BUFFER_INITIAL_BYTES = 64 * 1024
private const val DOCUMENT_SCAN_DECODE_ERROR_MESSAGE =
    "스캔한 사진을 불러오지 못했어요. 직접 촬영하거나 앨범에서 선택해 주세요."
private const val PENDING_SCAN_DELIVERY_TTL_MS = 10_000L
internal const val MAX_RAW_GALLERY_BYTES = 32 * 1024 * 1024
internal const val MAX_SOURCE_DIMENSION_PX = 20_000
internal const val MAX_SOURCE_PIXELS = 100_000_000L

private sealed interface PendingDocumentScanPayload {
    data class Scanned(val bytes: ByteArray) : PendingDocumentScanPayload
    data class Failed(val errorCode: String, val userMessage: String) : PendingDocumentScanPayload
}

private data class PendingDocumentScanDelivery(
    val generation: Long,
    val createdAtElapsedMs: Long,
    val payload: PendingDocumentScanPayload,
)

private class ActiveDocumentScanCallbacks(
    var onScanned: ((ByteArray) -> Unit)? = null,
    var onError: ((String, String) -> Unit)? = null,
)

private class AndroidCameraInternalRefs(
    var cameraProvider: ProcessCameraProvider? = null,
    var lastHandledTrigger: Int = 0,
)

class AndroidCameraPreviewProvider : CameraPreviewProvider {

    private val scannerDecodeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val isLaunchingOrProcessingScan = AtomicBoolean(false)
    private var activeScanCallbacks: ActiveDocumentScanCallbacks? = null
    private var activeScanGeneration: Long = 0L
    private var pendingScanDelivery: PendingDocumentScanDelivery? = null

    override val supportsNativeDocumentScanner: Boolean = true

    @Composable
    override fun rememberDocumentScannerLauncher(
        onScanned: (ByteArray) -> Unit,
        onCancelled: () -> Unit,
        onUnavailable: (reason: String) -> Unit,
        onError: (errorCode: String, userMessage: String) -> Unit,
        onLaunched: () -> Unit,
    ): () -> Unit {
        val context = LocalContext.current
        val appContext = remember(context) { context.applicationContext }
        val currentContext by rememberUpdatedState(context)
        val currentOnLaunched by rememberUpdatedState(onLaunched)
        val currentOnScanned by rememberUpdatedState(onScanned)
        val currentOnCancelled by rememberUpdatedState(onCancelled)
        val currentOnUnavailable by rememberUpdatedState(onUnavailable)
        val currentOnError by rememberUpdatedState(onError)
        val isDisposed = remember { AtomicBoolean(false) }
        val callbackToken = remember { ActiveDocumentScanCallbacks() }

        DisposableEffect(callbackToken) {
            isDisposed.set(false)
            callbackToken.onScanned = { bytes -> currentOnScanned(bytes) }
            callbackToken.onError = { code, message -> currentOnError(code, message) }
            activeScanCallbacks = callbackToken

            val pending = pendingScanDelivery
            if (pending != null) {
                pendingScanDelivery = null
                val isFresh = SystemClock.elapsedRealtime() - pending.createdAtElapsedMs <= PENDING_SCAN_DELIVERY_TTL_MS
                if (isFresh && pending.generation == activeScanGeneration) {
                    when (val payload = pending.payload) {
                        is PendingDocumentScanPayload.Scanned -> currentOnScanned(payload.bytes)
                        is PendingDocumentScanPayload.Failed -> currentOnError(payload.errorCode, payload.userMessage)
                    }
                }
            }
            onDispose {
                isDisposed.set(true)
                callbackToken.onScanned = null
                callbackToken.onError = null
                if (activeScanCallbacks === callbackToken) {
                    activeScanCallbacks = null
                    val isConfigChange = currentContext.findActivity()?.isChangingConfigurations == true
                    if (!isConfigChange) {
                        pendingScanDelivery = null
                        activeScanGeneration += 1L
                    }
                }
            }
        }

        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartIntentSenderForResult(),
        ) { result ->
            val resultGeneration = activeScanGeneration
            if (result.resultCode != Activity.RESULT_OK) {
                isLaunchingOrProcessingScan.set(false)
                if (!isDisposed.get()) {
                    currentOnCancelled()
                }
                return@rememberLauncherForActivityResult
            }

            val pageUri = runCatching {
                GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                    ?.pages
                    ?.firstOrNull()
                    ?.imageUri
            }.onFailure {
                Timber.w("Failed to parse ML Kit Document Scanner result: %s", it::class.simpleName)
            }.getOrNull()

            if (pageUri == null) {
                isLaunchingOrProcessingScan.set(false)
                deliverScanError(resultGeneration, "scan_uri_missing", DOCUMENT_SCAN_DECODE_ERROR_MESSAGE)
                return@rememberLauncherForActivityResult
            }

            scannerDecodeScope.launch {
                val bytes = try {
                    decodeImageUriSafely(
                        appContext = appContext,
                        uri = pageUri,
                        logErrorPrefix = "Failed to decode scanned document image",
                    )
                } finally {
                    isLaunchingOrProcessingScan.set(false)
                }

                if (bytes == null || bytes.isEmpty()) {
                    deliverScanError(resultGeneration, "scan_decode_failed", DOCUMENT_SCAN_DECODE_ERROR_MESSAGE)
                } else {
                    deliverScanSuccess(resultGeneration, bytes)
                }
            }
        }

        return remember(launcher) {
            {
                val activity = currentContext.findActivity()
                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                    currentOnUnavailable("activity_unavailable")
                } else if (isLaunchingOrProcessingScan.compareAndSet(false, true)) {
                    activeScanGeneration += 1L
                    pendingScanDelivery = null
                    runCatching {
                        val options = GmsDocumentScannerOptions.Builder()
                            .setGalleryImportAllowed(true)
                            .setPageLimit(1)
                            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                            .build()
                        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                    }.onSuccess { task ->
                        task.addOnSuccessListener { intentSender ->
                            if (isDisposed.get()) {
                                isLaunchingOrProcessingScan.set(false)
                                return@addOnSuccessListener
                            }
                            runCatching {
                                launcher.launch(IntentSenderRequest.Builder(intentSender).build())
                                currentOnLaunched()
                            }.onFailure { error ->
                                isLaunchingOrProcessingScan.set(false)
                                val reason = "gms_launch_${error::class.simpleName ?: "unknown"}"
                                Timber.w(
                                    "Failed to launch ML Kit Document Scanner intent (%s)",
                                    reason,
                                )
                                if (!isDisposed.get()) {
                                    currentOnUnavailable(reason)
                                }
                            }
                        }.addOnFailureListener { error ->
                            isLaunchingOrProcessingScan.set(false)
                            val reason = "gms_intent_${error::class.simpleName ?: "unknown"}"
                            Timber.w("ML Kit Document Scanner unavailable (%s)", reason)
                            if (!isDisposed.get()) {
                                currentOnUnavailable(reason)
                            }
                        }
                    }.onFailure { error ->
                        isLaunchingOrProcessingScan.set(false)
                        val reason = "gms_sync_${error::class.simpleName ?: "unknown"}"
                        Timber.w("ML Kit Document Scanner sync failure (%s)", reason)
                        if (!isDisposed.get()) {
                            currentOnUnavailable(reason)
                        }
                    }
                }
            }
        }
    }

    private fun deliverScanSuccess(generation: Long, bytes: ByteArray) {
        if (generation != activeScanGeneration) return
        val callback = activeScanCallbacks?.onScanned
        if (callback != null) {
            callback(bytes)
        } else {
            pendingScanDelivery = PendingDocumentScanDelivery(
                generation = generation,
                createdAtElapsedMs = SystemClock.elapsedRealtime(),
                payload = PendingDocumentScanPayload.Scanned(bytes),
            )
        }
    }

    private fun deliverScanError(generation: Long, errorCode: String, userMessage: String) {
        if (generation != activeScanGeneration) return
        val callback = activeScanCallbacks?.onError
        if (callback != null) {
            callback(errorCode, userMessage)
        } else {
            pendingScanDelivery = PendingDocumentScanDelivery(
                generation = generation,
                createdAtElapsedMs = SystemClock.elapsedRealtime(),
                payload = PendingDocumentScanPayload.Failed(errorCode, userMessage),
            )
        }
    }

    @Composable
    override fun CameraPreview(
        flashEnabled: Boolean,
        captureTrigger: Int,
        onCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val appContext = remember(context) { context.applicationContext }
        val lifecycleOwner = LocalLifecycleOwner.current
        val currentOnCaptured by rememberUpdatedState(onCaptured)
        val currentOnError by rememberUpdatedState(onError)

        var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
        var boundCamera by remember { mutableStateOf<Camera?>(null) }
        val internalRefs = remember { AndroidCameraInternalRefs(lastHandledTrigger = captureTrigger) }
        val isDisposed = remember { AtomicBoolean(false) }

        val preview = remember { Preview.Builder().build() }
        val imageCapture = remember {
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setJpegQuality(JPEG_OUTPUT_QUALITY)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1536, MAX_IMAGE_DIMENSION_PX),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build(),
                )
                .build()
        }
        val captureExecutor = remember { Executors.newSingleThreadExecutor() }
        val mainHandler = remember { Handler(Looper.getMainLooper()) }

        LaunchedEffect(lifecycleOwner) {
            try {
                val provider = ProcessCameraProvider.awaitInstance(appContext)
                if (isDisposed.get()) return@LaunchedEffect
                internalRefs.cameraProvider = provider

                val selector = when {
                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> null
                }
                if (selector == null) {
                    currentOnError("사용 가능한 카메라를 찾지 못했어요.")
                    return@LaunchedEffect
                }

                preview.setSurfaceProvider { request ->
                    if (!isDisposed.get()) {
                        surfaceRequest = request
                    }
                }
                provider.unbind(preview, imageCapture)
                boundCamera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageCapture,
                )
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Timber.e("Failed to bind CameraX preview: %s", t::class.simpleName)
                if (!isDisposed.get()) {
                    currentOnError("카메라를 시작하지 못했어요. 잠시 후 다시 시도해 주세요.")
                }
            }
        }

        LaunchedEffect(boundCamera, flashEnabled) {
            val camera = boundCamera ?: return@LaunchedEffect
            if (camera.cameraInfo.hasFlashUnit()) {
                runCatching { camera.cameraControl.enableTorch(flashEnabled) }
            }
        }

        LaunchedEffect(captureTrigger) {
            if (captureTrigger <= 0) {
                internalRefs.lastHandledTrigger = 0
                return@LaunchedEffect
            }
            if (captureTrigger == internalRefs.lastHandledTrigger) return@LaunchedEffect
            internalRefs.lastHandledTrigger = captureTrigger
            if (boundCamera == null) {
                currentOnError("카메라 준비 중이에요. 잠시 후 다시 눌러주세요.")
                return@LaunchedEffect
            }
            imageCapture.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val rotationDegrees = image.imageInfo.rotationDegrees
                        val rawBytes = try {
                            val buffer = image.planes.firstOrNull()?.buffer
                            if (buffer != null) {
                                ByteArray(buffer.remaining()).also { buffer.get(it) }
                            } else {
                                byteArrayOf()
                            }
                        } catch (t: Throwable) {
                            Timber.e("Failed to read captured image buffer: %s", t::class.simpleName)
                            byteArrayOf()
                        } finally {
                            image.close()
                        }

                        if (isDisposed.get()) return

                        val sanitizedBytes = if (rawBytes.isNotEmpty()) {
                            runCatching {
                                sanitizeAndDownsampleJpeg(rawBytes, rotationDegrees, MAX_IMAGE_DIMENSION_PX)
                            }.onFailure {
                                Timber.e("Failed to downsample/strip EXIF from captured image: %s", it::class.simpleName)
                            }.getOrDefault(byteArrayOf())
                        } else {
                            byteArrayOf()
                        }

                        mainHandler.post {
                            if (isDisposed.get()) return@post
                            if (sanitizedBytes.isEmpty()) {
                                currentOnError("사진 데이터를 읽지 못했어요. 다시 촬영해 주세요.")
                            } else {
                                currentOnCaptured(sanitizedBytes)
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Timber.e("CameraX capture failed: %s", exception::class.simpleName)
                        mainHandler.post {
                            if (isDisposed.get()) return@post
                            currentOnError("촬영에 실패했어요. 다시 시도해 주세요.")
                        }
                    }
                },
            )
        }

        DisposableEffect(Unit) {
            onDispose {
                isDisposed.set(true)
                mainHandler.removeCallbacksAndMessages(null)
                runCatching {
                    boundCamera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(false)
                    preview.surfaceProvider = null
                    internalRefs.cameraProvider?.unbind(preview, imageCapture)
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
        val appContext = remember(context) { context.applicationContext }
        val scope = rememberCoroutineScope()
        val currentOnPicked by rememberUpdatedState(onPicked)
        val currentOnError by rememberUpdatedState(onError)
        val isProcessingGallery = remember { AtomicBoolean(false) }

        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri == null) {
                isProcessingGallery.set(false)
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                val bytes = try {
                    decodeImageUriSafely(
                        appContext = appContext,
                        uri = uri,
                        logErrorPrefix = "Failed to decode gallery image",
                    )
                } finally {
                    isProcessingGallery.set(false)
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
                if (isProcessingGallery.compareAndSet(false, true)) {
                    runCatching {
                        launcher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    }.onFailure {
                        isProcessingGallery.set(false)
                        Timber.e("Failed to launch photo picker: %s", it::class.simpleName)
                        currentOnError("사진첩을 열지 못했어요.")
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun sanitizeAndDownsampleJpeg(
    rawBytes: ByteArray,
    rotationDegrees: Int,
    maxDimension: Int,
): ByteArray {
    val decodedFromFactory = decodeBitmapWithBitmapFactory(rawBytes, maxDimension)
    if (decodedFromFactory != null) {
        val matrix = Matrix().apply {
            if (rotationDegrees != 0) {
                postRotate(rotationDegrees.toFloat())
            }
        }
        return transformAndEncodeWithoutExif(decodedFromFactory, matrix, maxDimension)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return runCatching {
            val decoded = decodeBitmapWithImageDecoder(
                source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes)),
                maxDimension = maxDimension,
            )
            // ImageDecoder already applies embedded EXIF orientation; rotate only when EXIF has no orientation
            val exifOrientation = readExifOrientation(rawBytes)
            val alreadyOrientedByExif =
                exifOrientation != ExifInterface.ORIENTATION_UNDEFINED &&
                    exifOrientation != ExifInterface.ORIENTATION_NORMAL
            val matrix = Matrix().apply {
                if (!alreadyOrientedByExif && rotationDegrees != 0) {
                    postRotate(rotationDegrees.toFloat())
                }
            }
            transformAndEncodeWithoutExif(decoded, matrix, maxDimension)
        }.onFailure {
            Timber.w("ImageDecoder fallback failed for captured bytes: %s", it::class.simpleName)
        }.getOrDefault(byteArrayOf())
    }

    return byteArrayOf()
}

private suspend fun decodeImageUriSafely(
    appContext: Context,
    uri: Uri,
    logErrorPrefix: String,
): ByteArray? = withContext(Dispatchers.IO) {
    try {
        decodeUriAndStripExif(appContext, uri, MAX_IMAGE_DIMENSION_PX)
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Timber.e("$logErrorPrefix: %s", t::class.simpleName)
        null
    }
}

private fun decodeUriAndStripExif(
    appContext: Context,
    uri: Uri,
    maxDimension: Int,
): ByteArray? {
    val declaredSize = runCatching {
        appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
    }.getOrNull()
    if (declaredSize != null && declaredSize > MAX_RAW_GALLERY_BYTES) {
        Timber.w("Gallery file exceeds size limit (scheme=%s, bytes=%d)", uri.scheme, declaredSize)
        return null
    }
    if (declaredSize == null || declaredSize < 0L) {
        return decodeUriBoundedSingleStream(appContext, uri, maxDimension)
    }

    return decodeGalleryWithFallback(
        primary = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val bitmap = decodeBitmapWithImageDecoder(
                    source = ImageDecoder.createSource(appContext.contentResolver, uri),
                    maxDimension = maxDimension,
                )
                bitmap.compressToSanitizedJpegAndRecycle()
            } else {
                null
            }
        },
        fallback = {
            decodeUriWithSingleStreamFallback(appContext, uri, maxDimension)
        },
        onPrimaryError = { error ->
            Timber.w(
                "ImageDecoder failed for gallery uri (scheme=%s, error=%s), trying fallback",
                uri.scheme,
                error::class.simpleName,
            )
        },
    )
}

internal fun decodeGalleryWithFallback(
    primary: () -> ByteArray?,
    fallback: () -> ByteArray?,
    onPrimaryError: (Throwable) -> Unit = {},
): ByteArray? {
    val primaryResult = try {
        primary()
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        onPrimaryError(t)
        null
    }
    if (primaryResult != null && primaryResult.isNotEmpty()) return primaryResult
    return fallback()
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeBitmapWithImageDecoder(
    source: ImageDecoder.Source,
    maxDimension: Int,
): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
    val srcWidth = info.size.width
    val srcHeight = info.size.height
    require(isWithinSourcePixelLimits(srcWidth, srcHeight)) {
        "Image dimensions exceed safe bounds"
    }
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.isMutableRequired = false
    val (targetWidth, targetHeight) = computeScaledTargetSize(srcWidth, srcHeight, maxDimension)
    if (targetWidth < srcWidth || targetHeight < srcHeight) {
        decoder.setTargetSize(targetWidth, targetHeight)
    }
}

private fun decodeUriBoundedSingleStream(
    appContext: Context,
    uri: Uri,
    maxDimension: Int,
): ByteArray? {
    val stream = appContext.contentResolver.openInputStream(uri) ?: run {
        Timber.w("Image openInputStream returned null (scheme=%s)", uri.scheme)
        return null
    }
    val rawBytes = stream.use { readStreamBounded(it, MAX_RAW_GALLERY_BYTES) } ?: run {
        Timber.w("Image exceeded max size or was empty (scheme=%s)", uri.scheme)
        return null
    }
    return decodeGalleryWithFallback(
        primary = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val bitmap = decodeBitmapWithImageDecoder(
                    source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes)),
                    maxDimension = maxDimension,
                )
                bitmap.compressToSanitizedJpegAndRecycle()
            } else {
                null
            }
        },
        fallback = {
            val decoded = decodeBitmapWithBitmapFactory(rawBytes, maxDimension) ?: return@decodeGalleryWithFallback null
            val matrix = orientationMatrix(readExifOrientation(rawBytes))
            transformAndEncodeWithoutExif(decoded, matrix, maxDimension)
        },
        onPrimaryError = { error ->
            Timber.w(
                "Bounded ImageDecoder failed (scheme=%s, error=%s), trying fallback",
                uri.scheme,
                error::class.simpleName,
            )
        },
    )
}

private fun decodeUriWithSingleStreamFallback(
    appContext: Context,
    uri: Uri,
    maxDimension: Int,
): ByteArray? {
    val stream = appContext.contentResolver.openInputStream(uri) ?: run {
        Timber.w("Gallery openInputStream returned null (scheme=%s)", uri.scheme)
        return null
    }
    val rawBytes = stream.use { readStreamBounded(it, MAX_RAW_GALLERY_BYTES) } ?: run {
        Timber.w("Gallery image exceeded max size or was empty (scheme=%s)", uri.scheme)
        return null
    }
    val decoded = decodeBitmapWithBitmapFactory(rawBytes, maxDimension) ?: run {
        Timber.w("Gallery BitmapFactory decode returned null (scheme=%s, bytes=%d)", uri.scheme, rawBytes.size)
        return null
    }
    val matrix = orientationMatrix(readExifOrientation(rawBytes))
    return transformAndEncodeWithoutExif(decoded, matrix, maxDimension)
}

private fun decodeBitmapWithBitmapFactory(
    rawBytes: ByteArray,
    maxDimension: Int,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    if (!isWithinSourcePixelLimits(bounds.outWidth, bounds.outHeight)) return null

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
}

private fun readExifOrientation(rawBytes: ByteArray): Int = runCatching {
    ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL,
    )
}.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

private fun Bitmap.compressToSanitizedJpegAndRecycle(): ByteArray = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        // Strip Ultra HDR Gainmap & XMP/MPF metadata so output is always plain SDR JPEG
        setGainmap(null)
    }
    ByteArrayOutputStream(JPEG_BUFFER_INITIAL_BYTES).use { out ->
        compress(Bitmap.CompressFormat.JPEG, JPEG_OUTPUT_QUALITY, out)
        out.toByteArray()
    }
} finally {
    recycle()
}

private fun transformAndEncodeWithoutExif(
    decoded: Bitmap,
    orientationMatrix: Matrix,
    maxDimension: Int,
): ByteArray {
    var transformed: Bitmap = decoded
    return try {
        val longEdge = maxOf(decoded.width, decoded.height)
        val scale = if (longEdge > maxDimension) maxDimension.toFloat() / longEdge.toFloat() else 1f
        if (scale < 1f) {
            orientationMatrix.postScale(scale, scale)
        }
        if (!orientationMatrix.isIdentity) {
            transformed = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                orientationMatrix,
                true,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            transformed.setGainmap(null)
        }
        ByteArrayOutputStream(JPEG_BUFFER_INITIAL_BYTES).use { out ->
            transformed.compress(Bitmap.CompressFormat.JPEG, JPEG_OUTPUT_QUALITY, out)
            out.toByteArray()
        }
    } finally {
        if (transformed !== decoded) {
            transformed.recycle()
        }
        decoded.recycle()
    }
}

internal fun isWithinSourcePixelLimits(
    width: Int,
    height: Int,
): Boolean {
    if (width <= 0 || height <= 0) return false
    if (width > MAX_SOURCE_DIMENSION_PX || height > MAX_SOURCE_DIMENSION_PX) return false
    return width.toLong() * height.toLong() <= MAX_SOURCE_PIXELS
}

internal fun computeScaledTargetSize(
    width: Int,
    height: Int,
    maxDimension: Int,
): Pair<Int, Int> {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return width to height
    val longEdge = maxOf(width, height)
    if (longEdge <= maxDimension) return width to height
    val scale = maxDimension.toFloat() / longEdge.toFloat()
    val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
    val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
    return targetWidth to targetHeight
}

internal fun readStreamBounded(
    input: InputStream,
    maxBytes: Int,
): ByteArray? {
    if (maxBytes <= 0) return null
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) return null
        output.write(buffer, 0, read)
    }
    return if (total == 0) null else output.toByteArray()
}

internal fun computeSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
    var sampleSize = 1
    var longEdge = maxOf(width, height)
    while (longEdge / 2 >= maxDimension) {
        sampleSize *= 2
        longEdge /= 2
    }
    return sampleSize
}

private fun orientationMatrix(orientation: Int): Matrix = Matrix().apply {
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            postRotate(90f)
            postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            postRotate(270f)
            postScale(-1f, 1f)
        }
    }
}
