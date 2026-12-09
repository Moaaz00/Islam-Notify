package com.islamnotify.common.data

import com.islamnotify.location.data.PlaceNamePolicy
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.SavedLocation

/**
 * Which place the scheduled prayer work (notification, Azan, events) was last restarted for.
 * Unlike the prayer-inputs fingerprint (4 decimals, about 11 m), it ignores the small moves of
 * every automatic fix, so the work isn't restarted on each app start.
 *
 * Pure logic (no Android calls): unit-tested on the JVM.
 */
data class LocationIdentity(
    val mode: LocationMode,
    val latitude: Double,
    val longitude: Double
) {
    /** Text form for storage; [decode] reads it back. */
    fun encode(): String = "${mode.name}|$latitude|$longitude"

    companion object {
        fun of(saved: SavedLocation) = LocationIdentity(saved.mode, saved.latitude, saved.longitude)

        /** Null for missing or unreadable text (treated as "no place yet"). */
        fun decode(text: String?): LocationIdentity? {
            val parts = text?.split('|')?.takeIf { it.size == 3 } ?: return null
            val mode = LocationMode.entries.firstOrNull { it.name == parts[0] } ?: return null
            val latitude = parts[1].toDoubleOrNull() ?: return null
            val longitude = parts[2].toDoubleOrNull() ?: return null
            if (!PlaceNamePolicy.isValidCoordinate(latitude, longitude)) return null
            return LocationIdentity(mode, latitude, longitude)
        }

        /**
         * True when the work must be restarted for [current], given the identity it was last
         * restarted for ([previous], null = no place then, or never recorded):
         * - the first place (none → place);
         * - a mode change (automatic ↔ chosen city);
         * - another chosen city;
         * - automatic: moved more than [PlaceNamePolicy.REUSE_RADIUS_METERS] from [previous], so
         *   small moves can't add up unnoticed and can't restart the work one by one either.
         * Losing the place (place → none) restarts nothing: there is nothing to plan for.
         */
        fun needsRestart(previous: LocationIdentity?, current: LocationIdentity?): Boolean {
            if (current == null) return false
            if (previous == null) return true
            if (previous.mode != current.mode) return true
            return when (current.mode) {
                LocationMode.CHOSEN_CITY ->
                    previous.latitude != current.latitude || previous.longitude != current.longitude
                LocationMode.AUTOMATIC -> PlaceNamePolicy.distanceMeters(
                    previous.latitude, previous.longitude, current.latitude, current.longitude
                ) > PlaceNamePolicy.REUSE_RADIUS_METERS
            }
        }
    }
}
