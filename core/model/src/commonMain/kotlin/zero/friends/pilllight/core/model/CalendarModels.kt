package zero.friends.pilllight.core.model

sealed interface CalendarDayStatus {
    data object NoSchedule : CalendarDayStatus
    data object AllTaken : CalendarDayStatus
    data object Partial : CalendarDayStatus
    data object Missed : CalendarDayStatus
    data object Upcoming : CalendarDayStatus
}

data class CalendarDaySummary(
    val epochDay: Long,
    val date: CivilDate,
    val weekdaySunday0: Int,
    val status: CalendarDayStatus,
    val takenCount: Int,
    val totalCount: Int,
    val isToday: Boolean,
)

data class MonthlyCalendarStats(
    val completionRatePercent: Int,
    val perfectDaysCount: Int,
    val streakDays: Int,
    val elapsedScheduledDoses: Int,
    val elapsedTakenDoses: Int,
)
