package com.islamnotify.main.presentation

import com.islamnotify.common.data.LocationIdentity
import com.islamnotify.location.domain.model.LocationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class HomeRefreshRulesTest {

    @Test
    fun `the first language shown is not a change`() {
        val tracker = LanguageChangeTracker()
        assertFalse(tracker.onShown("ar"))
    }

    @Test
    fun `the same language again is not a change`() {
        val tracker = LanguageChangeTracker()
        tracker.onShown("ar")
        assertFalse(tracker.onShown("ar"))
    }

    @Test
    fun `a different language is a change, once`() {
        val tracker = LanguageChangeTracker()
        tracker.onShown("en-US")
        assertTrue(tracker.onShown("ar"))
        assertFalse(tracker.onShown("ar"))
        assertTrue(tracker.onShown("en-US"))
    }

    @Test
    fun `far from midnight the check comes after the cap`() {
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 14, 0), CAIRO)
        assertEquals(DayChangeCheck.MAX_CHECK_INTERVAL_MS, DayChangeCheck.millisUntilNextCheck(now))
    }

    @Test
    fun `just before midnight the check comes at midnight`() {
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 23, 59, 50), CAIRO)
        assertEquals(10_000L, DayChangeCheck.millisUntilNextCheck(now))
    }

    @Test
    fun `at midnight exactly the next check is a day away, so the cap applies`() {
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 12, 10, 0, 0), CAIRO)
        assertEquals(DayChangeCheck.MAX_CHECK_INTERVAL_MS, DayChangeCheck.millisUntilNextCheck(now))
    }

    @Test
    fun `a day that starts at 1 am (clocks moved forward at midnight) is still reached`() {
        // Santiago moved its clocks from 00:00 to 01:00 on 2022-09-11: that day starts at 01:00.
        val santiago = ZoneId.of("America/Santiago")
        val now = ZonedDateTime.of(LocalDateTime.of(2022, 9, 10, 23, 59, 30), santiago)
        assertEquals(30_000L, DayChangeCheck.millisUntilNextCheck(now))
    }

    @Test
    fun `a city chosen elsewhere reloads the times, even during a load`() {
        val cairo = LocationIdentity(LocationMode.CHOSEN_CITY, 30.04, 31.24)
        val alexandria = LocationIdentity(LocationMode.CHOSEN_CITY, 31.2, 29.92)
        val automatic = LocationIdentity(LocationMode.AUTOMATIC, 30.04, 31.24)
        listOf(false, true).forEach { loadRunning ->
            assertTrue(PlaceChange.needsReload(null, cairo, loadRunning))
            assertTrue(PlaceChange.needsReload(automatic, cairo, loadRunning))
            assertTrue(PlaceChange.needsReload(cairo, alexandria, loadRunning))
            assertFalse(PlaceChange.needsReload(cairo, cairo, loadRunning))
        }
    }

    @Test
    fun `a first automatic place or a far move reloads, unless the screen's own load saved it`() {
        val chosen = LocationIdentity(LocationMode.CHOSEN_CITY, 30.04, 31.24)
        val cairo = LocationIdentity(LocationMode.AUTOMATIC, 30.04, 31.24)
        val alexandria = LocationIdentity(LocationMode.AUTOMATIC, 31.2, 29.92)
        // "Use my location" from the problem header, nothing saved before.
        assertTrue(PlaceChange.needsReload(null, cairo, loadRunning = false))
        assertTrue(PlaceChange.needsReload(chosen, cairo, loadRunning = false))
        assertTrue(PlaceChange.needsReload(cairo, alexandria, loadRunning = false))
        assertFalse(PlaceChange.needsReload(null, cairo, loadRunning = true))
        assertFalse(PlaceChange.needsReload(cairo, alexandria, loadRunning = true))
    }

    @Test
    fun `small moves and losing the place reload nothing`() {
        val cairo = LocationIdentity(LocationMode.AUTOMATIC, 30.04, 31.24)
        val nearby = LocationIdentity(LocationMode.AUTOMATIC, 30.041, 31.241)
        assertFalse(PlaceChange.needsReload(cairo, nearby, loadRunning = false))
        assertFalse(PlaceChange.needsReload(cairo, null, loadRunning = false))
    }

    @Test
    fun `country code arriving or changing for the same place reloads times`() {
        val cairo = LocationIdentity(LocationMode.AUTOMATIC, 30.04, 31.24)
        assertTrue(
            PlaceChange.needsReload(
                previous = cairo,
                current = cairo,
                loadRunning = false,
                previousCountryCode = null,
                currentCountryCode = "EG"
            )
        )
        assertTrue(
            PlaceChange.needsReload(
                previous = cairo,
                current = cairo,
                loadRunning = false,
                previousCountryCode = "EG",
                currentCountryCode = "SA"
            )
        )
        assertFalse(
            PlaceChange.needsReload(
                previous = cairo,
                current = cairo,
                loadRunning = false,
                previousCountryCode = "EG",
                currentCountryCode = "EG"
            )
        )
    }

    private companion object {
        val CAIRO: ZoneId = ZoneId.of("Africa/Cairo")
    }
}
