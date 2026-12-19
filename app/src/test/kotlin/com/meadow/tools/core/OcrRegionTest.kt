package com.meadow.tools.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrRegionTest {

    private val portrait = ScreenSig(1080, 2400, 1)

    @Test
    fun clampKeepsValidRegion() {
        val r = OcrRegion.clamp(IntRect(10, 20, 500, 900), 1080, 2400)
        assertEquals(IntRect(10, 20, 500, 900), r)
    }

    @Test
    fun clampPartiallyOutOfBounds() {
        val r = OcrRegion.clamp(IntRect(-30, 100, 2000, 2500), 1080, 2400)
        assertEquals(IntRect(0, 100, 1080, 2400), r)
    }

    @Test
    fun clampFullyOutOfBoundsReturnsNull() {
        assertNull(OcrRegion.clamp(IntRect(2000, 3000, 2200, 3200), 1080, 2400))
    }

    @Test
    fun clampZeroBitmapReturnsNull() {
        assertNull(OcrRegion.clamp(IntRect(0, 0, 100, 100), 0, 2400))
    }

    @Test
    fun resolveDisabledReturnsNull() {
        val saved = IntRect(10, 20, 500, 900)
        assertNull(OcrRegion.resolve(false, saved, portrait, portrait, 1080, 2400))
    }

    @Test
    fun resolveNoSavedReturnsNull() {
        assertNull(OcrRegion.resolve(true, null, portrait, portrait, 1080, 2400))
    }

    @Test
    fun resolveSignatureMismatchReturnsNull() {
        val saved = IntRect(10, 20, 500, 900)
        val other = ScreenSig(1440, 3200, 1)
        assertNull(OcrRegion.resolve(true, saved, portrait, other, 1440, 3200))
    }

    @Test
    fun resolveRotationMismatchReturnsNull() {
        val saved = IntRect(10, 20, 500, 900)
        val rotated = ScreenSig(2400, 1080, 2)
        assertFalse(OcrRegion.isCompatible(portrait, rotated))
        assertNull(OcrRegion.resolve(true, saved, portrait, rotated, 2400, 1080))
    }

    @Test
    fun resolveCompatibleReturnsClampedRegion() {
        val saved = IntRect(-50, 100, 2000, 2500)
        val r = OcrRegion.resolve(true, saved, portrait, portrait, 1080, 2400)
        assertEquals(IntRect(0, 100, 1080, 2400), r)
    }

    @Test
    fun coverageComputesIntersectionRatio() {
        val c = OcrRegion.coverage(IntRect(0, 0, 100, 100), IntRect(0, 0, 50, 100))
        assertEquals(0.5f, c, 0.0001f)
    }

    @Test
    fun compatibleWhenAllFieldsEqual() {
        assertTrue(OcrRegion.isCompatible(portrait, ScreenSig(1080, 2400, 1)))
    }
}