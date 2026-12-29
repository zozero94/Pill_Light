package zero.friends.pilllight.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CivilCalendarTest {

    @Test
    fun civilDateRoundTripsAcrossLeapYearsAndCenturyBoundaries() {
        val knownCases = listOf(
            Triple(1970, 1, 1) to 0L,
            Triple(2000, 2, 29) to 11_016L,
            Triple(2024, 2, 29) to 19_782L,
            Triple(2026, 12, 27) to 20_814L,
            Triple(2028, 2, 29) to 21_243L,
        )
        for ((ymd, expectedEpochDay) in knownCases) {
            val (y, m, d) = ymd
            val computed = civilDateToEpochDay(y, m, d)
            assertEquals(expectedEpochDay, computed, "Mismatch for $y-$m-$d")
            assertEquals(CivilDate(y, m, d), epochDayToCivilDate(computed))
        }

        assertTrue(isLeapCivilYear(2000))
        assertTrue(isLeapCivilYear(2024))
        assertFalse(isLeapCivilYear(1900))
        assertFalse(isLeapCivilYear(2100))
        assertEquals(29, daysInCivilMonth(2024, 2))
        assertEquals(28, daysInCivilMonth(2100, 2))
        assertEquals("12/27(일)", formatMonthDayShortKorean(20_814L))
    }

    @Test
    fun evaluateWindowPreviewComputesExactSpanAndDoseCountsInConstantTime() {
        // 2026-12-27 is Sunday (weekday 0), epochDay = 20_814
        val today = 20_814L

        val daily = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = defaultSlotMinutesForDailyCount(6),
            totalDays = 365,
            recurrence = DoseRecurrence.Daily,
        ).evaluateWindowPreview(today)
        assertEquals(today, daily.startEpochDay)
        assertEquals(today + 364L, daily.endEpochDay)
        assertEquals(2_190, daily.totalDoses)

        val weekly = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(clockTime(9).inWholeMinutes.toInt()),
            totalDays = 28,
            recurrence = DoseRecurrence.Weekly(setOf(0)), // 4 Sundays: day 0, 7, 14, 21
        ).evaluateWindowPreview(today)
        assertEquals(today + 21L, weekly.endEpochDay)
        assertEquals(4, weekly.totalDoses)

        val interval = CustomScheduleSpec(
            startDayOffset = 2,
            dailyTimesMinuteOfDay = listOf(clockTime(8).inWholeMinutes.toInt(), clockTime(20).inWholeMinutes.toInt()),
            totalDays = 10,
            recurrence = DoseRecurrence.IntervalDays(3), // offsets 0, 3, 6, 9 -> 4 days * 2x = 8 doses
        ).evaluateWindowPreview(today)
        assertEquals(today + 2L, interval.startEpochDay)
        assertEquals(today + 2L + 9L, interval.endEpochDay)
        assertEquals(8, interval.totalDoses)
    }

    @Test
    fun hasRemainingSlotTodayRequiresStrictlyFutureSlot() {
        val now = 12 * 60 // 12:00
        assertTrue(hasRemainingSlotToday(listOf(12 * 60 + 1), now))
        assertFalse(hasRemainingSlotToday(listOf(12 * 60), now))
        assertFalse(hasRemainingSlotToday(listOf(8 * 60, 11 * 60 + 59), now))
        assertTrue(hasRemainingSlotToday(listOf(8 * 60, 18 * 60 + 30), now))
        assertFalse(hasRemainingSlotToday(emptyList(), now))
        assertTrue(hasRemainingSlotToday(listOf(8 * 60), null))
    }
}
