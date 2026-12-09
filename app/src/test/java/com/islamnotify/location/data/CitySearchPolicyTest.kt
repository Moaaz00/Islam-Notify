package com.islamnotify.location.data

import com.islamnotify.location.domain.model.CityCandidate
import com.islamnotify.location.domain.model.NamedPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CitySearchPolicyTest {

    private fun address(
        locality: String? = "Alexandria",
        adminArea: String? = "Alexandria Governorate",
        countryCode: String? = "EG",
        countryName: String? = "Egypt",
        latitude: Double? = 31.2001,
        longitude: Double? = 29.9187
    ) = AddressFields(locality, adminArea, countryCode, countryName, latitude, longitude)

    private fun cities(vararg addresses: AddressFields) = CitySearchPolicy.toCities(addresses.toList(), "en")

    @Test
    fun `an address with a locality becomes a city`() {
        assertEquals(
            listOf(
                CityCandidate(
                    name = "Alexandria",
                    adminArea = "Alexandria Governorate",
                    countryCode = "EG",
                    countryName = "Egypt",
                    latitude = 31.2001,
                    longitude = 29.9187,
                    languageTag = "en"
                )
            ),
            cities(address())
        )
    }

    @Test
    fun `addresses without a locality are dropped`() {
        assertEquals(emptyList<CityCandidate>(), cities(address(locality = null), address(locality = "  ")))
    }

    @Test
    fun `names are trimmed and blank fields become null`() {
        val city = cities(address(locality = " Giza ", adminArea = " ", countryName = "")).single()
        assertEquals("Giza", city.name)
        assertNull(city.adminArea)
        assertNull(city.countryName)
    }

    @Test
    fun `addresses without a valid position are dropped`() {
        assertEquals(
            emptyList<CityCandidate>(),
            cities(
                address(latitude = null),
                address(longitude = null),
                address(latitude = 91.0),
                address(longitude = -180.5),
                address(latitude = Double.NaN)
            )
        )
    }

    @Test
    fun `the same city, region and country is shown once, first one kept`() {
        val result = cities(
            address(latitude = 31.2),
            address(locality = "ALEXANDRIA", adminArea = "alexandria governorate", countryCode = "eg", latitude = 31.3)
        )
        assertEquals(1, result.size)
        assertEquals(31.2, result.single().latitude, 0.0)
    }

    @Test
    fun `same-named cities in other regions or countries are all kept, in order`() {
        val result = cities(
            address(),
            address(adminArea = "Virginia", countryCode = "US", countryName = "United States"),
            address(adminArea = "Scotland", countryCode = "GB", countryName = "United Kingdom"),
            address(adminArea = "Teleorman", countryCode = "RO", countryName = "Romania")
        )
        assertEquals(listOf("EG", "US", "GB", "RO"), result.map { it.countryCode })
    }

    @Test
    fun `without a country code the country name tells cities apart`() {
        val result = cities(
            address(countryCode = null, countryName = "Egypt"),
            address(countryCode = null, countryName = "egypt"),
            address(countryCode = null, countryName = "Romania")
        )
        assertEquals(listOf("Egypt", "Romania"), result.map { it.countryName })
    }

    @Test
    fun `country codes are normalized and invalid ones dropped`() {
        assertEquals("EG", cities(address(countryCode = " eg ")).single().countryCode)
        assertNull(cities(address(countryCode = "EGY")).single().countryCode)
    }

    @Test
    fun `a picked city is saved with its name, country, position and language`() {
        val city = cities(address()).single()
        assertEquals(NamedPlace("Alexandria", "EG", 31.2001, 29.9187, "en"), city.toNamedPlace())
    }

    @Test
    fun `search starts from the second letter, ignoring spaces`() {
        assertNull(CitySearchPolicy.searchableQuery(""))
        assertNull(CitySearchPolicy.searchableQuery("A"))
        assertNull(CitySearchPolicy.searchableQuery("  A  "))
        assertNull(CitySearchPolicy.searchableQuery("ا"))
        assertEquals("Al", CitySearchPolicy.searchableQuery(" Al "))
        assertEquals("الإ", CitySearchPolicy.searchableQuery("الإ"))
    }

    @Test
    fun `the line under a result shows region and country`() {
        assertEquals(
            listOf("Virginia", "United States"),
            CitySearchPolicy.areaParts("Alexandria", "Virginia", "United States")
        )
    }

    @Test
    fun `the line under a result leaves out blanks, repeats of the name and duplicates`() {
        assertEquals(listOf("Singapore"), CitySearchPolicy.areaParts("Kallang", " ", "Singapore"))
        assertEquals(emptyList<String>(), CitySearchPolicy.areaParts("Singapore", "singapore", " Singapore "))
        assertEquals(listOf("Kuwait"), CitySearchPolicy.areaParts("Kuwait City", "Kuwait", "kuwait"))
        assertEquals(emptyList<String>(), CitySearchPolicy.areaParts("Giza", null, null))
    }
}
