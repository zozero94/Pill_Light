package zero.friends.pilllight.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import androidx.annotation.RequiresApi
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
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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

private const val MAX_IMAGE_DIMENSION_PX = 1600
private const val JPEG_OUTPUT_QUALITY = 82
internal const val MAX_RAW_GALLERY_BYTES = 32 * 1024 * 1024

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
        val appContext = remember(context) { context.applicationContext }
        val lifecycleOwner = LocalLifecycleOwner.current
        val currentOnCaptured by rememberUpdatedState(onCaptured)
        val currentOnError by rememberUpdatedState(onError)

        var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
        var boundCamera by remember { mutableStateOf<Camera?>(null) }
        var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
        var lastHandledTrigger by remember { mutableIntStateOf(captureTrigger) }
        val isDisposed = remember { AtomicBoolean(false) }

        val preview = remember { Preview.Builder().build() }
        val imageCapture = remember {
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setJpegQuality(JPEG_OUTPUT_QUALITY)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1200, MAX_IMAGE_DIMENSION_PX),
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
                cameraProviderRef = provider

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
                Timber.e(t, "Failed to bind CameraX preview")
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
            if (captureTrigger <= 0 || captureTrigger == lastHandledTrigger) return@LaunchedEffect
            lastHandledTrigger = captureTrigger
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
                            Timber.e(t, "Failed to read captured image buffer")
                            byteArrayOf()
                        } finally {
                            image.close()
                        }

                        val sanitizedBytes = if (rawBytes.isNotEmpty()) {
                            runCatching {
                                sanitizeAndDownsampleJpeg(rawBytes, rotationDegrees, MAX_IMAGE_DIMENSION_PX)
                            }.onFailure {
                                Timber.e(it, "Failed to downsample/strip EXIF from captured image")
                            }.getOrNull() ?: byteArrayOf()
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
                        Timber.e(exception, "CameraX capture failed")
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
                    cameraProviderRef?.unbind(preview, imageCapture)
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

        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        decodeUriAndStripExif(appContext, uri, MAX_IMAGE_DIMENSION_PX)
                    }.onFailure {
                        Timber.e(it, "Failed to decode gallery image")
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
                runCatching {
                    launcher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                }.onFailure {
                    Timber.e(it, "Failed to launch photo picker")
                    currentOnError("사진첩을 열지 못했어요.")
                }
            }
        }
    }
}

private fun sanitizeAndDownsampleJpeg(
    rawBytes: ByteArray,
    rotationDegrees: Int,
    maxDimension: Int,
): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
        if (decoded != null) {
            val matrix = Matrix().apply {
                if (rotationDegrees != 0) {
                    postRotate(rotationDegrees.toFloat())
                }
            }
            return transformAndEncodeWithoutExif(decoded, matrix, maxDimension)
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return runCatching {
            val decoded = decodeBytesWithImageDecoder(rawBytes, maxDimension)
            val matrix = Matrix().apply {
                if (rotationDegrees != 0) {
                    postRotate(rotationDegrees.toFloat())
                }
            }
            transformAndEncodeWithoutExif(decoded, matrix, maxDimension)
        }.onFailure {
            Timber.w(it, "ImageDecoder fallback failed for captured bytes")
        }.getOrDefault(byteArrayOf())
    }

    return byteArrayOf()
}

private fun decodeUriAndStripExif(
    appContext: Context,
    uri: Uri,
    maxDimension: Int,
): ByteArray? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val imageDecoderResult = runCatching {
            decodeUriWithImageDecoder(appContext, uri, maxDimension)
        }.onFailure {
            Timber.w(it, "ImageDecoder failed for gallery uri (scheme=%s), trying single-stream fallback", uri.scheme)
        }.getOrNull()
        if (imageDecoderResult != null && imageDecoderResult.isNotEmpty()) {
            return imageDecoderResult
        }
    }

    return decodeUriWithSingleStreamFallback(appContext, uri, maxDimension)
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeUriWithImageDecoder(
    appContext: Context,
    uri: Uri,
    maxDimension: Int,
): ByteArray {
    val source = ImageDecoder.createSource(appContext.contentResolver, uri)
    val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        val srcWidth = info.size.width
        val srcHeight = info.size.height
        val (targetWidth, targetHeight) = computeScaledTargetSize(srcWidth, srcHeight, maxDimension)
        if (targetWidth < srcWidth || targetHeight < srcHeight) {
            decoder.setTargetSize(targetWidth, targetHeight)
        }
    }
    return try {
        ByteArrayOutputStream().use { out ->
            decoded.compress(Bitmap.CompressFormat.JPEG, JPEG_OUTPUT_QUALITY, out)
            out.toByteArray()
        }
    } finally {
        decoded.recycle()
    }
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeBytesWithImageDecoder(
    rawBytes: ByteArray,
    maxDimension: Int,
): Bitmap {
    val source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        val srcWidth = info.size.width
        val srcHeight = info.size.height
        val (targetWidth, targetHeight) = computeScaledTargetSize(srcWidth, srcHeight, maxDimension)
        if (targetWidth < srcWidth || targetHeight < srcHeight) {
            decoder.setTargetSize(targetWidth, targetHeight)
        }
    }
}

private fun decodeUriWithSingleStreamFallback(
    appContext: Context,
    uri: Uri,
    maxDimension: Int,
): ByteArray? {
    val resolver = appContext.contentResolver
    val stream = resolver.openInputStream(uri)
    if (stream == null) {
        Timber.w("Gallery openInputStream returned null (scheme=%s)", uri.scheme)
        return null
    }
    val rawBytes = stream.use { readStreamBounded(it, MAX_RAW_GALLERY_BYTES) }
    if (rawBytes == null) {
        Timber.w("Gallery image exceeded max size or was empty (scheme=%s)", uri.scheme)
        return null
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        Timber.w("Gallery bounds decode failed (scheme=%s, bytes=%d)", uri.scheme, rawBytes.size)
        return null
    }

    val exifOrientation = runCatching {
        ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
    if (decoded == null) {
        Timber.w("Gallery BitmapFactory decode returned null (scheme=%s, bytes=%d)", uri.scheme, rawBytes.size)
        return null
    }

    val matrix = orientationMatrix(exifOrientation)
    return transformAndEncodeWithoutExif(decoded, matrix, maxDimension)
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

private fun transformAndEncodeWithoutExif(
    decoded: Bitmap,
    orientationMatrix: Matrix,
    maxDimension: Int,
): ByteArray {
    val longEdge = maxOf(decoded.width, decoded.height)
    val scale = if (longEdge > maxDimension) maxDimension.toFloat() / longEdge.toFloat() else 1f
    if (scale < 1f) {
        orientationMatrix.postScale(scale, scale)
    }

    val transformed = if (orientationMatrix.isIdentity) {
        decoded
    } else {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, orientationMatrix, true)
    }

    return try {
        ByteArrayOutputStream().use { out ->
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

private fun computeSampleSize(width: Int, height: Int, maxDimension: Int): Int {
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
