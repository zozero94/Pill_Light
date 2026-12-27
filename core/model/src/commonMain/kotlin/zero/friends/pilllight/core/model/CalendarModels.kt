package zero.friends.pilllight.core.model

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

@Serializable
@JvmInline
value class EpochDay(val value: Long) : Comparable<EpochDay> {
    override fun compareTo(other: EpochDay): Int = value.compareTo(other.value)
    operator fun plus(days: Long): EpochDay = EpochDay(value + days)
    operator fun minus(days: Long): EpochDay = EpochDay(value - days)
    operator fun minus(other: EpochDay): Long = value - other.value
    override fun toString(): String = value.toString()
}

data class MonthlyCalendarLaunch(
    val initialEpochDay: EpochDay? = null,
)

sealed interface CalendarDayStatus {
    data object NoSchedule : CalendarDayStatus
    data object AllTaken : CalendarDayStatus
    data object Partial : CalendarDayStatus
    data object Missed : CalendarDayStatus
    data object Upcoming : CalendarDayStatus
}

data class CalendarDaySummary(
    val epochDay: EpochDay,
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
