package zero.friends.pilllight.feature.onboarding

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
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {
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
    fun deniedPermissionRoutesToNotificationOrAppSettingsBasedOnMissingPermission() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        vm.onIntent(OnboardingIntent.CompleteSplash)
        vm.onIntent(OnboardingIntent.CompleteSplash) // idempotent
        assertTrue(vm.state.value.splashCompleted)

        vm.onIntent(OnboardingIntent.ClickAllowAll)
        advanceUntilIdle()
        assertEquals(OnboardingEffect.RequestSystemPermissions, vm.effect.first())

        // Only notification missing -> NOTIFICATION_SETTINGS
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = false))
        assertFalse(vm.state.value.allRequiredGranted)
        assertTrue(vm.state.value.hasRequestedPermissions)
        assertTrue(vm.state.value.showSettingsDialog)

        vm.onIntent(OnboardingIntent.ConfirmOpenSettings)
        advanceUntilIdle()
        assertFalse(vm.state.value.showSettingsDialog)
        assertEquals(OnboardingEffect.OpenAppSettings(AppSettingsTarget.NOTIFICATION_SETTINGS), vm.effect.first())

        // Only camera missing -> APP_SETTINGS
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = false, notificationGranted = true))
        assertTrue(vm.state.value.showSettingsDialog)
        vm.onIntent(OnboardingIntent.ConfirmOpenSettings)
        advanceUntilIdle()
        assertEquals(OnboardingEffect.OpenAppSettings(AppSettingsTarget.APP_SETTINGS), vm.effect.first())

        // Both missing -> APP_SETTINGS, then dismiss
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = false, notificationGranted = false))
        assertTrue(vm.state.value.showSettingsDialog)
        vm.onIntent(OnboardingIntent.ConfirmOpenSettings)
        advanceUntilIdle()
        assertEquals(OnboardingEffect.OpenAppSettings(AppSettingsTarget.APP_SETTINGS), vm.effect.first())

        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = false, notificationGranted = false))
        vm.onIntent(OnboardingIntent.DismissSettingsDialog)
        assertFalse(vm.state.value.showSettingsDialog)
    }

    @Test
    fun grantingBothPermissionsClosesDialogAndContinuesToHome() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = false))
        assertTrue(vm.state.value.showSettingsDialog)

        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = true))
        advanceUntilIdle()
        assertTrue(vm.state.value.allRequiredGranted)
        assertFalse(vm.state.value.showSettingsDialog)
        assertEquals(OnboardingEffect.ContinueToHome, vm.effect.first())

        vm.onIntent(OnboardingIntent.ClickAllowAll)
        advanceUntilIdle()
        assertEquals(OnboardingEffect.ContinueToHome, vm.effect.first())
    }

    @Test
    fun syncInitialPermissionsAndSkipTransitionsWorkWithoutForcingPermissions() = runTest(dispatcher) {
        val vm = OnboardingViewModel()

        vm.onIntent(OnboardingIntent.SyncInitialPermissions(cameraGranted = true, notificationGranted = false))
        assertTrue(vm.state.value.cameraGranted)
        assertFalse(vm.state.value.notificationGranted)
        assertFalse(vm.state.value.hasRequestedPermissions)

        vm.onIntent(OnboardingIntent.ClickSkip)
        advanceUntilIdle()
        assertTrue(vm.state.value.skippedPermissions)
        assertFalse(vm.state.value.showSettingsDialog)
        assertEquals(OnboardingEffect.ContinueToHome, vm.effect.first())
    }
}
