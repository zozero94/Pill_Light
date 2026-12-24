package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.FirstDoseSlot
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
        val nowAt1220 = 12 * 60L + 20L
        val lunchPlan = DoseScheduleCalculator.buildAlarmPlan(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, nowAt1220, 3, 9)
        val dinnerPlan = DoseScheduleCalculator.buildAlarmPlan(FirstDoseSlot.TODAY_DINNER, nowAt1220, 3, 9)
        val tomorrowPlan = DoseScheduleCalculator.buildAlarmPlan(FirstDoseSlot.TOMORROW_MORNING, nowAt1220, 3, 9)

        assertEquals(9, lunchPlan.alarmEpochMinutes.size)
        assertEquals("3일 뒤 아침(9포)", lunchPlan.completionLabel)
        assertEquals("3일 뒤 점심(9포)", dinnerPlan.completionLabel)
        assertEquals("3일 뒤 저녁(9포)", tomorrowPlan.completionLabel)
    }

    @Test
    fun shiftsNextAlarmWhenTakenTooCloseToScheduledDose() {
        // 1일 3회 (min 5h = 300m): took lunch late at 15:00 while dinner was 18:30 -> must shift to 20:00
        val takenAt1500 = 15 * 60L
        val dinnerAt1830 = 18 * 60L + 30L
        val shifted = DoseScheduleCalculator.shiftNextAlarmIfTooClose(takenAt1500, dinnerAt1830, dailyCount = 3)
        assertEquals(20 * 60L, shifted)

        // When already >= 5h apart (took at 12:30, dinner 18:30 = 6h apart), keep 18:30 unchanged
        val kept = DoseScheduleCalculator.shiftNextAlarmIfTooClose(12 * 60L + 30L, dinnerAt1830, dailyCount = 3)
        assertEquals(dinnerAt1830, kept)

        // 1일 2회 (min 8h = 480m): took at 13:00, dinner 18:30 -> must shift to 21:00
        val shiftedBid = DoseScheduleCalculator.shiftNextAlarmIfTooClose(13 * 60L, dinnerAt1830, dailyCount = 2)
        assertEquals(21 * 60L, shiftedBid)
    }
}
