package com.islamnotify.qibla.data.location

import com.islamnotify.qibla.data.map.QiblaMapStyleHelper
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationProvenance
import kotlin.math.abs
import org.junit.Assert.assertEquals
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
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(0.0, 0.0), 0.0).isEmpty())
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(0.0, 0.0), -10.0).isEmpty())
        assertTrue(QiblaMapStyleHelper.computeGeographicCircleRing(GeoPoint(0.0, 0.0), Double.NaN).isEmpty())
    }
}
