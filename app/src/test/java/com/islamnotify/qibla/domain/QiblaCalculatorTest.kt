package com.islamnotify.qibla.domain

import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaCalculatorTest {

    private fun assertBearing(
        point: GeoPoint,
        expectedDegrees: Double,
        toleranceDegrees: Double = 1.0,
    ): QiblaBearingResult.Bearing {
        val result = QiblaCalculator.calculate(point)
        assertTrue("Expected Bearing for $point, got $result", result is QiblaBearingResult.Bearing)
        val bearing = result as QiblaBearingResult.Bearing
        assertTrue(bearing.degreesFromTrueNorth >= 0.0 && bearing.degreesFromTrueNorth < 360.0)
        assertEquals(expectedDegrees, bearing.degreesFromTrueNorth, toleranceDegrees)
        assertFalse(bearing.isNearKaaba)
        assertTrue(bearing.distanceKm > 1.0)
        return bearing
    }

    @Test
    fun `known cities match reference Qibla bearings`() {
        assertBearing(GeoPoint(30.0444, 31.2357), expectedDegrees = 136.1)   // Cairo
        assertBearing(GeoPoint(24.7136, 46.6753), expectedDegrees = 244.4)   // Riyadh
        assertBearing(GeoPoint(40.7128, -74.0060), expectedDegrees = 58.5)   // New York
        assertBearing(GeoPoint(-6.2088, 106.8456), expectedDegrees = 295.1)  // Jakarta
        assertBearing(GeoPoint(35.6762, 139.6503), expectedDegrees = 293.0)  // Tokyo
        assertBearing(GeoPoint(51.5074, -0.1278), expectedDegrees = 119.0)   // London
    }

    @Test
    fun `points near Mecca under 1 km set isNearKaaba true`() {
        // ~500 m north of the Kaaba.
        val nearNorth = GeoPoint(21.4270, 39.826206)
        val result = QiblaCalculator.calculate(nearNorth)
        assertTrue(result is QiblaBearingResult.Bearing)
        val bearing = result as QiblaBearingResult.Bearing
        assertTrue(bearing.isNearKaaba)
        assertTrue(bearing.distanceKm < 1.0)
        assertEquals(180.0, bearing.degreesFromTrueNorth, 2.0)
    }

    @Test
    fun `exact Kaaba and sub-meter points return AtKaaba`() {
        assertEquals(QiblaBearingResult.AtKaaba, QiblaCalculator.calculate(QiblaCalculator.KAABA))
        // ~0.5 meters away in latitude.
        val subMeter = GeoPoint(21.422487 + 0.000004, 39.826206)
        assertEquals(QiblaBearingResult.AtKaaba, QiblaCalculator.calculate(subMeter))
    }

    @Test
    fun `only the exact antipode lacks a unique bearing`() {
        assertEquals(QiblaBearingResult.Antipodal, QiblaCalculator.calculate(QiblaCalculator.KAABA_ANTIPODE))
        val nearAntipode = QiblaCalculator.KAABA_ANTIPODE.copy(
            latitude = QiblaCalculator.KAABA_ANTIPODE.latitude + 0.045,
        )
        val bearing = QiblaCalculator.calculate(nearAntipode) as QiblaBearingResult.Bearing
        assertEquals(0.0, bearing.degreesFromTrueNorth, 1e-8)
    }

    @Test
    fun `bearing and distance use the same Kaaba target within a few meters`() {
        val kaaba = QiblaCalculator.KAABA
        val north = QiblaCalculator.calculate(kaaba.copy(latitude = kaaba.latitude + 0.000018))
            as QiblaBearingResult.Bearing
        val south = QiblaCalculator.calculate(kaaba.copy(latitude = kaaba.latitude - 0.000018))
            as QiblaBearingResult.Bearing
        assertEquals(180.0, north.degreesFromTrueNorth, 1e-8)
        assertEquals(0.0, south.degreesFromTrueNorth, 1e-8)
        assertEquals(north.distanceKm, south.distanceKm, 1e-9)
    }

    @Test
    fun `bearings are periodic across the antimeridian and undefined at the poles`() {
        val east = QiblaCalculator.calculate(GeoPoint(-15.0, 180.0))
        val west = QiblaCalculator.calculate(GeoPoint(-15.0, -180.0))
        assertEquals(
            (east as QiblaBearingResult.Bearing).degreesFromTrueNorth,
            (west as QiblaBearingResult.Bearing).degreesFromTrueNorth,
            1e-8,
        )
        assertNull(QiblaCalculator.calculate(GeoPoint(90.0, 0.0)))
        assertNull(QiblaCalculator.calculate(GeoPoint(-90.0, 0.0)))
    }

    @Test
    fun `invalid coordinates return null`() {
        assertNull(QiblaCalculator.calculate(GeoPoint(Double.NaN, 39.826206)))
        assertNull(QiblaCalculator.calculate(GeoPoint(21.422487, Double.NaN)))
        assertNull(QiblaCalculator.calculate(GeoPoint(Double.POSITIVE_INFINITY, 0.0)))
        assertNull(QiblaCalculator.calculate(GeoPoint(0.0, Double.NEGATIVE_INFINITY)))
        assertNull(QiblaCalculator.calculate(GeoPoint(90.1, 0.0)))
        assertNull(QiblaCalculator.calculate(GeoPoint(-90.1, 0.0)))
        assertNull(QiblaCalculator.calculate(GeoPoint(0.0, 180.1)))
        assertNull(QiblaCalculator.calculate(GeoPoint(0.0, -180.1)))
    }
}
