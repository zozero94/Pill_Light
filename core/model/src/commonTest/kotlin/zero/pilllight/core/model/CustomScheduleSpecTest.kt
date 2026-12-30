package zero.pilllight.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CustomScheduleSpecTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun legacyJsonWithoutDurationDeserializesAsFixedDays() {
        val legacyPayload = """
            {"startDayOffset":1,"dailyTimesMinuteOfDay":[480,1080],"totalDays":7,"recurrence":{"type":"daily"}}
        """.trimIndent()

        val decoded = json.decodeFromString<CustomScheduleSpec>(legacyPayload)
        assertFalse(decoded.isUnlimited)
        assertEquals(ScheduleDuration.FixedDays(7), decoded.effectiveDuration)
        assertEquals(7, decoded.effectiveFixedDays)
        assertEquals(14, decoded.totalDoses)
    }

    @Test
    fun unlimitedSpecRoundTripsJsonAndEvaluatesZeroTotalDoses() {
        val spec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(480, 750, 1110),
            totalDays = 3,
            recurrence = DoseRecurrence.Weekly(setOf(1, 3, 5)),
            duration = ScheduleDuration.Unlimited,
        )

        val encoded = json.encodeToString(spec)
        val decoded = json.decodeFromString<CustomScheduleSpec>(encoded)

        assertTrue(decoded.isUnlimited)
        assertEquals(ScheduleDuration.Unlimited, decoded.effectiveDuration)
        assertEquals(0, decoded.totalDoses)

        val preview = decoded.evaluateWindowPreview(todayEpochDay = 20_000L)
        assertTrue(preview.isUnlimited)
        assertEquals(0, preview.totalDoses)
        assertEquals(20_000L, preview.endEpochDay)
    }

    @Test
    fun fixedDaysExplicitRoundTripPrecedenceAndClamping() {
        val explicitFixed = CustomScheduleSpec(
            totalDays = 3,
            duration = ScheduleDuration.FixedDays(10),
        )
        val decoded = json.decodeFromString<CustomScheduleSpec>(json.encodeToString(explicitFixed))
        assertFalse(decoded.isUnlimited)
        assertEquals(ScheduleDuration.FixedDays(10), decoded.effectiveDuration)
        assertEquals(10, decoded.effectiveFixedDays)

        val clampedLow = CustomScheduleSpec(duration = ScheduleDuration.FixedDays(0))
        assertEquals(1, clampedLow.effectiveFixedDays)
        val clampedHigh = CustomScheduleSpec(duration = ScheduleDuration.FixedDays(999))
        assertEquals(CustomScheduleSpec.MAX_TOTAL_DAYS, clampedHigh.effectiveFixedDays)
    }
}
