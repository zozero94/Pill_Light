package zero.friends.pilllight.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class AndroidCameraImageHelperTest {

    @Test
    fun `computeScaledTargetSize downscales 4000x3000 landscape photo to 1600x1200`() {
        val (width, height) = computeScaledTargetSize(width = 4000, height = 3000, maxDimension = 1600)
        assertEquals(1600, width)
        assertEquals(1200, height)
    }

    @Test
    fun `computeScaledTargetSize downscales 3000x4000 portrait photo to 1200x1600`() {
        val (width, height) = computeScaledTargetSize(width = 3000, height = 4000, maxDimension = 1600)
        assertEquals(1200, width)
        assertEquals(1600, height)
    }

    @Test
    fun `computeScaledTargetSize keeps dimensions unchanged when at or below maxDimension`() {
        assertEquals(1200 to 900, computeScaledTargetSize(1200, 900, 1600))
        assertEquals(1600 to 1600, computeScaledTargetSize(1600, 1600, 1600))
    }

    @Test
    fun `computeScaledTargetSize clamps extreme aspect ratio and guards non-positive inputs`() {
        assertEquals(1600 to 1, computeScaledTargetSize(16000, 1, 1600))
        assertEquals(0 to 1000, computeScaledTargetSize(0, 1000, 1600))
        assertEquals(-10 to 1000, computeScaledTargetSize(-10, 1000, 1600))
        assertEquals(4000 to 3000, computeScaledTargetSize(4000, 3000, 0))
    }

    @Test
    fun `computeSampleSize returns power-of-two subsampling and guards non-positive maxDimension`() {
        assertEquals(2, computeSampleSize(4000, 3000, 1600))
        assertEquals(4, computeSampleSize(8000, 6000, 1600))
        assertEquals(1, computeSampleSize(1200, 900, 1600))
        assertEquals(1, computeSampleSize(4000, 3000, 0))
        assertEquals(1, computeSampleSize(4000, 3000, -100))
        assertEquals(1, computeSampleSize(0, 3000, 1600))
    }

    @Test
    fun `isWithinSourcePixelLimits blocks decompression bomb dimensions`() {
        assertTrue(isWithinSourcePixelLimits(4000, 3000))
        assertTrue(isWithinSourcePixelLimits(10_000, 10_000))
        assertFalse(isWithinSourcePixelLimits(0, 1000))
        assertFalse(isWithinSourcePixelLimits(25_000, 1000))
        assertFalse(isWithinSourcePixelLimits(15_000, 15_000))
    }

    @Test
    fun `readStreamBounded handles exact boundary, overflow, multi-chunk, and invalid limits`() {
        val exact = ByteArray(2048) { (it % 251).toByte() }
        assertArrayEquals(exact, readStreamBounded(ByteArrayInputStream(exact), maxBytes = 2048))

        val overflow = ByteArray(2049) { 0x5A }
        assertNull(readStreamBounded(ByteArrayInputStream(overflow), maxBytes = 2048))

        val multiChunk = ByteArray(40 * 1024) { (it % 199).toByte() }
        assertArrayEquals(multiChunk, readStreamBounded(ByteArrayInputStream(multiChunk), maxBytes = 64 * 1024))

        assertNull(readStreamBounded(ByteArrayInputStream(ByteArray(0)), maxBytes = 2048))
        assertNull(readStreamBounded(ByteArrayInputStream(exact), maxBytes = 0))
        assertNull(readStreamBounded(ByteArrayInputStream(exact), maxBytes = -1))
    }

    @Test
    fun `decodeGalleryWithFallback switches to fallback when primary returns null, empty, or throws`() {
        val primaryBytes = byteArrayOf(1, 2, 3)
        val fallbackBytes = byteArrayOf(4, 5, 6)
        var fallbackInvocations = 0

        val ok = decodeGalleryWithFallback(
            primary = { primaryBytes },
            fallback = {
                fallbackInvocations++
                fallbackBytes
            },
        )
        assertArrayEquals(primaryBytes, ok)
        assertEquals(0, fallbackInvocations)

        val onNull = decodeGalleryWithFallback(
            primary = { null },
            fallback = { fallbackBytes },
        )
        assertArrayEquals(fallbackBytes, onNull)

        val onEmpty = decodeGalleryWithFallback(
            primary = { byteArrayOf() },
            fallback = { fallbackBytes },
        )
        assertArrayEquals(fallbackBytes, onEmpty)

        var errorRecorded = false
        val onThrow = decodeGalleryWithFallback(
            primary = { throw IllegalStateException("decoder failed") },
            fallback = { fallbackBytes },
            onPrimaryError = { errorRecorded = true },
        )
        assertTrue(errorRecorded)
        assertArrayEquals(fallbackBytes, onThrow)
    }
}
