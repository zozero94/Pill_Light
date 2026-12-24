package zero.friends.pilllight.shared.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCapturePhoto
import platform.AVFoundation.AVCapturePhotoCaptureDelegateProtocol
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCapturePhotoSettings
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetPhoto
import platform.AVFoundation.AVCaptureTorchModeOff
import platform.AVFoundation.AVCaptureTorchModeOn
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.fileDataRepresentation
import platform.AVFoundation.hasTorch
import platform.AVFoundation.torchMode
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCompatible
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIGraphicsImageRendererFormatRangeStandard
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy
import kotlin.math.roundToInt

private const val IOS_MAX_IMAGE_DIMENSION_PX = 1600.0
private const val IOS_JPEG_OUTPUT_QUALITY = 0.82
private const val PUBLIC_IMAGE_UTI = "public.image"

@OptIn(ExperimentalForeignApi::class)
object IosCameraPreviewProvider : CameraPreviewProvider {

    @Composable
    override fun CameraPreview(
        flashEnabled: Boolean,
        captureTrigger: Int,
        onCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit,
        modifier: Modifier,
    ) {
        val currentOnCaptured by rememberUpdatedState(onCaptured)
        val currentOnError by rememberUpdatedState(onError)

        val captureDevice = remember { AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) }
        val sessionQueue = remember {
            dispatch_queue_create("zero.friends.pilllight.camera.session", null)
        }
        val session = remember { AVCaptureSession() }
        val photoOutput = remember { AVCapturePhotoOutput() }
        val previewView = remember { CameraPreviewUIView() }
        var isSessionConfigured by remember { mutableStateOf(false) }
        var isDisposed by remember { mutableStateOf(false) }
        var lastHandledTrigger by remember { mutableIntStateOf(captureTrigger) }
        var activePhotoDelegate by remember { mutableStateOf<AVCapturePhotoCaptureDelegateProtocol?>(null) }

        DisposableEffect(captureDevice) {
            isDisposed = false
            if (captureDevice != null) {
                val input = AVCaptureDeviceInput.deviceInputWithDevice(captureDevice, error = null)
                if (input != null) {
                    session.beginConfiguration()
                    if (session.canSetSessionPreset(AVCaptureSessionPresetPhoto)) {
                        session.sessionPreset = AVCaptureSessionPresetPhoto
                    }
                    if (session.canAddInput(input)) {
                        session.addInput(input)
                    }
                    if (session.canAddOutput(photoOutput)) {
                        session.addOutput(photoOutput)
                    }
                    session.commitConfiguration()
                    previewView.attachSession(session)
                    isSessionConfigured = true
                    dispatch_async(sessionQueue) {
                        if (!session.running) {
                            session.startRunning()
                        }
                    }
                } else {
                    currentOnError("카메라를 시작하지 못했어요. 잠시 후 다시 시도해 주세요.")
                }
            }

            onDispose {
                isDisposed = true
                activePhotoDelegate = null
                setTorch(captureDevice, enabled = false)
                if (isSessionConfigured) {
                    dispatch_async(sessionQueue) {
                        if (session.running) {
                            session.stopRunning()
                        }
                    }
                }
            }
        }

        LaunchedEffect(captureDevice, flashEnabled, isSessionConfigured) {
            if (isSessionConfigured) {
                setTorch(captureDevice, enabled = flashEnabled)
            }
        }

        LaunchedEffect(captureTrigger) {
            if (captureTrigger <= 0 || captureTrigger == lastHandledTrigger) return@LaunchedEffect
            lastHandledTrigger = captureTrigger

            if (captureDevice == null || !isSessionConfigured) {
                currentOnError("이 기기에서는 카메라를 사용할 수 없어요. 왼쪽 아래 앨범에서 사진을 선택해 주세요.")
                return@LaunchedEffect
            }

            val delegate = object : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
                override fun captureOutput(
                    output: AVCapturePhotoOutput,
                    didFinishProcessingPhoto: AVCapturePhoto,
                    error: NSError?,
                ) {
                    val jpegBytes = if (error == null) {
                        val rawData = didFinishProcessingPhoto.fileDataRepresentation()
                        rawData?.let { UIImage.imageWithData(it) }?.let { image ->
                            normalizeUiImageToSanitizedJpeg(
                                image = image,
                                maxDimension = IOS_MAX_IMAGE_DIMENSION_PX,
                                quality = IOS_JPEG_OUTPUT_QUALITY,
                            )
                        }
                    } else {
                        null
                    }

                    dispatch_async(dispatch_get_main_queue()) {
                        activePhotoDelegate = null
                        if (isDisposed) return@dispatch_async
                        if (jpegBytes == null || jpegBytes.isEmpty()) {
                            currentOnError("사진 데이터를 읽지 못했어요. 다시 촬영해 주세요.")
                        } else {
                            currentOnCaptured(jpegBytes)
                        }
                    }
                }
            }

