package zero.friends.pilllight.domain.usecase

import kotlin.math.floor
import kotlin.time.Duration.Companion.days
import zero.friends.pilllight.core.model.CalendarDayStatus
import zero.friends.pilllight.core.model.CalendarDaySummary
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.MonthlyCalendarStats
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.dayOfWeekSunday0
import zero.friends.pilllight.core.model.daysInCivilMonth
import zero.friends.pilllight.core.model.epochDayToCivilDate

object CalendarStatsCalculator {
    private val MINUTES_PER_DAY_DOUBLE: Double = 1.days.inWholeMinutes.toDouble()
    const val STREAK_LOOKBACK_DAYS: Long = 365L

    fun localDayStart(
        epochDay: Long,
        todayEpochDay: Long,
        todayStart: EpochMinute,
    ): EpochMinute = todayStart + (epochDay - todayEpochDay).days

    fun epochDayForSlot(
        slotAt: EpochMinute,
        todayEpochDay: Long,
        todayStart: EpochMinute,
    ): Long {
        val offsetMinutes = slotAt - todayStart
        val dayDelta = floor(offsetMinutes.toDouble() / MINUTES_PER_DAY_DOUBLE).toLong()
        return todayEpochDay + dayDelta
    }

    fun weekRangeSundayToSaturday(anchorEpochDay: Long): LongRange {
        val start = anchorEpochDay - dayOfWeekSunday0(anchorEpochDay).toLong()
        return start..(start + 6L)
    }

    fun monthDayRange(year: Int, month: Int): LongRange {
        val safeMonth = month.coerceIn(1, 12)
        val start = civilDateToEpochDay(year, safeMonth, 1)
        return start..(start + daysInCivilMonth(year, safeMonth).toLong() - 1L)
    }

    fun classifyDayStatus(
        epochDay: Long,
        todayEpochDay: Long,
        takenCount: Int,
        totalCount: Int,
    ): CalendarDayStatus = when {
        totalCount <= 0 -> CalendarDayStatus.NoSchedule
        takenCount >= totalCount -> CalendarDayStatus.AllTaken
        takenCount > 0 -> CalendarDayStatus.Partial
        epochDay < todayEpochDay -> CalendarDayStatus.Missed
        else -> CalendarDayStatus.Upcoming
    }

    fun buildDaySummaries(
        dayRange: LongRange,
        records: List<DoseScheduleRecord>,
        todayEpochDay: Long,
        todayStart: EpochMinute,
    ): List<CalendarDaySummary> {
        val recordsByDay = records.groupBy { epochDayForSlot(it.scheduledAt, todayEpochDay, todayStart) }
        return dayRange.map { day ->
            val dayRecords = recordsByDay[day].orEmpty()
            val total = dayRecords.size
            val taken = dayRecords.count { it.status == DoseScheduleStatus.TAKEN }
            CalendarDaySummary(
                epochDay = day,
                date = epochDayToCivilDate(day),
                weekdaySunday0 = dayOfWeekSunday0(day),
                status = classifyDayStatus(
                    epochDay = day,
                    todayEpochDay = todayEpochDay,
                    takenCount = taken,
                    totalCount = total,
                ),
                takenCount = taken,
                totalCount = total,
                isToday = day == todayEpochDay,
            )
        }
    }

    /**
     * Counts consecutive days ending on today (or yesterday when today still has pending doses or no schedule)
     * where every scheduled dose was marked TAKEN.
     */
    fun computeConsecutivePerfectDays(
        records: List<DoseScheduleRecord>,
        todayEpochDay: Long,
        todayStart: EpochMinute,
    ): Int {
        if (records.isEmpty()) return 0
        val byDay = records
            .groupBy { epochDayForSlot(it.scheduledAt, todayEpochDay, todayStart) }
            .filterKeys { it <= todayEpochDay }
        if (byDay.isEmpty()) return 0

        val todayRecords = byDay[todayEpochDay]
        val isTodayPerfect = !todayRecords.isNullOrEmpty() &&
            todayRecords.all { it.status == DoseScheduleStatus.TAKEN }
        var cursorDay = if (isTodayPerfect) todayEpochDay else todayEpochDay - 1L
        var streak = 0
        while (true) {
            val dayRecords = byDay[cursorDay]
            if (dayRecords.isNullOrEmpty() || dayRecords.any { it.status != DoseScheduleStatus.TAKEN }) {
                break
            }
            streak += 1
            cursorDay -= 1L
        }
        return streak
    }

    fun computeMonthlyStats(
        monthDays: List<CalendarDaySummary>,
        monthRecords: List<DoseScheduleRecord>,
        streakRecords: List<DoseScheduleRecord>,
        now: EpochMinute,
        todayEpochDay: Long,
        todayStart: EpochMinute,
    ): MonthlyCalendarStats {
        val perfectDays = monthDays.count { it.status == CalendarDayStatus.AllTaken }
        val elapsedRecords = monthRecords.filter { rec ->
            val recDay = epochDayForSlot(rec.scheduledAt, todayEpochDay, todayStart)
            recDay < todayEpochDay || (
                recDay == todayEpochDay && (
                    rec.status == DoseScheduleStatus.TAKEN || rec.scheduledAt <= now
                    )
                )
        }
        val elapsedTaken = elapsedRecords.count { it.status == DoseScheduleStatus.TAKEN }
        val completionPercent = if (elapsedRecords.isEmpty()) {
            0
        } else {
            ((elapsedTaken * 100 + elapsedRecords.size / 2) / elapsedRecords.size).coerceIn(0, 100)
        }
        val streak = computeConsecutivePerfectDays(
            records = streakRecords,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        return MonthlyCalendarStats(
            completionRatePercent = completionPercent,
            perfectDaysCount = perfectDays,
            streakDays = streak,
            elapsedScheduledDoses = elapsedRecords.size,
            elapsedTakenDoses = elapsedTaken,
        )
    }
}
