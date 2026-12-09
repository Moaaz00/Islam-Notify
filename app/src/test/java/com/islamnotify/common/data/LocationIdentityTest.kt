package com.islamnotify.common.data

import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.SavedLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationIdentityTest {

    private fun auto(lat: Double, lon: Double) = LocationIdentity(LocationMode.AUTOMATIC, lat, lon)
    private fun city(lat: Double, lon: Double) = LocationIdentity(LocationMode.CHOSEN_CITY, lat, lon)

    private val cairo = auto(30.0444, 31.2357)

    @Test
    fun firstPlace_restarts() {
        assertTrue(LocationIdentity.needsRestart(null, cairo))
        assertTrue(LocationIdentity.needsRestart(null, city(31.2001, 29.9187)))
    }

    @Test
    fun noPlace_restartsNothing() {
        assertFalse(LocationIdentity.needsRestart(null, null))
        assertFalse(LocationIdentity.needsRestart(cairo, null))
    }

    /** A fix a few metres away (it changes the 4-decimal fingerprint) restarts nothing. */
    @Test
    fun automatic_smallMoves_restartNothing() {
        assertFalse(LocationIdentity.needsRestart(cairo, cairo))
        assertFalse(LocationIdentity.needsRestart(cairo, auto(30.0445, 31.2358))) // ~15 m
        assertFalse(LocationIdentity.needsRestart(cairo, auto(30.0524, 31.2357))) // ~890 m
    }

    @Test
    fun automatic_movedMoreThan1Km_restarts() {
        assertTrue(LocationIdentity.needsRestart(cairo, auto(30.0544, 31.2357))) // ~1.1 km
        assertTrue(LocationIdentity.needsRestart(cairo, auto(21.4225, 39.8262))) // Makkah
    }

    /** Measured from the place of the last restart, so small moves can't add up unnoticed. */
    @Test
    fun automatic_smallMovesAddUp() {
        val step1 = auto(30.0498, 31.2357) // ~600 m from Cairo
        val step2 = auto(30.0552, 31.2357) // ~600 m further, ~1.2 km from Cairo
        assertFalse(LocationIdentity.needsRestart(cairo, step1))
        assertTrue(LocationIdentity.needsRestart(cairo, step2))
    }

    @Test
    fun modeChange_restarts_evenAtTheSamePlace() {
        assertTrue(LocationIdentity.needsRestart(cairo, city(30.0444, 31.2357)))
        assertTrue(LocationIdentity.needsRestart(city(30.0444, 31.2357), cairo))
    }

    @Test
    fun chosenCity_anotherCityRestarts_theSameCityDoesNot() {
        val alexandria = city(31.2001, 29.9187)
        assertFalse(LocationIdentity.needsRestart(alexandria, city(31.2001, 29.9187)))
        assertTrue(LocationIdentity.needsRestart(alexandria, city(31.2156, 29.9553))) // a nearby town
    }

    @Test
    fun encode_decode_roundTrip() {
        val identity = city(-33.8688, 151.2093)
        assertEquals(identity, LocationIdentity.decode(identity.encode()))
        assertEquals(cairo, LocationIdentity.decode(cairo.encode()))
    }

    @Test
    fun decode_missingOrUnreadable_isNoPlace() {
        assertNull(LocationIdentity.decode(null))
        assertNull(LocationIdentity.decode(""))
        assertNull(LocationIdentity.decode("AUTOMATIC|30.0"))
        assertNull(LocationIdentity.decode("SOMETHING|30.0|31.0"))
        assertNull(LocationIdentity.decode("AUTOMATIC|abc|31.0"))
        assertNull(LocationIdentity.decode("AUTOMATIC|95.0|31.0"))
    }

    @Test
    fun of_takesModeAndPosition() {
        val saved = SavedLocation(30.0444, 31.2357, "Cairo", "EG", 42L, LocationMode.AUTOMATIC)
        assertEquals(cairo, LocationIdentity.of(saved))
    }
}
