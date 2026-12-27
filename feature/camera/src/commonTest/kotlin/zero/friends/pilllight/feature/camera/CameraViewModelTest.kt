package zero.friends.pilllight.feature.camera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CameraViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `camera permission defaults to false until synced`() {
        val vm = CameraViewModel()
        assertFalse(vm.state.value.cameraPermissionGranted)
        assertFalse(vm.state.value.requiresSettingsRedirect)
        assertEquals(CaptureTriggerToken.NONE, vm.state.value.captureTrigger)
    }

    @Test
    fun `toggle flash flips state only when camera permission is granted`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.ToggleFlash)
        assertFalse(vm.state.value.flashEnabled)

        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.ToggleFlash)
        assertTrue(vm.state.value.flashEnabled)

        vm.onIntent(CameraIntent.SyncCameraPermission(granted = false, requiresSettingsRedirect = true))
        assertFalse(vm.state.value.flashEnabled)
        assertTrue(vm.state.value.requiresSettingsRedirect)

        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        assertFalse(vm.state.value.requiresSettingsRedirect)
    }

    @Test
    fun `capture bag increments trigger and prevents duplicate capture while in flight`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))

        vm.onIntent(CameraIntent.CaptureBag)
        assertTrue(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)

        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)
    }

    @Test
    fun `capture bag without permission requests camera permission instead of capturing`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.CaptureBag)
        advanceUntilIdle()

        assertFalse(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken.NONE, vm.state.value.captureTrigger)
        assertEquals(CameraEffect.RequestCameraPermission, vm.effect.first())
    }

    @Test
    fun `request camera permission intent emits permission effect`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.RequestCameraPermission)
        advanceUntilIdle()

        assertEquals(CameraEffect.RequestCameraPermission, vm.effect.first())
    }

    @Test
    fun `on image captured clears capturing and navigates to dur result with captured bytes`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        val bytes = byteArrayOf(1, 2, 3, 4)

        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)
        vm.onIntent(CameraIntent.OnImageCaptured(bytes))
        advanceUntilIdle()

        assertFalse(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)
        assertNull(vm.state.value.errorMessage)
        assertEquals(CameraEffect.NavigateToDurResult(bytes), vm.effect.first())
    }

    @Test
    fun `on capture error clears capturing state and keeps monotonic trigger for retry`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)
        vm.onIntent(CameraIntent.OnCaptureError("촬영에 실패했어요."))

        assertFalse(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)
        assertEquals("촬영에 실패했어요.", vm.state.value.errorMessage)

        vm.onIntent(CameraIntent.CaptureBag)
        assertTrue(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken(2), vm.state.value.captureTrigger)
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun `on empty captured image shows recoverable error and keeps monotonic trigger`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OnImageCaptured(byteArrayOf()))

        assertFalse(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)
        assertTrue(!vm.state.value.errorMessage.isNullOrBlank())

        vm.onIntent(CameraIntent.DismissError)
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun `open gallery emits launch gallery picker effect only when not capturing`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        val effects = mutableListOf<CameraEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OpenGallery)
        advanceUntilIdle()
        assertTrue(effects.isEmpty())

        // Complete capture error to unlock gallery, then open gallery
        vm.onIntent(CameraIntent.OnCaptureError("실패"))
        vm.onIntent(CameraIntent.OpenGallery)
        advanceUntilIdle()

        assertNull(vm.state.value.errorMessage)
        assertEquals(listOf<CameraEffect>(CameraEffect.LaunchGalleryPicker), effects)
    }

    @Test
    fun `open gallery works even when camera permission is not granted`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        val effects = mutableListOf<CameraEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        assertFalse(vm.state.value.cameraPermissionGranted)
        vm.onIntent(CameraIntent.OpenGallery)
        advanceUntilIdle()

        assertEquals(listOf<CameraEffect>(CameraEffect.LaunchGalleryPicker), effects)
    }

    @Test
    fun `empty gallery image shows error without navigating`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        val effects = mutableListOf<CameraEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(CameraIntent.OnGalleryImagePicked(byteArrayOf()))
        advanceUntilIdle()

        assertFalse(vm.state.value.isCapturing)
        assertEquals(CaptureTriggerToken.NONE, vm.state.value.captureTrigger)
        assertEquals("선택한 사진을 불러오지 못했어요.", vm.state.value.errorMessage)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun `gallery image picked navigates to dur result`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        val bytes = byteArrayOf(9, 8, 7)
        vm.onIntent(CameraIntent.OnGalleryImagePicked(bytes))
        advanceUntilIdle()

        assertEquals(CameraEffect.NavigateToDurResult(bytes), vm.effect.first())
    }

    @Test
    fun `close resets flash, capturing, trigger and navigates back`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.ToggleFlash)
        vm.onIntent(CameraIntent.CaptureBag)
        assertTrue(vm.state.value.flashEnabled)
        assertEquals(CaptureTriggerToken(1), vm.state.value.captureTrigger)

        vm.onIntent(CameraIntent.Close)
        advanceUntilIdle()

        assertFalse(vm.state.value.flashEnabled)
        assertEquals(CameraCaptureState.Idle, vm.state.value.captureState)
        assertEquals(CaptureTriggerToken.NONE, vm.state.value.captureTrigger)
        assertEquals(CameraEffect.NavigateBack, vm.effect.first())
    }

    @Test
    fun `late capture callback after close or permission revoke is ignored`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        val effects = mutableListOf<CameraEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        assertEquals(CameraPermissionState.Granted, vm.state.value.permissionState)
        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(CameraCaptureState.Capturing, vm.state.value.captureState)

        // Revoking permission resets captureState to Idle and ignores late callback
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = false))
        assertEquals(CameraPermissionState.Denied(requiresSettingsRedirect = false), vm.state.value.permissionState)
        assertEquals(CameraCaptureState.Idle, vm.state.value.captureState)

        vm.onIntent(CameraIntent.OnImageCaptured(byteArrayOf(1, 2, 3)))
        advanceUntilIdle()
        assertTrue(effects.isEmpty())

        // Close while permission stays Granted resets captureState to Idle and ignores late callback
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(CameraPermissionState.Granted, vm.state.value.permissionState)
        assertEquals(CameraCaptureState.Capturing, vm.state.value.captureState)

        vm.onIntent(CameraIntent.Close)
        assertEquals(CameraPermissionState.Granted, vm.state.value.permissionState)
        assertEquals(CameraCaptureState.Idle, vm.state.value.captureState)

        vm.onIntent(CameraIntent.OnImageCaptured(byteArrayOf(4, 5, 6)))
        advanceUntilIdle()
        assertEquals(listOf<CameraEffect>(CameraEffect.NavigateBack), effects)
    }

    @Test
    fun `document scanned in native scanner mode navigates without requiring app camera permission`() = runTest(dispatcher) {
        val vm = CameraViewModel(initialScannerMode = CameraScannerMode.NativeDocumentScanner)
        val bytes = byteArrayOf(7, 8, 9, 10)

        assertEquals(CameraScannerMode.NativeDocumentScanner, vm.state.value.scannerMode)
        assertFalse(vm.state.value.cameraPermissionGranted)

        vm.onIntent(CameraIntent.OnDocumentScanned(bytes))
        advanceUntilIdle()

        assertEquals(CameraCaptureState.Idle, vm.state.value.captureState)
        assertEquals(CameraEffect.NavigateToDurResult(bytes), vm.effect.first())
    }

    @Test
    fun `empty document scan or error falls back to in-app camera with recoverable error`() = runTest(dispatcher) {
        val vm = CameraViewModel(initialScannerMode = CameraScannerMode.NativeDocumentScanner)
        val effects = mutableListOf<CameraEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(CameraIntent.OnDocumentScanned(byteArrayOf()))
        advanceUntilIdle()

        assertEquals(CameraScannerMode.InAppFallback, vm.state.value.scannerMode)
        assertEquals(
            "스캔한 사진을 불러오지 못했어요. 직접 촬영하거나 앨범에서 선택해 주세요.",
            vm.state.value.errorMessage,
        )
        assertTrue(effects.isEmpty())

        val vm2 = CameraViewModel(initialScannerMode = CameraScannerMode.NativeDocumentScanner)
        vm2.onIntent(CameraIntent.OnCaptureError("스캐너 오류"))
        assertEquals(CameraScannerMode.InAppFallback, vm2.state.value.scannerMode)
        assertEquals("스캐너 오류", vm2.state.value.errorMessage)
    }

    @Test
    fun `fallback intent switches native document scanner mode to in-app camera`() {
        val vm = CameraViewModel(initialScannerMode = CameraScannerMode.NativeDocumentScanner)
        assertEquals(CameraScannerMode.NativeDocumentScanner, vm.state.value.scannerMode)

        vm.onIntent(CameraIntent.FallbackToInAppCamera)
        assertEquals(CameraScannerMode.InAppFallback, vm.state.value.scannerMode)
    }

    @Test
    fun `native scanner close and error recovery into fallback capture work`() = runTest(dispatcher) {
        val closeVm = CameraViewModel(initialScannerMode = CameraScannerMode.NativeDocumentScanner)
        closeVm.onIntent(CameraIntent.Close)
        advanceUntilIdle()
        assertEquals(CameraEffect.NavigateBack, closeVm.effect.first())

        val vm = CameraViewModel(initialScannerMode = CameraScannerMode.NativeDocumentScanner)
        vm.onIntent(CameraIntent.OnCaptureError("스캔 오류"))
        assertEquals(CameraScannerMode.InAppFallback, vm.state.value.scannerMode)
        assertEquals("스캔 오류", vm.state.value.errorMessage)

        vm.onIntent(CameraIntent.DismissError)
        assertNull(vm.state.value.errorMessage)

        vm.onIntent(CameraIntent.OpenGallery)
        advanceUntilIdle()
        assertEquals(CameraEffect.LaunchGalleryPicker, vm.effect.first())

        val captured = byteArrayOf(11, 22, 33)
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OnImageCaptured(captured))
        advanceUntilIdle()
        assertEquals(CameraEffect.NavigateToDurResult(captured), vm.effect.first())
    }
}
