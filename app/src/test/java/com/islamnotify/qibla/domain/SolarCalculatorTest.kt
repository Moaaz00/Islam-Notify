package com.islamnotify.qibla.domain

import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.SolarCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.ShadowGuidance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

class SolarCalculatorTest {

    private val cairo = GeoPoint(30.0444, 31.2357)
    private val london = GeoPoint(51.5074, -0.1278)
    private val mecca = GeoPoint(21.4225, 39.8262)

    private fun utc(iso: String): Long = Instant.parse(iso).toEpochMilli()

    @Test
    fun `Cairo summer solstice noon morning and afternoon match NOAA positions`() {
        val noon = SolarCalculator.computeSolarPosition(cairo, utc("2026-06-21T09:57:00Z"))
        assertEquals(180.3, noon.azimuthDegrees, 0.5)
        assertEquals(83.4, noon.elevationDegrees, 0.5)

        val morning = SolarCalculator.computeSolarPosition(cairo, utc("2026-06-21T05:00:00Z"))
        assertEquals(76.05, morning.azimuthDegrees, 0.5)
        assertEquals(24.55, morning.elevationDegrees, 0.5)

        val afternoon = SolarCalculator.computeSolarPosition(cairo, utc("2026-06-21T14:00:00Z"))
        assertEquals(278.5, afternoon.azimuthDegrees, 0.5)
        assertEquals(35.95, afternoon.elevationDegrees, 0.5)
    }

    @Test
    fun `Cairo winter solstice solar noon is low in the south`() {
        val noon = SolarCalculator.computeSolarPosition(cairo, utc("2026-12-21T09:53:00Z"))
        assertEquals(180.0, noon.azimuthDegrees, 0.5)
        assertEquals(36.5, noon.elevationDegrees, 0.5)
    }

    @Test
    fun `London autumn equinox noon and morning match NOAA positions`() {
        val noon = SolarCalculator.computeSolarPosition(london, utc("2026-09-22T11:53:00Z"))
        assertEquals(179.9, noon.azimuthDegrees, 0.5)
        assertEquals(38.7, noon.elevationDegrees, 0.5)

        val morning = SolarCalculator.computeSolarPosition(london, utc("2026-09-22T08:00:00Z"))
        assertEquals(115.6, morning.azimuthDegrees, 0.5)
        assertEquals(19.3, morning.elevationDegrees, 0.5)
    }

    @Test
    fun `night time returns SunBelowHorizon`() {
        val guidance = SolarCalculator.computeShadowGuidance(cairo, utc("2026-06-21T22:00:00Z"))
        assertEquals(ShadowGuidance.SunBelowHorizon, guidance)
    }

    @Test
    fun `high overhead sun above 80 degrees returns SunTooHighOverhead`() {
        val cairoSummerNoon = SolarCalculator.computeShadowGuidance(cairo, utc("2026-06-21T09:57:00Z"))
        assertTrue(cairoSummerNoon is ShadowGuidance.SunTooHighOverhead)
        assertTrue((cairoSummerNoon as ShadowGuidance.SunTooHighOverhead).elevationDegrees > 80.0)

        val meccaSummerNoon = SolarCalculator.computeShadowGuidance(mecca, utc("2026-06-21T09:22:00Z"))
        assertTrue(meccaSummerNoon is ShadowGuidance.SunTooHighOverhead)
        assertEquals(88.0, (meccaSummerNoon as ShadowGuidance.SunTooHighOverhead).elevationDegrees, 1.0)
    }

    @Test
    fun `usable shadow azimuth is strictly opposite sun azimuth`() {
        val samples = listOf(
            cairo to "2026-06-21T05:00:00Z",
            cairo to "2026-06-21T14:00:00Z",
            cairo to "2026-12-21T09:53:00Z",
            london to "2026-09-22T08:00:00Z",
            london to "2026-09-22T11:53:00Z",
            london to "2026-09-22T15:30:00Z",
        )
        for ((point, timestamp) in samples) {
            val guidance = SolarCalculator.computeShadowGuidance(point, utc(timestamp))
            assertTrue("Expected Usable for $point at $timestamp, got $guidance", guidance is ShadowGuidance.Usable)
            val usable = guidance as ShadowGuidance.Usable
            val expectedShadow = AngleMath.normalizeDegrees(usable.sunAzimuthDegrees + 180.0)
            assertEquals(expectedShadow, usable.shadowAzimuthDegrees, 1e-9)
            assertEquals(180.0, abs(AngleMath.shortestAngleDelta(usable.sunAzimuthDegrees, usable.shadowAzimuthDegrees)), 1e-9)
            assertTrue(usable.sunElevationDegrees > 0.0 && usable.sunElevationDegrees <= 80.0)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid coordinates throw IllegalArgumentException`() {
        SolarCalculator.computeSolarPosition(GeoPoint(95.0, 0.0), utc("2026-06-21T12:00:00Z"))
    }
}
