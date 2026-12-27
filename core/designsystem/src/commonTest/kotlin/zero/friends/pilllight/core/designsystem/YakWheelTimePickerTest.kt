package zero.friends.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YakWheelTimePickerTest {

    @Test
    fun roundTripsAll1440MinutesOfDayAndPreservesEdgeCases() {
        for (minuteOfDay in 0 until 1440) {
            val parts = decomposeMinuteOfDay12h(minuteOfDay)
            assertTrue(parts.hour12 in 1..12, "hour12 out of range for $minuteOfDay: $parts")
            assertTrue(parts.minute in 0..59, "minute out of range for $minuteOfDay: $parts")
            assertEquals(minuteOfDay, composeMinuteOfDay12h(parts.isPm, parts.hour12, parts.minute))
        }

        // Midnight = 오전 12:00
        assertEquals(Time12hParts(isPm = false, hour12 = 12, minute = 0), decomposeMinuteOfDay12h(0))
        // Noon = 오후 12:00
        assertEquals(Time12hParts(isPm = true, hour12 = 12, minute = 0), decomposeMinuteOfDay12h(720))
        // Non-5-minute value preserved exactly (09:17)
        assertEquals(Time12hParts(isPm = false, hour12 = 9, minute = 17), decomposeMinuteOfDay12h(9 * 60 + 17))
        // Negative / overflowing normalization
        assertEquals(1435, normalizeMinuteOfDay(-5))
        assertEquals(30, normalizeMinuteOfDay(1440 + 30))
    }

    @Test
    fun cyclicWheelCenterAndRecenterKeepModValueStable() {
        val centerHour8 = cyclicWheelCenterIndex(itemCount = 12, valueIndex = 7)
        assertEquals(7, centerHour8.mod(12))
        assertNull(cyclicWheelRecenterTarget(currentIndex = centerHour8, itemCount = 12))

        val driftedLow = 10
        val recenteredLow = cyclicWheelRecenterTarget(currentIndex = driftedLow, itemCount = 12)!!
        assertEquals(driftedLow.mod(12), recenteredLow.mod(12))
        assertNull(cyclicWheelRecenterTarget(currentIndex = recenteredLow, itemCount = 12))

        val driftedHigh = 12 * (CYCLIC_WHEEL_REPEAT_BLOCKS - 1) + 5
        val recenteredHigh = cyclicWheelRecenterTarget(currentIndex = driftedHigh, itemCount = 12)!!
        assertEquals(5, recenteredHigh.mod(12))
    }

    @Test
    fun findCenteredWheelItemIndexSelectsItemClosestToViewportMidpoint() {
        // Simulated viewport with contentPadding: start=-200, end=300 -> midpoint=50
        val items = listOf(
            WheelVisibleItemSlice(index = 10, offset = -150, size = 100), // center -100
            WheelVisibleItemSlice(index = 11, offset = -50, size = 100),  // center 0
            WheelVisibleItemSlice(index = 12, offset = 15, size = 100),   // center 65 (closest to 50)
            WheelVisibleItemSlice(index = 13, offset = 115, size = 100),  // center 165
        )
        assertEquals(
            12,
            findCenteredWheelItemIndex(
                viewportStartOffset = -200,
                viewportEndOffset = 300,
                visibleItems = items,
                fallbackIndex = 10,
            ),
        )
        assertEquals(
            10,
            findCenteredWheelItemIndex(
                viewportStartOffset = -200,
                viewportEndOffset = 300,
                visibleItems = emptyList(),
                fallbackIndex = 10,
            ),
        )
    }
}
