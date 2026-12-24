package zero.friends.pilllight.core.designsystem

import kotlin.math.abs

/**
 * Normalized crop window `[0f..1f]` targeting the front pill on MFDS pill-identification photos
 * (780x426 sheets with left/bottom mm rulers and front + back pills).
 */
data class NormalizedPillCrop(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val backgroundArgb: Int?,
    val isCropped: Boolean,
) {
    val widthFraction: Float get() = (right - left).coerceAtLeast(0.05f)
    val heightFraction: Float get() = (bottom - top).coerceAtLeast(0.05f)

    companion object {
        val Full = NormalizedPillCrop(
            left = 0f,
            top = 0f,
            right = 1f,
            bottom = 1f,
            backgroundArgb = null,
            isCropped = false,
        )
    }
}

object MfdsPillCropCalculator {
    private const val MIN_MFDS_ASPECT_RATIO = 1.35f
    private const val FOREGROUND_COLOR_THRESHOLD = 22
    private const val MIN_STAGGERED_TOP_LEFT_HITS = 8
    private const val MIN_FOREGROUND_PIXELS = 20
    private const val PADDING_RATIO = 0.12f

    fun computeFrontPillCrop(
        width: Int,
        height: Int,
        pixels: IntArray,
    ): NormalizedPillCrop {
        if (width <= 0 || height <= 0 || pixels.size < width * height) {
            return NormalizedPillCrop.Full
        }
        val aspect = width.toFloat() / height.toFloat()
        if (aspect < MIN_MFDS_ASPECT_RATIO) {
            return NormalizedPillCrop.Full
        }

        val bgArgb = sampleBackgroundArgb(width, height, pixels)
        val bgR = (bgArgb ushr 16) and 0xFF
        val bgG = (bgArgb ushr 8) and 0xFF
        val bgB = bgArgb and 0xFF

        fun isForeground(x: Int, y: Int): Boolean {
            val px = pixels[y * width + x]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            return abs(r - bgR) + abs(g - bgG) + abs(b - bgB) > FOREGROUND_COLOR_THRESHOLD
        }

        // Detect diagonal staggered layout (oblong pills/capsules: bottom-left front, top-right back)
        // vs horizontal side-by-side layout (round tablets: left front, right back).
        val probeXStart = (width * 0.15f).toInt().coerceIn(0, width - 1)
        val probeXEnd = (width * 0.36f).toInt().coerceIn(probeXStart + 1, width)
        val probeYStart = (height * 0.10f).toInt().coerceIn(0, height - 1)
        val probeYEnd = (height * 0.26f).toInt().coerceIn(probeYStart + 1, height)

        var topLeftHits = 0
        for (y in probeYStart until probeYEnd) {
            for (x in probeXStart until probeXEnd) {
                if (isForeground(x, y)) topLeftHits++
            }
        }
        val isStaggered = topLeftHits < MIN_STAGGERED_TOP_LEFT_HITS

        val xMinSearch = (width * 0.088f).toInt().coerceIn(0, width - 1)
        val xMaxSearch = (width * if (isStaggered) 0.585f else 0.490f).toInt().coerceIn(xMinSearch + 1, width)
        val yMinSearch = (height * if (isStaggered) 0.365f else 0.055f).toInt().coerceIn(0, height - 1)
        val yMaxSearch = (height * 0.795f).toInt().coerceIn(yMinSearch + 1, height)
        val staggerOverlapX = (width * 0.465f).toInt()
        val staggerOverlapMinY = (height * 0.435f).toInt()

        var minX = xMaxSearch
        var maxX = xMinSearch
        var minY = yMaxSearch
        var maxY = yMinSearch
        var fgCount = 0

        for (y in yMinSearch until yMaxSearch) {
            for (x in xMinSearch until xMaxSearch) {
                if (isStaggered && x > staggerOverlapX && y < staggerOverlapMinY) continue
                if (isForeground(x, y)) {
                    fgCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        if (fgCount < MIN_FOREGROUND_PIXELS || maxX <= minX || maxY <= minY) {
            return NormalizedPillCrop(
                left = 0.085f,
                top = 0.06f,
                right = 0.54f,
                bottom = 0.80f,
                backgroundArgb = bgArgb,
                isCropped = true,
            )
        }

        val pillW = (maxX - minX + 1).toFloat()
        val pillH = (maxY - minY + 1).toFloat()
        val padX = pillW * PADDING_RATIO
        val padY = pillH * PADDING_RATIO

        val maxRightBound = if (isStaggered) 0.60f else 0.505f
        val left = ((minX - padX) / width.toFloat()).coerceIn(0.082f, maxRightBound - 0.08f)
        val right = ((maxX + 1 + padX) / width.toFloat()).coerceIn(left + 0.08f, maxRightBound)
        val top = ((minY - padY) / height.toFloat()).coerceIn(0.03f, 0.74f)
        val bottom = ((maxY + 1 + padY) / height.toFloat()).coerceIn(top + 0.08f, 0.805f)

        return NormalizedPillCrop(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            backgroundArgb = bgArgb,
            isCropped = true,
        )
    }

    private fun sampleBackgroundArgb(width: Int, height: Int, pixels: IntArray): Int {
        val sx = minOf(3, width - 1)
        val syTop = minOf(3, height - 1)
        val syMid = (height / 2).coerceIn(0, height - 1)
        val p1 = pixels[syTop * width + sx]
        val p2 = pixels[syMid * width + sx]
        val r = (((p1 ushr 16) and 0xFF) + ((p2 ushr 16) and 0xFF)) / 2
        val g = (((p1 ushr 8) and 0xFF) + ((p2 ushr 8) and 0xFF)) / 2
        val b = ((p1 and 0xFF) + (p2 and 0xFF)) / 2
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
