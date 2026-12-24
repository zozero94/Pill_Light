package zero.friends.pilllight.feature.camera

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CameraViewModelTest {

    @Test
    fun `toggle flash flips state only when camera permission is granted`() {
        val vm = CameraViewModel()
        assertFalse(vm.state.value.flashEnabled)

        vm.onIntent(CameraIntent.ToggleFlash)
        assertTrue(vm.state.value.flashEnabled)

        vm.onIntent(CameraIntent.SyncCameraPermission(granted = false))
        assertFalse(vm.state.value.flashEnabled)

        vm.onIntent(CameraIntent.ToggleFlash)
        assertFalse(vm.state.value.flashEnabled)
    }

    @Test
    fun `capture bag increments trigger and prevents duplicate capture while in flight`() {
        val vm = CameraViewModel()

        vm.onIntent(CameraIntent.CaptureBag)
        assertTrue(vm.state.value.isCapturing)
        assertEquals(1, vm.state.value.captureTrigger)

        vm.onIntent(CameraIntent.CaptureBag)
        assertEquals(1, vm.state.value.captureTrigger)
    }

    @Test
    fun `capture bag without permission requests camera permission instead of capturing`() = runTest {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.SyncCameraPermission(granted = false))

        vm.onIntent(CameraIntent.CaptureBag)

        assertFalse(vm.state.value.isCapturing)
        assertEquals(0, vm.state.value.captureTrigger)
        assertEquals(CameraEffect.RequestCameraPermission, vm.effect.first())
    }

    @Test
    fun `on image captured navigates to dur result with captured bytes`() = runTest {
        val vm = CameraViewModel()
        val bytes = byteArrayOf(1, 2, 3, 4)

        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OnImageCaptured(bytes))

        assertFalse(vm.state.value.isCapturing)
        assertNull(vm.state.value.errorMessage)
        assertEquals(CameraEffect.NavigateToDurResult(bytes), vm.effect.first())
    }

    @Test
    fun `on empty captured image shows recoverable error`() {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.CaptureBag)
        vm.onIntent(CameraIntent.OnImageCaptured(byteArrayOf()))

        assertFalse(vm.state.value.isCapturing)
        assertTrue(!vm.state.value.errorMessage.isNullOrBlank())

        vm.onIntent(CameraIntent.DismissError)
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun `open gallery emits launch gallery picker effect`() = runTest {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.OpenGallery)
        assertEquals(CameraEffect.LaunchGalleryPicker, vm.effect.first())
    }

    @Test
    fun `gallery image picked navigates to dur result`() = runTest {
        val vm = CameraViewModel()
        val bytes = byteArrayOf(9, 8, 7)
        vm.onIntent(CameraIntent.OnGalleryImagePicked(bytes))
        assertEquals(CameraEffect.NavigateToDurResult(bytes), vm.effect.first())
    }

    @Test
    fun `close resets flash and navigates back`() = runTest {
        val vm = CameraViewModel()
        vm.onIntent(CameraIntent.ToggleFlash)
        assertTrue(vm.state.value.flashEnabled)

        vm.onIntent(CameraIntent.Close)

        assertFalse(vm.state.value.flashEnabled)
        assertEquals(CameraEffect.NavigateBack, vm.effect.first())
    }
}
