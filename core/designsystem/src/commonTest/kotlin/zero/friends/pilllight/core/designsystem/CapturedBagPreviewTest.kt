package zero.friends.pilllight.core.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class CapturedBagPreviewTest {
    @Test
    fun clampCapturedBagOffsetResetsWhenUnzoomedOrEmptyViewport() {
        assertEquals(
            Offset.Zero,
            clampCapturedBagOffset(Offset(120f, -80f), currentScale = 1f, viewportSize = IntSize(400, 600)),
        )
        assertEquals(
            Offset.Zero,
            clampCapturedBagOffset(Offset(120f, -80f), currentScale = 2.5f, viewportSize = IntSize.Zero),
        )
    }

    @Test
    fun clampCapturedBagOffsetClampsToBoundsAndReclampsAfterResize() {
        val largeViewport = IntSize(width = 400, height = 600)
        // scale 2.0 -> maxX = 200, maxY = 300
        val clamped = clampCapturedBagOffset(Offset(250f, -350f), currentScale = 2f, viewportSize = largeViewport)
        assertEquals(Offset(200f, -300f), clamped)

        // rotate/shrink -> scale 2.0, width 200, height 300 -> maxX = 100, maxY = 150
        val shrunkViewport = IntSize(width = 200, height = 300)
        assertEquals(
            Offset(100f, -150f),
            clampCapturedBagOffset(clamped, currentScale = 2f, viewportSize = shrunkViewport),
        )
    }
}
