package com.islamnotify.qibla.data.location

import java.io.File
import org.junit.Assert.assertEquals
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
}
