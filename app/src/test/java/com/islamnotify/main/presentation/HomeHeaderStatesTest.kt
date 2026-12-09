package com.islamnotify.main.presentation

import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.prayer_times.domain.model.PrayerData
import com.islamnotify.prayer_times.domain.model.PrayerEntities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHeaderStatesTest {

    private val prayers = PrayerData().let {
        PrayerEntities(it, it, it, it, it, it, it, it, it, it, it, it, it, it)
    }
    private val location = LocationData(30.04, 31.24, "Cairo", "EG", 0L)

    @Test
    fun `any times, even stale ones, show the next prayer`() {
        val withTimes = listOf(
            LocationPrayerState.Success(prayers, location),
            LocationPrayerState.Initial(prayers, null),
            LocationPrayerState.LocationStale(prayers, location, LocationFailureCause.GPS_DISABLED)
        )
        withTimes.forEach { assertEquals(HeaderHero.NextPrayer, HomeHeaderStates.hero(it)) }
    }

    @Test
    fun `loading shows finding`() {
        assertEquals(HeaderHero.Finding, HomeHeaderStates.hero(LocationPrayerState.Loading))
    }

    @Test
    fun `each location failure has its own problem and action`() {
        val expected = mapOf(
            LocationFailureCause.PERMISSION_DENIED to (HeaderProblem.LOCATION_NOT_ALLOWED to HeaderAction.ALLOW_LOCATION),
            LocationFailureCause.GPS_DISABLED to (HeaderProblem.LOCATION_OFF to HeaderAction.TURN_ON_LOCATION),
            LocationFailureCause.GENERIC_ERROR to (HeaderProblem.NO_POSITION to HeaderAction.TRY_AGAIN)
        )
        assertEquals(LocationFailureCause.entries.toSet(), expected.keys)
        expected.forEach { (cause, problemAndAction) ->
            val hero = HomeHeaderStates.hero(LocationPrayerState.LocationError(cause))
            assertEquals(HeaderHero.Problem(problemAndAction.first), hero)
            assertEquals(problemAndAction.second, problemAndAction.first.action)
        }
    }

    @Test
    fun `a calculation failure offers to try again`() {
        val hero = HomeHeaderStates.hero(LocationPrayerState.PrayerError)
        assertEquals(HeaderHero.Problem(HeaderProblem.CALCULATION_FAILED), hero)
        assertEquals(HeaderAction.TRY_AGAIN, HeaderProblem.CALCULATION_FAILED.action)
    }

    @Test
    fun `on resume, permission still missing does not retry, granted does`() {
        val state = LocationPrayerState.LocationError(LocationFailureCause.PERMISSION_DENIED)
        assertFalse(HomeHeaderStates.retryOnResume(state, LocationFailureCause.PERMISSION_DENIED))
        assertTrue(HomeHeaderStates.retryOnResume(state, null))
        // Allowed, but the location switch is off: retrying shows that problem instead.
        assertTrue(HomeHeaderStates.retryOnResume(state, LocationFailureCause.GPS_DISABLED))
    }

    @Test
    fun `on resume, location still off does not retry, turned on does`() {
        val state = LocationPrayerState.LocationError(LocationFailureCause.GPS_DISABLED)
        assertFalse(HomeHeaderStates.retryOnResume(state, LocationFailureCause.GPS_DISABLED))
        assertTrue(HomeHeaderStates.retryOnResume(state, null))
    }

    @Test
    fun `on resume, no position or a calculation failure always retries`() {
        val noPosition = LocationPrayerState.LocationError(LocationFailureCause.GENERIC_ERROR)
        assertTrue(HomeHeaderStates.retryOnResume(noPosition, null))
        assertTrue(HomeHeaderStates.retryOnResume(LocationPrayerState.PrayerError, null))
    }

    @Test
    fun `on resume, nothing is retried while there are times or while finding`() {
        val states = listOf(
            LocationPrayerState.Loading,
            LocationPrayerState.Success(prayers, location),
            LocationPrayerState.Initial(prayers, location),
            LocationPrayerState.LocationStale(prayers, location, LocationFailureCause.PERMISSION_DENIED)
        )
        states.forEach { state ->
            assertFalse(HomeHeaderStates.retryOnResume(state, LocationFailureCause.PERMISSION_DENIED))
            assertFalse(HomeHeaderStates.retryOnResume(state, null))
        }
    }

    private val cairo = SavedLocation(30.04, 31.24, "Cairo", "EG", 0L, LocationMode.AUTOMATIC)

    @Test
    fun `the chip shows the saved place, also while a newer position is found`() {
        val states = listOf(
            LocationPrayerState.Loading,
            LocationPrayerState.Success(prayers, location),
            LocationPrayerState.PrayerError
        )
        states.forEach { state ->
            assertEquals(HeaderChip.Place(cairo, notUpdated = false), HomeHeaderStates.chip(state, cairo, true, false))
            assertEquals(HeaderChip.Place(cairo, notUpdated = true), HomeHeaderStates.chip(state, cairo, false, true))
        }
    }

    @Test
    fun `without a saved place the chip says locating while one is found, else nothing`() {
        val error = LocationPrayerState.LocationError(LocationFailureCause.GPS_DISABLED)
        assertEquals(HeaderChip.Locating, HomeHeaderStates.chip(error, null, true, false))
        assertEquals(HeaderChip.Locating, HomeHeaderStates.chip(LocationPrayerState.Loading, null, false, false))
        assertEquals(HeaderChip.None, HomeHeaderStates.chip(error, null, false, false))
    }
}
