package zero.friends.pilllight.shared.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCapturePhoto
import platform.AVFoundation.AVCapturePhotoCaptureDelegateProtocol
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCapturePhotoSettings
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetPhoto
import platform.AVFoundation.AVCaptureSessionRuntimeErrorNotification
import platform.AVFoundation.AVCaptureTorchModeOff
import platform.AVFoundation.AVCaptureTorchModeOn
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.fileDataRepresentation
import platform.AVFoundation.hasTorch
import platform.AVFoundation.torchMode
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProgress
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCompatible
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.QuartzCore.CATransaction
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIGraphicsImageRendererFormatRangeStandard
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIPresentationController
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.presentationController
import platform.VisionKit.VNDocumentCameraScan
import platform.VisionKit.VNDocumentCameraViewController
import platform.VisionKit.VNDocumentCameraViewControllerDelegateProtocol
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.posix.QOS_CLASS_USER_INITIATED
import platform.posix.memcpy
import kotlin.math.roundToInt

private const val IOS_MAX_IMAGE_DIMENSION_PX = 2048.0
private const val IOS_JPEG_OUTPUT_QUALITY = 0.90
private const val IOS_MAX_RAW_IMAGE_BYTES = 32L * 1024L * 1024L
private const val IOS_MAX_SOURCE_DIMENSION_PX = 20_000
private const val IOS_MAX_SOURCE_PIXELS = 100_000_000L
private const val PUBLIC_IMAGE_UTI = "public.image"

private class IosCameraHolder(
    var isSessionConfigured: Boolean = false,
    var isDisposed: Boolean = false,
    var lastHandledTrigger: Int = 0,
    var activePhotoDelegate: AVCapturePhotoCaptureDelegateProtocol? = null,
)

private class IosGalleryHolder(
    var isDisposed: Boolean = false,
    var isBusy: Boolean = false,
    var activePickerDelegate: PHPickerViewControllerDelegateProtocol? = null,
    var activePresentationDelegate: UIAdaptivePresentationControllerDelegateProtocol? = null,
    var activeProgress: NSProgress? = null,
)

private class IosDocumentScannerHolder(
    var isDisposed: Boolean = false,
    var isBusy: Boolean = false,
    var isPresentingScanner: Boolean = false,
    var activeScannerDelegate: VNDocumentCameraViewControllerDelegateProtocol? = null,
    var activePresentationDelegate: UIAdaptivePresentationControllerDelegateProtocol? = null,
) {
    fun clearDelegates() {
        isBusy = false
        isPresentingScanner = false
        activeScannerDelegate = null
        activePresentationDelegate = null
    }
}

@OptIn(ExperimentalForeignApi::class)
object IosCameraPreviewProvider : CameraPreviewProvider {

    override val supportsNativeDocumentScanner: Boolean
        get() {
            if (!VNDocumentCameraViewController.supported) return false
            val authStatus = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
            return authStatus != AVAuthorizationStatusDenied && authStatus != AVAuthorizationStatusRestricted
        }

