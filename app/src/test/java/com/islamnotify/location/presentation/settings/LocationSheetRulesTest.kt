package com.islamnotify.location.presentation.settings

import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.presentation.access.LocationAccessState
import com.islamnotify.location.presentation.placePreview
import com.islamnotify.location.presentation.toNamedPlace
import com.islamnotify.warnings.domain.StatusRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationSheetRulesTest {

    private val auto = LocationMode.AUTOMATIC
    private val city = LocationMode.CHOSEN_CITY

    @Test
    fun `what Use my location ran into comes first`() {
        assertEquals(LocationStatus.FINDING, LocationSheetRules.status(city, LocationAccessState.FINDING, null, automaticRequested = false))
        assertEquals(LocationStatus.OFF, LocationSheetRules.status(auto, LocationAccessState.OFF, null, automaticRequested = false))
        assertEquals(LocationStatus.NOT_ALLOWED, LocationSheetRules.status(auto, LocationAccessState.DENIED, LocationFailureCause.GPS_DISABLED, automaticRequested = false))
        assertEquals(LocationStatus.BLOCKED, LocationSheetRules.status(city, LocationAccessState.BLOCKED, null, automaticRequested = true))
        assertEquals(LocationStatus.NOT_FOUND, LocationSheetRules.status(auto, LocationAccessState.NOT_FOUND, null, automaticRequested = false))
    }

    @Test
    fun `in automatic mode a problem that stops updates shows with its fix`() {
        assertEquals(LocationStatus.NOT_ALLOWED, LocationSheetRules.status(auto, LocationAccessState.IDLE, LocationFailureCause.PERMISSION_DENIED, automaticRequested = false))
        assertEquals(LocationStatus.OFF, LocationSheetRules.status(auto, LocationAccessState.IDLE, LocationFailureCause.GPS_DISABLED, automaticRequested = false))
        assertEquals(LocationStatus.OFF, LocationSheetRules.status(null, LocationAccessState.IDLE, LocationFailureCause.GPS_DISABLED, automaticRequested = false))
        assertNull(LocationSheetRules.status(auto, LocationAccessState.IDLE, null, automaticRequested = false))
    }

    @Test
    fun `with a chosen city, an old refusal shows only after the user tapped Automatic`() {
        assertNull(LocationSheetRules.status(city, LocationAccessState.BLOCKED, null, automaticRequested = false))
        assertNull(LocationSheetRules.status(city, LocationAccessState.DENIED, null, automaticRequested = false))
        assertEquals(LocationStatus.NOT_ALLOWED, LocationSheetRules.status(city, LocationAccessState.DENIED, null, automaticRequested = true))
        assertEquals(LocationStatus.NOT_FOUND, LocationSheetRules.status(city, LocationAccessState.NOT_FOUND, null, automaticRequested = true))
    }

    @Test
    fun `a chosen city doesn't use location, so its problems don't show`() {
        assertNull(LocationSheetRules.status(city, LocationAccessState.IDLE, LocationFailureCause.PERMISSION_DENIED, automaticRequested = false))
        assertNull(LocationSheetRules.status(city, LocationAccessState.IDLE, LocationFailureCause.GPS_DISABLED, automaticRequested = false))
    }

    private val now = 1_000_000_000_000L
    private fun minutesAgo(minutes: Long) = now - minutes * 60_000L

    @Test
    fun `age in minutes, hours and days`() {
        assertEquals(PlaceAge.JustNow, LocationSheetRules.age(now - 30_000L, now, auto, false))
        assertEquals(PlaceAge.Minutes(5), LocationSheetRules.age(minutesAgo(5), now, auto, false))
        assertEquals(PlaceAge.Minutes(59), LocationSheetRules.age(minutesAgo(59), now, auto, false))
        assertEquals(PlaceAge.Hours(1), LocationSheetRules.age(minutesAgo(60), now, auto, false))
        assertEquals(PlaceAge.Hours(23), LocationSheetRules.age(minutesAgo(24 * 60 - 1), now, auto, false))
        assertEquals(PlaceAge.Days(2), LocationSheetRules.age(minutesAgo(2 * 24 * 60 + 5), now, auto, false))
    }

    @Test
    fun `a clock set back never gives a negative age`() {
        assertEquals(PlaceAge.JustNow, LocationSheetRules.age(now + 3_600_000L, now, auto, false))
    }

    @Test
    fun `not updated since only when automatic, blocked from updating, and over a day old`() {
        val old = now - StatusRules.LOCATION_STALE_MS - 1
        assertEquals(PlaceAge.NotUpdatedSince(old), LocationSheetRules.age(old, now, auto, accessProblem = true))
        assertEquals(PlaceAge.Days(1), LocationSheetRules.age(old, now, auto, accessProblem = false))
        assertEquals(PlaceAge.Days(1), LocationSheetRules.age(old, now, city, accessProblem = true))
        val recent = now - StatusRules.LOCATION_STALE_MS
        assertEquals(PlaceAge.Days(1), LocationSheetRules.age(recent, now, auto, accessProblem = true))
    }

    @Test
    fun `a recent place survives the trip through its preview route`() {
        val place = NamedPlace("Makkah", "SA", 21.4225, 39.8262, "ar")
        assertEquals(place, placePreview(place).toNamedPlace())
        val unknown = NamedPlace("Cairo", null, 30.04, 31.24, null)
        assertEquals(unknown, placePreview(unknown).toNamedPlace())
    }

    @Test
    fun `read marks always move on, even when the clock has not`() {
        assertEquals(500L, LocationSheetRules.nextReadMark(now = 500L, previous = 100L))
        assertEquals(101L, LocationSheetRules.nextReadMark(now = 100L, previous = 100L))
        assertEquals(101L, LocationSheetRules.nextReadMark(now = 90L, previous = 100L))
    }

    @Test
    fun `the sheet waits for a state read when it opened`() {
        // The state kept from the last opening (the place or mode may have changed since).
        assertEquals(false, LocationSheetRules.sheetReady(loaded = true, readMark = 100L, openedMark = 200L))
        // Nothing read yet.
        assertEquals(false, LocationSheetRules.sheetReady(loaded = false, readMark = 0L, openedMark = 200L))
        // The read this opening asked for, or a later one (after a rotation, or a new process).
        assertEquals(true, LocationSheetRules.sheetReady(loaded = true, readMark = 200L, openedMark = 200L))
        assertEquals(true, LocationSheetRules.sheetReady(loaded = true, readMark = 300L, openedMark = 200L))
    }

    @Test
    fun `contrast ratio follows WCAG`() {
        assertEquals(21f, LocationSheetRules.contrastRatio(1f, 0f), 0.001f)
        assertEquals(21f, LocationSheetRules.contrastRatio(0f, 1f), 0.001f)
        assertEquals(1f, LocationSheetRules.contrastRatio(0.4f, 0.4f), 0.001f)
        // The light themes' green primary (#657D5D, luminance 0.1822) on the cream background
        // (#EFEDE4, 0.8452): about 3.85, under the 4.5 text needs.
        val ratio = LocationSheetRules.contrastRatio(0.1822f, 0.8452f)
        assertEquals(3.85f, ratio, 0.01f)
        assertEquals(true, ratio < LocationSheetRules.MIN_TEXT_CONTRAST)
    }
}
