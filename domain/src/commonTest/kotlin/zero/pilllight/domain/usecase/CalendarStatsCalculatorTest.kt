package zero.pilllight.domain.usecase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import zero.pilllight.core.model.CalendarDayStatus
import zero.pilllight.core.model.DoseScheduleRecord
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScheduleId
import zero.pilllight.core.model.civilDateToEpochDay
import zero.pilllight.core.model.dayOfWeekSunday0

class CalendarStatsCalculatorTest {

    // 2026-12-27 is Sunday
    private val todayEpochDay = EpochDay(civilDateToEpochDay(2026, 12, 27))
    private val todayStart = EpochMinute(todayEpochDay.value * 1.days.inWholeMinutes)

    private fun record(
        dayOffset: Long,
        hour: Long,
        status: DoseScheduleStatus,
        id: String = "s-$dayOffset-$hour",
    ): DoseScheduleRecord = DoseScheduleRecord(
        id = ScheduleId(id),
        prescriptionId = PrescriptionId("rx-1"),
        doseNumber = 1,
        totalDoses = 10,
        dailyCount = 1,
        mealRelation = "식후 30분",
        scheduledAt = todayStart + dayOffset.days + hour.hours,
        status = status,
        takenAt = if (status == DoseScheduleStatus.TAKEN) todayStart + dayOffset.days + hour.hours else null,
    )

    @Test
    fun classifiesAllFiveCalendarDayStatuses() {
        assertEquals(CalendarDayStatus.NoSchedule, CalendarStatsCalculator.classifyDayStatus(todayEpochDay, todayEpochDay, 0, 0))
        assertEquals(CalendarDayStatus.AllTaken, CalendarStatsCalculator.classifyDayStatus(todayEpochDay - 1, todayEpochDay, 3, 3))
        assertEquals(CalendarDayStatus.Partial, CalendarStatsCalculator.classifyDayStatus(todayEpochDay - 1, todayEpochDay, 1, 3))
        assertEquals(CalendarDayStatus.Missed, CalendarStatsCalculator.classifyDayStatus(todayEpochDay - 1, todayEpochDay, 0, 3))
        assertEquals(CalendarDayStatus.Upcoming, CalendarStatsCalculator.classifyDayStatus(todayEpochDay, todayEpochDay, 0, 3))
        assertEquals(CalendarDayStatus.Upcoming, CalendarStatsCalculator.classifyDayStatus(todayEpochDay + 1, todayEpochDay, 0, 2))
    }

    @Test
    fun weekRangeStartsSundayEndsSaturdayAndMonthRangeHandlesLeapYear() {
        val range = CalendarStatsCalculator.weekRangeSundayToSaturday(EpochDay(civilDateToEpochDay(2026, 12, 27)))
        assertEquals(0, dayOfWeekSunday0(range.first().value))
        assertEquals(6, dayOfWeekSunday0(range.last().value))
        assertEquals(7, range.size)

        val feb2024 = CalendarStatsCalculator.monthDayRange(2024, 2)
        val feb2026 = CalendarStatsCalculator.monthDayRange(2026, 2)
        assertEquals(29, feb2024.size)
        assertEquals(28, feb2026.size)
    }

