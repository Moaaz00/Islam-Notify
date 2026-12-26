package com.islamnotify.qibla.data.map

import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaMapConfigAndStyleTest {

    @Test
    fun `map config uses OpenFreeMap vector defaults and cache cap`() {
        assertEquals(
            "https://tiles.openfreemap.org/styles/liberty",
            QiblaMapConfig.OPENFREEMAP_LIBERTY_STYLE_URL,
        )
        assertEquals(50L * 1024L * 1024L, QiblaMapConfig.AMBIENT_CACHE_SIZE_BYTES)
        assertEquals(17.5, QiblaMapConfig.DEFAULT_ZOOM, 0.0)
    }

    @Test
    fun `required attribution returns OpenFreeMap attribution only`() {
        val attribution = QiblaMapConfig.requiredAttributionFor()
        assertEquals(QiblaMapConfig.OPENFREEMAP_ATTRIBUTION, attribution)
        assertTrue(attribution.contains("OpenFreeMap"))
        assertTrue(attribution.contains("OpenStreetMap"))
    }

    @Test
    fun `buildUserAgent sanitizes whitespace handles blank version and uses contact email`() {
        assertEquals(
            "IslamNotify/unknown (Android; QiblaMap; noor.3la.noorcontact@gmail.com)",
            QiblaMapConfig.DEFAULT_USER_AGENT,
        )
        assertEquals(
            "IslamNotify/3.0.2 (Android; QiblaMap; noor.3la.noorcontact@gmail.com)",
            QiblaMapConfig.buildUserAgent("3.0.2"),
        )
        assertEquals(
            "IslamNotify/3.0.2beta (Android; QiblaMap; noor.3la.noorcontact@gmail.com)",
            QiblaMapConfig.buildUserAgent(" 3.0.2 beta \n"),
        )
        assertEquals(
            "IslamNotify/unknown (Android; QiblaMap; noor.3la.noorcontact@gmail.com)",
            QiblaMapConfig.buildUserAgent("   "),
        )
        assertEquals(
            "IslamNotify/unknown (Android; QiblaMap; noor.3la.noorcontact@gmail.com)",
            QiblaMapConfig.buildUserAgent(null),
        )
    }

    @Test
    fun `computeGeographicCircleRing stays continuous across the antimeridian`() {
        val fiji = GeoPoint(-17.8, 179.99)
        val radiusMeters = 10_000.0
        val ring = QiblaMapStyleHelper.computeGeographicCircleRing(fiji, radiusMeters, segments = 64)

        assertEquals(65, ring.size)
        assertEquals(ring.first().latitude, ring.last().latitude, 1e-9)
        assertEquals(ring.first().longitude, ring.last().longitude, 1e-9)
        assertTrue("Expected vertices extending east past +180°", ring.any { it.longitude > 180.0 })
        assertTrue("Expected vertices staying west of +180°", ring.any { it.longitude < 180.0 })

        for (i in 1 until ring.size) {
            val lonStep = abs(ring[i].longitude - ring[i - 1].longitude)
            assertTrue(
                "Unexpected longitude discontinuity of $lonStep° at index $i",
                lonStep < 1.0,
            )
        }
        ring.forEach { pt ->
            assertTrue(pt.latitude.isFinite() && pt.longitude.isFinite())
            val distMeters = AngleMath.haversineDistanceKm(fiji, pt) * 1000.0
            assertTrue(
                "Expected ~$radiusMeters m, got $distMeters m",
                abs(distMeters - radiusMeters) < 25.0,
            )
        }

        val westOfDateLine = GeoPoint(-17.8, -179.99)
        val westRing = QiblaMapStyleHelper.computeGeographicCircleRing(westOfDateLine, radiusMeters, segments = 64)
        assertEquals(65, westRing.size)
        assertTrue("Expected vertices extending west past -180°", westRing.any { it.longitude < -180.0 })
        for (i in 1 until westRing.size) {
            assertTrue(abs(westRing[i].longitude - westRing[i - 1].longitude) < 1.0)
        }
    }

    @Test
    fun `isArabicLocale detects arabic regardless of region`() {
        assertTrue(QiblaMapStyleHelper.isArabicLocale(Locale.forLanguageTag("ar")))
        assertTrue(QiblaMapStyleHelper.isArabicLocale(Locale.forLanguageTag("ar-EG")))
        assertFalse(QiblaMapStyleHelper.isArabicLocale(Locale.ENGLISH))
        assertFalse(QiblaMapStyleHelper.isArabicLocale(Locale.FRENCH))
    }

    @Test
    fun `shouldOverrideSymbolLayer skips arrows shields and ref expressions`() {
        assertFalse(
            QiblaMapStyleHelper.shouldOverrideSymbolLayer(
                layerId = "road_one_way_arrow",
                hasTextField = false,
                expressionString = null,
            ),
        )
        assertFalse(
            QiblaMapStyleHelper.shouldOverrideSymbolLayer(
                layerId = "highway-shield-non-us",
                hasTextField = true,
                expressionString = "[\"to-string\", [\"get\", \"ref\"]]",
            ),
        )
        assertFalse(
            QiblaMapStyleHelper.shouldOverrideSymbolLayer(
                layerId = "route_number_layer",
                hasTextField = true,
                expressionString = "[\"to-string\", [\"get\", \"ref\"]]",
            ),
        )
        assertTrue(
            QiblaMapStyleHelper.shouldOverrideSymbolLayer(
                layerId = "highway-name-major",
                hasTextField = true,
                expressionString = "[\"coalesce\", [\"get\", \"name_en\"], [\"get\", \"name\"]]",
            ),
        )
        assertTrue(
            QiblaMapStyleHelper.shouldOverrideSymbolLayer(
                layerId = "label_city",
                hasTextField = true,
                expressionString = null,
            ),
        )
    }
}
