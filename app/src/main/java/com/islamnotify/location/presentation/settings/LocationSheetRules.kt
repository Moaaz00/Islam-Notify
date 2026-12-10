package com.islamnotify.location.presentation.settings

import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.access.LocationAccessState
import com.islamnotify.warnings.domain.StatusRules

/** The problem line under the place, with its button (none while finding). */
enum class LocationStatus { FINDING, OFF, NOT_ALLOWED, BLOCKED, NOT_FOUND }

/** How old the saved place is, as the card says it. */
sealed interface PlaceAge {
    data object JustNow : PlaceAge
    data class Minutes(val count: Int) : PlaceAge
    data class Hours(val count: Int) : PlaceAge
    data class Days(val count: Int) : PlaceAge

    /** Automatic, but it can't update and is over a day old: "Not updated since {day}". */
    data class NotUpdatedSince(val since: Long) : PlaceAge
}

/** What the location sheet and page show. Pure logic, so it is unit-tested on the JVM. */
object LocationSheetRules {

    /**
     * The problem line. What "Use my location" ran into comes first. Otherwise, in automatic mode,
     * a problem that stops updates (access removed, location switched off) shows with its fix; a
     * chosen city doesn't use location, so nothing shows for it unless the user tapped Automatic
     * here ([automaticRequested]): the controller also reports an old refusal on its own.
     */
    fun status(
        mode: LocationMode?,
        access: LocationAccessState,
        problem: LocationFailureCause?,
        automaticRequested: Boolean
    ): LocationStatus? =
        if (mode == LocationMode.CHOSEN_CITY && !automaticRequested && access != LocationAccessState.FINDING) null
        else when (access) {
            LocationAccessState.FINDING -> LocationStatus.FINDING
            LocationAccessState.OFF -> LocationStatus.OFF
            LocationAccessState.DENIED -> LocationStatus.NOT_ALLOWED
            LocationAccessState.BLOCKED -> LocationStatus.BLOCKED
            LocationAccessState.NOT_FOUND -> LocationStatus.NOT_FOUND
            LocationAccessState.IDLE -> when {
                mode == LocationMode.CHOSEN_CITY -> null
                problem == LocationFailureCause.PERMISSION_DENIED -> LocationStatus.NOT_ALLOWED
                problem == LocationFailureCause.GPS_DISABLED -> LocationStatus.OFF
                else -> null
            }
        }

    /**
     * The age of a place saved at [updatedAt]. "Not updated since" follows the warning cards'
     * rule (StatusRules): automatic, an access problem, and older than a day.
     */
    fun age(updatedAt: Long, now: Long, mode: LocationMode, accessProblem: Boolean): PlaceAge {
        if (mode == LocationMode.AUTOMATIC && accessProblem && now - updatedAt > StatusRules.LOCATION_STALE_MS) {
            return PlaceAge.NotUpdatedSince(updatedAt)
        }
        val minutes = ((now - updatedAt).coerceAtLeast(0) / MINUTE_MS).toInt()
        return when {
            minutes < 1 -> PlaceAge.JustNow
            minutes < 60 -> PlaceAge.Minutes(minutes)
            minutes < 24 * 60 -> PlaceAge.Hours(minutes / 60)
            else -> PlaceAge.Days(minutes / (24 * 60))
        }
    }

    private const val MINUTE_MS = 60_000L

    /** A read mark after [previous]: [now], or one more when the clock has not moved on. */
    fun nextReadMark(now: Long, previous: Long): Long = maxOf(now, previous + 1)

    /**
     * Whether the sheet can open: its content is loaded and comes from a read made when the sheet
     * opened ([openedMark]) or later. The sheet takes its height from its first layout.
     */
    fun sheetReady(loaded: Boolean, readMark: Long, openedMark: Long): Boolean =
        loaded && readMark >= openedMark

    /** The least contrast normal-size text needs (WCAG AA). */
    const val MIN_TEXT_CONTRAST = 4.5f

    /** The WCAG contrast ratio of two colours, from their relative luminances (0 to 1). */
    fun contrastRatio(luminanceA: Float, luminanceB: Float): Float =
        (maxOf(luminanceA, luminanceB) + 0.05f) / (minOf(luminanceA, luminanceB) + 0.05f)
}
