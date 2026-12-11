package com.islamnotify.location.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceNamePolicyTest {

    // Cairo (Tahrir) and points at known distances from it.
    private val cairoLat = 30.0444
    private val cairoLon = 31.2357
    private val cairo = StoredPlace("Cairo", "EG", cairoLat, cairoLon, "en")

    /** ~[km] kilometres north of Tahrir (1° of latitude ≈ 111.2 km). */
    private fun northOfCairo(km: Double) = cairoLat + km / 111.2

    @Test
    fun distance_matchesKnownValues() {
        // Cairo → Alexandria city centre is ~180 km as the crow flies.
        val d = PlaceNamePolicy.distanceMeters(cairoLat, cairoLon, 31.2001, 29.9187)
        assertTrue("was $d", d in 175_000.0..185_000.0)
        assertEquals(0.0, PlaceNamePolicy.distanceMeters(cairoLat, cairoLon, cairoLat, cairoLon), 0.001)
    }

    @Test
    fun reuse_whenNearbyAndSameLanguage() {
        assertTrue(PlaceNamePolicy.canReuseWithoutLookup(cairo, northOfCairo(0.5), cairoLon, "en"))
    }

    @Test
    fun reuse_languageTagComparisonIgnoresCase() {
        assertTrue(PlaceNamePolicy.canReuseWithoutLookup(cairo, cairoLat, cairoLon, "EN"))
    }

    @Test
    fun noReuse_whenLanguageChanged() {
        assertFalse(PlaceNamePolicy.canReuseWithoutLookup(cairo, cairoLat, cairoLon, "ar"))
    }

    @Test
    fun noReuse_whenMovedMoreThanReuseRadius() {
        assertFalse(PlaceNamePolicy.canReuseWithoutLookup(cairo, northOfCairo(2.0), cairoLon, "en"))
    }

    @Test
    fun noReuse_withoutNameOrCountryOrLanguage() {
        assertFalse(PlaceNamePolicy.canReuseWithoutLookup(null, cairoLat, cairoLon, "en"))
        assertFalse(PlaceNamePolicy.canReuseWithoutLookup(cairo.copy(name = null), cairoLat, cairoLon, "en"))
        assertFalse(PlaceNamePolicy.canReuseWithoutLookup(cairo.copy(countryCode = null), cairoLat, cairoLon, "en"))
        assertFalse(PlaceNamePolicy.canReuseWithoutLookup(cairo.copy(nameLanguageTag = null), cairoLat, cairoLon, "en"))
    }

    @Test
    fun found_replacesNameCountryAndAnchor() {
        val lat = northOfCairo(200.0)
        val place = PlaceNamePolicy.resolve(
            cairo, lat, cairoLon, "ar", PlaceLookup.Found("Tanta", "eg", "ar"), networkCountryCode = null
        )
        assertEquals(StoredPlace("Tanta", "EG", lat, cairoLon, "ar"), place)
    }

    @Test
    fun lookupFailed_sameArea_keepsNameAndItsAnchor() {
        val place = PlaceNamePolicy.resolve(
            cairo, northOfCairo(10.0), cairoLon, "en",
            PlaceLookup.Unavailable(PlaceLookup.Reason.ERROR), networkCountryCode = "SA"
        )
        // The name still belongs to where it was looked up, so the next fix retries the lookup.
        assertEquals(cairo, place)
    }

    @Test
    fun lookupFailed_farAway_dropsNameAndUsesNetworkCountry() {
        val place = PlaceNamePolicy.resolve(
            cairo, 21.4225, 39.8262, "ar", // Makkah
            PlaceLookup.Unavailable(PlaceLookup.Reason.TIMEOUT), networkCountryCode = "sa"
        )
        assertNull(place.name)
        assertNull(place.nameLatitude)
        // Kept so a later background lookup names the place in the user's language.
        assertEquals("ar", place.nameLanguageTag)
        assertEquals("SA", place.countryCode)
    }

    @Test
    fun lookupFailed_farAway_noNetworkCountry_keepsLastCountry() {
        val place = PlaceNamePolicy.resolve(
            cairo, 21.4225, 39.8262, "en",
            PlaceLookup.Unavailable(PlaceLookup.Reason.ERROR), networkCountryCode = null
        )
        assertNull(place.name)
        assertEquals("EG", place.countryCode)
    }

    @Test
    fun found_withoutName_sameArea_keepsOldNameTakesNewCountry() {
        val place = PlaceNamePolicy.resolve(
            cairo, northOfCairo(5.0), cairoLon, "en",
            PlaceLookup.Found(name = null, countryCode = "EG", languageTag = "en"), networkCountryCode = null
        )
        assertEquals("Cairo", place.name)
        assertEquals("EG", place.countryCode)
    }

    @Test
    fun found_withoutCountry_fallsBackToKnownCountry() {
        val place = PlaceNamePolicy.resolve(
            cairo, northOfCairo(3.0), cairoLon, "en",
            PlaceLookup.Found(name = "Shubra", countryCode = null, languageTag = "en"), networkCountryCode = null
        )
        assertEquals("Shubra", place.name)
        assertEquals("EG", place.countryCode)
    }

    @Test
    fun nothingStored_lookupFailed_usesNetworkCountry() {
        val place = PlaceNamePolicy.resolve(
            null, cairoLat, cairoLon, "en", PlaceLookup.Unavailable(PlaceLookup.Reason.NO_GEOCODER), "EG"
        )
        assertEquals(StoredPlace(null, "EG", null, null, "en"), place)
    }

    @Test
    fun immediate_nothingStored_usesNetworkCountryAndNullName() {
        val place = PlaceNamePolicy.immediate(null, cairoLat, cairoLon, "en", "eg")
        assertEquals(StoredPlace(null, "EG", null, null, "en"), place)
    }

    @Test
    fun immediate_sameArea_keepsNearbyNameAndAnchor() {
        val place = PlaceNamePolicy.immediate(cairo, northOfCairo(10.0), cairoLon, "en", "SA")
        assertEquals(cairo, place)
    }

    @Test
    fun immediate_farAway_dropsOldNameAndUsesNetworkOrLastCountry() {
        val withNetwork = PlaceNamePolicy.immediate(cairo, 21.4225, 39.8262, "ar", "sa")
        assertNull(withNetwork.name)
        assertEquals("SA", withNetwork.countryCode)
        assertEquals("ar", withNetwork.nameLanguageTag)

        val withoutNetwork = PlaceNamePolicy.immediate(cairo, 21.4225, 39.8262, "en", null)
        assertNull(withoutNetwork.name)
        assertEquals("EG", withoutNetwork.countryCode)
    }

    @Test
    fun normalizeCountryCode() {
        assertEquals("EG", PlaceNamePolicy.normalizeCountryCode(" eg "))
        assertNull(PlaceNamePolicy.normalizeCountryCode(""))
        assertNull(PlaceNamePolicy.normalizeCountryCode("EGY"))
        assertNull(PlaceNamePolicy.normalizeCountryCode("1A"))
        assertNull(PlaceNamePolicy.normalizeCountryCode(null))
    }

    @Test
    fun isValidCoordinate() {
        assertTrue(PlaceNamePolicy.isValidCoordinate(cairoLat, cairoLon))
        assertFalse(PlaceNamePolicy.isValidCoordinate(91.0, 0.0))
        assertFalse(PlaceNamePolicy.isValidCoordinate(0.0, -180.5))
        assertFalse(PlaceNamePolicy.isValidCoordinate(Double.NaN, 0.0))
    }
}
