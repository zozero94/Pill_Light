package zero.pilllight.feature.home

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.CalendarDaySummary
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.CalendarStatsCalculator

internal class HomeCalendarWeekLoader(
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
    private val calendarDispatcher: CoroutineDispatcher,
) {
    fun currentDayAnchor(): Pair<EpochDay, EpochMinute> =
        CalendarStatsCalculator.computeDayAnchor(
            now = clockProvider.nowEpochMinutes(),
            localHourMinute = clockProvider.currentHourMinute(),
        )

    suspend fun loadWeeklyWindowSummaries(
        anchorEpochDay: EpochDay,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): Pair<List<CalendarDaySummary>, Map<Int, List<CalendarDaySummary>>> {
        val currentSunday = sundayOfWeek(anchorEpochDay)
        val inPagerRange = listOf(currentSunday - DAYS_IN_WEEK, currentSunday, currentSunday + DAYS_IN_WEEK)
            .filter { sunday ->
                val endDay = sunday + (DAYS_IN_WEEK - 1L)
                endDay >= WEEKLY_PAGER_MIN_DAY && sunday <= WEEKLY_PAGER_MAX_DAY
            }
        val weekSundays = inPagerRange.ifEmpty { listOf(currentSunday) }
        val windowStart = CalendarStatsCalculator.localDayStart(weekSundays.first(), todayEpochDay, todayStart)
        val windowEndExclusive = CalendarStatsCalculator.localDayStart(
            weekSundays.last() + DAYS_IN_WEEK,
            todayEpochDay,
            todayStart,
        )
        val weekRecords = medicationRepository.getSchedulesInRange(windowStart, windowEndExclusive)
        return withContext(calendarDispatcher) {
            // Group once across the 3-week window rather than repeating groupBy per week.
            val recordsByDay = weekRecords.groupBy { rec ->
                CalendarStatsCalculator.epochDayForSlot(rec.scheduledAt, todayEpochDay, todayStart)
            }
            val currentDays = CalendarStatsCalculator.buildDaySummariesFromGrouped(
                dayRange = (0L until DAYS_IN_WEEK).map { currentSunday + it },
                recordsByDay = recordsByDay,
                todayEpochDay = todayEpochDay,
            )
            val byPage = LinkedHashMap<Int, List<CalendarDaySummary>>(inPagerRange.size)
            for (sunday in inPagerRange) {
                val range = (0L until DAYS_IN_WEEK).map { sunday + it }
                byPage[epochDayToWeekPageIndex(sunday)] = CalendarStatsCalculator.buildDaySummariesFromGrouped(
                    dayRange = range,
                    recordsByDay = recordsByDay,
                    todayEpochDay = todayEpochDay,
                )
            }
            currentDays to byPage
        }
    }
}