    @Composable
    override fun rememberDocumentScannerLauncher(
        onScanned: (ByteArray) -> Unit,
        onCancelled: () -> Unit,
        onUnavailable: (reason: String) -> Unit,
        onError: (errorCode: String, userMessage: String) -> Unit,
        onLaunched: () -> Unit,
    ): () -> Unit {
        val currentOnLaunched by rememberUpdatedState(onLaunched)
        val currentOnScanned by rememberUpdatedState(onScanned)
        val currentOnCancelled by rememberUpdatedState(onCancelled)
        val currentOnUnavailable by rememberUpdatedState(onUnavailable)
        val currentOnError by rememberUpdatedState(onError)
        val localViewController = LocalUIViewController.current
        val currentViewController by rememberUpdatedState(localViewController)
        val holder = remember { IosDocumentScannerHolder() }

        DisposableEffect(Unit) {
            holder.isDisposed = false
            onDispose {
                holder.isDisposed = true
                holder.clearDelegates()
            }
        }

        return remember {
            {
                if (!supportsNativeDocumentScanner) {
                    currentOnUnavailable("unsupported_or_camera_denied")
                    return@remember
                }
                if (holder.isBusy) {
                    if (!holder.isPresentingScanner) {
                        currentOnUnavailable("scanner_busy")
                    }
                    return@remember
                }
                val presenter = findTopPresentingViewController(currentViewController)
                if (presenter == null) {
                    currentOnUnavailable("presenter_missing")
                    return@remember
                }
                if (presenter.presentedViewController != null) {
                    currentOnUnavailable("presenter_busy")
                    return@remember
                }

                val scannerVc = VNDocumentCameraViewController()
                var didFinishOnce = false
                val claimFinish: () -> Boolean = {
                    if (didFinishOnce) {
                        false
                    } else {
                        didFinishOnce = true
                        true
                    }
                }

                val scannerDelegate = createDocumentScannerDelegate(
                    isDisposed = { holder.isDisposed },
                    claimFinish = claimFinish,
                    onRelease = { holder.clearDelegates() },
                    onComplete = { bytes ->
                        if (bytes == null || bytes.isEmpty()) {
                            currentOnError(
                                "visionkit_decode_failed",
                                "스캔한 사진을 불러오지 못했어요. 직접 촬영하거나 앨범에서 선택해 주세요.",
                            )
                        } else {
                            currentOnScanned(bytes)
                        }
                    },
                    onCancelled = {
                        currentOnCancelled()
                    },
                    onUnavailable = { reason ->
                        currentOnUnavailable(reason)
                    },
                )
                val presentationDelegate = object : NSObject(), UIAdaptivePresentationControllerDelegateProtocol {
                    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
                        if (!claimFinish()) return
                        holder.clearDelegates()
                        if (!holder.isDisposed) {
                            currentOnCancelled()
                        }
                    }
                }

                holder.isBusy = true
                holder.isPresentingScanner = true
                holder.activeScannerDelegate = scannerDelegate
                holder.activePresentationDelegate = presentationDelegate
                scannerVc.delegate = scannerDelegate
                scannerVc.presentationController?.delegate = presentationDelegate
                presenter.presentViewController(scannerVc, animated = true, completion = null)
                currentOnLaunched()
            }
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
        val currentOnCaptured by rememberUpdatedState(onCaptured)
        val currentOnError by rememberUpdatedState(onError)

        val captureDevice = remember { AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) }
        val sessionQueue = remember {
            dispatch_queue_create("zero.friends.pilllight.camera.session", null)
        }
        val session = remember { AVCaptureSession() }
        val photoOutput = remember { AVCapturePhotoOutput() }
        val previewView = remember { CameraPreviewUIView() }
        val holder = remember { IosCameraHolder(lastHandledTrigger = captureTrigger) }

        DisposableEffect(captureDevice) {
            holder.isDisposed = false
            previewView.attachSession(session)

            if (captureDevice != null) {
                dispatch_async(sessionQueue) {
                    if (holder.isDisposed) return@dispatch_async
                    val configured = configureCaptureSession(
                        session = session,
                        device = captureDevice,
                        photoOutput = photoOutput,
                    )
                    holder.isSessionConfigured = configured
                    if (configured && !holder.isDisposed && !session.running) {
                        session.startRunning()
                    } else if (!configured && !holder.isDisposed) {
                        dispatch_async(dispatch_get_main_queue()) {
                            if (!holder.isDisposed) {
                                currentOnError("카메라를 시작하지 못했어요. 잠시 후 다시 시도해 주세요.")
                            }
                        }
                    }
                }
            }

            val notificationCenter = NSNotificationCenter.defaultCenter
            val backgroundObserver = notificationCenter.addObserverForName(
                name = UIApplicationDidEnterBackgroundNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                dispatch_async(sessionQueue) {
                    setTorch(captureDevice, enabled = false)
                    if (session.running) {
                        session.stopRunning()
                    }
                }
            }
            val foregroundObserver = notificationCenter.addObserverForName(
                name = UIApplicationWillEnterForegroundNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                dispatch_async(sessionQueue) {
                    if (!holder.isDisposed && holder.isSessionConfigured && !session.running) {
                        session.startRunning()
                    }
                }
            }
            val runtimeErrorObserver = notificationCenter.addObserverForName(
                name = AVCaptureSessionRuntimeErrorNotification,
                `object` = session,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                dispatch_async(sessionQueue) {
                    if (!holder.isDisposed && holder.isSessionConfigured && !session.running) {
                        session.startRunning()
                    }
                }
            }

            onDispose {
                holder.isDisposed = true
                holder.activePhotoDelegate = null
                notificationCenter.removeObserver(backgroundObserver)
                notificationCenter.removeObserver(foregroundObserver)
                notificationCenter.removeObserver(runtimeErrorObserver)
                previewView.detachSession()
                dispatch_async(sessionQueue) {
                    setTorch(captureDevice, enabled = false)
                    if (session.running) {
                        session.stopRunning()
                    }
                }
            }
        }

