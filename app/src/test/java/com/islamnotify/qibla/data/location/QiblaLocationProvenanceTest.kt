package com.islamnotify.qibla.data.location

import com.islamnotify.qibla.data.map.QiblaMapStyleHelper
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationProvenance
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaLocationProvenanceTest {

    @Test
    fun `selectPreferredCandidateFix prefers fresh live fix when cached is stale by 15s or more`() {
        val cached = CandidateFix(
            accuracyMeters = 18f,
            timestampMillis = 100_000L,
            provenance = LocationProvenance.CACHED,
        )
        val fresh = CandidateFix(
            accuracyMeters = 28f,
            timestampMillis = 120_000L,
            provenance = LocationProvenance.LIVE,
        )
        val picked = selectPreferredCandidateFix(cached = cached, fresh = fresh)
        assertNotNull(picked)
        assertEquals(LocationProvenance.LIVE, picked?.provenance)
    }

    @Test
    fun `selectPreferredCandidateFix prefers better accuracy when both fixes are close in age`() {
        val cached = CandidateFix(
            accuracyMeters = 12f,
            timestampMillis = 100_000L,
            provenance = LocationProvenance.CACHED,
        )
        val fresh = CandidateFix(
            accuracyMeters = 40f,
            timestampMillis = 105_000L,
            provenance = LocationProvenance.LIVE,
        )
        val picked = selectPreferredCandidateFix(cached = cached, fresh = fresh)
        assertEquals(LocationProvenance.CACHED, picked?.provenance)
    }

    @Test
    fun `selectPreferredCandidateFix handles null accuracy and missing candidates`() {
        val cachedOnly = CandidateFix(null, 1_000L, LocationProvenance.CACHED)
        assertEquals(cachedOnly, selectPreferredCandidateFix(cachedOnly, null))
        assertNull(selectPreferredCandidateFix(null, null))

        val freshWithAccuracy = CandidateFix(22f, 2_000L, LocationProvenance.LIVE)
        assertEquals(freshWithAccuracy, selectPreferredCandidateFix(cachedOnly, freshWithAccuracy))
    }

    @Test
    fun `computeGeographicCircleRing samples true meter radius independent of zoom`() {
        val cairo = GeoPoint(30.0444, 31.2357)
        val radiusMeters = 120.0
        val ring = QiblaMapStyleHelper.computeGeographicCircleRing(cairo, radiusMeters, segments = 64)

        assertEquals(65, ring.size)
        assertEquals(ring.first().latitude, ring.last().latitude, 1e-9)
        assertEquals(ring.first().longitude, ring.last().longitude, 1e-9)

        ring.forEach { pt ->
            assertTrue(pt.isValid())
            val distMeters = AngleMath.haversineDistanceKm(cairo, pt) * 1000.0
            assertTrue(
                "Expected ~$radiusMeters m, got $distMeters m",
                abs(distMeters - radiusMeters) < 1.5,
            )
        }
    }

    @Test
    fun `computeGeographicCircleRing rejects invalid center or non-positive radius`() {
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(95.0, 0.0), 50.0).isEmpty())
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(0.0, 0.0), 50.0).isEmpty())
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(1.0, 1.0), 0.0).isEmpty())
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(1.0, 1.0), -10.0).isEmpty())
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(1.0, 1.0), Double.NaN).isEmpty())
    }

    @Test
    fun `isUsableDeviceCoordinate rejects Null Island and invalid points`() {
        assertFalse(isUsableDeviceCoordinate(GeoPoint(0.0, 0.0)))
        assertFalse(isUsableDeviceCoordinate(GeoPoint(0.0000001, -0.0000001)))
        assertFalse(isUsableDeviceCoordinate(GeoPoint(Double.NaN, 31.0)))
        assertTrue(isUsableDeviceCoordinate(GeoPoint(30.0444, 31.2357)))
    }

    @Test
    fun `indoor fallback stays strict near Kaaba and relaxes to 24h outside`() {
        val cairo = GeoPoint(30.0444, 31.2357)
        val nearKaaba = QiblaCalculator.KAABA
        val now = 100_000_000L

        assertEquals(NEAR_KAABA_MAX_AGE_MS, maxAgeMillisFor(nearKaaba, allowIndoorFallback = true))
        assertEquals(INDOOR_FALLBACK_MAX_AGE_MS, maxAgeMillisFor(cairo, allowIndoorFallback = true))
        assertEquals(LAST_LOCATION_MAX_AGE_MS, maxAgeMillisFor(cairo, allowIndoorFallback = false))

        assertTrue(isSavedTimestampUsable(now - 60_000L * 60L * 12L, now, cairo))
        assertFalse(isSavedTimestampUsable(now - 60_000L * 60L * 25L, now, cairo))
        assertFalse(isSavedTimestampUsable(now - 30_000L, now, nearKaaba))
        assertTrue(isSavedTimestampUsable(now - 5_000L, now, nearKaaba))

        // Small negative clock skew tolerated; extreme future skew rejected.
        assertTrue(isSavedTimestampUsable(now + 4L * 60_000L, now, cairo))
        assertFalse(isSavedTimestampUsable(now + 10L * 60_000L, now, cairo))

        assertEquals(LocationProvenance.CACHED, selectFallbackProvenance(LAST_LOCATION_MAX_AGE_MS))
        assertEquals(LocationProvenance.SAVED, selectFallbackProvenance(LAST_LOCATION_MAX_AGE_MS + 1L))
    }

    @Test
    fun `resolveMatchedLabel filters mismatched language tags and preserves legacy null tags`() {
        assertEquals("Cairo", resolveMatchedLabel("Cairo", "en-US", "en"))
        assertEquals("القاهرة", resolveMatchedLabel("القاهرة", "ar-EG", "ar"))
        assertNull(resolveMatchedLabel("القاهرة", "ar", "en"))
        assertNull(resolveMatchedLabel("Cairo", "en", "ar"))
        assertEquals("Cairo", resolveMatchedLabel("Cairo", null, "ar"))
        assertNull(resolveMatchedLabel("   ", "en", "en"))
    }
}
