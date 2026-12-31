package zero.pilllight.shared

import zero.pilllight.core.model.DurSignal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppToastBannerDisplayTest {
    @Test
    fun resolvesIconVisibilityForAllDurSignalValues() {
        val matrix = listOf(
            null to false,
            DurSignal.SAFE to false,
            DurSignal.WARN to true,
            DurSignal.DANGER to true,
        )

        for ((severity, expectIcon) in matrix) {
            val display = resolveToastBannerDisplay(
                active = AppToastMessage(id = 1L, message = "안내", severity = severity),
                retained = null,
            )
            assertEquals("안내", display.message)
            assertEquals(severity, display.severity)
            assertEquals(expectIcon, display.showAlertIcon, "severity=$severity")
        }
    }

    @Test
    fun retainsLastSeverityIconAndMessageDuringExitAnimation() {
        val dangerToast = AppToastMessage(id = 10L, message = "병용금기 주의", severity = DurSignal.DANGER)
        val exitingDanger = resolveToastBannerDisplay(active = null, retained = dangerToast)
        assertEquals("병용금기 주의", exitingDanger.message)
        assertEquals(DurSignal.DANGER, exitingDanger.severity)
        assertTrue(exitingDanger.showAlertIcon)

        val warnToast = AppToastMessage(id = 11L, message = "성분 중복", severity = DurSignal.WARN)
        val exitingWarn = resolveToastBannerDisplay(active = null, retained = warnToast)
        assertEquals("성분 중복", exitingWarn.message)
        assertEquals(DurSignal.WARN, exitingWarn.severity)
        assertTrue(exitingWarn.showAlertIcon)
    }

    @Test
    fun normalToastOverridesPreviousAlertToastWithoutStaleSeverity() {
        val previousDanger = AppToastMessage(id = 20L, message = "병용금기", severity = DurSignal.DANGER)
        val nextNormal = AppToastMessage(id = 21L, message = "저장했어요", severity = null)

        val display = resolveToastBannerDisplay(active = nextNormal, retained = previousDanger)
        assertEquals("저장했어요", display.message)
        assertNull(display.severity)
        assertFalse(display.showAlertIcon)
    }
}
