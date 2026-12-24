package zero.friends.pilllight.feature.camera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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
        assertEquals(0, vm.state.value.captureTrigger)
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
        assertEquals(1, vm.state.value.captureTrigger)

        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(1, vm.state.value.captureTrigger)
    }

    @Test
    fun `capture bag without permission requests camera permission instead of capturing`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.CaptureBag)
        advanceUntilIdle()

        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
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
    fun `on image captured resets trigger and navigates to dur result with captured bytes`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        val bytes = byteArrayOf(1, 2, 3, 4)

        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(1, vm.state.value.captureTrigger)
        vm.onIntent(CameraIntent.OnImageCaptured(bytes))
        advanceUntilIdle()

        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
        assertNull(vm.state.value.errorMessage)
        assertEquals(CameraEffect.NavigateToDurResult(bytes), vm.effect.first())
    }

    @Test
    fun `on capture error clears capturing state and resets trigger`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OnCaptureError("촬영에 실패했어요."))

        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
        assertEquals("촬영에 실패했어요.", vm.state.value.errorMessage)
    }

    @Test
    fun `on empty captured image shows recoverable error and resets trigger`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OnImageCaptured(byteArrayOf()))

        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
        assertTrue(!vm.state.value.errorMessage.isNullOrBlank())

        vm.onIntent(CameraIntent.DismissError)
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun `open gallery emits launch gallery picker effect only when not capturing`() = runTest(dispatcher) {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = true))
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OpenGallery)
        advanceUntilIdle()

        // Complete capture error to unlock gallery, then open gallery
        vm.onIntent(CameraIntent.OnCaptureError("실패"))
        vm.onIntent(CameraIntent.OpenGallery)
        advanceUntilIdle()

        assertNull(vm.state.value.errorMessage)
        assertEquals(CameraEffect.LaunchGalleryPicker, vm.effect.first())
    }

    @Test
    fun `empty gallery image shows error without navigating`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.OnGalleryImagePicked(byteArrayOf()))

        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
        assertEquals("선택한 사진을 불러오지 못했어요.", vm.state.value.errorMessage)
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
        assertEquals(1, vm.state.value.captureTrigger)

        vm.onIntent(CameraIntent.Close)
        advanceUntilIdle()

        assertFalse(vm.state.value.flashEnabled)
        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
        assertEquals(CameraEffect.NavigateBack, vm.effect.first())
    }
}
