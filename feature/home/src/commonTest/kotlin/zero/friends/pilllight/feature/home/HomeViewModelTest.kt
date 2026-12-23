package zero.friends.pilllight.feature.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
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
    fun takeDoseCardOnlyActsOnActiveCardAndShiftsCloseAlarm() = runTest(dispatcher) {
        val sampleImageUrl = "https://nedrug.mfds.go.kr/pbp/cmn/itemImageDownload/sample"
        val med = ActiveMedication(
            id = "med-1",
            drug = DrugSummary(
                itemSeq = "1",
                name = "아목시실린캡슐 500mg",
                ingredientCode = "INGR_AMOX",
                ingredientName = "아목시실린",
                efficacyGroup = "항생제",
                oneLineEfficacy = "염증 완화",
                pillImageUrl = sampleImageUrl,
            ),
            remainingDoses = 6,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 18 * 60L + 30L, // 18:30 dinner
        )
        val medRepo = FakeMedicationRepository(initial = listOf(med), streak = 3)
        val alarmScheduler = FakeAlarmScheduler()
        // User takes dose late at 15:00 (< 5h before 18:30)
        val clock = FakeClockProvider(epochMinutes = 15 * 60L, hour = 15, minute = 0)

        val vm = HomeViewModel(medRepo, alarmScheduler, clock)
        advanceUntilIdle()

        assertEquals(3, vm.state.value.doseCards.size)
        assertEquals(1, vm.state.value.defaultCardIndex)
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[1].status)
        assertEquals(DoseCardStatus.UPCOMING, vm.state.value.doseCards[2].status)
        assertEquals(sampleImageUrl, vm.state.value.doseCards[1].drugs.first().pillImageUrl)

        // Tapping UPCOMING card must be ignored
        vm.onIntent(HomeIntent.TakeDoseCard("upcoming-med-1"))
        advanceUntilIdle()
        assertEquals(6, vm.state.value.primaryMedication?.remainingDoses)
        assertEquals(3, vm.state.value.streakDays)

        // Tapping ACTIVE card decrements doses, shifts alarm, and increments streak
        vm.onIntent(HomeIntent.TakeDoseCard("active-med-1"))
        advanceUntilIdle()

        assertEquals(5, vm.state.value.primaryMedication?.remainingDoses)
        assertEquals(4, vm.state.value.streakDays)
        assertEquals(1, alarmScheduler.rescheduledAlarms.size)
        assertEquals(20 * 60L, alarmScheduler.rescheduledAlarms.first().second) // shifted to 20:00
        val eff = vm.effect.first()
        assertTrue(eff is HomeEffect.ShowDoseTakenFeedback && eff.shiftedAlarm)
    }

    @Test
    fun completedMedicationShowsOnlyPastCard() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = "med-done",
            drug = DrugSummary("1", "아목시실린", "C1", "아목시실린", "항생제", "염증 완화"),
            remainingDoses = 0,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 18 * 60L,
        )
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(initial = listOf(med), streak = 7),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertEquals(1, vm.state.value.doseCards.size)
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards.first().status)
        assertEquals(0, vm.state.value.defaultCardIndex)
    }

    @Test
    fun emptyRepositoryProducesEmptyHomeState() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(initial = emptyList(), streak = 0),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.isEmpty)
        assertEquals(0, vm.state.value.doseCards.size)
        assertEquals(0, vm.state.value.defaultCardIndex)
    }
}
