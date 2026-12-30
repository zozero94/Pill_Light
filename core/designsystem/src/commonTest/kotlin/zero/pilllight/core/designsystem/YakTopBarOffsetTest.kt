package zero.pilllight.core.designsystem

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YakTopBarOffsetTest {

    @Test
    fun ignoresCollapseWhenContentCannotScrollAndAlreadyExpanded() {
        val (next, consumed) = computeNextTopBarOffset(
            currentOffsetPx = 0f,
            topBarHeightPx = 200f,
            deltaY = -40f,
            canScrollContent = false,
        )
        assertEquals(0f, next)
        assertEquals(0f, consumed)
    }

    @Test
    fun handlesNonScrollableCollapsedStateAndEarlyReturnGuards() {
        // deltaY == 0f or non-positive height returns unchanged offset with 0 consumption
        assertEquals(-50f to 0f, computeNextTopBarOffset(-50f, 200f, 0f, canScrollContent = true))
        assertEquals(-50f to 0f, computeNextTopBarOffset(-50f, 0f, 20f, canScrollContent = true))

        // Already collapsed when content stops overflowing: blocks further collapse, allows restore
        assertEquals(-50f to 0f, computeNextTopBarOffset(-50f, 200f, -20f, canScrollContent = false))
        assertEquals(-20f to 30f, computeNextTopBarOffset(-50f, 200f, 30f, canScrollContent = false))
    }

    @Test
    fun clampsPreviouslyStaleOffsetAfterTopBarShrinkToPreventReverseScrollJump() {
        // Top bar shrank from 300px to 200px while collapsed at -300f; pulling down by +10f must consume at most +10f
        val (next, consumed) = computeNextTopBarOffset(
            currentOffsetPx = -300f,
            topBarHeightPx = 200f,
            deltaY = 10f,
            canScrollContent = true,
        )
        assertEquals(-190f, next)
        assertEquals(10f, consumed)
    }

    @Test
    fun collapsesAndExpandsWithinBoundsWhenScrollable() {
        val (collapsed, consumedDown) = computeNextTopBarOffset(
            currentOffsetPx = 0f,
            topBarHeightPx = 150f,
            deltaY = -220f,
            canScrollContent = true,
        )
        assertEquals(-150f, collapsed)
        assertEquals(-150f, consumedDown)

        val (expanded, consumedUp) = computeNextTopBarOffset(
            currentOffsetPx = -150f,
            topBarHeightPx = 150f,
            deltaY = 200f,
            canScrollContent = true,
        )
        assertEquals(0f, expanded)
        assertEquals(150f, consumedUp)
    }

    @Test
    fun snapsToExpandedAtTopOrLessThanHalfCollapsedOtherwiseCollapsed() {
        assertEquals(0f, resolveSnapTopBarOffset(currentOffsetPx = -180f, topBarHeightPx = 200f, atScrollTop = true))
        assertEquals(0f, resolveSnapTopBarOffset(currentOffsetPx = -90f, topBarHeightPx = 200f, atScrollTop = false))
        assertEquals(-200f, resolveSnapTopBarOffset(currentOffsetPx = -100f, topBarHeightPx = 200f, atScrollTop = false))
        assertEquals(-200f, resolveSnapTopBarOffset(currentOffsetPx = -110f, topBarHeightPx = 200f, atScrollTop = false))
        assertEquals(0f, resolveSnapTopBarOffset(currentOffsetPx = 50f, topBarHeightPx = 200f, atScrollTop = false))
        assertEquals(-200f, resolveSnapTopBarOffset(currentOffsetPx = -350f, topBarHeightPx = 200f, atScrollTop = false))
        assertEquals(0f, resolveSnapTopBarOffset(currentOffsetPx = -50f, topBarHeightPx = 0f, atScrollTop = false))
    }

    @Test
    fun computesTopBarFadeAlphaWithClampingAndZeroHeightGuard() {
        assertEquals(0f, computeTopBarFadeAlpha(currentOffsetPx = 0f, topBarHeightPx = 0f))
        assertEquals(0f, computeTopBarFadeAlpha(currentOffsetPx = -10f, topBarHeightPx = -100f))
        assertEquals(1f, computeTopBarFadeAlpha(currentOffsetPx = 0f, topBarHeightPx = 200f))
        assertEquals(0.5f, computeTopBarFadeAlpha(currentOffsetPx = -100f, topBarHeightPx = 200f))
        assertEquals(0f, computeTopBarFadeAlpha(currentOffsetPx = -200f, topBarHeightPx = 200f))
        assertEquals(1f, computeTopBarFadeAlpha(currentOffsetPx = 40f, topBarHeightPx = 200f))
        assertEquals(0f, computeTopBarFadeAlpha(currentOffsetPx = -300f, topBarHeightPx = 200f))
        assertTrue(abs(computeTopBarFadeAlpha(currentOffsetPx = -50f, topBarHeightPx = 150f) - (2f / 3f)) < 1e-5f)
    }

    @Test
    fun guardsAgainstNonFiniteInputsAcrossAllOffsetHelpers() {
        val nonFiniteValues = listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (bad in nonFiniteValues) {
            assertEquals(0f, computeTopBarFadeAlpha(bad, 200f))
            assertEquals(0f, computeTopBarFadeAlpha(-50f, bad))
            assertEquals(0f, resolveSnapTopBarOffset(bad, 200f, atScrollTop = false))
            assertEquals(0f, resolveSnapTopBarOffset(-50f, bad, atScrollTop = false))
            assertEquals(-10f to -10f, computeNextTopBarOffset(bad, 200f, -10f, canScrollContent = true))
            assertEquals(-50f to 0f, computeNextTopBarOffset(-50f, bad, -10f, canScrollContent = true))
            assertEquals(-50f to 0f, computeNextTopBarOffset(-50f, 200f, bad, canScrollContent = true))
        }
    }
}
