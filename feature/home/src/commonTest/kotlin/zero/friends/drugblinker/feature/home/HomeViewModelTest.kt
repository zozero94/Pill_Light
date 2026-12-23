package zero.friends.drugblinker.feature.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.drugblinker.core.model.ActiveMedication
import zero.friends.drugblinker.core.model.DrugSummary
import zero.friends.drugblinker.core.testing.FakeAlarmScheduler
import zero.friends.drugblinker.core.testing.FakeClockProvider
import zero.friends.drugblinker.core.testing.FakeMedicationRepository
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
    fun takingLateDoseDecrementsRemainingShiftsCloseNextAlarmAndIncrementsStreak() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = "med-1",
            drug = DrugSummary("1", "아목시실린캡슐 500mg", "INGR_AMOX", "아목시실린", "항생제", "염증 완화"),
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

        vm.onIntent(HomeIntent.TakeDoseNow)
        advanceUntilIdle()

        assertEquals(5, vm.state.value.primaryMedication?.remainingDoses)
        assertEquals(4, vm.state.value.streakDays)
        assertEquals(1, alarmScheduler.rescheduledAlarms.size)
        assertEquals(20 * 60L, alarmScheduler.rescheduledAlarms.first().second) // shifted to 20:00
        val eff = vm.effect.first()
        assertTrue(eff is HomeEffect.ShowDoseTakenFeedback && eff.shiftedAlarm)
    }
}
