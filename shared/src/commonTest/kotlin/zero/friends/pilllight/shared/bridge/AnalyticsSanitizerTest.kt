package zero.friends.pilllight.shared.bridge

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnalyticsSanitizerTest {

    @Test
    fun `sanitizeName normalizes invalid chars, collapses underscores, and handles empty input`() {
        assertEquals("camera_capture_fail", AnalyticsSanitizer.sanitizeName("Camera - Capture  Fail!"))
        assertEquals("ev_123_test", AnalyticsSanitizer.sanitizeName("123-test"))
        assertEquals("ev_unknown", AnalyticsSanitizer.sanitizeName(""))
        assertEquals("ev_unknown", AnalyticsSanitizer.sanitizeName("   !!!   "))
        assertEquals("ev_unknown", AnalyticsSanitizer.sanitizeName("한글만"))
        assertEquals(40, AnalyticsSanitizer.sanitizeName("a".repeat(60)).length)
    }

    @Test
    fun `sanitizeParams strips sensitive health and pii keys including partial token matches`() {
        val sanitized = AnalyticsSanitizer.sanitizeParams(
            mapOf(
                "drug_name" to "타이레놀",
                "Drug-Name" to "타이레놀",
                "medicine_name" to "게보린",
                "ocr_text" to "1일 3회 식후",
                "prescription" to "아침 점심 저녁",
                "patient_phone" to "010-1234-5678",
                "hospital_info" to "서울내과",
                "image_bytes" to "raw",
                "dur_signal" to "SAFE",
                "drug_count" to 3,
                "shifted_alarm" to true,
                "camera_granted" to false,
            ),
        )

        assertFalse(sanitized.containsKey("drug_name"))
        assertFalse(sanitized.containsKey("medicine_name"))
        assertFalse(sanitized.containsKey("ocr_text"))
        assertFalse(sanitized.containsKey("prescription"))
        assertFalse(sanitized.containsKey("patient_phone"))
        assertFalse(sanitized.containsKey("hospital_info"))
        assertFalse(sanitized.containsKey("image_bytes"))
        assertEquals("SAFE", sanitized["dur_signal"])
        assertEquals(3L, sanitized["drug_count"])
        assertEquals(1L, sanitized["shifted_alarm"])
        assertEquals(0L, sanitized["camera_granted"])
    }

    @Test
    fun `sanitizeParams handles empty maps, non-finite floats, and truncates strings`() {
        assertTrue(AnalyticsSanitizer.sanitizeParams(emptyMap()).isEmpty())

        val sanitized = AnalyticsSanitizer.sanitizeParams(
            mapOf(
                "error_code" to "x".repeat(150),
                "nan_val" to Double.NaN,
                "inf_val" to Float.POSITIVE_INFINITY,
                "ratio" to 1.5f,
                "duration" to 42L,
            ),
        )
        assertEquals(100, (sanitized["error_code"] as String).length)
        assertFalse(sanitized.containsKey("nan_val"))
        assertFalse(sanitized.containsKey("inf_val"))
        assertEquals(1.5, sanitized["ratio"])
        assertEquals(42L, sanitized["duration"])
    }

    @Test
    fun `sanitizeMessage masks emails and phone numbers and enforces max length`() {
        val masked = AnalyticsSanitizer.sanitizeMessage(
            "contact user@example.com or 010-1234-5678\nnext line",
        )
        assertEquals("contact [email] or [phone] next line", masked)
        assertEquals(10, AnalyticsSanitizer.sanitizeMessage("a".repeat(50), maxLength = 10).length)
    }

    @Test
    fun `registry delegates all tracker methods and resets cleanly`() {
        val calls = mutableListOf<String>()
        val fakeTracker = object : AnalyticsTracker {
            override fun logScreenView(screenName: String, screenClass: String) {
                calls.add("view:$screenName:$screenClass")
            }

            override fun logScreenDwell(screenName: String, durationSeconds: Long) {
                calls.add("dwell:$screenName:$durationSeconds")
            }

            override fun logEvent(name: String, params: Map<String, Any>) {
                calls.add("event:$name:${params.size}")
            }

            override fun logBreadcrumb(message: String) {
                calls.add("crumb:$message")
            }

            override fun setCustomKey(key: String, value: String) {
                calls.add("key:$key:$value")
            }

            override fun recordNonFatal(tag: String, message: String, throwable: Throwable?) {
                calls.add("nonfatal:$tag:$message")
            }
        }

        try {
            AnalyticsRegistry.install(fakeTracker)
            val current = AnalyticsRegistry.current()
            current.logScreenView("camera")
            current.logScreenDwell("camera", 12L)
            current.logEvent("camera_closed")
            current.logBreadcrumb("enter:camera")
            current.setCustomKey("scan_stage", "analyzing")
            current.recordNonFatal("camera", "failed")

            assertEquals(
                listOf(
                    "view:camera:camera",
                    "dwell:camera:12",
                    "event:camera_closed:0",
                    "crumb:enter:camera",
                    "key:scan_stage:analyzing",
                    "nonfatal:camera:failed",
                ),
                calls,
            )
        } finally {
            AnalyticsRegistry.reset()
        }

        assertSame(NoOpAnalyticsTracker, AnalyticsRegistry.current())
    }

    @Test
    fun classificationTelemetryKeysPassSanitizerWithoutDropping() {
        val raw = mapOf(
            "total_count" to 4,
            "mfds_matched_count" to 3,
            "unmatched_fallback_count" to 1,
            "extended_release_count" to 1,
            "caution_dropped_count" to 2,
            "ungrounded_dropped_count" to 1,
            "brand_mismatch_blocked" to 1,
            "model_used" to "gemini-3.5-flash-lite",
            "latency_ms" to 3200L,
        )
        val sanitized = AnalyticsSanitizer.sanitizeParams(raw)
        assertEquals(raw.size, sanitized.size)
        assertEquals(3L, sanitized["mfds_matched_count"])
        assertEquals(1L, sanitized["unmatched_fallback_count"])
        assertEquals(1L, sanitized["brand_mismatch_blocked"])
    }
}
