package zero.friends.pilllight.feature.home

import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.CalendarDaySummary
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.MonthlyCalendarStats
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

const val CALENDAR_MIN_YEAR = 2000
const val CALENDAR_MAX_YEAR = 2100
const val CALENDAR_TOTAL_MONTH_PAGES = (CALENDAR_MAX_YEAR - CALENDAR_MIN_YEAR + 1) * 12

internal fun yearMonthToPageIndex(year: Int, month: Int): Int =
    ((year - CALENDAR_MIN_YEAR) * 12 + (month - 1)).coerceIn(0, CALENDAR_TOTAL_MONTH_PAGES - 1)

internal fun pageIndexToYearMonth(page: Int): Pair<Int, Int> {
    val clamped = page.coerceIn(0, CALENDAR_TOTAL_MONTH_PAGES - 1)
    return (CALENDAR_MIN_YEAR + clamped / 12) to ((clamped % 12) + 1)
}

sealed interface CalendarSlotDisplayStatus {
    data object Taken : CalendarSlotDisplayStatus
    data object DueNow : CalendarSlotDisplayStatus
    data object Missed : CalendarSlotDisplayStatus
    data object Upcoming : CalendarSlotDisplayStatus
}

data class CalendarDaySlotItem(
    val scheduledAt: EpochMinute,
    val timeLabel: String,
    val bagTitle: String,
    val drugSummary: String,
    val status: CalendarSlotDisplayStatus,
    val bagDetailTarget: BagDetailTarget?,
)

data class MonthlyCalendarUiState(
    val displayedYear: Int = 2026,
    val displayedMonth: Int = 1,
    val todayEpochDay: EpochDay? = null,
    val selectedEpochDay: EpochDay? = null,
    val monthDays: List<CalendarDaySummary> = emptyList(),
    val monthDaysByPage: Map<Int, List<CalendarDaySummary>> = emptyMap(),
    val stats: MonthlyCalendarStats = MonthlyCalendarStats(
        completionRatePercent = 0,
        perfectDaysCount = 0,
        streakDays = 0,
        elapsedScheduledDoses = 0,
        elapsedTakenDoses = 0,
    ),
    val selectedDaySlots: List<CalendarDaySlotItem> = emptyList(),
    val isLoaded: Boolean = false,
) : UiState {
    val monthLabel: String get() = "${displayedYear}년 ${displayedMonth}월"
    val selectedDayTakenCount: Int get() = selectedDaySlots.count { it.status is CalendarSlotDisplayStatus.Taken }
    val selectedDayTotalCount: Int get() = selectedDaySlots.size
    val canGoPreviousMonth: Boolean
        get() = displayedYear > CALENDAR_MIN_YEAR || (displayedYear == CALENDAR_MIN_YEAR && displayedMonth > 1)
    val canGoNextMonth: Boolean
        get() = displayedYear < CALENDAR_MAX_YEAR || (displayedYear == CALENDAR_MAX_YEAR && displayedMonth < 12)
}

sealed interface MonthlyCalendarIntent : UiIntent {
    data object NavigateBack : MonthlyCalendarIntent
    data object PreviousMonth : MonthlyCalendarIntent
    data object NextMonth : MonthlyCalendarIntent
    data class SelectMonth(val year: Int, val month: Int) : MonthlyCalendarIntent
    data object JumpToToday : MonthlyCalendarIntent
    data class SelectDay(val epochDay: EpochDay) : MonthlyCalendarIntent
    data class OpenSlotDetail(val target: BagDetailTarget) : MonthlyCalendarIntent
}

sealed interface MonthlyCalendarEffect : UiEffect {
    data object NavigateBack : MonthlyCalendarEffect
    data class OpenBagDetail(val target: BagDetailTarget) : MonthlyCalendarEffect
}
