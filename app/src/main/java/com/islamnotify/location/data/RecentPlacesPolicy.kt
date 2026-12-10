package com.islamnotify.location.data

import com.islamnotify.location.domain.model.NamedPlace

/**
 * Keeps the list of earlier places shown as "Recent". Pure logic (no Android calls), so it is
 * unit-tested on the JVM.
 *
 * - When the location changes by a user's choice, the place it replaces goes to the top.
 * - The current place is never in the list.
 * - One entry per place, at most [MAX_PLACES] entries.
 */
object RecentPlacesPolicy {

    const val MAX_PLACES = 5

    /**
     * The recent list after the location changed from [previous] (null if it had no name or there
     * was none) to the place at [currentLatitude]/[currentLongitude] named [currentName].
     */
    fun afterChange(
        recent: List<NamedPlace>,
        previous: NamedPlace?,
        currentLatitude: Double,
        currentLongitude: Double,
        currentName: String?,
        currentCountryCode: String?
    ): List<NamedPlace> {
        val result = mutableListOf<NamedPlace>()
        for (place in listOfNotNull(previous) + recent) {
            val isCurrent = isSamePlace(
                place, currentLatitude, currentLongitude, currentName, currentCountryCode
            )
            val isListed = result.any {
                isSamePlace(place, it.latitude, it.longitude, it.name, it.countryCode)
            }
            if (!isCurrent && !isListed) result += place
            if (result.size == MAX_PLACES) break
        }
        return result
    }

    /**
     * The same place: within [PlaceNamePolicy.REUSE_RADIUS_METERS], or the same name in the same
     * country within [PlaceNamePolicy.SAME_AREA_RADIUS_METERS] (a search result and a position in
     * the same town are a few km apart).
     */
    private fun isSamePlace(
        place: NamedPlace,
        latitude: Double,
        longitude: Double,
        name: String?,
        countryCode: String?
    ): Boolean {
        val distance = PlaceNamePolicy.distanceMeters(place.latitude, place.longitude, latitude, longitude)
        if (distance <= PlaceNamePolicy.REUSE_RADIUS_METERS) return true
        val sameName = name != null && place.name.trim().equals(name.trim(), ignoreCase = true)
        val sameCountry = PlaceNamePolicy.normalizeCountryCode(place.countryCode) ==
            PlaceNamePolicy.normalizeCountryCode(countryCode)
        return sameName && sameCountry && distance <= PlaceNamePolicy.SAME_AREA_RADIUS_METERS
    }
}
