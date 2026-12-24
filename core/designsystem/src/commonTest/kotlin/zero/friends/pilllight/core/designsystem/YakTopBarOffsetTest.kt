package zero.friends.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertEquals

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
        assertEquals(-200f, resolveSnapTopBarOffset(currentOffsetPx = -110f, topBarHeightPx = 200f, atScrollTop = false))
    }
}
