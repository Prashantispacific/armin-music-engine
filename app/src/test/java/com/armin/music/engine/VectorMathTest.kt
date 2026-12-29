package com.armin.music.engine

import com.armin.music.data.audio.MetadataFallbackAnalyzer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorMathTest {
    @Test
    fun `toByteArray and toFloatArray round-trip little-endian float32`() {
        val original = floatArrayOf(0.25f, -0.5f, 1.25f, 0.0f)
        val bytes = VectorMath.toByteArray(original)
        val decoded = VectorMath.toFloatArray(bytes)!!
        assertArrayEquals(original, decoded, 1e-6f)
    }

    @Test
    fun `safeCosineSimilarity returns neutral 0_5 on null, zero-norm, or dimension mismatch`() {
        val unit = floatArrayOf(1f, 0f, 0f)
        val zero = floatArrayOf(0f, 0f, 0f)
        val wrongDim = floatArrayOf(1f, 0f)
        val nanVec = floatArrayOf(Float.NaN, 1f, 0f)
        val infVec = floatArrayOf(Float.POSITIVE_INFINITY, 0f, 0f)

        assertEquals(0.5f, VectorMath.safeCosineSimilarity(null, unit), 1e-6f)
        assertEquals(0.5f, VectorMath.safeCosineSimilarity(unit, null), 1e-6f)
        assertEquals(0.5f, VectorMath.safeCosineSimilarity(zero, unit), 1e-6f)
        assertEquals(0.5f, VectorMath.safeCosineSimilarity(unit, wrongDim), 1e-6f)
        assertEquals(0.5f, VectorMath.safeCosineSimilarity(nanVec, unit), 1e-6f)
        assertEquals(0.5f, VectorMath.safeCosineSimilarity(infVec, unit), 1e-6f)
    }

    @Test
    fun `versionSafeSimilarity returns neutral 0_5 when versions mismatch`() {
        val a = floatArrayOf(1f, 0f)
        val b = floatArrayOf(1f, 0f)
        assertEquals(1.0f, VectorMath.versionSafeSimilarity(a, 2, b, 2), 1e-6f)
        assertEquals(0.5f, VectorMath.versionSafeSimilarity(a, 1, b, 2), 1e-6f)
        assertEquals(0.5f, VectorMath.versionSafeSimilarity(a, 0, b, 0), 1e-6f)
    }

    @Test
    fun `ewmaNegative keeps previous vector if update collapses norm`() {
        val current = floatArrayOf(1f, 0f)
        val skipped = floatArrayOf(1f, 0f)
        // s - 0.1 * (s - s) = s (norm = 1)
        val next = VectorMath.ewmaNegative(current, skipped, beta = 0.10f)!!
        assertArrayEquals(current, next, 1e-6f)

        // Force cancellation: s = [1, 0], skipped = [1, 0], beta = 1.0 -> raw = 0
        val collapsed = VectorMath.ewmaNegative(current, skipped, beta = 1.0f)
        //Wait: 1 - 1*(1-1) = 1; to collapse: current=[1,0], skipped=[-1,0], beta=0.5 -> [0,0]!
        val opposite = floatArrayOf(-1f, 0f)
        val kept = VectorMath.ewmaNegative(current, opposite, beta = 0.5f)!!
        assertArrayEquals(current, kept, 1e-6f)

        // Small non-unit current vector must be normalized before negative shift so direction never inverts
        val smallCurrent = floatArrayOf(0.05f, 0f)
        val shifted = VectorMath.ewmaNegative(smallCurrent, floatArrayOf(0f, 1f), beta = 0.10f)!!
        assertTrue(shifted[0] > 0.99f)
        assertTrue(shifted[1] < 0f)
    }

    @Test
    fun `metadataFallbackAnalyzer produces deterministic unit vectors`() {
        val analyzer = MetadataFallbackAnalyzer()
        val a1 = analyzer.computeVector("Ambient", "Brian Eno", "Apollo", "Music/Ambient", 210_000L)
        val a2 = analyzer.computeVector("Ambient", "Brian Eno", "Apollo", "Music/Ambient", 210_000L)
        val similar = analyzer.computeVector("Ambient", "Stars of the Lid", "Tired Sounds", "Music/Ambient", 220_000L)
        val distant = analyzer.computeVector("Death Metal", "Cannibal Corpse", "Tomb", "Music/Metal", 180_000L)

        assertArrayEquals(a1, a2, 1e-6f)
        assertEquals(1.0f, VectorMath.norm(a1), 1e-5f)
        assertTrue(
            VectorMath.safeCosineSimilarity(a1, similar) >
                VectorMath.safeCosineSimilarity(a1, distant),
        )
        assertNull(VectorMath.toFloatArray(byteArrayOf(1, 2, 3)))
    }
}
