package zero.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YakBottomSheetDragTest {
    @Test
    fun dismissesWhenOffsetReachesThresholdOrFastDownwardFling() {
        val threshold = 240f
        val velocityThreshold = 2250f

        assertTrue(
            shouldDismissBottomSheetDrag(
                offsetPx = threshold,
                velocityPxPerSec = 0f,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
        assertTrue(
            shouldDismissBottomSheetDrag(
                offsetPx = threshold + 40f,
                velocityPxPerSec = -500f,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
        assertTrue(
            shouldDismissBottomSheetDrag(
                offsetPx = 20f,
                velocityPxPerSec = velocityThreshold,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
        assertTrue(
            shouldDismissBottomSheetDrag(
                offsetPx = Float.MIN_VALUE,
                velocityPxPerSec = velocityThreshold,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
    }

    @Test
    fun snapsBackWhenBelowThresholdAndSlowOrZeroOffset() {
        val threshold = 240f
        val velocityThreshold = 2250f

        assertFalse(
            shouldDismissBottomSheetDrag(
                offsetPx = 0f,
                velocityPxPerSec = velocityThreshold + 500f,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
        assertFalse(
            shouldDismissBottomSheetDrag(
                offsetPx = 0f,
                velocityPxPerSec = 0f,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
        assertFalse(
            shouldDismissBottomSheetDrag(
                offsetPx = -12f,
                velocityPxPerSec = velocityThreshold + 500f,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
        assertFalse(
            shouldDismissBottomSheetDrag(
                offsetPx = threshold - 0.1f,
                velocityPxPerSec = velocityThreshold - 0.1f,
                thresholdPx = threshold,
                velocityThresholdPxPerSec = velocityThreshold,
            ),
        )
    }

    @Test
    fun rejectsNonFiniteInputsAndNonPositiveThresholds() {
        val threshold = 240f
        val velocityThreshold = 2250f

        assertFalse(shouldDismissBottomSheetDrag(Float.NaN, 5000f, threshold, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(20f, Float.NaN, threshold, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(20f, 5000f, Float.NaN, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(20f, 5000f, threshold, Float.NaN))
        assertFalse(shouldDismissBottomSheetDrag(Float.POSITIVE_INFINITY, 0f, threshold, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(0f, Float.POSITIVE_INFINITY, threshold, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(0f, 0f, 0f, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(100f, 5000f, -10f, velocityThreshold))
        assertFalse(shouldDismissBottomSheetDrag(10f, 0f, threshold, 0f))
        assertFalse(shouldDismissBottomSheetDrag(10f, 5000f, threshold, -100f))
    }
}