    @Test
    fun computesConsecutivePerfectDaysAndMonthlyStatsAccurately() {
        assertEquals(0, CalendarStatsCalculator.computeConsecutivePerfectDays(emptyList(), todayEpochDay, todayStart))

        // Today empty + yesterday & 2 days ago all taken -> streak 2
        val emptyTodayRecords = listOf(
            record(dayOffset = -2, hour = 8, status = DoseScheduleStatus.TAKEN),
            record(dayOffset = -1, hour = 8, status = DoseScheduleStatus.TAKEN),
            record(dayOffset = 1, hour = 8, status = DoseScheduleStatus.TAKEN), // future TAKEN ignored
        )
        assertEquals(2, CalendarStatsCalculator.computeConsecutivePerfectDays(emptyTodayRecords, todayEpochDay, todayStart))

        // Today pending (afternoon still upcoming) + yesterday & 2 days ago all taken -> streak 2
        val records = listOf(
            record(dayOffset = -3, hour = 8, status = DoseScheduleStatus.PENDING), // breaks streak
            record(dayOffset = -2, hour = 8, status = DoseScheduleStatus.TAKEN),
            record(dayOffset = -1, hour = 8, status = DoseScheduleStatus.TAKEN),
            record(dayOffset = -1, hour = 18, status = DoseScheduleStatus.TAKEN),
            record(dayOffset = 0, hour = 8, status = DoseScheduleStatus.TAKEN),
            record(dayOffset = 0, hour = 18, status = DoseScheduleStatus.PENDING), // future today
            record(dayOffset = 1, hour = 8, status = DoseScheduleStatus.PENDING),
        )
        assertEquals(2, CalendarStatsCalculator.computeConsecutivePerfectDays(records, todayEpochDay, todayStart))

        // Completing today's last dose bumps streak to 3
        val allTodayDone = records.map {
            if (it.id == ScheduleId("s-0-18")) it.copy(status = DoseScheduleStatus.TAKEN) else it
        }
        assertEquals(3, CalendarStatsCalculator.computeConsecutivePerfectDays(allTodayDone, todayEpochDay, todayStart))

        val monthRange = CalendarStatsCalculator.monthDayRange(2026, 12)
        val monthDays = CalendarStatsCalculator.buildDaySummaries(monthRange, records, todayEpochDay, todayStart)
        assertEquals(31, monthDays.size)
        val todaySummary = monthDays.first { it.isToday }
        assertEquals(todayEpochDay, todaySummary.epochDay)
        assertEquals(CalendarDayStatus.Partial, todaySummary.status)
        assertEquals(1, todaySummary.takenCount)
        assertEquals(2, todaySummary.totalCount)

        val stats = CalendarStatsCalculator.computeMonthlyStats(
            monthDays = monthDays,
            monthRecords = records,
            streakRecords = records,
            now = todayStart + 12.hours,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        // Elapsed doses at 12:00 today: -3(P), -2(T), -1(T), -1(T), 0 08:00(T) => 4/5 = 80%
        assertEquals(80, stats.completionRatePercent)
        assertEquals(2, stats.perfectDaysCount)
        assertEquals(2, stats.streakDays)
        assertTrue(stats.elapsedScheduledDoses == 5 && stats.elapsedTakenDoses == 4)

        // Future-only month has 0 elapsed doses and 0% raw completion rate
        val futureStats = CalendarStatsCalculator.computeMonthlyStats(
            monthDays = CalendarStatsCalculator.buildDaySummaries(
                dayRange = CalendarStatsCalculator.monthDayRange(2027, 1),
                records = listOf(record(dayOffset = 10, hour = 8, status = DoseScheduleStatus.PENDING)),
                todayEpochDay = todayEpochDay,
                todayStart = todayStart,
            ),
            monthRecords = listOf(record(dayOffset = 10, hour = 8, status = DoseScheduleStatus.PENDING)),
            streakRecords = emptyList(),
            now = todayStart + 12.hours,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        assertEquals(0, futureStats.elapsedScheduledDoses)
        assertEquals(0, futureStats.completionRatePercent)
    }

    @Test
    fun ninetyDayFutureUnlimitedPendingSlotsDoNotDistortMonthlyStatsOrStreak() {
        val futureUnlimited = (1L..90L).map { dayOffset ->
            record(dayOffset = dayOffset, hour = 8, status = DoseScheduleStatus.PENDING).copy(totalDoses = 0)
        }
        val records = listOf(
            record(dayOffset = -2, hour = 8, status = DoseScheduleStatus.TAKEN).copy(totalDoses = 0),
            record(dayOffset = -1, hour = 8, status = DoseScheduleStatus.TAKEN).copy(totalDoses = 0),
            record(dayOffset = 0, hour = 8, status = DoseScheduleStatus.TAKEN).copy(totalDoses = 0),
        ) + futureUnlimited
        val monthDays = CalendarStatsCalculator.buildDaySummaries(
            dayRange = CalendarStatsCalculator.monthDayRange(2026, 12),
            records = records,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        val stats = CalendarStatsCalculator.computeMonthlyStats(
            monthDays = monthDays,
            monthRecords = records,
            streakRecords = records,
            now = todayStart + 12.hours,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        assertEquals(100, stats.completionRatePercent)
        assertEquals(3, stats.streakDays)
        assertEquals(3, stats.elapsedScheduledDoses)
    }

    @Test
    fun pastMissedUnlimitedSlotLowersCompletionRateAndBreaksStreak() {
        val records = listOf(
            record(dayOffset = -2, hour = 8, status = DoseScheduleStatus.TAKEN).copy(totalDoses = 0),
            record(dayOffset = -1, hour = 8, status = DoseScheduleStatus.PENDING).copy(totalDoses = 0),
            record(dayOffset = 0, hour = 8, status = DoseScheduleStatus.TAKEN).copy(totalDoses = 0),
        )
        val monthDays = CalendarStatsCalculator.buildDaySummaries(
            dayRange = CalendarStatsCalculator.monthDayRange(2026, 12),
            records = records,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        val stats = CalendarStatsCalculator.computeMonthlyStats(
            monthDays = monthDays,
            monthRecords = records,
            streakRecords = records,
            now = todayStart + 12.hours,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        assertEquals(3, stats.elapsedScheduledDoses)
        assertEquals(67, stats.completionRatePercent)
        assertEquals(1, stats.streakDays)
    }
}
