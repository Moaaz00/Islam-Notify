package com.islamnotify.main.presentation

import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.SavedLocation

/** What the home header shows below its top row. */
internal sealed interface HeaderHero {
    /** The next prayer's name, time and countdown. */
    data object NextPrayer : HeaderHero

    /** No prayer times yet, and a position is being found for them. */
    data object Finding : HeaderHero

    /** No prayer times, and why. */
    data class Problem(val problem: HeaderProblem) : HeaderHero
}

/** Why there are no prayer times, with the action that can fix it. */
internal enum class HeaderProblem(val action: HeaderAction) {
    LOCATION_NOT_ALLOWED(HeaderAction.ALLOW_LOCATION),
    LOCATION_OFF(HeaderAction.TURN_ON_LOCATION),
    NO_POSITION(HeaderAction.TRY_AGAIN),
    CALCULATION_FAILED(HeaderAction.TRY_AGAIN)
}

internal enum class HeaderAction { ALLOW_LOCATION, TURN_ON_LOCATION, TRY_AGAIN }

/** What the location chip in the header's top row shows. */
internal sealed interface HeaderChip {
    /** No chip: no place is saved and none is being found. */
    data object None : HeaderChip

    /** "Locating…": no place is saved yet, and one is being found. */
    data object Locating : HeaderChip

    /** The saved place; [notUpdated] when automatic mode hasn't been able to update it lately. */
    data class Place(val location: SavedLocation, val notUpdated: Boolean) : HeaderChip
}

internal object HomeHeaderStates {

    /**
     * The hero for [state]. Saved times, even stale ones, always show the next prayer: a problem
     * is shown in the hero only while there are no times at all.
     */
    fun hero(state: LocationPrayerState): HeaderHero = when (state) {
        is LocationPrayerState.Success,
        is LocationPrayerState.Initial,
        is LocationPrayerState.LocationStale -> HeaderHero.NextPrayer

        LocationPrayerState.Loading -> HeaderHero.Finding
        LocationPrayerState.PrayerError -> HeaderHero.Problem(HeaderProblem.CALCULATION_FAILED)
        is LocationPrayerState.LocationError -> HeaderHero.Problem(
            when (state.failureCause) {
                LocationFailureCause.PERMISSION_DENIED -> HeaderProblem.LOCATION_NOT_ALLOWED
                LocationFailureCause.GPS_DISABLED -> HeaderProblem.LOCATION_OFF
                LocationFailureCause.GENERIC_ERROR -> HeaderProblem.NO_POSITION
            }
        )
    }

    /**
     * The chip: the saved place whenever there is one (also while a newer position is being
     * found), else "Locating…" while a position is being found, else nothing.
     */
    fun chip(
        state: LocationPrayerState,
        saved: SavedLocation?,
        isLocating: Boolean,
        notUpdated: Boolean
    ): HeaderChip = when {
        saved != null -> HeaderChip.Place(saved, notUpdated)
        isLocating || state is LocationPrayerState.Loading -> HeaderChip.Locating
        else -> HeaderChip.None
    }

    /**
     * Whether to try again when the screen comes back while it shows [state], given what stops a
     * position being read now ([accessProblem], null if nothing does). Location access or the
     * location switch may have been changed in Android's settings meanwhile. When the same one is
     * still missing, trying again can't help, so the message just stays.
     */
    fun retryOnResume(state: LocationPrayerState, accessProblem: LocationFailureCause?): Boolean =
        when (state) {
            is LocationPrayerState.LocationError -> when (state.failureCause) {
                LocationFailureCause.PERMISSION_DENIED,
                LocationFailureCause.GPS_DISABLED -> accessProblem != state.failureCause

                LocationFailureCause.GENERIC_ERROR -> true
            }

            LocationPrayerState.PrayerError -> true
            else -> false
        }
}