            activePhotoDelegate = delegate
            val settings = AVCapturePhotoSettings.photoSettings()
            photoOutput.capturePhotoWithSettings(settings, delegate = delegate)
        }

        UIKitView(
            factory = { previewView },
            modifier = modifier,
        )
    }

    @Composable
    override fun rememberGalleryLauncher(
        onPicked: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): () -> Unit {
        val currentOnPicked by rememberUpdatedState(onPicked)
        val currentOnError by rememberUpdatedState(onError)
        var activePickerDelegate by remember { mutableStateOf<PHPickerViewControllerDelegateProtocol?>(null) }

        DisposableEffect(Unit) {
            onDispose {
                activePickerDelegate = null
            }
        }

        return remember {
            {
                val presenter = findTopPresentingViewController()
                if (presenter == null) {
                    currentOnError("사진첩을 열지 못했어요.")
                } else {
                    val configuration = PHPickerConfiguration().apply {
                        filter = PHPickerFilter.imagesFilter
                        selectionLimit = 1
                        preferredAssetRepresentationMode =
                            PHPickerConfigurationAssetRepresentationModeCompatible
                    }
                    val picker = PHPickerViewController(configuration = configuration)
                    val delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol {
                        override fun picker(
                            picker: PHPickerViewController,
                            didFinishPicking: List<*>,
                        ) {
                            picker.dismissViewControllerAnimated(true, completion = null)
                            val firstResult = didFinishPicking.firstOrNull() as? PHPickerResult
                            if (firstResult == null) {
                                activePickerDelegate = null
                                return
                            }

                            val itemProvider = firstResult.itemProvider
                            if (!itemProvider.hasItemConformingToTypeIdentifier(PUBLIC_IMAGE_UTI)) {
                                activePickerDelegate = null
                                currentOnError("선택한 사진을 불러오지 못했어요.")
                                return
                            }

                            itemProvider.loadDataRepresentationForTypeIdentifier(PUBLIC_IMAGE_UTI) { data, error ->
                                val jpegBytes = if (error == null && data != null) {
                                    UIImage.imageWithData(data)?.let { image ->
                                        normalizeUiImageToSanitizedJpeg(
                                            image = image,
                                            maxDimension = IOS_MAX_IMAGE_DIMENSION_PX,
                                            quality = IOS_JPEG_OUTPUT_QUALITY,
                                        )
                                    }
                                } else {
                                    null
                                }

                                dispatch_async(dispatch_get_main_queue()) {
                                    activePickerDelegate = null
                                    if (jpegBytes == null || jpegBytes.isEmpty()) {
                                        currentOnError("선택한 사진을 불러오지 못했어요.")
                                    } else {
                                        currentOnPicked(jpegBytes)
                                    }
                                }
                            }
                        }
                    }

                    activePickerDelegate = delegate
                    picker.delegate = delegate
                    presenter.presentViewController(picker, animated = true, completion = null)
                }
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class CameraPreviewUIView : UIView(frame = CGRectZero.readValue()) {
    private val previewLayer = AVCaptureVideoPreviewLayer().apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    init {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(previewLayer)
    }

    fun attachSession(session: AVCaptureSession) {
        previewLayer.session = session
        setNeedsLayout()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.frame = bounds
        CATransaction.commit()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun setTorch(device: AVCaptureDevice?, enabled: Boolean) {
    if (device == null || !device.hasTorch) return
    if (device.lockForConfiguration(null)) {
        try {
            device.torchMode = if (enabled) AVCaptureTorchModeOn else AVCaptureTorchModeOff
        } finally {
            device.unlockForConfiguration()
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun normalizeUiImageToSanitizedJpeg(
    image: UIImage,
    maxDimension: Double,
    quality: Double,
): ByteArray? {
    val (logicalWidth, logicalHeight) = image.size.useContents { width to height }
    val scale = if (image.scale > 0.0) image.scale else 1.0
    val pixelWidth = logicalWidth * scale
    val pixelHeight = logicalHeight * scale
    if (pixelWidth <= 0.0 || pixelHeight <= 0.0) return null

    val longEdge = maxOf(pixelWidth, pixelHeight)
    val ratio = if (longEdge > maxDimension) maxDimension / longEdge else 1.0
    val targetWidth = (pixelWidth * ratio).roundToInt().coerceAtLeast(1).toDouble()
    val targetHeight = (pixelHeight * ratio).roundToInt().coerceAtLeast(1).toDouble()

    val format = UIGraphicsImageRendererFormat.defaultFormat().apply {
        this.scale = 1.0
        opaque = true
        preferredRange = UIGraphicsImageRendererFormatRangeStandard
    }
    val renderer = UIGraphicsImageRenderer(
        size = CGSizeMake(targetWidth, targetHeight),
        format = format,
    )
    val normalized = renderer.imageWithActions { _ ->
        image.drawInRect(CGRectMake(0.0, 0.0, targetWidth, targetHeight))
    }
    val jpegData = UIImageJPEGRepresentation(normalized, quality) ?: return null
    return jpegData.toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size <= 0) return ByteArray(0)
    val sourcePtr = bytes ?: return ByteArray(0)
    return ByteArray(size).apply {
        usePinned { pinned ->
            memcpy(pinned.addressOf(0), sourcePtr, length)
        }
    }
}

private fun findTopPresentingViewController(): UIViewController? {
    val windowScenes = UIApplication.sharedApplication.connectedScenes
        .mapNotNull { it as? UIWindowScene }
    val windows = windowScenes.flatMap { scene ->
        scene.windows.mapNotNull { it as? UIWindow }
    }
    val root = windows.firstOrNull { it.isKeyWindow() }?.rootViewController
        ?: windows.firstOrNull()?.rootViewController
        ?: UIApplication.sharedApplication.keyWindow?.rootViewController
        ?: return null

    var top: UIViewController = root
    while (true) {
        val presented = top.presentedViewController ?: break
        top = presented
    }
    return top
}
