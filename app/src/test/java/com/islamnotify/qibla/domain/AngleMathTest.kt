package com.islamnotify.qibla.domain

import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleMathTest {

    @Test
    fun `normalizeDegrees maps values into 0 to 360 half-open interval`() {
        assertEquals(0.0, AngleMath.normalizeDegrees(0.0), 1e-9)
        assertEquals(0.0, AngleMath.normalizeDegrees(-0.0), 1e-9)
        assertEquals(0.0, AngleMath.normalizeDegrees(360.0), 1e-9)
        assertEquals(0.0, AngleMath.normalizeDegrees(-360.0), 1e-9)
        assertEquals(0.0, AngleMath.normalizeDegrees(720.0), 1e-9)
        assertEquals(359.0, AngleMath.normalizeDegrees(-1.0), 1e-9)
        assertEquals(10.0, AngleMath.normalizeDegrees(370.0), 1e-9)
        assertEquals(270.0, AngleMath.normalizeDegrees(-90.0), 1e-9)
        assertEquals(90.0, AngleMath.normalizeDegrees(-630.0), 1e-9)
        // Tiny negative angle must not round up to 360.0.
        val tinyNegative = AngleMath.normalizeDegrees(-1e-18)
        assertTrue(tinyNegative >= 0.0 && tinyNegative < 360.0)
        assertEquals(0.0, tinyNegative, 1e-9)
        assertTrue(AngleMath.normalizeDegrees(Double.NaN).isNaN())
        assertTrue(AngleMath.normalizeDegrees(Double.POSITIVE_INFINITY).isNaN())
    }

    @Test
    fun `normalizeSignedDegrees maps values into minus 180 to plus 180 half-open interval`() {
        assertEquals(0.0, AngleMath.normalizeSignedDegrees(0.0), 1e-9)
        assertEquals(0.0, AngleMath.normalizeSignedDegrees(360.0), 1e-9)
        assertEquals(180.0, AngleMath.normalizeSignedDegrees(180.0), 1e-9)
        assertEquals(180.0, AngleMath.normalizeSignedDegrees(-180.0), 1e-9)
        assertEquals(-179.0, AngleMath.normalizeSignedDegrees(181.0), 1e-9)
        assertEquals(-1.0, AngleMath.normalizeSignedDegrees(359.0), 1e-9)
        assertEquals(1.0, AngleMath.normalizeSignedDegrees(-359.0), 1e-9)
    }

    @Test
    fun `shortestAngleDelta wraps across north correctly`() {
        assertEquals(4.0, AngleMath.shortestAngleDelta(358.0, 2.0), 1e-9)
        assertEquals(-4.0, AngleMath.shortestAngleDelta(2.0, 358.0), 1e-9)
        assertEquals(1.0, AngleMath.shortestAngleDelta(359.5, 0.5), 1e-9)
        assertEquals(-1.0, AngleMath.shortestAngleDelta(0.5, 359.5), 1e-9)
        assertEquals(0.0, AngleMath.shortestAngleDelta(136.0, 136.0), 1e-9)
        assertEquals(180.0, AngleMath.shortestAngleDelta(0.0, 180.0), 1e-9)
        assertEquals(180.0, AngleMath.shortestAngleDelta(180.0, 0.0), 1e-9)
        assertEquals(90.0, AngleMath.shortestAngleDelta(-45.0, 45.0), 1e-9)
    }

    @Test
    fun `circularLowPassFilter smooths across 0 and 360 without jumping through 180`() {
        assertEquals(0.0, AngleMath.circularLowPassFilter(359.0, 1.0, 0.5), 1e-9)
        assertEquals(0.0, AngleMath.circularLowPassFilter(1.0, 359.0, 0.5), 1e-9)
        assertEquals(357.0, AngleMath.circularLowPassFilter(355.0, 5.0, 0.2), 1e-9)
        assertEquals(3.0, AngleMath.circularLowPassFilter(5.0, 355.0, 0.2), 1e-9)
        assertEquals(359.0, AngleMath.circularLowPassFilter(359.0, 1.0, 0.0), 1e-9)
        assertEquals(1.0, AngleMath.circularLowPassFilter(359.0, 1.0, 1.0), 1e-9)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `circularLowPassFilter rejects alpha above 1`() {
        AngleMath.circularLowPassFilter(0.0, 90.0, 1.1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `circularLowPassFilter rejects negative alpha`() {
        AngleMath.circularLowPassFilter(0.0, 90.0, -0.1)
    }

    @Test
    fun `isWithinTolerance handles wrap-around and invalid inputs`() {
        assertTrue(AngleMath.isWithinTolerance(358.0, 2.0, 4.0))
        assertTrue(AngleMath.isWithinTolerance(2.0, 358.0, 4.0))
        assertFalse(AngleMath.isWithinTolerance(358.0, 2.0, 3.9))
        assertTrue(AngleMath.isWithinTolerance(0.0, 360.0, 0.0))
        assertFalse(AngleMath.isWithinTolerance(0.0, 1.0, -1.0))
        assertFalse(AngleMath.isWithinTolerance(Double.NaN, 0.0, 5.0))
    }

    @Test
    fun `haversineDistanceKm returns expected distances`() {
        val kaaba = GeoPoint(21.422487, 39.826206)
        val cairo = GeoPoint(30.0444, 31.2357)
        val antipode = GeoPoint(-21.422487, -140.173794)

        assertEquals(0.0, AngleMath.haversineDistanceKm(kaaba, kaaba), 1e-9)
        // Cairo to Mecca is ~1285 km.
        assertEquals(1285.0, AngleMath.haversineDistanceKm(cairo, kaaba), 10.0)
        // Half circumference of Earth is ~20,015 km; must not return NaN.
        val antipodeDist = AngleMath.haversineDistanceKm(kaaba, antipode)
        assertTrue(antipodeDist.isFinite())
        assertEquals(20_015.1, antipodeDist, 1.0)
    }
}
