package zero.friends.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MfdsPillCropCalculatorTest {

    private val mfdsBg = 0xFFA4C2F4.toInt()
    private val whitePill = 0xFFFFFFFF.toInt()
    private val blackRuler = 0xFF111111.toInt()

    private fun createSheet(width: Int = 160, height: Int = 88): IntArray =
        IntArray(width * height) { mfdsBg }

    private fun IntArray.fillRect(
        width: Int,
        xStart: Int,
        yStart: Int,
        xEnd: Int,
        yEnd: Int,
        color: Int,
    ) {
        for (y in yStart until yEnd) {
            for (x in xStart until xEnd) {
                this[y * width + x] = color
            }
        }
    }

    @Test
    fun staggeredMfdsLayout_cropsBottomLeftFrontPillExcludingRulersAndBackPill() {
        val w = 160
        val h = 88
        val pixels = createSheet(w, h)
        // Left & bottom mm rulers
        pixels.fillRect(w, 6, 34, 11, 72, blackRuler)
        pixels.fillRect(w, 14, 73, 92, 82, blackRuler)
        // Bottom-left front oblong pill (like Tylenol ER: x=9%..57%, y=43%..79%)
        pixels.fillRect(w, 15, 38, 91, 69, whitePill)
        // Top-right back oblong pill (x=49%..96%, y=7%..41%)
        pixels.fillRect(w, 78, 6, 154, 36, whitePill)

        val crop = MfdsPillCropCalculator.computeFrontPillCrop(w, h, pixels)

        assertTrue(crop.isCropped)
        assertEquals(mfdsBg, crop.backgroundArgb)
        assertTrue(crop.left >= 0.082f, "Left ruler must be excluded: left=${crop.left}")
        assertTrue(crop.right <= 0.60f, "Right side must stay within front pill bounds: right=${crop.right}")
        assertTrue(crop.top > 0.30f, "Top-right back pill must be excluded: top=${crop.top}")
        assertTrue(crop.bottom <= 0.805f, "Bottom ruler must be excluded: bottom=${crop.bottom}")
    }

    @Test
    fun sideBySideMfdsLayout_cropsLeftFrontRoundPillOnly() {
        val w = 160
        val h = 88
        val pixels = createSheet(w, h)
        // Left & bottom mm rulers
        pixels.fillRect(w, 6, 8, 11, 70, blackRuler)
        pixels.fillRect(w, 14, 73, 76, 82, blackRuler)
        // Left front round pill (like Septrin: x=9%..47%, y=8%..78%)
        pixels.fillRect(w, 15, 7, 75, 68, whitePill)
        // Right back round pill (x=53%..91%, y=8%..78%)
        pixels.fillRect(w, 85, 7, 146, 68, whitePill)

        val crop = MfdsPillCropCalculator.computeFrontPillCrop(w, h, pixels)

        assertTrue(crop.isCropped)
        assertTrue(crop.left >= 0.082f, "Left ruler must be excluded: left=${crop.left}")
        assertTrue(crop.right <= 0.505f, "Right back pill must be excluded: right=${crop.right}")
        assertTrue(crop.top <= 0.12f, "Top of round pill must not be clipped: top=${crop.top}")
        assertTrue(crop.bottom >= 0.75f && crop.bottom <= 0.805f, "Bottom of round pill preserved: bottom=${crop.bottom}")
    }

    @Test
    fun squareNonMfdsImage_returnsFullUncroppedRect() {
        val pixels = IntArray(100 * 100) { whitePill }
        val crop = MfdsPillCropCalculator.computeFrontPillCrop(100, 100, pixels)

        assertFalse(crop.isCropped)
        assertEquals(NormalizedPillCrop.Full, crop)
    }
}
