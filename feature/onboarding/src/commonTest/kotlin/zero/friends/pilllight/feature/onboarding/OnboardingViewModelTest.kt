package zero.friends.pilllight.feature.onboarding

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
        assertEquals(OnboardingStep.Splash, vm.state.value.step)
        vm.onIntent(OnboardingIntent.CompleteSplash)
        vm.onIntent(OnboardingIntent.CompleteSplash) // idempotent
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.NotRequestedYet), vm.state.value.step)

        vm.onIntent(OnboardingIntent.ClickAllowAll)
        advanceUntilIdle()
        assertEquals(OnboardingEffect.RequestSystemPermissions, vm.effect.first())

        // Only notification missing -> NOTIFICATION_SETTINGS
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = false))
        assertFalse(vm.state.value.allRequiredGranted)
        assertTrue(vm.state.value.hasRequestedPermissions)
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.DeniedDialogVisible), vm.state.value.step)

        vm.onIntent(OnboardingIntent.ConfirmOpenSettings)
        advanceUntilIdle()
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed), vm.state.value.step)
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
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed), vm.state.value.step)
    }

    @Test
    fun grantingBothPermissionsEntersCompletedAndRevokingLaterDoesNotEvictUser() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        vm.onIntent(OnboardingIntent.CompleteSplash)
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = false))
        assertTrue(vm.state.value.showSettingsDialog)

        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = true))
        advanceUntilIdle()
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertFalse(vm.state.value.showSettingsDialog)
        assertEquals(OnboardingEffect.ContinueToHome, vm.effect.first())

        // Revoking notification in OS settings must NOT push user back into Onboarding
        vm.onIntent(OnboardingIntent.SyncInitialPermissions(cameraGranted = true, notificationGranted = false))
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertFalse(vm.state.value.allRequiredGranted)
    }

    @Test
    fun permissionsResultDuringSplashDoesNotSkipSplashOrOpenDialog() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = false, notificationGranted = false))
        assertEquals(OnboardingStep.Splash, vm.state.value.step)
        assertFalse(vm.state.value.showSettingsDialog)

        // Pre-granted before splash finishes transitions directly to Completed
        vm.onIntent(OnboardingIntent.SyncInitialPermissions(cameraGranted = true, notificationGranted = true))
        assertEquals(OnboardingStep.Splash, vm.state.value.step)
        vm.onIntent(OnboardingIntent.CompleteSplash)
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
    }

    @Test
    fun syncInitialPermissionsAndSkipTransitionsStayCompletedEvenAfterPermissionChanges() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        val effects = mutableListOf<OnboardingEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(OnboardingIntent.SyncInitialPermissions(cameraGranted = true, notificationGranted = false))
        assertTrue(vm.state.value.cameraGranted)
        assertFalse(vm.state.value.notificationGranted)
        assertFalse(vm.state.value.hasRequestedPermissions)

        vm.onIntent(OnboardingIntent.CompleteSplash)
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.NotRequestedYet), vm.state.value.step)

        vm.onIntent(OnboardingIntent.ClickSkip)
        advanceUntilIdle()
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertFalse(vm.state.value.showSettingsDialog)
        assertEquals(listOf<OnboardingEffect>(OnboardingEffect.ContinueToHome), effects)

        // Later revoking or granting does not reopen onboarding dialog or emit duplicate ContinueToHome
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = false))
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertFalse(vm.state.value.showSettingsDialog)
        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = true))
        advanceUntilIdle()
        assertEquals(listOf<OnboardingEffect>(OnboardingEffect.ContinueToHome), effects)
    }

    @Test
    fun syncInitialPermissionsInPermissionsStepCompletesImmediatelyWithoutDuplicateEffect() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        val effects = mutableListOf<OnboardingEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(OnboardingIntent.CompleteSplash)
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.NotRequestedYet), vm.state.value.step)

        vm.onIntent(OnboardingIntent.SyncInitialPermissions(cameraGranted = true, notificationGranted = true))
        advanceUntilIdle()
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertTrue(effects.isEmpty())

        vm.onIntent(OnboardingIntent.OnPermissionsResult(cameraGranted = true, notificationGranted = true))
        advanceUntilIdle()
        assertTrue(effects.isEmpty())
    }
}
