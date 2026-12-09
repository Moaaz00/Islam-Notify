package com.islamnotify.location.data

import com.islamnotify.location.domain.model.NamedPlace
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentPlacesPolicyTest {

    private val cairo = NamedPlace("Cairo", "EG", 30.0444, 31.2357, "en")
    private val alexandria = NamedPlace("Alexandria", "EG", 31.2001, 29.9187, "en")
    private val makkah = NamedPlace("Makkah", "SA", 21.4225, 39.8262, "en")
    private val alexandriaUs = NamedPlace("Alexandria", "US", 38.8048, -77.0469, "en")

    private fun afterChange(recent: List<NamedPlace>, previous: NamedPlace?, current: NamedPlace) =
        RecentPlacesPolicy.afterChange(
            recent, previous, current.latitude, current.longitude, current.name, current.countryCode
        )

    @Test
    fun previousPlaceGoesOnTop() {
        assertEquals(listOf(cairo, makkah), afterChange(listOf(makkah), cairo, alexandria))
    }

    @Test
    fun currentPlaceIsNeverListed() {
        assertEquals(listOf(cairo), afterChange(listOf(alexandria), cairo, alexandria))
    }

    @Test
    fun nothingToAdd_withoutPrevious() {
        assertEquals(listOf(makkah), afterChange(listOf(makkah), null, alexandria))
    }

    @Test
    fun samePlaceIsListedOnce_newestFirst() {
        val cairoAgain = cairo.copy(latitude = 30.0480) // ~400 m away
        assertEquals(listOf(cairoAgain, makkah), afterChange(listOf(makkah, cairo), cairoAgain, alexandria))
    }

    /** A searched city centre and a position in the same town can be a few km apart. */
    @Test
    fun sameNameAndCountryNearby_isTheSamePlace() {
        val cairoSearched = cairo.copy(latitude = 30.0626, longitude = 31.2497) // ~2.4 km away
        assertEquals(listOf(makkah), afterChange(listOf(cairo, makkah), null, cairoSearched))
    }

    @Test
    fun sameNameInAnotherCountry_isAnotherPlace() {
        assertEquals(listOf(alexandria, makkah), afterChange(listOf(makkah), alexandria, alexandriaUs))
    }

    @Test
    fun keepsAtMostFivePlaces() {
        val many = (1..7).map { NamedPlace("Town $it", "EG", 25.0 + it, 31.0, "en") }
        val result = afterChange(many, cairo, alexandria)
        assertEquals(RecentPlacesPolicy.MAX_PLACES, result.size)
        assertEquals(listOf(cairo) + many.take(4), result)
    }
}
