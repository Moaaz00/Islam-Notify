package com.islamnotify.main.presentation

import com.islamnotify.common.data.LocationIdentity
import com.islamnotify.location.domain.model.LocationMode
import java.time.Duration
import java.time.ZonedDateTime

/**
 * Remembers the language the home screen was last shown in. The view model outlives the activity
 * being recreated for a new language, so texts it built earlier (the Hijri date, the notification)
 * have to be rebuilt when this reports a change. The first language seen is not a change: those
 * texts were just built in it.
 */
internal class LanguageChangeTracker {
    private var lastTag: String? = null

    /** Records [languageTag] as shown; true if a different language was shown before. */
    fun onShown(languageTag: String): Boolean {
        val previous = lastTag
        lastTag = languageTag
        return previous != null && previous != languageTag
    }
}

/**
 * When to look again whether the day changed, for the Hijri date line: at the next local midnight,
 * but at least every [MAX_CHECK_INTERVAL_MS]. A delay can't see the clock or the time zone being
 * changed, so the short cap catches those soon after.
 */
internal object DayChangeCheck {
    const val MAX_CHECK_INTERVAL_MS = 60_000L

    fun millisUntilNextCheck(now: ZonedDateTime): Long {
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        val untilMidnight = Duration.between(now, nextMidnight).toMillis()
        return untilMidnight.coerceIn(1L, MAX_CHECK_INTERVAL_MS)
    }
}

/**
 * When the home screen must load prayer times again because the saved place changed: the first
 * place, a switch between automatic and a chosen city, another chosen city, an automatic move
 * far enough to matter ([LocationIdentity.needsRestart]), or the country code arriving/changing
 * for the saved place (which can change the automatic calculation method), whoever saved it (city
 * search, "Use my location", async place-name lookup, the background work). An automatic place
 * saved while the screen's own load is running is that load's own position: its result is on the
 * way, so it doesn't count.
 */
internal object PlaceChange {
    fun needsReload(
        previous: LocationIdentity?,
        current: LocationIdentity?,
        loadRunning: Boolean,
        previousCountryCode: String? = null,
        currentCountryCode: String? = null
    ): Boolean {
        if (current == null) return false
        val identityChanged = LocationIdentity.needsRestart(previous, current) &&
            !(loadRunning && current.mode == LocationMode.AUTOMATIC)
        val countryChanged = previous != null && previousCountryCode != currentCountryCode
        return identityChanged || countryChanged
    }
}
