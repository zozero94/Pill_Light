package zero.friends.pilllight.domain.usecase

import kotlin.time.Duration.Companion.days
import zero.friends.pilllight.core.model.CalendarDayStatus
import zero.friends.pilllight.core.model.CalendarDaySummary
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.MonthlyCalendarStats
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.clockTime
import zero.friends.pilllight.core.model.dayOfWeekSunday0
import zero.friends.pilllight.core.model.daysInCivilMonth
import zero.friends.pilllight.core.model.epochDayToCivilDate

object CalendarStatsCalculator {
    private val MINUTES_PER_DAY: Long = 1.days.inWholeMinutes
    const val STREAK_LOOKBACK_DAYS: Long = 365L

    private fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        val r = a % b
        return if (r != 0L && (a xor b) < 0L) q - 1L else q
    }

    fun computeDayAnchor(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): Pair<EpochDay, EpochMinute> {
        val todayEpochDay = EpochDay(DoseScheduleCalculator.todayLocalEpochDay(now, localHourMinute))
        val todayStart = now - clockTime(localHourMinute.first, localHourMinute.second)
        return todayEpochDay to todayStart
    }

    fun localDayStart(
        epochDay: EpochDay,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): EpochMinute = todayStart + (epochDay - todayEpochDay).days

    fun epochDayForSlot(
        slotAt: EpochMinute,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): EpochDay {
        val dayDelta = floorDiv(slotAt - todayStart, MINUTES_PER_DAY)
        return todayEpochDay + dayDelta
    }

    fun minuteOfDayForSlot(
        slotAt: EpochMinute,
        todayStart: EpochMinute,
    ): Int {
        val offsetMinutes = slotAt - todayStart
        val dayDelta = floorDiv(offsetMinutes, MINUTES_PER_DAY)
        return (offsetMinutes - dayDelta * MINUTES_PER_DAY).toInt()
    }

    fun weekRangeSundayToSaturday(anchorEpochDay: EpochDay): List<EpochDay> {
        val start = anchorEpochDay - dayOfWeekSunday0(anchorEpochDay.value).toLong()
        return (0L..6L).map { start + it }
    }

    fun monthDayRange(year: Int, month: Int): List<EpochDay> {
        val safeMonth = month.coerceIn(1, 12)
        val start = EpochDay(civilDateToEpochDay(year, safeMonth, 1))
        val count = daysInCivilMonth(year, safeMonth).toLong()
        return (0L until count).map { start + it }
    }

    fun classifyDayStatus(
        epochDay: EpochDay,
        todayEpochDay: EpochDay,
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
        dayRange: List<EpochDay>,
        records: List<DoseScheduleRecord>,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): List<CalendarDaySummary> {
        val recordsByDay = records.groupBy { epochDayForSlot(it.scheduledAt, todayEpochDay, todayStart) }
        return buildDaySummariesFromGrouped(
            dayRange = dayRange,
            recordsByDay = recordsByDay,
            todayEpochDay = todayEpochDay,
        )
    }

    fun buildDaySummariesFromGrouped(
        dayRange: List<EpochDay>,
        recordsByDay: Map<EpochDay, List<DoseScheduleRecord>>,
        todayEpochDay: EpochDay,
    ): List<CalendarDaySummary> = dayRange.map { day ->
        val dayRecords = recordsByDay[day].orEmpty()
        val total = dayRecords.size
        val taken = dayRecords.count { it.status == DoseScheduleStatus.TAKEN }
        CalendarDaySummary(
            epochDay = day,
            date = epochDayToCivilDate(day.value),
            weekdaySunday0 = dayOfWeekSunday0(day.value),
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

    /**
     * Single-pass O(N) consecutive perfect days counter ending on today (or yesterday when today still
     * has pending doses or no schedule). Uses fixed BooleanArrays up to [STREAK_LOOKBACK_DAYS].
     */
    fun computeConsecutivePerfectDays(
        records: List<DoseScheduleRecord>,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): Int {
        if (records.isEmpty()) return 0
        val maxLookback = STREAK_LOOKBACK_DAYS.toInt()
        val hasAny = BooleanArray(maxLookback + 1)
        val hasPending = BooleanArray(maxLookback + 1)
        var anyInWindow = false

        for (record in records) {
            val day = epochDayForSlot(record.scheduledAt, todayEpochDay, todayStart)
            val daysAgo = todayEpochDay - day
            if (daysAgo in 0L..STREAK_LOOKBACK_DAYS) {
                val idx = daysAgo.toInt()
                hasAny[idx] = true
                if (record.status != DoseScheduleStatus.TAKEN) {
                    hasPending[idx] = true
                }
                anyInWindow = true
            }
        }
        if (!anyInWindow) return 0

        val isTodayPerfect = hasAny[0] && !hasPending[0]
        var cursorIdx = if (isTodayPerfect) 0 else 1
        var streak = 0
        while (cursorIdx <= maxLookback && hasAny[cursorIdx] && !hasPending[cursorIdx]) {
            streak += 1
            cursorIdx += 1
        }
        return streak
    }

    fun computeMonthlyStats(
        monthDays: List<CalendarDaySummary>,
        monthRecords: List<DoseScheduleRecord>,
        streakRecords: List<DoseScheduleRecord>,
        now: EpochMinute,
        todayEpochDay: EpochDay,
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
