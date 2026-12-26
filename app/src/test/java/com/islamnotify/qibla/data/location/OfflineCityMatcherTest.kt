package com.islamnotify.qibla.data.location

import com.islamnotify.qibla.domain.model.GeoPoint
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCityMatcherTest {

    private fun loadBundledCities(): List<OfflineCity> {
        val candidates = listOf(
            File("src/main/assets/qibla_cities.json"),
            File("app/src/main/assets/qibla_cities.json"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate qibla_cities.json from ${File(".").absolutePath}")
        val cities = OfflineCityMatcher.parseCitiesJson(file.readText())
        assertTrue("Bundled city list should not be empty", cities.isNotEmpty())
        return cities
    }

    @Test
    fun `bundled list contains Egypt, Cairo, Mecca, London, and New York with valid coordinates`() {
        val cities = loadBundledCities()
        val names = cities.map { it.name }.toSet()
        val countries = cities.map { it.country }.toSet()

        assertTrue("Egypt must be present", countries.contains("Egypt"))
        assertTrue("Cairo must be present", names.contains("Cairo"))
        assertTrue("Mecca must be present", names.contains("Mecca"))
        assertTrue("London must be present", names.contains("London"))
        assertTrue("New York must be present", names.contains("New York"))
        assertTrue(cities.count { it.country == "Egypt" } >= 15)
        assertTrue(cities.all { it.nameAr.isNotBlank() && it.countryAr.isNotBlank() })
    }

    @Test
    fun `english exact match ranks first and marks offline fallback`() {
        val cities = loadBundledCities()
        val results = OfflineCityMatcher.match(cities, "Cairo")

        assertTrue(results.isNotEmpty())
        assertEquals("Cairo", results.first().name)
        assertEquals("Egypt", results.first().region)
        assertTrue(results.first().isOfflineFallback)
        assertEquals(30.0444, results.first().point.latitude, 0.01)
    }

    @Test
    fun `arabic query matches both exact and variant spellings`() {
        val cities = loadBundledCities()

        val cairoAr = OfflineCityMatcher.match(cities, "القاهرة")
        assertTrue(cairoAr.isNotEmpty())
        assertEquals("القاهرة", cairoAr.first().name)
        assertEquals("مصر", cairoAr.first().region)

        // Normalized hamza + taa marbuta variant
        val alexAr = OfflineCityMatcher.match(cities, "الاسكندريه")
        assertTrue(alexAr.isNotEmpty())
        assertEquals("الإسكندرية", alexAr.first().name)

        // Mecca without full title
        val meccaAr = OfflineCityMatcher.match(cities, "مكه")
        assertTrue(meccaAr.isNotEmpty())
        assertEquals("مكة المكرمة", meccaAr.first().name)
    }

    @Test
    fun `partial and case insensitive matching returns top matches capped at limit`() {
        val cities = loadBundledCities()

        val alexResults = OfflineCityMatcher.match(cities, "aLeX")
        assertTrue(alexResults.any { it.name == "Alexandria" })

        val egyptResults = OfflineCityMatcher.match(cities, "egypt", limit = 5)
        assertEquals(5, egyptResults.size)
        assertTrue(egyptResults.all { it.region == "Egypt" && it.isOfflineFallback })
    }

    @Test
    fun `unknown or blank query returns empty list`() {
        val cities = loadBundledCities()
        assertTrue(OfflineCityMatcher.match(cities, "zzzznonexistentcity999").isEmpty())
        assertTrue(OfflineCityMatcher.match(cities, "   ").isEmpty())
        assertTrue(OfflineCityMatcher.match(cities, "").isEmpty())
    }

    @Test
    fun `findNearestCity resolves English and Arabic city names and returns null in remote ocean`() {
        val cities = loadBundledCities()
        val nearCairo = GeoPoint(30.06, 31.25)
        val nearMecca = GeoPoint(21.43, 39.83)
        val midPacific = GeoPoint(0.0, -150.0)

        assertEquals("Cairo", OfflineCityMatcher.findNearestCity(cities, nearCairo, preferArabic = false))
        assertEquals("القاهرة", OfflineCityMatcher.findNearestCity(cities, nearCairo, preferArabic = true))
        assertEquals("مكة المكرمة", OfflineCityMatcher.findNearestCity(cities, nearMecca, preferArabic = true))
        assertNull(OfflineCityMatcher.findNearestCity(cities, midPacific, preferArabic = false))
        assertNull(OfflineCityMatcher.findNearestCity(cities, GeoPoint(Double.NaN, 31.0)))
    }

    @Test
    fun `normalize strips punctuation so sanaa and hyphenated queries match`() {
        val cities = loadBundledCities()

        val sanaa = OfflineCityMatcher.match(cities, "sanaa")
        assertTrue("Expected Sana'a to match 'sanaa'", sanaa.isNotEmpty())
        assertEquals("Sana'a", sanaa.first().name)

        val alMadinah = OfflineCityMatcher.match(cities, "al-madinah")
        assertTrue("Expected Medina to match 'al-madinah'", alMadinah.isNotEmpty())
        assertEquals("Medina", alMadinah.first().name)

        assertEquals("sanaa", OfflineCityMatcher.normalize("Sana'a"))
        assertEquals("al madinah", OfflineCityMatcher.normalize("Al-Madinah"))
    }

    @Test
    fun `common city and country aliases resolve accurately`() {
        val cities = loadBundledCities()

        assertEquals("Mecca", OfflineCityMatcher.match(cities, "makkah").firstOrNull()?.name)
        assertEquals("Medina", OfflineCityMatcher.match(cities, "madinah").firstOrNull()?.name)
        assertEquals("Medina", OfflineCityMatcher.match(cities, "medinah").firstOrNull()?.name)
        assertEquals("Jerusalem", OfflineCityMatcher.match(cities, "al quds").firstOrNull()?.name)
        assertEquals("Jerusalem", OfflineCityMatcher.match(cities, "quds").firstOrNull()?.name)

        val usa = OfflineCityMatcher.match(cities, "usa", limit = 5)
        assertTrue(usa.isNotEmpty() && usa.all { it.region == "United States" })

        val us = OfflineCityMatcher.match(cities, "us", limit = 5)
        assertTrue(us.isNotEmpty() && us.all { it.region == "United States" })

        val uk = OfflineCityMatcher.match(cities, "uk", limit = 5)
        assertTrue(uk.isNotEmpty() && uk.all { it.region == "United Kingdom" })

        val ksa = OfflineCityMatcher.match(cities, "ksa", limit = 5)
        assertTrue(ksa.isNotEmpty() && ksa.all { it.region == "Saudi Arabia" })

        val uae = OfflineCityMatcher.match(cities, "uae", limit = 5)
        assertTrue(uae.isNotEmpty() && uae.all { it.region == "UAE" })

        val emirates = OfflineCityMatcher.match(cities, "United Arab Emirates", limit = 5)
        assertTrue(emirates.isNotEmpty() && emirates.all { it.region == "UAE" })
    }
}
