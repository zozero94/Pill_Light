package zero.friends.pilllight.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `computeScaledTargetSize keeps dimensions unchanged when already within maxDimension`() {
        val (width, height) = computeScaledTargetSize(width = 1200, height = 900, maxDimension = 1600)
        assertEquals(1200, width)
        assertEquals(900, height)
    }

    @Test
    fun `computeScaledTargetSize clamps extreme aspect ratio short edge to at least 1px`() {
        val (width, height) = computeScaledTargetSize(width = 16000, height = 1, maxDimension = 1600)
        assertEquals(1600, width)
        assertEquals(1, height)
    }

    @Test
    fun `readStreamBounded reads full payload in single pass within limit`() {
        val expected = ByteArray(1024) { (it % 251).toByte() }
        val actual = readStreamBounded(ByteArrayInputStream(expected), maxBytes = 2048)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun `readStreamBounded returns null when stream exceeds maxBytes`() {
        val oversized = ByteArray(4096) { 0x5A }
        val actual = readStreamBounded(ByteArrayInputStream(oversized), maxBytes = 2048)
        assertNull(actual)
    }

    @Test
    fun `readStreamBounded returns null for empty stream`() {
        val actual = readStreamBounded(ByteArrayInputStream(ByteArray(0)), maxBytes = 2048)
        assertNull(actual)
    }
}