        LaunchedEffect(captureDevice, flashEnabled) {
            if (captureDevice == null) return@LaunchedEffect
            dispatch_async(sessionQueue) {
                if (!holder.isDisposed && holder.isSessionConfigured) {
                    setTorch(captureDevice, enabled = flashEnabled)
                }
            }
        }

        LaunchedEffect(captureTrigger) {
            if (captureTrigger <= 0) {
                holder.lastHandledTrigger = 0
                return@LaunchedEffect
            }
            if (captureTrigger == holder.lastHandledTrigger) return@LaunchedEffect
            holder.lastHandledTrigger = captureTrigger

            if (captureDevice == null) {
                currentOnError("이 기기에서는 카메라를 사용할 수 없어요. 왼쪽 아래 앨범에서 사진을 선택해 주세요.")
                return@LaunchedEffect
            }

            val delegate = createPhotoCaptureDelegate(
                isDisposed = { holder.isDisposed },
                onComplete = { bytes ->
                    holder.activePhotoDelegate = null
                    if (bytes == null || bytes.isEmpty()) {
                        currentOnError("사진 데이터를 읽지 못했어요. 다시 촬영해 주세요.")
                    } else {
                        currentOnCaptured(bytes)
                    }
                },
            )

            holder.activePhotoDelegate = delegate
            dispatch_async(sessionQueue) {
                val videoConnection = photoOutput.connectionWithMediaType(AVMediaTypeVideo)
                val ready = !holder.isDisposed &&
                    holder.isSessionConfigured &&
                    session.running &&
                    videoConnection != null &&
                    videoConnection.isEnabled()
                if (!ready) {
                    dispatch_async(dispatch_get_main_queue()) {
                        holder.activePhotoDelegate = null
                        if (!holder.isDisposed) {
                            currentOnError("카메라 준비 중이에요. 잠시 후 다시 눌러주세요.")
                        }
                    }
                    return@dispatch_async
                }
                val settings = AVCapturePhotoSettings.photoSettings()
                photoOutput.capturePhotoWithSettings(settings, delegate = delegate)
            }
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
        val localViewController = LocalUIViewController.current
        val currentViewController by rememberUpdatedState(localViewController)
        val holder = remember { IosGalleryHolder() }

        DisposableEffect(Unit) {
            holder.isDisposed = false
            onDispose {
                holder.isDisposed = true
                holder.isBusy = false
                holder.activeProgress?.cancel()
                holder.activeProgress = null
                holder.activePickerDelegate = null
                holder.activePresentationDelegate = null
            }
        }

        return remember {
            {
                if (holder.isBusy) return@remember
                val presenter = findTopPresentingViewController(currentViewController)
                if (presenter == null || presenter.presentedViewController != null) {
                    if (presenter == null) {
                        currentOnError("사진첩을 열지 못했어요.")
                    }
                    return@remember
                }

                val configuration = PHPickerConfiguration().apply {
                    filter = PHPickerFilter.imagesFilter
                    selectionLimit = 1
                    preferredAssetRepresentationMode =
                        PHPickerConfigurationAssetRepresentationModeCompatible
                }
                val picker = PHPickerViewController(configuration = configuration)

                val clearPickerState = {
                    holder.isBusy = false
                    holder.activeProgress = null
                    holder.activePickerDelegate = null
                    holder.activePresentationDelegate = null
                }

                val pickerDelegate = createPhotoPickerDelegate(
                    isDisposed = { holder.isDisposed },
                    onRegisterProgress = { progress -> holder.activeProgress = progress },
                    onCancelled = { clearPickerState() },
                    onComplete = { bytes ->
                        clearPickerState()
                        if (bytes == null || bytes.isEmpty()) {
                            currentOnError("선택한 사진을 불러오지 못했어요.")
                        } else {
                            currentOnPicked(bytes)
                        }
                    },
                )
                val presentationDelegate = object : NSObject(), UIAdaptivePresentationControllerDelegateProtocol {
                    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
                        clearPickerState()
                    }
                }

                holder.isBusy = true
                holder.activePickerDelegate = pickerDelegate
                holder.activePresentationDelegate = presentationDelegate
                picker.delegate = pickerDelegate
                picker.presentationController?.delegate = presentationDelegate
                presenter.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun configureCaptureSession(
    session: AVCaptureSession,
    device: AVCaptureDevice,
    photoOutput: AVCapturePhotoOutput,
): Boolean {
    val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null) ?: return false
    var addedInput = false
    var addedOutput = false
    session.beginConfiguration()
    try {
        if (session.canSetSessionPreset(AVCaptureSessionPresetPhoto)) {
            session.sessionPreset = AVCaptureSessionPresetPhoto
        }
        if (session.canAddInput(input)) {
            session.addInput(input)
            addedInput = true
        }
        if (session.canAddOutput(photoOutput)) {
            session.addOutput(photoOutput)
            addedOutput = true
        }
    } finally {
        session.commitConfiguration()
    }
    return addedInput && addedOutput
}

@OptIn(ExperimentalForeignApi::class)
private fun createDocumentScannerDelegate(
    isDisposed: () -> Boolean,
    claimFinish: () -> Boolean,
    onRelease: () -> Unit,
    onComplete: (ByteArray?) -> Unit,
    onCancelled: () -> Unit,
    onUnavailable: (reason: String) -> Unit,
): VNDocumentCameraViewControllerDelegateProtocol =
    object : NSObject(), VNDocumentCameraViewControllerDelegateProtocol {
        override fun documentCameraViewController(
            controller: VNDocumentCameraViewController,
            didFinishWithScan: VNDocumentCameraScan,
        ) {
            if (!claimFinish()) return
            val hasPage = didFinishWithScan.pageCount.toLong() > 0L
            val pageImage = if (hasPage) didFinishWithScan.imageOfPageAtIndex(0u) else null
            controller.dismissViewControllerAnimated(true) {
                if (pageImage == null) {
                    onRelease()
                    if (!isDisposed()) {
                        onCancelled()
                    }
                    return@dismissViewControllerAnimated
                }
                val backgroundQueue = dispatch_get_global_queue(QOS_CLASS_USER_INITIATED.toLong(), 0u)
                dispatch_async(backgroundQueue) {
                    val jpegBytes = if (isDisposed()) {
                        null
                    } else {
                        autoreleasepool {
                            renderStandardSdrJpeg(pageImage, maxDimension = IOS_MAX_IMAGE_DIMENSION_PX)
                        }
                    }
                    dispatch_async(dispatch_get_main_queue()) {
                        onRelease()
                        if (!isDisposed()) {
                            onComplete(jpegBytes)
                        }
                    }
                }
            }
        }

        override fun documentCameraViewControllerDidCancel(controller: VNDocumentCameraViewController) {
            if (!claimFinish()) return
            controller.dismissViewControllerAnimated(true) {
                onRelease()
                if (!isDisposed()) {
                    onCancelled()
                }
            }
        }

        override fun documentCameraViewController(
            controller: VNDocumentCameraViewController,
            didFailWithError: NSError,
        ) {
            if (!claimFinish()) return
            val reason = "visionkit_fail_${didFailWithError.code}"
            controller.dismissViewControllerAnimated(true) {
                onRelease()
                if (!isDisposed()) {
                    onUnavailable(reason)
                }
            }
        }
    }

@OptIn(ExperimentalForeignApi::class)
private fun createPhotoCaptureDelegate(
    isDisposed: () -> Boolean,
    onComplete: (ByteArray?) -> Unit,
): AVCapturePhotoCaptureDelegateProtocol = object : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
    override fun captureOutput(
        output: AVCapturePhotoOutput,
        didFinishProcessingPhoto: AVCapturePhoto,
        error: NSError?,
    ) {
        val rawData = if (error == null) didFinishProcessingPhoto.fileDataRepresentation() else null
        val backgroundQueue = dispatch_get_global_queue(QOS_CLASS_USER_INITIATED.toLong(), 0u)
        dispatch_async(backgroundQueue) {
            val jpegBytes = if (isDisposed()) {
                null
            } else {
                decodeImageDataToSanitizedJpeg(rawData)
            }
            dispatch_async(dispatch_get_main_queue()) {
                if (!isDisposed()) {
                    onComplete(jpegBytes)
                }
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun createPhotoPickerDelegate(
    isDisposed: () -> Boolean,
    onRegisterProgress: (NSProgress?) -> Unit,
    onCancelled: () -> Unit,
    onComplete: (ByteArray?) -> Unit,
): PHPickerViewControllerDelegateProtocol = object : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(
        picker: PHPickerViewController,
        didFinishPicking: List<*>,
    ) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val firstResult = didFinishPicking.firstOrNull() as? PHPickerResult
        if (firstResult == null) {
            onCancelled()
            return
        }

        val itemProvider = firstResult.itemProvider
        if (!itemProvider.hasItemConformingToTypeIdentifier(PUBLIC_IMAGE_UTI)) {
            onComplete(null)
            return
        }

        val progress = itemProvider.loadDataRepresentationForTypeIdentifier(PUBLIC_IMAGE_UTI) { data, error ->
            val jpegBytes = if (error == null && !isDisposed()) {
                decodeImageDataToSanitizedJpeg(data)
            } else {
                null
            }
            dispatch_async(dispatch_get_main_queue()) {
                if (!isDisposed()) {
                    onComplete(jpegBytes)
                }
            }
        }
        onRegisterProgress(progress)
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

    fun detachSession() {
        previewLayer.session = null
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
private fun decodeImageDataToSanitizedJpeg(data: NSData?): ByteArray? {
    if (data == null) return null
    val byteCount = data.length.toLong()
    if (byteCount <= 0L || byteCount > IOS_MAX_RAW_IMAGE_BYTES) return null

    return autoreleasepool {
        val cfData = CFBridgingRetain(data) as? CFDataRef ?: return@autoreleasepool null
        try {
            val imageSource = CGImageSourceCreateWithData(cfData, null) ?: return@autoreleasepool null
            try {
                if (!isWithinIosSourcePixelLimits(imageSource)) return@autoreleasepool null

                val optionsMap: Map<Any?, Any?> = mapOf(
                    cfKey(kCGImageSourceCreateThumbnailFromImageAlways) to true,
                    cfKey(kCGImageSourceCreateThumbnailWithTransform) to true,
                    cfKey(kCGImageSourceThumbnailMaxPixelSize) to IOS_MAX_IMAGE_DIMENSION_PX,
                    cfKey(kCGImageSourceShouldCacheImmediately) to true,
                )
                val optionsRef = CFBridgingRetain(optionsMap) as? CFDictionaryRef
                val thumbnailCgImage = try {
                    CGImageSourceCreateThumbnailAtIndex(imageSource, 0u, optionsRef)
                } finally {
                    if (optionsRef != null) CFRelease(optionsRef)
                } ?: return@autoreleasepool null

                try {
                    val thumbnailImage = UIImage(cGImage = thumbnailCgImage)
                    renderStandardSdrJpeg(thumbnailImage)
                } finally {
                    CGImageRelease(thumbnailCgImage)
                }
            } finally {
                CFRelease(imageSource)
            }
        } finally {
            CFRelease(cfData)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun isWithinIosSourcePixelLimits(imageSource: platform.ImageIO.CGImageSourceRef): Boolean {
    val propsRef = CGImageSourceCopyPropertiesAtIndex(imageSource, 0u, null) ?: return true
    val props = CFBridgingRelease(propsRef) as? Map<*, *> ?: return true
    val width = (props[cfKey(kCGImagePropertyPixelWidth)] as? NSNumber)?.intValue ?: return true
    val height = (props[cfKey(kCGImagePropertyPixelHeight)] as? NSNumber)?.intValue ?: return true
    if (width <= 0 || height <= 0) return false
    if (width > IOS_MAX_SOURCE_DIMENSION_PX || height > IOS_MAX_SOURCE_DIMENSION_PX) return false
    return width.toLong() * height.toLong() <= IOS_MAX_SOURCE_PIXELS
}

@OptIn(ExperimentalForeignApi::class)
private fun cfKey(ref: CFStringRef?): Any? = ref?.let { CFBridgingRelease(CFRetain(it)) }

@OptIn(ExperimentalForeignApi::class)
private fun renderStandardSdrJpeg(
    image: UIImage,
    maxDimension: Double = IOS_MAX_IMAGE_DIMENSION_PX,
): ByteArray? {
    val (logicalWidth, logicalHeight) = image.size.useContents { width to height }
    if (logicalWidth <= 0.0 || logicalHeight <= 0.0) return null
    val scale = if (image.scale > 0.0) image.scale else 1.0
    val rawPixelWidth = (logicalWidth * scale).roundToInt().coerceAtLeast(1)
    val rawPixelHeight = (logicalHeight * scale).roundToInt().coerceAtLeast(1)
    if (rawPixelWidth > IOS_MAX_SOURCE_DIMENSION_PX || rawPixelHeight > IOS_MAX_SOURCE_DIMENSION_PX) return null
    if (rawPixelWidth.toLong() * rawPixelHeight.toLong() > IOS_MAX_SOURCE_PIXELS) return null

    val longEdge = maxOf(rawPixelWidth, rawPixelHeight).toDouble()
    val downscale = if (maxDimension > 0.0 && longEdge > maxDimension) maxDimension / longEdge else 1.0
    val pixelWidth = (rawPixelWidth * downscale).roundToInt().coerceAtLeast(1).toDouble()
    val pixelHeight = (rawPixelHeight * downscale).roundToInt().coerceAtLeast(1).toDouble()

    val format = UIGraphicsImageRendererFormat.defaultFormat().apply {
        this.scale = 1.0
        opaque = true
        preferredRange = UIGraphicsImageRendererFormatRangeStandard
    }
    val renderer = UIGraphicsImageRenderer(
        size = CGSizeMake(pixelWidth, pixelHeight),
        format = format,
    )
    val sdrImage = renderer.imageWithActions { _ ->
        image.drawInRect(CGRectMake(0.0, 0.0, pixelWidth, pixelHeight))
    }
    val jpegData = UIImageJPEGRepresentation(sdrImage, IOS_JPEG_OUTPUT_QUALITY) ?: return null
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

private fun findTopPresentingViewController(preferred: UIViewController?): UIViewController? {
    val base = preferred ?: run {
        val windowScenes = UIApplication.sharedApplication.connectedScenes
            .mapNotNull { it as? UIWindowScene }
        val windows = windowScenes.flatMap { scene ->
            scene.windows.mapNotNull { it as? UIWindow }
        }
        windows.firstOrNull { it.isKeyWindow() }?.rootViewController
            ?: windows.firstOrNull()?.rootViewController
    } ?: return null

    var top: UIViewController = base
    while (true) {
        val presented = top.presentedViewController ?: break
        top = presented
    }
    return top
}
