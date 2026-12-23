package com.islamnotify.qibla.data.map

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaMapConfigAndStyleTest {

    @Test
    fun `esri tile url uses arcgis z y x order and attribution is present`() {
        assertTrue(QiblaMapConfig.ESRI_WORLD_IMAGERY_TILE_URL.contains("/tile/{z}/{y}/{x}"))
        assertTrue(QiblaMapConfig.ESRI_ATTRIBUTION.contains("Esri"))
        assertEquals(50L * 1024L * 1024L, QiblaMapConfig.AMBIENT_CACHE_SIZE_BYTES)
        assertEquals(17.5, QiblaMapConfig.DEFAULT_ZOOM, 0.0)
    }

    @Test
    fun `required attribution includes esri only for satellite mode`() {
        val street = QiblaMapConfig.requiredAttributionFor(MapLayerStyle.STREET_VECTOR)
        val satellite = QiblaMapConfig.requiredAttributionFor(MapLayerStyle.SATELLITE_ONLINE_ONLY)
        assertFalse(street.contains("Esri"))
        assertTrue(street.contains("OpenFreeMap"))
        assertTrue(satellite.contains("Esri"))
        assertTrue(satellite.contains("OpenFreeMap"))
    }

    @Test
    fun `buildUserAgent sanitizes whitespace and handles blank version`() {
        assertEquals(
            "IslamNotify/3.0.2 (Android; QiblaMap; +https://islamnotify.app)",
            QiblaMapConfig.buildUserAgent("3.0.2"),
        )
        assertEquals(
            "IslamNotify/3.0.2beta (Android; QiblaMap; +https://islamnotify.app)",
            QiblaMapConfig.buildUserAgent(" 3.0.2 beta \n"),
        )
        assertEquals(
            "IslamNotify/unknown (Android; QiblaMap; +https://islamnotify.app)",
            QiblaMapConfig.buildUserAgent("   "),
        )
        assertEquals(
            "IslamNotify/unknown (Android; QiblaMap; +https://islamnotify.app)",
            QiblaMapConfig.buildUserAgent(null),
        )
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
