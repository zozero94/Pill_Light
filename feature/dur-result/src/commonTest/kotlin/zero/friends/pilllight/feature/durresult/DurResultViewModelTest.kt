package zero.friends.pilllight.feature.durresult

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.model.FirstDoseSlot
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeBagScannerRepository
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DurResultViewModelTest {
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
    fun rouletteSpinToSettledSlotSwitchAndAlarmRegistrationFlow() = runTest(dispatcher) {
        val sampleDrug = DrugSummary("1", "록소프로펜나트륨정 60mg", "INGR_LOXO", "록소프로펜", "소염진통", "소염 완화")
        val scanner = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3))
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val clock = FakeClockProvider(epochMinutes = 12 * 60L + 20L, hour = 12, minute = 20)

        val vm = DurResultViewModel(
            bagScannerRepository = scanner,
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = alarmScheduler,
            clockProvider = clock,
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertTrue(vm.state.value.isRouletteSpinning)
        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, vm.state.value.selectedSlot)
        assertTrue(vm.state.value.recommendation!!.showProximityTooltip)
        assertTrue(vm.state.value.isTooltipVisible)

        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertFalse(vm.state.value.isRouletteSpinning)

        vm.onIntent(DurResultIntent.SelectFirstDoseSlot(FirstDoseSlot.TODAY_DINNER))
        assertEquals(FirstDoseSlot.TODAY_DINNER, vm.state.value.selectedSlot)
        assertEquals("오늘 저녁(1포)", vm.state.value.alarmPlan!!.firstDoseLabel)
        assertFalse(vm.state.value.isTooltipVisible)

        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        assertEquals(1, alarmScheduler.scheduledPlans.size)
        assertEquals(9, alarmScheduler.scheduledPlans.first().second.totalDoses)
        assertEquals(1, medRepo.getActiveMedications().size)
        assertEquals(DurResultEffect.AlarmsRegistered(9), vm.effect.first())
    }

    @Test
    fun dismissTooltipHidesBubbleWithoutChangingSelectedSlot() = runTest(dispatcher) {
        val sampleDrug = DrugSummary("1", "록소프로펜나트륨정 60mg", "INGR_LOXO", "록소프로펜", "소염진통", "소염 완화")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3)),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = 10 * 60L + 20L, hour = 10, minute = 20),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, vm.state.value.selectedSlot)
        assertTrue(vm.state.value.isTooltipVisible)

        vm.onIntent(DurResultIntent.DismissTooltip)

        assertFalse(vm.state.value.isTooltipVisible)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, vm.state.value.selectedSlot)
    }

    @Test
    fun nonProximityHourKeepsTooltipHidden() = runTest(dispatcher) {
        val sampleDrug = DrugSummary("1", "록소프로펜나트륨정 60mg", "INGR_LOXO", "록소프로펜", "소염진통", "소염 완화")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3)),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = 15 * 60L, hour = 15, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertFalse(vm.state.value.recommendation!!.showProximityTooltip)
        assertFalse(vm.state.value.isTooltipVisible)
    }
}
