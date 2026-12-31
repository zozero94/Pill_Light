package zero.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YakDurIconsLogicTest {
    @Test
    fun computeDurOrbHaloStopsHandlesBoundariesAndNonFiniteValues() {
        val inputs = listOf(
            -1f,
            0f,
            0.45f,
            0.62f,
            0.78f,
            0.85f,
            2f,
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
        )

        for (raw in inputs) {
            val stops = computeDurOrbHaloStops(raw)
            assertTrue(stops.orbFraction.isFinite(), "orbFraction must be finite for $raw")
            assertTrue(stops.haloRimStop.isFinite(), "haloRimStop must be finite for $raw")
            assertTrue(stops.haloMidStop.isFinite(), "haloMidStop must be finite for $raw")
            assertTrue(stops.orbFraction in 0.45f..0.85f, "orbFraction out of range for $raw: ${stops.orbFraction}")
            assertTrue(stops.haloRimStop > 0f, "haloRimStop must be > 0 for $raw")
            assertTrue(stops.haloRimStop < stops.haloMidStop, "haloRimStop < haloMidStop failed for $raw")
            assertTrue(stops.haloMidStop < 1f, "haloMidStop < 1 failed for $raw")
        }

        val nanStops = computeDurOrbHaloStops(Float.NaN)
        assertEquals(0.62f, nanStops.orbFraction)
    }
}
