package zero.friends.pilllight.feature.debug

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
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.BuiltInAlarmSound
import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DebugDurPreviewScenario
import zero.friends.pilllight.core.model.DebugEnvironmentInfo
import zero.friends.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.friends.pilllight.core.model.DebugSeedPreset
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeAlarmSoundPreviewPlayer
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import zero.friends.pilllight.domain.repository.DebugToolsController
import zero.friends.pilllight.domain.usecase.DebugSeedUseCase
import zero.friends.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class DebugViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeDebugToolsController : DebugToolsController {
        val fired = mutableListOf<Pair<EpochMinute, DebugAlarmFireOverride>>()
        val delayed = mutableListOf<Triple<EpochMinute, Int, DebugAlarmFireOverride>>()
        val openedPreviews = mutableListOf<Triple<EpochMinute, Boolean, Boolean>>()
        val stagedDurScenarios = mutableListOf<DebugDurPreviewScenario>()
        var stopRingingCount = 0
        var nonFatalCount = 0
        var crashCount = 0
        var snapshot = DebugScheduledAlarmsSnapshot()
        var envInfo = DebugEnvironmentInfo(
            buildType = "debug",
            platformName = "Test",
            osVersionLabel = "TestOS 1",
            appVersionName = "1.0.0",
            adUnitId = "ca-app-pub-3940256099942544/2247696110",
            isTestAdUnit = true,
            databaseVersion = 7,
            allowBackupEnabled = false,
            isCrashlyticsEnabled = false,
        )

        override suspend fun fireAlarmNow(scheduledAt: EpochMinute, override: DebugAlarmFireOverride): Boolean {
            fired += scheduledAt to override
            return true
        }

        override suspend fun scheduleDelayedAlarm(
            scheduledAt: EpochMinute,
            delaySeconds: Int,
            override: DebugAlarmFireOverride,
        ): Boolean {
            delayed += Triple(scheduledAt, delaySeconds, override)
            return true
        }

        override fun openAlarmAlertPreview(
            scheduledAt: EpochMinute,
            isSnoozeTrigger: Boolean,
            forceLockedPreview: Boolean,
        ): Boolean {
            openedPreviews += Triple(scheduledAt, isSnoozeTrigger, forceLockedPreview)
            return true
        }

        override suspend fun loadScheduledAlarmsSnapshot(): DebugScheduledAlarmsSnapshot = snapshot

        override fun stopActiveAlarmRinging() {
            stopRingingCount += 1
        }

        override fun getEnvironmentInfo(): DebugEnvironmentInfo = envInfo

        override fun stageDurScanPreview(scenario: DebugDurPreviewScenario) {
            stagedDurScenarios += scenario
        }

        override fun sendTestNonFatalLog(): Boolean {
            nonFatalCount += 1
            return true
        }

        override fun triggerTestCrash() {
            crashCount += 1
        }
    }

    private fun createVm(
        repo: FakeMedicationRepository = FakeMedicationRepository(),
        scheduler: FakeAlarmScheduler = FakeAlarmScheduler(),
        preview: FakeAlarmSoundPreviewPlayer = FakeAlarmSoundPreviewPlayer(),
        controller: FakeDebugToolsController = FakeDebugToolsController(),
        clock: FakeClockProvider = FakeClockProvider(epochMinutes = EpochMinute(29_970_000L), hour = 13, minute = 20),
    ): DebugViewModel {
        val resync = ResyncUpcomingAlarmsUseCase(repo, scheduler)
        val seedUseCase = DebugSeedUseCase(repo, FakeDrugCatalogRepository(), scheduler, resync)
        return DebugViewModel(
            medicationRepository = repo,
            alarmScheduler = scheduler,
            alarmSoundPreviewPlayer = preview,
            debugToolsController = controller,
            debugSeedUseCase = seedUseCase,
            resyncUpcomingAlarmsUseCase = resync,
            clockProvider = clock,
        )
    }

    @Test
    fun alarmFireDelayAndPreviewEnsureSlotAndRespectOverride() = runTest(dispatcher) {
        val controller = FakeDebugToolsController()
        val vm = createVm(controller = controller)
        advanceUntilIdle()

        vm.onIntent(DebugIntent.SelectAlarmOverride(DebugAlarmFireOverride.STRONG))
        vm.onIntent(DebugIntent.FireAlarmNow)
        advanceUntilIdle()
        assertEquals(1, controller.fired.size)
        assertEquals(DebugAlarmFireOverride.STRONG, controller.fired.single().second)

        vm.onIntent(DebugIntent.ScheduleDelayedAlarm5s)
        advanceUntilIdle()
        assertEquals(1, controller.delayed.size)
        assertEquals(5, controller.delayed.single().second)

        vm.onIntent(DebugIntent.SelectAlarmOverride(DebugAlarmFireOverride.SNOOZE))
        vm.onIntent(DebugIntent.OpenAlarmAlertPreview(forceLocked = true))
        advanceUntilIdle()
        assertEquals(1, controller.openedPreviews.size)
        assertTrue(controller.openedPreviews.single().second)
        assertTrue(controller.openedPreviews.single().third)
    }

    @Test
    fun soundPreviewSeedDurAndReplayEmitExpectedActions() = runTest(dispatcher) {
        val preview = FakeAlarmSoundPreviewPlayer()
        val controller = FakeDebugToolsController()
        val repo = FakeMedicationRepository()
        val vm = createVm(repo = repo, preview = preview, controller = controller)
        advanceUntilIdle()

        vm.onIntent(DebugIntent.PreviewBuiltInSound(BuiltInAlarmSound.URGENT))
        assertEquals(
            listOf<Pair<AlarmSound, AlarmMode>>(AlarmSound.BuiltIn(BuiltInAlarmSound.URGENT) to AlarmMode.STANDARD),
            preview.previews,
        )
        vm.onIntent(DebugIntent.StopSoundPreview)
        assertEquals(1, preview.stopCount)

        vm.onIntent(DebugIntent.SeedPreset(DebugSeedPreset.BASIC_DAILY))
        advanceUntilIdle()
        assertEquals(2, repo.getFolders().size)

        vm.onIntent(DebugIntent.PreviewDurScenario(DebugDurPreviewScenario.DANGER))
        assertEquals(DebugEffect.NavigateToDurPreview, vm.effect.first())
        assertEquals(listOf(DebugDurPreviewScenario.DANGER), controller.stagedDurScenarios)

        vm.onIntent(DebugIntent.ReplaySplash)
        assertEquals(DebugEffect.ReplaySplash, vm.effect.first())

        vm.onIntent(DebugIntent.ReplayOnboarding)
        assertEquals(DebugEffect.ReplayOnboarding, vm.effect.first())

        vm.onIntent(DebugIntent.ClearAllMedicationData)
        advanceUntilIdle()
        assertTrue(repo.getActiveMedications().isEmpty())
    }

    @Test
    fun testCrashRequiresDoubleTapAndDisarmsOnOtherIntent() = runTest(dispatcher) {
        val controller = FakeDebugToolsController()
        val vm = createVm(controller = controller)
        advanceUntilIdle()

        vm.onIntent(DebugIntent.ClickTriggerTestCrash)
        assertTrue(vm.state.value.crashArmed)
        assertEquals(0, controller.crashCount)

        vm.onIntent(DebugIntent.SendTestNonFatalLog)
        assertFalse(vm.state.value.crashArmed)
        assertEquals(1, controller.nonFatalCount)

        vm.onIntent(DebugIntent.ClickTriggerTestCrash)
        assertTrue(vm.state.value.crashArmed)
        vm.onIntent(DebugIntent.ClickTriggerTestCrash)
        assertFalse(vm.state.value.crashArmed)
        assertEquals(1, controller.crashCount)
    }
}
