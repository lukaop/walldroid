package com.lukaop.walldroid.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelEffectsTest {

    @Test
    fun stackBlurSoftensSharpEdgeAndPreservesOpaqueAlpha() {
        val w = 20
        val h = 10
        val pixels = IntArray(w * h) { i ->
            if (i % w < w / 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt()
        }
        val blurred = PixelEffects.stackBlurArgb(pixels, w, h, radius = 4)
        assertEquals(pixels.size, blurred.size)
        val boundaryPixel = blurred[5 * w + 10]
        val alpha = (boundaryPixel ushr 24) and 0xFF
        val red = (boundaryPixel ushr 16) and 0xFF
        val blue = boundaryPixel and 0xFF
        assertEquals(0xFF, alpha)
        assertTrue("Expected mixed red channel at boundary, got $red", red in 40..215)
        assertTrue("Expected mixed blue channel at boundary, got $blue", blue in 40..215)
    }

    @Test
    fun stackBlurHandlesDegenerateInputsWithoutThrowing() {
        assertEquals(0, PixelEffects.stackBlurArgb(IntArray(0), 0, 0, 5).size)
        val single = intArrayOf(0xFF123456.toInt())
        assertEquals(0xFF123456.toInt(), PixelEffects.stackBlurArgb(single, 1, 1, 10)[0])
        assertEquals(0xFF123456.toInt(), PixelEffects.stackBlurArgb(single, 1, 1, 0)[0])
        val small = IntArray(4) { 0xFF112233.toInt() }
        val hugeRadius = PixelEffects.stackBlurArgb(small, 2, 2, radius = 50)
        assertEquals(0xFF112233.toInt(), hugeRadius[0])
    }

    @Test
    fun stackBlurSoftensVerticalEdgeDoesNotMutateInputAndGuardsMismatchedBuffer() {
        val w = 10
        val h = 20
        val pixels = IntArray(w * h) { i ->
            if (i / w < h / 2) 0x80FF0000.toInt() else 0x8000FF00.toInt()
        }
        val originalCopy = pixels.copyOf()

        val blurred = PixelEffects.stackBlurArgb(pixels, w, h, radius = 4)
        assertArrayEquals("Input array must not be mutated", originalCopy, pixels)
        val boundaryPixel = blurred[10 * w + 5]
        val alpha = (boundaryPixel ushr 24) and 0xFF
        val red = (boundaryPixel ushr 16) and 0xFF
        val green = (boundaryPixel ushr 8) and 0xFF
        assertEquals(0xFF, alpha)
        assertTrue("Expected mixed red channel at vertical boundary, got $red", red in 40..215)
        assertTrue("Expected mixed green channel at vertical boundary, got $green", green in 40..215)

        val shortBuffer = intArrayOf(0xFF010203.toInt(), 0xFF040506.toInt())
        val shortCopy = PixelEffects.stackBlurArgb(shortBuffer, width = 2, height = 2, radius = 3)
        assertNotSame(shortBuffer, shortCopy)
        assertArrayEquals(shortBuffer, shortCopy)

        val zeroRadiusCopy = PixelEffects.stackBlurArgb(shortBuffer, width = 2, height = 1, radius = 0)
        assertNotSame(shortBuffer, zeroRadiusCopy)
        assertArrayEquals(shortBuffer, zeroRadiusCopy)
    }

    @Test
    fun extractDominantColorFindsMajorityBucketAndHandlesEmptyInput() {
        val pixels = IntArray(100) { i -> if (i < 75) 0xFF2266AA.toInt() else 0xFFEEEEEE.toInt() }
        val dominant = PixelEffects.extractDominantColor(pixels)
        assertEquals(0xFF, (dominant ushr 24) and 0xFF)
        val r = (dominant ushr 16) and 0xFF
        val g = (dominant ushr 8) and 0xFF
        val b = dominant and 0xFF
        assertTrue("Expected blueish dominant color, got ($r,$g,$b)", b > g && g > r)

        val fallback = PixelEffects.extractDominantColor(IntArray(0))
        assertEquals(0xFF, (fallback ushr 24) and 0xFF)
    }

    @Test
    fun extractDominantColorUsesDefaultFallbackAndPrefersChromaticOnlyOnTie() {
        assertEquals(0xFF1A1A1E.toInt(), PixelEffects.extractDominantColor(IntArray(0)))

        val tiedWithBlack = IntArray(20) { i ->
            if (i < 10) 0xFF020202.toInt() else 0xFF3377BB.toInt()
        }
        assertEquals(0xFF3377BB.toInt(), PixelEffects.extractDominantColor(tiedWithBlack))

        val tiedWithWhite = IntArray(20) { i ->
            if (i < 10) 0xFFFCFCFC.toInt() else 0xFFCC5533.toInt()
        }
        assertEquals(0xFFCC5533.toInt(), PixelEffects.extractDominantColor(tiedWithWhite))

        val majorityBlack = IntArray(20) { i ->
            if (i < 12) 0xFF020202.toInt() else 0xFF3377BB.toInt()
        }
        assertEquals(0xFF020202.toInt(), PixelEffects.extractDominantColor(majorityBlack))
    }

    @Test
    fun computeInSampleSizeReturnsPowerOfTwoAndGuardsZeroInputs() {
        assertEquals(1, PixelEffects.computeInSampleSize(1080, 2400, 1080, 2400))
        assertEquals(2, PixelEffects.computeInSampleSize(4000, 3000, 1080, 1080))
        assertEquals(4, PixelEffects.computeInSampleSize(8000, 6000, 1080, 1080))
        assertEquals(1, PixelEffects.computeInSampleSize(0, 0, 1080, 2400))
        assertEquals(1, PixelEffects.computeInSampleSize(4000, 3000, 0, 0))
    }

    @Test
    fun computeScaledDimensionsCapsLongEdgePreservingAspectRatio() {
        assertEquals(200 to 100, PixelEffects.computeScaledDimensions(4000, 2000, maxEdge = 200))
        assertEquals(100 to 200, PixelEffects.computeScaledDimensions(1000, 2000, maxEdge = 200))
        assertEquals(64 to 64, PixelEffects.computeScaledDimensions(64, 64, maxEdge = 200))
        assertEquals(1 to 1, PixelEffects.computeScaledDimensions(0, 0, maxEdge = 200))
    }

    @Test
    fun sampleAndScaleHelpersGuardNegativeAndExtremeInputs() {
        assertEquals(1, PixelEffects.computeInSampleSize(-100, 200, 50, 50))
        assertEquals(1, PixelEffects.computeInSampleSize(4000, 3000, -10, 1080))
        assertEquals(1 to 1, PixelEffects.computeScaledDimensions(1000, 500, maxEdge = 0))
        assertEquals(1 to 1, PixelEffects.computeScaledDimensions(-50, 500, maxEdge = 200))
        assertEquals(200 to 1, PixelEffects.computeScaledDimensions(10000, 10, maxEdge = 200))
        assertEquals(1 to 200, PixelEffects.computeScaledDimensions(10, 10000, maxEdge = 200))
    }
}
