package com.islamnotify.location.presentation.access

import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.location.domain.model.AutomaticLocationResult
import com.islamnotify.location.domain.model.LocationFailureCause

/** What "Use my location" shows. */
enum class LocationAccessState {
    /** Nothing to report: not started, or done. */
    IDLE,

    /** Finding the position. */
    FINDING,

    /** The phone's location is off and the user didn't turn it on. */
    OFF,

    /** The user refused location access; asking again shows Android's dialog. */
    DENIED,

    /** Location access is blocked: only the app's page in Android's settings can allow it. */
    BLOCKED,

    /** No position could be found (indoors, no signal, no internet). */
    NOT_FOUND
}

/** The next thing "Use my location" does. */
enum class LocationAccessStep {
    REQUEST_PERMISSION,

    /**
     * Access looks blocked: ask once more anyway (refused at once, with no dialog, if it really is),
     * then open the app's page in Android's settings. See [LocationAccessMachine.opensSettingsAfter].
     */
    ASK_THEN_SETTINGS,
    TURN_ON_LOCATION,
    FIND
}

/**
 * The "Use my location" flow: ask for approximate location, make sure the phone's location is on,
 * then find and save the position. Pure logic, so it is unit-tested on the JVM; the Android calls
 * are in [LocationAccessViewModel] and [rememberLocationAccessController].
 */
object LocationAccessMachine {

    /** What to do next, given what still stands in the way ([problem]: null = nothing). */
    fun nextStep(problem: LocationFailureCause?, blocked: Boolean): LocationAccessStep = when (problem) {
        LocationFailureCause.PERMISSION_DENIED ->
            if (blocked) LocationAccessStep.ASK_THEN_SETTINGS else LocationAccessStep.REQUEST_PERMISSION
        LocationFailureCause.GPS_DISABLED -> LocationAccessStep.TURN_ON_LOCATION
        LocationFailureCause.GENERIC_ERROR, null -> LocationAccessStep.FIND
    }

    /**
     * True when a request made although access looked blocked was refused without a dialog: it
     * really is blocked, so open the app's page in Android's settings. Asking first matters: after
     * "Ask every time" in those settings the flags still look blocked, but Android asks again.
     */
    fun opensSettingsAfter(outcome: PermissionOutcome, askedWhileBlocked: Boolean): Boolean =
        askedWhileBlocked && outcome == PermissionOutcome.BLOCKED

    /** The state after a refused or dismissed request; a grant goes on to [nextStep] instead. */
    fun afterRefusal(outcome: PermissionOutcome, current: LocationAccessState): LocationAccessState = when (outcome) {
        PermissionOutcome.DENIED -> LocationAccessState.DENIED
        PermissionOutcome.BLOCKED -> LocationAccessState.BLOCKED
        // A dismissal is not an answer: the page stays as it was.
        PermissionOutcome.DISMISSED, PermissionOutcome.GRANTED -> current
    }

    /** The state once finding the position has ended. */
    fun afterFind(result: AutomaticLocationResult): LocationAccessState = when (result) {
        is AutomaticLocationResult.Found -> LocationAccessState.IDLE
        // A city was chosen meanwhile: that choice stands, nothing to report.
        AutomaticLocationResult.Superseded -> LocationAccessState.IDLE
        is AutomaticLocationResult.Failed -> when (result.cause) {
            LocationFailureCause.GPS_DISABLED -> LocationAccessState.OFF
            LocationFailureCause.PERMISSION_DENIED -> LocationAccessState.DENIED
            LocationFailureCause.GENERIC_ERROR -> LocationAccessState.NOT_FOUND
        }
    }

    /**
     * The state when the screen is opened or shown again, nothing in progress: a problem fixed
     * outside the app (quick settings, Android's settings) clears its state, and a block or an
     * earlier refusal shows at once. "Location is off" shows only after the user declined to turn
     * it on, never before an attempt.
     */
    fun resting(
        current: LocationAccessState,
        problem: LocationFailureCause?,
        rationale: Boolean,
        blocked: Boolean
    ): LocationAccessState = when {
        current == LocationAccessState.FINDING -> current
        problem == LocationFailureCause.PERMISSION_DENIED -> when {
            blocked -> LocationAccessState.BLOCKED
            rationale -> LocationAccessState.DENIED
            else -> LocationAccessState.IDLE
        }
        problem == LocationFailureCause.GPS_DISABLED ->
            if (current == LocationAccessState.OFF) current else LocationAccessState.IDLE
        current == LocationAccessState.NOT_FOUND -> current
        else -> LocationAccessState.IDLE
    }
}
