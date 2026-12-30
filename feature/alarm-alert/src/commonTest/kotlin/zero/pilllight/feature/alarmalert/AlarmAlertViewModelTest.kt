package zero.pilllight.feature.alarmalert

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AlarmAlertLaunch
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.pilllight.domain.usecase.SnoozeAlarmSlotUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class AlarmAlertViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleMedication(slot: EpochMinute, id: String = "med-1", rxId: String = "rx-1"): ActiveMedication =
        ActiveMedication(
            id = MedicationId(id),
            prescriptionId = PrescriptionId(rxId),
            drug = DrugSummary(
                itemSeq = ItemSeq("100"),
                name = "타이레놀정",
                ingredientCode = IngredientCode("ING-A"),
                ingredientName = "아세트아미노펜",
                efficacyGroup = "해열진통",
                oneLineEfficacy = "해열·진통",
            ),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 3,
                remainingDoses = 9,
                totalDoses = 9,
                nextAlarmAt = slot,
            ),
            mealRelation = "식후 30분",
        )

    @Test
    fun lockedDeviceRequiresUnlockBeforeRevealingDrugNames() = runTest(dispatcher) {
        val slot = EpochMinute(20_000L * 1440L + 8 * 60)
        val repo = FakeMedicationRepository(
            initial = listOf(sampleMedication(slot)),
            initialAlarmPreferences = AlarmPreferences(showDrugNamesOnLockScreen = false),
        )
        val scheduler = FakeAlarmScheduler()
        val vm = AlarmAlertViewModel(
            initialLaunch = AlarmAlertLaunch(slot, isSnoozeTrigger = false, isLockedDevice = true),
            medicationRepository = repo,
            alarmScheduler = scheduler,
            completeAlarmSlotUseCase = CompleteAlarmSlotUseCase(repo, scheduler),
            snoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(repo, scheduler),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 8, minute = 0),
            completionCloseDelay = Duration.ZERO,
            snoozeCloseDelay = Duration.ZERO,
        )
        val effects = mutableListOf<AlarmAlertEffect>()
        val job = launch { vm.effect.toList(effects) }
        advanceUntilIdle()

        val ringing = assertIs<AlarmAlertPhase.Ringing>(vm.state.value.phase)
        assertFalse(ringing.showDrugNames)

        vm.onIntent(AlarmAlertIntent.ClickToggleDrugVisibility)
        advanceUntilIdle()
        assertFalse(assertIs<AlarmAlertPhase.Ringing>(vm.state.value.phase).showDrugNames)
        assertEquals(listOf<AlarmAlertEffect>(AlarmAlertEffect.RequestUnlockToRevealDrugs), effects)

        vm.onIntent(AlarmAlertIntent.OnDeviceUnlockedForReveal)
        advanceUntilIdle()
        assertTrue(assertIs<AlarmAlertPhase.Ringing>(vm.state.value.phase).showDrugNames)
        assertFalse(vm.state.value.isLockedDevice)
        job.cancel()
    }

    @Test
    fun externalTakeDoseTransitionsToAlreadyTakenAndCloses() = runTest(dispatcher) {
        val slot = EpochMinute(20_000L * 1440L + 8 * 60)
        val repo = FakeMedicationRepository(initial = listOf(sampleMedication(slot)))
        val scheduler = FakeAlarmScheduler()
        val vm = AlarmAlertViewModel(
            initialLaunch = AlarmAlertLaunch(slot, isSnoozeTrigger = false, isLockedDevice = false),
            medicationRepository = repo,
            alarmScheduler = scheduler,
            completeAlarmSlotUseCase = CompleteAlarmSlotUseCase(repo, scheduler),
            snoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(repo, scheduler),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 8, minute = 0),
            completionCloseDelay = Duration.ZERO,
            snoozeCloseDelay = Duration.ZERO,
        )
        val effects = mutableListOf<AlarmAlertEffect>()
        val job = launch { vm.effect.toList(effects) }
        advanceUntilIdle()
        assertIs<AlarmAlertPhase.Ringing>(vm.state.value.phase)

        repo.takeTimelineSlot(slot, slot)
        advanceUntilIdle()

        assertIs<AlarmAlertPhase.AlreadyTaken>(vm.state.value.phase)
        assertEquals(listOf(AlarmAlertEffect.StopRinging, AlarmAlertEffect.CloseScreen), effects)
        job.cancel()
    }

    @Test
    fun clickTakeNowRecordsDoseStopsRingingAndCloses() = runTest(dispatcher) {
        val slot = EpochMinute(20_000L * 1440L + 8 * 60)
        val repo = FakeMedicationRepository(initial = listOf(sampleMedication(slot)))
        val scheduler = FakeAlarmScheduler()
        val vm = AlarmAlertViewModel(
            initialLaunch = AlarmAlertLaunch(slot, isSnoozeTrigger = false, isLockedDevice = false),
            medicationRepository = repo,
            alarmScheduler = scheduler,
            completeAlarmSlotUseCase = CompleteAlarmSlotUseCase(repo, scheduler),
            snoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(repo, scheduler),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 8, minute = 0),
            completionCloseDelay = Duration.ZERO,
            snoozeCloseDelay = Duration.ZERO,
        )
        val effects = mutableListOf<AlarmAlertEffect>()
        val job = launch { vm.effect.toList(effects) }
        advanceUntilIdle()

        vm.onIntent(AlarmAlertIntent.ClickTakeNow)
        advanceUntilIdle()

        assertIs<AlarmAlertPhase.Completed>(vm.state.value.phase)
        assertEquals(listOf(slot), scheduler.cancelledSlots)
        assertEquals(listOf(AlarmAlertEffect.StopRinging, AlarmAlertEffect.CloseScreen), effects)
        job.cancel()
    }

    @Test
    fun clickSnoozeAndDismissAndRebindWorkProperly() = runTest(dispatcher) {
        val slot1 = EpochMinute(20_000L * 1440L + 8 * 60)
        val slot2 = EpochMinute(20_000L * 1440L + 12 * 60)
        val repo = FakeMedicationRepository(
            initial = listOf(
                sampleMedication(slot1, id = "m1", rxId = "rx1"),
                sampleMedication(slot2, id = "m2", rxId = "rx2"),
            ),
            initialAlarmPreferences = AlarmPreferences(snoozeMinutes = 15),
        )
        val scheduler = FakeAlarmScheduler()
        val vm = AlarmAlertViewModel(
            initialLaunch = AlarmAlertLaunch(slot1, isSnoozeTrigger = false, isLockedDevice = false),
            medicationRepository = repo,
            alarmScheduler = scheduler,
            completeAlarmSlotUseCase = CompleteAlarmSlotUseCase(repo, scheduler),
            snoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(repo, scheduler),
            clockProvider = FakeClockProvider(epochMinutes = slot1, hour = 8, minute = 0),
            completionCloseDelay = Duration.ZERO,
            snoozeCloseDelay = Duration.ZERO,
        )
        advanceUntilIdle()
        assertEquals(listOf(5, 10, 15, 30), vm.state.value.snoozeChoices)

        vm.onIntent(AlarmAlertIntent.ClickSnooze(overrideMinutes = null))
        advanceUntilIdle()
        assertEquals(15, assertIs<AlarmAlertPhase.Snoozed>(vm.state.value.phase).minutes)

        vm.rebind(AlarmAlertLaunch(slot2, isSnoozeTrigger = true, isLockedDevice = false))
        advanceUntilIdle()
        assertEquals(slot2, vm.state.value.scheduledAt)
        assertIs<AlarmAlertPhase.Ringing>(vm.state.value.phase)

        vm.onIntent(AlarmAlertIntent.ClickDismiss)
        advanceUntilIdle()
        assertTrue(slot2 in scheduler.cancelledSlots)
    }

    @Test
    fun unlimitedRingingSlotOmitsZeroDenominatorInDoseLabel() = runTest(dispatcher) {
        val slot = EpochMinute(20_000L * 1440L + 8 * 60)
        val unlimitedMed = sampleMedication(slot, id = "m-unl", rxId = "rx-unl").let {
            it.copy(
                schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 1, totalDoses = 0, nextAlarmAt = slot),
                customScheduleSpec = zero.pilllight.core.model.CustomScheduleSpec(
                    dailyTimesMinuteOfDay = listOf(8 * 60),
                    duration = zero.pilllight.core.model.ScheduleDuration.Unlimited,
                ),
            )
        }
        val repo = FakeMedicationRepository()
        repo.registerPrescriptionSchedule(listOf(unlimitedMed), listOf(slot))
        val scheduler = FakeAlarmScheduler()
        val vm = AlarmAlertViewModel(
            initialLaunch = AlarmAlertLaunch(slot, isSnoozeTrigger = false, isLockedDevice = false),
            medicationRepository = repo,
            alarmScheduler = scheduler,
            completeAlarmSlotUseCase = CompleteAlarmSlotUseCase(repo, scheduler),
            snoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(repo, scheduler),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 8, minute = 0),
            completionCloseDelay = Duration.ZERO,
            snoozeCloseDelay = Duration.ZERO,
        )
        advanceUntilIdle()
        val ringing = assertIs<AlarmAlertPhase.Ringing>(vm.state.value.phase)
        assertEquals("1회차", ringing.remainingDoseLabel)

        vm.onIntent(AlarmAlertIntent.ClickTakeNow)
        advanceUntilIdle()
        val updated = repo.getActiveMedications().single()
        assertEquals(false, updated.isCompleted)
        assertEquals(89, updated.scheduledOrNull?.remainingDoses)
    }
}
