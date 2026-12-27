package zero.friends.pilllight.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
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
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeMedicationRepository

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyCalendarViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val todayDay = civilDateToEpochDay(2026, 12, 27)
    private val todayStart = EpochMinute(todayDay * 1.days.inWholeMinutes)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsMonthAndBuildsTakenDueNowMissedUpcomingSlotsAndNavigatesToDetail() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val yesterdaySlot = todayStart - 1.days + 8.hours
        val todayMorning = todayStart + 8.hours
        val todayLunch = todayStart + 12.hours
        val todayDinner = todayStart + 18.hours

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-y"),
                    prescriptionId = PrescriptionId("rx-y"),
                    drug = DrugSummary(ItemSeq("1"), "어제약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, yesterdaySlot),
                    cardGroupId = CardGroupId("g-y"),
                    bagTitle = "어제 봉투",
                ),
            ),
            alarmEpochMinutes = listOf(yesterdaySlot),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-t"),
                    prescriptionId = PrescriptionId("rx-t"),
                    drug = DrugSummary(ItemSeq("2"), "감기약"),
                    schedule = DosageSchedule.Scheduled(3, 2, 3, todayLunch),
                    cardGroupId = CardGroupId("g-t"),
                    bagTitle = "감기 봉투",
                ),
            ),
            alarmEpochMinutes = listOf(todayMorning, todayLunch, todayDinner),
        )

        val vm = MonthlyCalendarViewModel(
            initialEpochDay = todayDay,
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 12.hours, hour = 12, minute = 0),
        )
        advanceUntilIdle()

        assertEquals("2026년 12월", vm.state.value.monthLabel)
        assertEquals(3, vm.state.value.selectedDaySlots.size)
        assertEquals(CalendarSlotDisplayStatus.Taken, vm.state.value.selectedDaySlots[0].status)
        assertEquals(CalendarSlotDisplayStatus.DueNow, vm.state.value.selectedDaySlots[1].status)
        assertEquals(CalendarSlotDisplayStatus.Upcoming, vm.state.value.selectedDaySlots[2].status)
        assertEquals(1, vm.state.value.selectedDayTakenCount)

        // Past day pending slot renders as Missed
        vm.onIntent(MonthlyCalendarIntent.SelectDay(todayDay - 1L))
        advanceUntilIdle()
        assertEquals(CalendarSlotDisplayStatus.Missed, vm.state.value.selectedDaySlots.single().status)

        // Tapping slot emits OpenBagDetail
        vm.onIntent(MonthlyCalendarIntent.OpenSlotDetail(BagDetailTarget.ActiveGroup(CardGroupId("g-t"))))
        assertEquals(
            MonthlyCalendarEffect.OpenBagDetail(BagDetailTarget.ActiveGroup(CardGroupId("g-t"))),
            vm.effect.first(),
        )

        // NextMonth wraps Dec 2026 -> Jan 2027, PreviousMonth wraps back, JumpToToday restores today
        vm.onIntent(MonthlyCalendarIntent.NextMonth)
        advanceUntilIdle()
        assertEquals("2027년 1월", vm.state.value.monthLabel)
        assertEquals(civilDateToEpochDay(2027, 1, 1), vm.state.value.selectedEpochDay)

        vm.onIntent(MonthlyCalendarIntent.PreviousMonth)
        advanceUntilIdle()
        assertEquals("2026년 12월", vm.state.value.monthLabel)
        assertEquals(todayDay, vm.state.value.selectedEpochDay)

        vm.onIntent(MonthlyCalendarIntent.NextMonth)
        advanceUntilIdle()
        vm.onIntent(MonthlyCalendarIntent.JumpToToday)
        advanceUntilIdle()
        assertEquals("2026년 12월", vm.state.value.monthLabel)
        assertEquals(todayDay, vm.state.value.selectedEpochDay)
        assertTrue(vm.state.value.isLoaded)
    }
}
