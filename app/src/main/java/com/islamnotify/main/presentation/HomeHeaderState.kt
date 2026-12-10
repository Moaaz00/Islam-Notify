package com.islamnotify.main.presentation

import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.location.presentation.access.LocationAccessState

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
    LOCATION_BLOCKED(HeaderAction.OPEN_SETTINGS),
    LOCATION_OFF(HeaderAction.TURN_ON_LOCATION),
    NO_POSITION(HeaderAction.FIND_AGAIN),
    CALCULATION_FAILED(HeaderAction.TRY_AGAIN)
}

/**
 * The problem's button. [usesMyLocation]: it runs "Use my location", which takes whatever step
 * stands in the way (Android's dialog, its settings, the location switch) and then finds the
 * position; otherwise it loads the times again.
 */
internal enum class HeaderAction(val usesMyLocation: Boolean) {
    ALLOW_LOCATION(true),
    OPEN_SETTINGS(true),
    TURN_ON_LOCATION(true),
    FIND_AGAIN(true),
    TRY_AGAIN(false)
}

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

    /** True when [state] has prayer times to show, even stale ones. */
    fun hasTimes(state: LocationPrayerState): Boolean = when (state) {
        is LocationPrayerState.Success,
        is LocationPrayerState.Initial,
        is LocationPrayerState.LocationStale -> true

        LocationPrayerState.Loading,
        LocationPrayerState.PrayerError,
        is LocationPrayerState.LocationError -> false
    }

    /**
     * The hero for the screen's [state] and the "Use my location" [access] state. In order:
     * - any times, even stale ones: the next prayer (a problem shows only without times);
     * - times being loaded, or a position being found for "Use my location": Finding;
     * - a position was found but the times couldn't be calculated: that, whatever [access] says;
     * - no position: what "Use my location" reports, when it reports a problem, since it is the
     *   newest word (the user's last answer, a block, the switch left off); else the cause the
     *   last load ended with.
     */
    fun hero(state: LocationPrayerState, access: LocationAccessState): HeaderHero = when {
        hasTimes(state) -> HeaderHero.NextPrayer
        state is LocationPrayerState.Loading || access == LocationAccessState.FINDING -> HeaderHero.Finding
        state is LocationPrayerState.LocationError ->
            HeaderHero.Problem(access.problem() ?: state.failureCause.problem())

        else -> HeaderHero.Problem(HeaderProblem.CALCULATION_FAILED)
    }

    private fun LocationAccessState.problem(): HeaderProblem? = when (this) {
        LocationAccessState.DENIED -> HeaderProblem.LOCATION_NOT_ALLOWED
        LocationAccessState.BLOCKED -> HeaderProblem.LOCATION_BLOCKED
        LocationAccessState.OFF -> HeaderProblem.LOCATION_OFF
        LocationAccessState.NOT_FOUND -> HeaderProblem.NO_POSITION
        LocationAccessState.IDLE, LocationAccessState.FINDING -> null
    }

    private fun LocationFailureCause.problem(): HeaderProblem = when (this) {
        LocationFailureCause.PERMISSION_DENIED -> HeaderProblem.LOCATION_NOT_ALLOWED
        LocationFailureCause.GPS_DISABLED -> HeaderProblem.LOCATION_OFF
        LocationFailureCause.GENERIC_ERROR -> HeaderProblem.NO_POSITION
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
