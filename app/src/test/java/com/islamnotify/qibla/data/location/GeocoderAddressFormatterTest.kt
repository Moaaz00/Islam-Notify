package com.islamnotify.qibla.data.location

import com.islamnotify.qibla.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeocoderAddressFormatterTest {

    private val cairo = GeoPoint(30.0444, 31.2357)
    private val maadiCairo = GeoPoint(29.9602, 31.2569)
    private val dammam = GeoPoint(26.4207, 50.0888)
    private val riyadh = GeoPoint(24.7136, 46.6753)

    @Test
    fun `isPlusCodeToken detects short and full Google Plus Codes without false positives`() {
        assertTrue(GeocoderAddressFormatter.isPlusCodeToken("C4W2+7RQ"))
        assertTrue(GeocoderAddressFormatter.isPlusCodeToken("4MX2+JJV"))
        assertTrue(GeocoderAddressFormatter.isPlusCodeToken("2G98+X2"))
        assertTrue(GeocoderAddressFormatter.isPlusCodeToken("8G2Q4MX2+JJV"))
        assertTrue(GeocoderAddressFormatter.isPlusCodeToken("8G2Q0000+"))

        assertFalse(GeocoderAddressFormatter.isPlusCodeToken("مسجد آل حسن"))
        assertFalse(GeocoderAddressFormatter.isPlusCodeToken("Al-Tahrir Sq"))
        assertFalse(GeocoderAddressFormatter.isPlusCodeToken("شارع 9"))
        assertFalse(GeocoderAddressFormatter.isPlusCodeToken("A+B"))
        assertFalse(GeocoderAddressFormatter.isPlusCodeToken(""))
    }

    @Test
    fun `formatSearchResult strips Plus Code featureName and falls back to district or street with Arabic comma`() {
        val dammamWithDistrict = GeocoderAddressFields(
            latitude = dammam.latitude,
            longitude = dammam.longitude,
            featureName = "C4W2+7RQ",
            locality = "الدمام",
            adminArea = "المنطقة الشرقية",
            countryName = "السعودية",
            postalCode = "32271",
            addressLine0 = "C4W2+7RQ، حي الفيصلية، الدمام 32271، السعودية",
        )
        val formattedDammam = GeocoderAddressFormatter.formatSearchResult(
            fields = dammamWithDistrict,
            preferArabic = true,
        )
        assertNotNull(formattedDammam)
        assertEquals("حي الفيصلية", formattedDammam!!.name)
        assertEquals("الدمام، المنطقة الشرقية، السعودية", formattedDammam.region)

        val cairoNoStreet = GeocoderAddressFields(
            latitude = maadiCairo.latitude,
            longitude = maadiCairo.longitude,
            featureName = "4MX2+JJV",
            adminArea = "محافظة القاهرة",
            countryName = "مصر",
            addressLine0 = "4MX2+JJV، محافظة القاهرة ٤٢١١١١١، مصر",
        )
        val formattedCairo = GeocoderAddressFormatter.formatSearchResult(
            fields = cairoNoStreet,
            preferArabic = true,
        )
        assertNotNull(formattedCairo)
        assertEquals("محافظة القاهرة", formattedCairo!!.name)
        assertEquals("مصر", formattedCairo.region)
    }

    @Test
    fun `formatSearchResult prefers thoroughfare over generic admin area and skips unnamed road`() {
        val withStreet = GeocoderAddressFields(
            latitude = cairo.latitude,
            longitude = cairo.longitude,
            featureName = "12-14",
            thoroughfare = "شارع التحرير",
            locality = "القاهرة",
            countryName = "مصر",
        )
        val formatted = GeocoderAddressFormatter.formatSearchResult(withStreet, preferArabic = true)
        assertEquals("شارع التحرير", formatted?.name)
        assertEquals("القاهرة، مصر", formatted?.region)

        val unnamedRoad = GeocoderAddressFields(
            latitude = cairo.latitude,
            longitude = cairo.longitude,
            featureName = "Unnamed Road",
            thoroughfare = "طريق بدون اسم",
            subLocality = "المعادي",
            adminArea = "محافظة القاهرة",
            countryName = "مصر",
        )
        val formattedFallback = GeocoderAddressFormatter.formatSearchResult(unnamedRoad, preferArabic = true)
        assertEquals("المعادي", formattedFallback?.name)
        assertEquals("محافظة القاهرة، مصر", formattedFallback?.region)
    }

    @Test
    fun `cleanField strips leading Plus Code and trailing postal codes including Persian digits while preserving street numbers`() {
        assertEquals("الدمام", GeocoderAddressFormatter.cleanField("C4W2+7RQ الدمام"))
        assertEquals("المعادي", GeocoderAddressFormatter.cleanField("المعادي 11728"))
        assertEquals("تهران", GeocoderAddressFormatter.cleanField("تهران ۱۴۱۷۹"))
        assertEquals("تهران", GeocoderAddressFormatter.cleanField("تهران ۱۴۱۷۹-۱۲۳۴"))
        assertEquals("شارع 9", GeocoderAddressFormatter.cleanField("شارع 9"))
        assertNull(GeocoderAddressFormatter.cleanField("١٢٣٤٥"))
        assertNull(GeocoderAddressFormatter.cleanField("۱۴۱۷۹"))
        assertNull(GeocoderAddressFormatter.cleanField("32271", postalCode = "32271"))
    }

    @Test
    fun `extractCityName ignores Plus Codes and numeric postal codes`() {
        val weirdAddress = GeocoderAddressFields(
            latitude = cairo.latitude,
            longitude = cairo.longitude,
            locality = "4MX2+JJV",
            subAdminArea = "11511",
            adminArea = "القاهرة",
            countryName = "مصر",
        )
        assertEquals("القاهرة", GeocoderAddressFormatter.extractCityName(weirdAddress))
    }

    @Test
    fun `mergeAndRankSearchResults ranks nearby Cairo match ahead of distant Dammam and deduplicates`() {
        val dammamResult = QiblaSearchResult(
            name = "حي الفيصلية",
            region = "الدمام، المنطقة الشرقية، السعودية",
            point = dammam,
            isOfflineFallback = false,
        )
        val cairoResult = QiblaSearchResult(
            name = "المعادي",
            region = "محافظة القاهرة، مصر",
            point = maadiCairo,
            isOfflineFallback = false,
        )
        val cairoLocalDuplicate = QiblaSearchResult(
            name = "المعادي",
            region = null,
            point = GeoPoint(maadiCairo.latitude + 0.0002, maadiCairo.longitude + 0.0002),
            isOfflineFallback = false,
        )

        val ranked = GeocoderAddressFormatter.mergeAndRankSearchResults(
            query = "مسجد آل حسن",
            globalResults = listOf(dammamResult, cairoResult),
            localResults = listOf(cairoLocalDuplicate),
            biasPoint = cairo,
            maxResults = 5,
        )

        assertEquals(2, ranked.size)
        assertEquals("المعادي", ranked[0].name)
        assertEquals("محافظة القاهرة، مصر", ranked[0].region)
        assertEquals("حي الفيصلية", ranked[1].name)
    }

    @Test
    fun `mergeAndRankSearchResults keeps exact city match ahead of nearby street containing city name`() {
        val riyadhCity = QiblaSearchResult(
            name = "الرياض",
            region = "السعودية",
            point = riyadh,
            isOfflineFallback = false,
        )
        val riyadhStreetInCairo = QiblaSearchResult(
            name = "شارع الرياض",
            region = "محافظة القاهرة، مصر",
            point = maadiCairo,
            isOfflineFallback = false,
        )

        val ranked = GeocoderAddressFormatter.mergeAndRankSearchResults(
            query = "الرياض",
            globalResults = listOf(riyadhCity),
            localResults = listOf(riyadhStreetInCairo),
            biasPoint = cairo,
            maxResults = 5,
        )

        assertEquals(2, ranked.size)
        assertEquals("الرياض", ranked[0].name)
        assertEquals("شارع الرياض", ranked[1].name)
    }

    @Test
    fun `computeSearchBoundingBox clamps valid coordinates and skips antimeridian overflow safely`() {
        val box = GeocoderAddressFormatter.computeSearchBoundingBox(cairo)
        assertNotNull(box)
        assertTrue(box!!.lowerLeftLat < cairo.latitude && box.upperRightLat > cairo.latitude)
        assertTrue(box.lowerLeftLon < cairo.longitude && box.upperRightLon > cairo.longitude)

        // Near antimeridian (179.8 E): returns null safely instead of throwing IllegalArgumentException
        assertNull(GeocoderAddressFormatter.computeSearchBoundingBox(GeoPoint(0.0, 179.8)))
        assertNull(GeocoderAddressFormatter.computeSearchBoundingBox(null))
        assertNull(GeocoderAddressFormatter.computeSearchBoundingBox(GeoPoint(Double.NaN, 31.0)))
    }
}
