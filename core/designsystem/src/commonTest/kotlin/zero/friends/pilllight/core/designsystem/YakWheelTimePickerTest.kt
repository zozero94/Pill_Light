package zero.friends.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class YakWheelTimePickerTest {

    @Test
    fun roundTripsAll1440MinutesOfDayAndPreservesEdgeCases() {
        val minutesPerDay = 1.days.inWholeMinutes.toInt()
        for (minuteOfDay in 0 until minutesPerDay) {
            val parts = decomposeMinuteOfDay12h(minuteOfDay)
            assertTrue(parts.hour12 in 1..12, "hour12 out of range for $minuteOfDay: $parts")
            assertTrue(parts.minute in 0..59, "minute out of range for $minuteOfDay: $parts")
            assertEquals(minuteOfDay, composeMinuteOfDay12h(parts.isPm, parts.hour12, parts.minute))
        }

        // Midnight = 오전 12:00
        assertEquals(Time12hParts(isPm = false, hour12 = 12, minute = 0), decomposeMinuteOfDay12h(0))
        // Noon = 오후 12:00
        assertEquals(
            Time12hParts(isPm = true, hour12 = 12, minute = 0),
            decomposeMinuteOfDay12h(12.hours.inWholeMinutes.toInt()),
        )
        // Non-5-minute value preserved exactly (09:17)
        assertEquals(
            Time12hParts(isPm = false, hour12 = 9, minute = 17),
            decomposeMinuteOfDay12h((9.hours + 17.minutes).inWholeMinutes.toInt()),
        )
        // Negative / overflowing normalization
        assertEquals((23.hours + 55.minutes).inWholeMinutes.toInt(), normalizeMinuteOfDay(-5))
        assertEquals(30.minutes.inWholeMinutes.toInt(), normalizeMinuteOfDay(minutesPerDay + 30))

        // Out-of-range clamping in composeMinuteOfDay12h
        assertEquals(1.hours.inWholeMinutes.toInt(), composeMinuteOfDay12h(isPm = false, hour12 = 0, minute = -1))
        assertEquals((13.hours + 59.minutes).inWholeMinutes.toInt(), composeMinuteOfDay12h(isPm = true, hour12 = -5, minute = 60))
        assertEquals((12.hours + 59.minutes).inWholeMinutes.toInt(), composeMinuteOfDay12h(isPm = true, hour12 = 13, minute = 60))
        assertEquals(0, composeMinuteOfDay12h(isPm = false, hour12 = 12, minute = -10))
    }

    @Test
    fun cyclicWheelCenterAndRecenterKeepModValueStableAndValidateBounds() {
        val centerHour8 = cyclicWheelCenterIndex(itemCount = 12, valueIndex = 7)
        assertEquals(7, centerHour8.mod(12))
        assertNull(cyclicWheelRecenterTarget(currentIndex = centerHour8, itemCount = 12))

        // Negative valueIndex wraps cleanly via mod
        val negativeWrap = cyclicWheelCenterIndex(itemCount = 12, valueIndex = -1)
        assertEquals(11, negativeWrap.mod(12))

        // Invalid center arguments throw
        assertFailsWith<IllegalArgumentException> { cyclicWheelCenterIndex(itemCount = 0, valueIndex = 0) }
        assertFailsWith<IllegalArgumentException> { cyclicWheelCenterIndex(itemCount = 12, valueIndex = 0, repeatBlocks = 0) }

        // Exact maxDrift - 1 vs maxDrift boundary
        val centerBlockStart = (CYCLIC_WHEEL_REPEAT_BLOCKS / 2) * 12
        val maxDrift = 12 * (CYCLIC_WHEEL_REPEAT_BLOCKS / 4)
        assertNull(cyclicWheelRecenterTarget(currentIndex = centerBlockStart + maxDrift - 1, itemCount = 12))
        val recenterAtDrift = cyclicWheelRecenterTarget(currentIndex = centerBlockStart + maxDrift, itemCount = 12)!!
        assertEquals(0, recenterAtDrift.mod(12))
        assertNull(cyclicWheelRecenterTarget(currentIndex = recenterAtDrift, itemCount = 12))

        val driftedLow = 10
        val recenteredLow = cyclicWheelRecenterTarget(currentIndex = driftedLow, itemCount = 12)!!
        assertEquals(driftedLow.mod(12), recenteredLow.mod(12))
        assertNull(cyclicWheelRecenterTarget(currentIndex = recenteredLow, itemCount = 12))

        val driftedHigh = 12 * (CYCLIC_WHEEL_REPEAT_BLOCKS - 1) + 5
        val recenteredHigh = cyclicWheelRecenterTarget(currentIndex = driftedHigh, itemCount = 12)!!
        assertEquals(5, recenteredHigh.mod(12))

        // Invalid recenter args return null safely
        assertNull(cyclicWheelRecenterTarget(currentIndex = 10, itemCount = 0))
        assertNull(cyclicWheelRecenterTarget(currentIndex = 10, itemCount = 12, repeatBlocks = 3))
    }

    @Test
    fun findCenteredWheelItemIndexSelectsClosestHandlesTiesNegativesAndEmpty() {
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
        // Tie prefers first closest item deterministically
        val tiedItems = listOf(
            WheelVisibleItemSlice(index = 3, offset = -50, size = 100), // center 0 (distance 50)
            WheelVisibleItemSlice(index = 4, offset = 50, size = 100),  // center 100 (distance 50)
        )
        assertEquals(
            3,
            findCenteredWheelItemIndex(
                viewportStartOffset = 0,
                viewportEndOffset = 100,
                visibleItems = tiedItems,
                fallbackIndex = 0,
            ),
        )
        // Zero-width viewport with negative index/offset still selects closest
        assertEquals(
            -1,
            findCenteredWheelItemIndex(
                viewportStartOffset = 0,
                viewportEndOffset = 0,
                visibleItems = listOf(
                    WheelVisibleItemSlice(index = -2, offset = -120, size = 80), // center -80
                    WheelVisibleItemSlice(index = -1, offset = -30, size = 80),  // center 10
                ),
                fallbackIndex = 0,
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
