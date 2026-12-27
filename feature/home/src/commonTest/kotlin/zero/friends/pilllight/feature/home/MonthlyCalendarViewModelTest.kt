package zero.friends.pilllight.feature.home

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.MonthlyCalendarLaunch
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeMedicationRepository

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyCalendarViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val todayDay = EpochDay(civilDateToEpochDay(2026, 12, 27))
    private val todayStart = EpochMinute(todayDay.value * 1.days.inWholeMinutes)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun seedStandardMonthRepo(): FakeMedicationRepository {
        val medRepo = FakeMedicationRepository()
        val yesterdaySlot = todayStart - 1.days + 8.hours
        val todayMorning = todayStart + 8.hours
        val todayEarlyMissed = todayStart + 10.hours
        val todayLunch = todayStart + 12.hours
        val todayDinner = todayStart + 18.hours

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-y"),
                    prescriptionId = PrescriptionId("rx-y"),
                    drug = DrugSummary(ItemSeq("1"), "어제약"),
                    schedule = DosageSchedule.Scheduled(1, 0, 1, yesterdaySlot),
                    completedAt = yesterdaySlot,
                    cardGroupId = CardGroupId("g-y"),
                    bagTitle = "어제 완료 봉투",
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
                    schedule = DosageSchedule.Scheduled(4, 3, 4, todayEarlyMissed),
                    cardGroupId = CardGroupId("g-t"),
                    bagTitle = "감기 봉투",
                ),
            ),
            alarmEpochMinutes = listOf(todayMorning, todayEarlyMissed, todayLunch, todayDinner),
        )
        return medRepo
    }

    @Test
    fun classifiesTodaySlotsAndComputesMonthStatsFromCurrentTime() = runTest(dispatcher) {
        val vm = MonthlyCalendarViewModel(
            launch = MonthlyCalendarLaunch(initialEpochDay = todayDay),
            medicationRepository = seedStandardMonthRepo(),
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 12.hours, hour = 12, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals("2026년 12월", vm.state.value.monthLabel)
        assertEquals(31, vm.state.value.monthDays.size)
        assertEquals(4, vm.state.value.selectedDaySlots.size)
        assertEquals(CalendarSlotDisplayStatus.Taken, vm.state.value.selectedDaySlots[0].status)
        assertEquals(CalendarSlotDisplayStatus.Missed, vm.state.value.selectedDaySlots[1].status)
        assertEquals(CalendarSlotDisplayStatus.DueNow, vm.state.value.selectedDaySlots[2].status)
        assertEquals(CalendarSlotDisplayStatus.Upcoming, vm.state.value.selectedDaySlots[3].status)
        assertEquals(1, vm.state.value.selectedDayTakenCount)
        assertEquals(4, vm.state.value.stats.elapsedScheduledDoses)
        assertEquals(2, vm.state.value.stats.elapsedTakenDoses)
        assertEquals(50, vm.state.value.stats.completionRatePercent)
        assertEquals(1, vm.state.value.stats.perfectDaysCount)
        assertEquals(1, vm.state.value.stats.streakDays)
        assertTrue(vm.state.value.isLoaded)
    }

    @Test
    fun routesActiveAndCompletedBagDetailTargetsAndNavigateBack() = runTest(dispatcher) {
        val vm = MonthlyCalendarViewModel(
            launch = MonthlyCalendarLaunch(initialEpochDay = todayDay),
            medicationRepository = seedStandardMonthRepo(),
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 12.hours, hour = 12, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val activeTarget = vm.state.value.selectedDaySlots[2].bagDetailTarget!!
        assertEquals(BagDetailTarget.ActiveGroup(CardGroupId("g-t")), activeTarget)
        vm.onIntent(MonthlyCalendarIntent.OpenSlotDetail(activeTarget))
        assertEquals(MonthlyCalendarEffect.OpenBagDetail(activeTarget), vm.effect.first())

        vm.onIntent(MonthlyCalendarIntent.SelectDay(todayDay - 1L))
        advanceUntilIdle()
        assertEquals(
            BagDetailTarget.CompletedBag(PrescriptionId("rx-y")),
            vm.state.value.selectedDaySlots.single().bagDetailTarget,
        )

        vm.onIntent(MonthlyCalendarIntent.NavigateBack)
        assertEquals(MonthlyCalendarEffect.NavigateBack, vm.effect.first())
    }

    @Test
    fun navigatesMonthsHandlesEmptyDaysAndClampsYearBounds() = runTest(dispatcher) {
        val vm = MonthlyCalendarViewModel(
            launch = MonthlyCalendarLaunch(initialEpochDay = todayDay),
            medicationRepository = seedStandardMonthRepo(),
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 12.hours, hour = 12, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(MonthlyCalendarIntent.SelectDay(todayDay - 2L))
        advanceUntilIdle()
        assertTrue(vm.state.value.selectedDaySlots.isEmpty())

        val janDay = EpochDay(civilDateToEpochDay(2027, 1, 5))
        vm.onIntent(MonthlyCalendarIntent.SelectDay(janDay))
        advanceUntilIdle()
        assertEquals("2027년 1월", vm.state.value.monthLabel)
        assertEquals(janDay, vm.state.value.selectedEpochDay)
        assertEquals(0, vm.state.value.stats.elapsedScheduledDoses)

        vm.onIntent(MonthlyCalendarIntent.SelectDay(EpochDay(civilDateToEpochDay(CALENDAR_MIN_YEAR, 1, 1))))
        advanceUntilIdle()
        assertFalse(vm.state.value.canGoPreviousMonth)
        vm.onIntent(MonthlyCalendarIntent.PreviousMonth)
        advanceUntilIdle()
        assertEquals("${CALENDAR_MIN_YEAR}년 1월", vm.state.value.monthLabel)

        vm.onIntent(MonthlyCalendarIntent.JumpToToday)
        advanceUntilIdle()
        assertEquals("2026년 12월", vm.state.value.monthLabel)
        assertEquals(todayDay, vm.state.value.selectedEpochDay)
    }

    @Test
    fun selectMonthIsIdempotentPrefetchesAdjacentMonthsAndRespectsYearBounds() = runTest(dispatcher) {
        assertEquals(2026 to 12, pageIndexToYearMonth(yearMonthToPageIndex(2026, 12)))
        assertEquals(CALENDAR_MIN_YEAR to 1, pageIndexToYearMonth(yearMonthToPageIndex(CALENDAR_MIN_YEAR, 1)))
        assertEquals(CALENDAR_MAX_YEAR to 12, pageIndexToYearMonth(yearMonthToPageIndex(CALENDAR_MAX_YEAR, 12)))

        val vm = MonthlyCalendarViewModel(
            launch = MonthlyCalendarLaunch(initialEpochDay = todayDay),
            medicationRepository = seedStandardMonthRepo(),
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 12.hours, hour = 12, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        // Adjacent 3 months (2026-11, 2026-12, 2027-01) are prefetched together
        val byPage = vm.state.value.monthDaysByPage
        assertTrue(yearMonthToPageIndex(2026, 11) in byPage)
        assertTrue(yearMonthToPageIndex(2026, 12) in byPage)
        assertTrue(yearMonthToPageIndex(2027, 1) in byPage)

        // Calling SelectMonth for the already-displayed month must keep selectedEpochDay untouched
        val midMonthDay = EpochDay(civilDateToEpochDay(2026, 12, 15))
        vm.onIntent(MonthlyCalendarIntent.SelectDay(midMonthDay))
        advanceUntilIdle()
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(2026, 12))
        advanceUntilIdle()
        assertEquals(midMonthDay, vm.state.value.selectedEpochDay)

        // Moving to previous month via swipe updates label and shifts prefetched window
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(2026, 11))
        advanceUntilIdle()
        assertEquals("2026년 11월", vm.state.value.monthLabel)
        assertEquals(EpochDay(civilDateToEpochDay(2026, 11, 1)), vm.state.value.selectedEpochDay)
        assertTrue(yearMonthToPageIndex(2026, 10) in vm.state.value.monthDaysByPage)

        // Moving to next month via swipe updates label, selects day 1, and shifts prefetched window
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(2027, 1))
        advanceUntilIdle()
        assertEquals("2027년 1월", vm.state.value.monthLabel)
        assertEquals(EpochDay(civilDateToEpochDay(2027, 1, 1)), vm.state.value.selectedEpochDay)
        assertTrue(yearMonthToPageIndex(2027, 2) in vm.state.value.monthDaysByPage)

        // Swiping back to the month containing today selects todayDay
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(2026, 12))
        advanceUntilIdle()
        assertEquals("2026년 12월", vm.state.value.monthLabel)
        assertEquals(todayDay, vm.state.value.selectedEpochDay)

        // Out-of-bounds year and invalid month values are ignored
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(CALENDAR_MAX_YEAR + 1, 1))
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(CALENDAR_MIN_YEAR - 1, 12))
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(2026, 0))
        vm.onIntent(MonthlyCalendarIntent.SelectMonth(2026, 13))
        advanceUntilIdle()
        assertEquals("2026년 12월", vm.state.value.monthLabel)
    }

    @Test
    fun timelineVersionChangeInvalidatesThreeMonthCacheAndRecomputesStats() = runTest(dispatcher) {
        val repo = seedStandardMonthRepo()
        val vm = MonthlyCalendarViewModel(
            launch = MonthlyCalendarLaunch(initialEpochDay = todayDay),
            medicationRepository = repo,
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 12.hours, hour = 12, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertEquals(50, vm.state.value.stats.completionRatePercent)

        // Taking today's lunch dose (12:00) bumps timelineVersion, shifts the pending 10:00 slot to 15:30 (future),
        // and invalidates the cached 3-month window (3/3 elapsed taken = 100%).
        repo.takeTimelineSlot(todayStart + 12.hours, todayStart + 12.hours)
        advanceUntilIdle()
        assertEquals(100, vm.state.value.stats.completionRatePercent)
        val decDays = vm.state.value.monthDaysByPage[yearMonthToPageIndex(2026, 12)].orEmpty()
        assertEquals(2, decDays.first { it.epochDay == todayDay }.takenCount)
    }
}
