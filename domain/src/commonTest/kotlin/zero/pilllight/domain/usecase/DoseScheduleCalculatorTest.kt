package zero.pilllight.domain.usecase

import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseRecurrence
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.core.model.ScheduleDuration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DoseScheduleCalculatorTest {

    @Test
    fun morningProximityRecommendsImmediateWithMorningTooltip() {
        val rec = DoseScheduleCalculator.recommendFirstDose(hour = 8, minute = 15)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, rec.recommendedSlot)
        assertTrue(rec.showProximityTooltip)
        assertNotNull(rec.tooltipMessage)
        assertTrue(rec.tooltipMessage!!.contains("오전 8:15"))
        assertTrue(rec.tooltipMessage!!.contains("아침시간"))
        assertEquals("오늘 아침", rec.options.first().subtitle)
    }

    @Test
    fun timeBandBoundariesMatchExpectedSlotsAndTooltips() {
        val midnight = DoseScheduleCalculator.recommendFirstDose(hour = 0, minute = 0)
        assertEquals(FirstDoseSlot.TOMORROW_MORNING, midnight.recommendedSlot)
        assertTrue(midnight.showProximityTooltip)
        assertTrue(midnight.tooltipMessage!!.contains("오전 12:00"))
        assertTrue(midnight.tooltipMessage!!.contains("내일 아침"))

        val beforeMorning = DoseScheduleCalculator.recommendFirstDose(hour = 4, minute = 59)
        assertEquals(FirstDoseSlot.TOMORROW_MORNING, beforeMorning.recommendedSlot)
        assertTrue(beforeMorning.showProximityTooltip)

        val morningStart = DoseScheduleCalculator.recommendFirstDose(hour = 5, minute = 0)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, morningStart.recommendedSlot)
        assertTrue(morningStart.showProximityTooltip)
        assertTrue(morningStart.tooltipMessage!!.contains("아침시간"))

        val morningEnd = DoseScheduleCalculator.recommendFirstDose(hour = 10, minute = 59)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, morningEnd.recommendedSlot)
        assertTrue(morningEnd.showProximityTooltip)
        assertTrue(morningEnd.tooltipMessage!!.contains("아침시간"))

        val lunchStart = DoseScheduleCalculator.recommendFirstDose(hour = 11, minute = 0)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, lunchStart.recommendedSlot)
        assertTrue(lunchStart.showProximityTooltip)
        assertTrue(lunchStart.tooltipMessage!!.contains("점심시간"))

        val lunchEnd = DoseScheduleCalculator.recommendFirstDose(hour = 13, minute = 59)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, lunchEnd.recommendedSlot)
        assertTrue(lunchEnd.showProximityTooltip)
        assertTrue(lunchEnd.tooltipMessage!!.contains("점심시간"))

        val afternoonStart = DoseScheduleCalculator.recommendFirstDose(hour = 14, minute = 0)
        assertEquals(FirstDoseSlot.TODAY_DINNER, afternoonStart.recommendedSlot)
        assertFalse(afternoonStart.showProximityTooltip)
        assertNull(afternoonStart.tooltipMessage)

        val afternoonEnd = DoseScheduleCalculator.recommendFirstDose(hour = 16, minute = 59)
        assertEquals(FirstDoseSlot.TODAY_DINNER, afternoonEnd.recommendedSlot)
        assertFalse(afternoonEnd.showProximityTooltip)
        assertNull(afternoonEnd.tooltipMessage)

        val dinnerStart = DoseScheduleCalculator.recommendFirstDose(hour = 17, minute = 0)
        assertEquals(FirstDoseSlot.TODAY_DINNER, dinnerStart.recommendedSlot)
        assertTrue(dinnerStart.showProximityTooltip)
        assertTrue(dinnerStart.tooltipMessage!!.contains("저녁시간"))

        val dinnerEnd = DoseScheduleCalculator.recommendFirstDose(hour = 20, minute = 59)
        assertEquals(FirstDoseSlot.TODAY_DINNER, dinnerEnd.recommendedSlot)
        assertTrue(dinnerEnd.showProximityTooltip)
        assertTrue(dinnerEnd.tooltipMessage!!.contains("저녁시간"))

        val nightStart = DoseScheduleCalculator.recommendFirstDose(hour = 21, minute = 0)
        assertEquals(FirstDoseSlot.TOMORROW_MORNING, nightStart.recommendedSlot)
        assertTrue(nightStart.showProximityTooltip)
        assertTrue(nightStart.tooltipMessage!!.contains("내일 아침"))
    }

    @Test
    fun lunchProximityRecommendsImmediateWithTooltip() {
        val rec = DoseScheduleCalculator.recommendFirstDose(hour = 12, minute = 20)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, rec.recommendedSlot)
        assertTrue(rec.showProximityTooltip)
        assertNotNull(rec.tooltipMessage)
        assertTrue(rec.tooltipMessage!!.contains("점심시간"))
    }

    @Test
    fun dinnerProximityRecommendsTodayDinnerWithTooltip() {
        val rec = DoseScheduleCalculator.recommendFirstDose(hour = 17, minute = 50)
        assertEquals(FirstDoseSlot.TODAY_DINNER, rec.recommendedSlot)
        assertTrue(rec.showProximityTooltip)
        assertTrue(rec.tooltipMessage!!.contains("저녁시간"))
    }

    @Test
    fun lateNightRecommendsTomorrowMorningWithTooltip() {
        val rec = DoseScheduleCalculator.recommendFirstDose(hour = 22, minute = 40)
        assertEquals(FirstDoseSlot.TOMORROW_MORNING, rec.recommendedSlot)
        assertTrue(rec.showProximityTooltip)
        assertTrue(rec.tooltipMessage!!.contains("내일 아침"))
    }

    @Test
    fun midAfternoonHidesProximityTooltipWhileDefaultingToDinner() {
        val rec = DoseScheduleCalculator.recommendFirstDose(hour = 15, minute = 10)
        assertEquals(FirstDoseSlot.TODAY_DINNER, rec.recommendedSlot)
        assertFalse(rec.showProximityTooltip)
        assertNull(rec.tooltipMessage)
    }

    @Test
    fun switchingFirstDoseSlotRecalculatesCompletionAccurately() {
        val nowAt1220 = EpochMinute(12 * 60L + 20L)
        val lunchPlan = DoseScheduleCalculator.buildAlarmPlan(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, nowAt1220, 3, 9)
        val dinnerPlan = DoseScheduleCalculator.buildAlarmPlan(FirstDoseSlot.TODAY_DINNER, nowAt1220, 3, 9)
        val tomorrowPlan = DoseScheduleCalculator.buildAlarmPlan(FirstDoseSlot.TOMORROW_MORNING, nowAt1220, 3, 9)

        assertEquals(9, lunchPlan.alarmEpochMinutes.size)
        assertEquals("3일 뒤 아침(9회)", lunchPlan.completionLabel)
        assertEquals("3일 뒤 점심(9회)", dinnerPlan.completionLabel)
        assertEquals("3일 뒤 저녁(9회)", tomorrowPlan.completionLabel)
    }

    @Test
    fun shiftsNextAlarmWhenTakenTooCloseToScheduledDose() {
        // 1일 3회 (min 5h = 300m): took lunch late at 15:00 while dinner was 18:30 -> must shift to 20:00
        val takenAt1500 = EpochMinute(15 * 60L)
        val dinnerAt1830 = EpochMinute(18 * 60L + 30L)
        val shifted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(takenAt1500, dinnerAt1830, dailyCount = 3)
        assertEquals(EpochMinute(20 * 60L), shifted)

        // When already >= 5h apart (took at 12:30, dinner 18:30 = 6h apart), keep 18:30 unchanged
        val kept = DoseScheduleCalculator.shiftNextAlarmIfTooClose(EpochMinute(12 * 60L + 30L), dinnerAt1830, dailyCount = 3)
        assertEquals(dinnerAt1830, kept)

        // 1일 2회 (min 8h = 480m): took at 13:00, dinner 18:30 -> must shift to 21:00
        val shiftedBid = DoseScheduleCalculator.shiftNextAlarmIfTooClose(EpochMinute(13 * 60L), dinnerAt1830, dailyCount = 2)
        assertEquals(EpochMinute(21 * 60L), shiftedBid)
    }

    @Test
    fun onceDailyWithTodayDinnerSchedulesDinnerTimeAndDailySpacing() {
        val nowAt1500 = EpochMinute(15 * 60L)
        val plan = DoseScheduleCalculator.buildAlarmPlan(
            firstSlot = FirstDoseSlot.TODAY_DINNER,
            now = nowAt1500,
            dailyCount = 1,
            totalDoses = 3,
            localHourMinute = 15 to 0,
        )
        assertEquals("오늘 저녁(1회)", plan.firstDoseLabel)
        assertEquals(
            listOf(
                EpochMinute(18 * 60L + 30L),
                EpochMinute(24 * 60L + 18 * 60L + 30L),
                EpochMinute(48 * 60L + 18 * 60L + 30L),
            ),
            plan.alarmEpochMinutes,
        )
        assertEquals("2일 뒤 저녁(3회)", plan.completionLabel)
    }

    @Test
    fun buildAlarmPlanWithKstLocalHourMinuteAnchorsToLocalMidnight() {
        // UTC 20:00 == KST (UTC+9) next day 05:00 -> dayStart must be now - 5*60
        val utcNow = EpochMinute(20 * 60L)
        val plan = DoseScheduleCalculator.buildAlarmPlan(
            firstSlot = FirstDoseSlot.TODAY_DINNER,
            now = utcNow,
            dailyCount = 3,
            totalDoses = 2,
            localHourMinute = 5 to 0,
        )
        val localMidnight = utcNow - 5 * 60L
        assertEquals(localMidnight + 18 * 60L + 30L, plan.alarmEpochMinutes[0])
        assertEquals(localMidnight + 24 * 60L + 8 * 60L, plan.alarmEpochMinutes[1])
    }

    @Test
    fun formatSlotScheduleLabelAndTakenTimeLabelCoverRelativeDays() {
        val nowMin = EpochMinute(10_000L)
        val localHm = 12 to 30
        val todayStart = nowMin - (12 * 60L + 30L)

        assertEquals(
            "오늘 점심 · 오후 12:30",
            DoseScheduleCalculator.formatSlotScheduleLabel(todayStart + 12 * 60L + 30L, nowMin, localHm),
        )
        assertEquals(
            "어제 저녁 · 오후 6:30",
            DoseScheduleCalculator.formatSlotScheduleLabel(todayStart - 24 * 60L + 18 * 60L + 30L, nowMin, localHm),
        )
        assertEquals(
            "내일 아침 · 오전 8:00",
            DoseScheduleCalculator.formatSlotScheduleLabel(todayStart + 24 * 60L + 8 * 60L, nowMin, localHm),
        )
        assertEquals(
            "2일 전 오전 8:00 복용 완료",
            DoseScheduleCalculator.formatTakenTimeLabel(todayStart - 48 * 60L + 8 * 60L, nowMin, localHm),
        )
        assertEquals(
            "오늘 오후 12:30 복용 완료",
            DoseScheduleCalculator.formatTakenTimeLabel(todayStart + 12 * 60L + 30L, nowMin, localHm),
        )
    }

    @Test
    fun buildCustomAlarmPlanSkipsPastTimesTodayAndGeneratesExactCount() {
        val now = EpochMinute(10 * 60L) // 10:00 today
        val spec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30),
            totalDays = 2,
        )
        val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
            spec = spec,
            now = now,
            localHourMinute = 10 to 0,
        )
        assertEquals(3, plan.dailyCount)
        assertEquals(6, plan.totalDoses)
        assertEquals(6, plan.alarmEpochMinutes.size)
        // 08:00 today already passed, so first alarm is 12:30 today
        assertEquals(EpochMinute(12 * 60L + 30L), plan.alarmEpochMinutes.first())
        assertEquals("오전 8:00", DoseScheduleCalculator.formatMinuteOfDayKorean(8 * 60))
        assertEquals("오후 12:30", DoseScheduleCalculator.formatMinuteOfDayKorean(12 * 60 + 30))
    }

    @Test
    fun todayLocalEpochDayHandlesUtcToKstMidnightRollover() {
        // 2026-12-26 15:30 UTC == 2026-12-27 00:30 KST (+09:00)
        val utcDayStart = 20_813L * 1440L
        val now = EpochMinute(utcDayStart + 15 * 60L + 30L)
        assertEquals(20_814L, DoseScheduleCalculator.todayLocalEpochDay(now, 0 to 30))
    }

    @Test
    fun buildCustomAlarmPlanSupportsWeeklyInterval6xDailyAnd180DayLongTerm() {
        // Epoch day 0 (1970-01-01) is Thursday (weekday index 4)
        val now = EpochMinute(7 * 60L) // Day 0, 07:00

        // 1) Weekly once-a-week (Mounjaro 28 days = 4 Thursdays)
        val weeklySpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(9 * 60),
            totalDays = 28,
            recurrence = zero.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
        )
        val weeklyPlan = DoseScheduleCalculator.buildCustomAlarmPlan(weeklySpec, now, 7 to 0)
        assertEquals(4, weeklyPlan.totalDoses)
        assertEquals(
            listOf(9 * 60L, 7 * 1440L + 9 * 60L, 14 * 1440L + 9 * 60L, 21 * 1440L + 9 * 60L).map(::EpochMinute),
            weeklyPlan.alarmEpochMinutes,
        )
        assertEquals("매주 목요일", DoseScheduleCalculator.formatRecurrenceSummary(weeklySpec))

        // 2) Interval every 2 days across 10 days = 5 doses (days 0, 2, 4, 6, 8)
        val intervalSpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            totalDays = 10,
            recurrence = zero.pilllight.core.model.DoseRecurrence.IntervalDays(2),
        )
        val intervalPlan = DoseScheduleCalculator.buildCustomAlarmPlan(intervalSpec, now, 7 to 0)
        assertEquals(5, intervalPlan.totalDoses)
        assertEquals("2일마다", DoseScheduleCalculator.formatRecurrenceSummary(intervalSpec))

        // 3) Long-term 180-day internal medicine prescription + 5x/day acyclovir support
        val longTermSpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60, 20 * 60),
            totalDays = 180,
            recurrence = zero.pilllight.core.model.DoseRecurrence.Daily,
        )
        val longTermPlan = DoseScheduleCalculator.buildCustomAlarmPlan(longTermSpec, now, 7 to 0)
        assertEquals(360, longTermPlan.totalDoses)
        assertEquals(360, longTermPlan.alarmEpochMinutes.size)

        val fiveTimesSpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 1,
            dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(5),
            totalDays = 5,
            recurrence = zero.pilllight.core.model.DoseRecurrence.Daily,
        )
        val fiveTimesPlan = DoseScheduleCalculator.buildCustomAlarmPlan(fiveTimesSpec, now, 7 to 0)
        assertEquals(5, fiveTimesPlan.dailyCount)
        assertEquals(25, fiveTimesPlan.totalDoses)

        // 4) Upper boundary: 6x/day * 365 days = 2,190 doses with startDayOffset = 60
        val maxBoundarySpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 60,
            dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(6),
            totalDays = 365,
            recurrence = zero.pilllight.core.model.DoseRecurrence.Daily,
        )
        val maxBoundaryPlan = DoseScheduleCalculator.buildCustomAlarmPlan(maxBoundarySpec, now, 7 to 0)
        assertEquals(6, maxBoundaryPlan.dailyCount)
        assertEquals(2_190, maxBoundaryPlan.totalDoses)
        assertEquals(2_190, maxBoundaryPlan.alarmEpochMinutes.size)
        assertEquals(EpochMinute(60 * 1440L + 7 * 60L), maxBoundaryPlan.alarmEpochMinutes.first())
    }

    @Test
    fun inferSpecFromPendingAlarmsPrefersRecurringMealSlotsOverOneOffImmediateDose() {
        val now = EpochMinute(9 * 60L + 17L)
        // Day 0 has immediate dose at 09:17 + lunch 12:30 + dinner 18:30; Days 1..2 have 08:00, 12:30, 18:30
        val pending = listOf(
            EpochMinute(9 * 60L + 17L),
            EpochMinute(12 * 60L + 30L),
            EpochMinute(18 * 60L + 30L),
            EpochMinute(1440L + 8 * 60L),
            EpochMinute(1440L + 12 * 60L + 30L),
            EpochMinute(1440L + 18 * 60L + 30L),
            EpochMinute(2880L + 8 * 60L),
            EpochMinute(2880L + 12 * 60L + 30L),
            EpochMinute(2880L + 18 * 60L + 30L),
        )
        val inferred = DoseScheduleCalculator.inferSpecFromPendingAlarms(
            pendingAlarms = pending,
            fallbackDailyCount = 3,
            fallbackTotalDoses = 9,
            now = now,
            localHourMinute = 9 to 17,
        )
        assertEquals(listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30), inferred.dailyTimesMinuteOfDay)
        assertEquals(3, inferred.totalDays)
        assertEquals(zero.pilllight.core.model.DoseRecurrence.Daily, inferred.recurrence)

        // Minimum interval guard tiers for 4x and 5..6x daily schedules
        assertEquals(210L, DoseScheduleCalculator.minIntervalFor(4).inWholeMinutes)
        assertEquals(150L, DoseScheduleCalculator.minIntervalFor(5).inWholeMinutes)
        assertEquals(150L, DoseScheduleCalculator.minIntervalFor(6).inWholeMinutes)
    }

    @Test
    fun buildCustomAlarmPlanSkipsSlotsBeforeEarliestAllowedAcrossDayBoundary() {
        val dayStart = 20_813L * 1440L
        val now = EpochMinute(dayStart + 21 * 60L) // 21:00 today
        // earliestAllowed is tomorrow 10:00 -> must skip tomorrow 08:00 and still yield 3 doses
        val earliest = EpochMinute(dayStart + 1440L + 10 * 60L)
        val spec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30),
            totalDays = 1,
            recurrence = zero.pilllight.core.model.DoseRecurrence.Daily,
        )
        val plan = DoseScheduleCalculator.buildCustomAlarmPlan(
            spec = spec,
            now = now,
            localHourMinute = 21 to 0,
            earliestAllowed = earliest,
        )
        assertEquals(
            listOf(
                EpochMinute(dayStart + 1440L + 12 * 60L + 30L),
                EpochMinute(dayStart + 1440L + 18 * 60L + 30L),
                EpochMinute(dayStart + 2 * 1440L + 8 * 60L),
            ),
            plan.alarmEpochMinutes,
        )
    }

    @Test
    fun resolveEffectiveStartDayOffsetUsesEarliestPendingAlarmRelativeToToday() {
        val day0Start = 20_814L * 1440L
        val now = EpochMinute(day0Start + 11 * 60L + 45L)
        val localHm = 11 to 45

        assertEquals(
            0,
            DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                pendingAlarms = listOf(EpochMinute(day0Start + 12 * 60L)),
                now = now,
                localHourMinute = localHm,
            ),
        )
        assertEquals(
            0,
            DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                pendingAlarms = listOf(EpochMinute(day0Start - 1440L + 9 * 60L)),
                now = now,
                localHourMinute = localHm,
            ),
        )
        assertEquals(
            1,
            DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                pendingAlarms = listOf(
                    EpochMinute(day0Start + 2 * 1440L + 12 * 60L),
                    EpochMinute(day0Start + 1440L + 12 * 60L),
                ),
                now = now,
                localHourMinute = localHm,
            ),
        )
        assertEquals(
            3,
            DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                pendingAlarms = listOf(EpochMinute(day0Start + 3 * 1440L + 8 * 60L)),
                now = now,
                localHourMinute = localHm,
            ),
        )
        assertEquals(
            0,
            DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                pendingAlarms = emptyList(),
                now = now,
                localHourMinute = localHm,
            ),
        )
    }

    @Test
    fun buildCustomAlarmPlanSupportsUnlimitedAcrossRecurrencesAndDailyCounts() {
        val day0 = 20_800L * 1440L
        val now = EpochMinute(day0 + 7 * 60L)
        val localHm = 7 to 0

        val daily6 = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(450, 600, 750, 900, 1050, 1200),
            recurrence = DoseRecurrence.Daily,
            duration = ScheduleDuration.Unlimited,
        )
        val dailyPlan = DoseScheduleCalculator.buildCustomAlarmPlan(daily6, now, localHm)
        assertEquals(0, dailyPlan.totalDoses)
        assertEquals(6, dailyPlan.dailyCount)
        assertEquals(90 * 6, dailyPlan.alarmEpochMinutes.size)
        assertEquals("무제한 (계속 반복)", dailyPlan.completionLabel)

        val weekly = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            recurrence = DoseRecurrence.Weekly(setOf(1, 3, 5)),
            duration = ScheduleDuration.Unlimited,
        )
        val weeklyPlan = DoseScheduleCalculator.buildCustomAlarmPlan(weekly, now, localHm)
        assertEquals(0, weeklyPlan.totalDoses)
        val expectedWeeklyCount = (0L until 90L).count { dayDelta ->
            DoseScheduleCalculator.dayOfWeekSunday0(20_800L + dayDelta) in setOf(1, 3, 5)
        }
        assertEquals(expectedWeeklyCount, weeklyPlan.alarmEpochMinutes.size)
        assertTrue(
            weeklyPlan.alarmEpochMinutes.all { slot ->
                DoseScheduleCalculator.dayOfWeekSunday0(slot.value.floorDiv(1440L)) in setOf(1, 3, 5)
            },
        )

        val interval3 = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(9 * 60),
            recurrence = DoseRecurrence.IntervalDays(3),
            duration = ScheduleDuration.Unlimited,
        )
        val intervalPlan = DoseScheduleCalculator.buildCustomAlarmPlan(interval3, now, localHm)
        assertEquals(0, intervalPlan.totalDoses)
        assertEquals(30, intervalPlan.alarmEpochMinutes.size)
        assertTrue(intervalPlan.alarmEpochMinutes.all { ((it.value - (day0 + 9 * 60L)) / 1440L) % 3L == 0L })
    }

    @Test
    fun buildUnlimitedRefillAlarmsRespectsThresholdPreservesPhaseAndSkipsBacklog() {
        val day0 = 20_800L * 1440L
        val localHm = 7 to 0
        val dailySpec = CustomScheduleSpec(
            dailyTimesMinuteOfDay = listOf(8 * 60),
            recurrence = DoseRecurrence.Daily,
            duration = ScheduleDuration.Unlimited,
        )

        // Buffer >= 45 days -> empty (idempotent)
        val healthyLast = EpochMinute(day0 + 45 * 1440L + 8 * 60L)
        assertTrue(
            DoseScheduleCalculator.buildUnlimitedRefillAlarms(
                spec = dailySpec,
                lastScheduledAt = healthyLast,
                now = EpochMinute(day0 + 7 * 60L),
                localHourMinute = localHm,
            ).isEmpty(),
        )

        // Buffer < 45 days -> refills to day 89 without duplicate
        val lowLast = EpochMinute(day0 + 20 * 1440L + 8 * 60L)
        val refilled = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
            spec = dailySpec,
            lastScheduledAt = lowLast,
            now = EpochMinute(day0 + 7 * 60L),
            localHourMinute = localHm,
        )
        assertEquals(69, refilled.size)
        assertTrue(refilled.all { it > lowLast })

        // IntervalDays(3) preserves phase from lastScheduledAt
        val intervalSpec = CustomScheduleSpec(
            dailyTimesMinuteOfDay = listOf(8 * 60),
            recurrence = DoseRecurrence.IntervalDays(3),
            duration = ScheduleDuration.Unlimited,
        )
        val lastIntervalSlot = EpochMinute(day0 + 10 * 1440L + 8 * 60L)
        val intervalRefill = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
            spec = intervalSpec,
            lastScheduledAt = lastIntervalSlot,
            now = EpochMinute(day0 + 7 * 60L),
            localHourMinute = localHm,
        )
        assertTrue(intervalRefill.isNotEmpty())
        assertTrue(intervalRefill.all { ((it.value - lastIntervalSlot.value) / 1440L) % 3L == 0L })

        // Exact 44-day vs 45-day threshold boundary
        val day44Last = EpochMinute(day0 + 44 * 1440L + 8 * 60L)
        assertEquals(
            45,
            DoseScheduleCalculator.buildUnlimitedRefillAlarms(
                spec = dailySpec,
                lastScheduledAt = day44Last,
                now = EpochMinute(day0 + 7 * 60L),
                localHourMinute = localHm,
            ).size,
        )

        // KST (+540m) midnight boundary (00:30 KST == previous day 15:30 UTC)
        val kstDay0Start = EpochMinute(day0 - 9 * 60L)
        val kstNow = EpochMinute(kstDay0Start.value + 30L)
        val kstRefill = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
            spec = dailySpec,
            lastScheduledAt = null,
            now = kstNow,
            localHourMinute = 0 to 30,
        )
        assertEquals(90, kstRefill.size)
        assertEquals(EpochMinute(kstDay0Start.value + 8 * 60L), kstRefill.first())

        // FixedDays guard returns emptyList
        val fixedSpec = CustomScheduleSpec(
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.FixedDays(7),
        )
        assertTrue(
            DoseScheduleCalculator.buildUnlimitedRefillAlarms(
                spec = fixedSpec,
                lastScheduledAt = null,
                now = EpochMinute(day0 + 7 * 60L),
                localHourMinute = localHm,
            ).isEmpty(),
        )

        // Late take of final daily slot respects 18h minimum interval on first refilled slot
        val lateTakenLast = EpochMinute(day0 + 20 * 60L)
        val lateTakeRefill = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
            spec = dailySpec,
            lastScheduledAt = EpochMinute(day0 + 8 * 60L),
            now = lateTakenLast,
            localHourMinute = 20 to 0,
            lastTakenAt = lateTakenLast,
        )
        assertEquals(EpochMinute(lateTakenLast.value + 18 * 60L), lateTakeRefill.first())

        // Returning after 120-day gap generates ZERO past slots (starts >= now)
        val oldLast = EpochMinute(day0 + 8 * 60L)
        val returnedNow = EpochMinute(day0 + 120 * 1440L + 10 * 60L)
        val afterGap = DoseScheduleCalculator.buildUnlimitedRefillAlarms(
            spec = dailySpec,
            lastScheduledAt = oldLast,
            now = returnedNow,
            localHourMinute = 10 to 0,
        )
        assertTrue(afterGap.isNotEmpty())
        assertTrue(afterGap.all { it >= returnedNow })
    }
}
