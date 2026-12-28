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
    fun deniedNotificationPermissionPromptsDialogAndOpensNotificationSettings() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        assertEquals(OnboardingStep.Splash, vm.state.value.step)
        vm.onIntent(OnboardingIntent.CompleteSplash)
        vm.onIntent(OnboardingIntent.CompleteSplash) // idempotent
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.NotRequestedYet), vm.state.value.step)

        vm.onIntent(OnboardingIntent.ClickAllowAll)
        advanceUntilIdle()
        assertEquals(OnboardingEffect.RequestNotificationPermission, vm.effect.first())

        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = false))
        assertFalse(vm.state.value.allRequiredGranted)
        assertTrue(vm.state.value.hasRequestedPermissions)
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.DeniedDialogVisible), vm.state.value.step)

        vm.onIntent(OnboardingIntent.ConfirmOpenSettings)
        advanceUntilIdle()
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed), vm.state.value.step)
        assertEquals(OnboardingEffect.OpenNotificationSettings, vm.effect.first())

        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = false))
        vm.onIntent(OnboardingIntent.DismissSettingsDialog)
        assertEquals(OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed), vm.state.value.step)
    }

    @Test
    fun grantingNotificationEntersCompletedAndRevokingLaterDoesNotEvictUser() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        vm.onIntent(OnboardingIntent.CompleteSplash)
        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = false))
        assertTrue(vm.state.value.showSettingsDialog)

        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = true))
        advanceUntilIdle()
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertFalse(vm.state.value.showSettingsDialog)
        assertEquals(OnboardingEffect.ContinueToHome, vm.effect.first())

        // Revoking notification in OS settings must NOT push user back into Onboarding
        vm.onIntent(OnboardingIntent.SyncInitialPermissions(notificationGranted = false))
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertFalse(vm.state.value.allRequiredGranted)
    }

    @Test
    fun permissionsResultDuringSplashDoesNotSkipSplashOrOpenDialog() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = false))
        assertEquals(OnboardingStep.Splash, vm.state.value.step)
        assertFalse(vm.state.value.showSettingsDialog)

        // Pre-granted before splash finishes transitions directly to Completed
        vm.onIntent(OnboardingIntent.SyncInitialPermissions(notificationGranted = true))
        assertEquals(OnboardingStep.Splash, vm.state.value.step)
        vm.onIntent(OnboardingIntent.CompleteSplash)
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
    }

    @Test
    fun skipTransitionsStayCompletedEvenAfterPermissionChanges() = runTest(dispatcher) {
        val vm = OnboardingViewModel()
        val effects = mutableListOf<OnboardingEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(OnboardingIntent.SyncInitialPermissions(notificationGranted = false))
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
        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = false))
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertFalse(vm.state.value.showSettingsDialog)
        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = true))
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

        vm.onIntent(OnboardingIntent.SyncInitialPermissions(notificationGranted = true))
        advanceUntilIdle()
        assertEquals(OnboardingStep.Completed, vm.state.value.step)
        assertTrue(vm.state.value.canEnterMainApp)
        assertTrue(effects.isEmpty())

        vm.onIntent(OnboardingIntent.OnPermissionsResult(notificationGranted = true))
        advanceUntilIdle()
        assertTrue(effects.isEmpty())
    }
}
