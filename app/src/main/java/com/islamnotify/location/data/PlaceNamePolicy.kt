package com.islamnotify.location.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The place name and country code saved with the location, plus where (and in which language) the
 * name was looked up. The name belongs to [nameLatitude]/[nameLongitude], not to whatever
 * coordinates are saved next to it, so a later fix far away can tell that the name is not its own.
 */
data class StoredPlace(
    val name: String?,
    val countryCode: String?,
    val nameLatitude: Double?,
    val nameLongitude: Double?,
    /**
     * BCP-47 tag of the language [name] is written in, or, while [name] is null, the language it
     * should be looked up in. Null when unknown (nothing looked up yet, or saved by older versions).
     */
    val nameLanguageTag: String?
)

/** What the reverse geocoder said about a point. */
sealed interface PlaceLookup {
    /** The geocoder answered. Either field may be null (open sea, desert, partial data). */
    data class Found(val name: String?, val countryCode: String?, val languageTag: String) : PlaceLookup

    /** No answer: no geocoder on the device, no network, an error, a timeout, or an empty answer. */
    data class Unavailable(val reason: Reason) : PlaceLookup

    enum class Reason { NO_GEOCODER, ERROR, TIMEOUT, NO_RESULT, BUSY }
}

/**
 * Decides which place name and country code go with a new fix. Pure logic (no Android calls), so
 * it is unit-tested on the JVM.
 *
 * Rules, in short:
 * - A name looked up within [REUSE_RADIUS_METERS] of the new fix, in the current app language, is
 *   reused as is: no network call, and the name doesn't change because of GPS jitter.
 * - When a lookup fails, a name looked up within [SAME_AREA_RADIUS_METERS] is kept: a dropped
 *   connection must never turn a correct name into "Unknown".
 * - A name looked up farther away than that is never shown for the new fix: no wrong city after
 *   travelling. The name is unknown until a lookup succeeds.
 * - The country code follows the same rules, except that with no better source the last known
 *   country is kept (the calculation method must not jump to the default because of a bad
 *   connection). The mobile network's country is preferred over that, since it works without
 *   mobile data and follows the user across borders.
 */
object PlaceNamePolicy {

    /** GPS jitter and walking around the block stay within this. */
    const val REUSE_RADIUS_METERS = 1_000.0

    /** Within this, a saved name is still a fair description of where the user is. */
    const val SAME_AREA_RADIUS_METERS = 25_000.0

    /** True when [stored] already describes ([latitude], [longitude]) in [languageTag]: skip the lookup. */
    fun canReuseWithoutLookup(
        stored: StoredPlace?,
        latitude: Double,
        longitude: Double,
        languageTag: String
    ): Boolean {
        if (stored?.name == null || stored.countryCode == null) return false
        if (!stored.nameLanguageTag.equals(languageTag, ignoreCase = true)) return false
        val distance = stored.distanceToNameFrom(latitude, longitude) ?: return false
        return distance <= REUSE_RADIUS_METERS
    }

    /**
     * The place to save immediately when a fix arrives at ([latitude], [longitude]), before any
     * reverse-geocoding lookup finishes. Keeps a nearby saved name (within [SAME_AREA_RADIUS_METERS])
     * and falls back to [networkCountryCode] or the last known country — identical to [resolve] on a
     * pending lookup, without waiting for the network.
     */
    fun immediate(
        stored: StoredPlace?,
        latitude: Double,
        longitude: Double,
        languageTag: String,
        networkCountryCode: String?
    ): StoredPlace = resolve(
        stored = stored,
        latitude = latitude,
        longitude = longitude,
        languageTag = languageTag,
        lookup = PlaceLookup.Unavailable(PlaceLookup.Reason.TIMEOUT),
        networkCountryCode = networkCountryCode
    )

    /**
     * The place to save with the fix at ([latitude], [longitude]) after [lookup], which was made in
     * [languageTag].
     */
    fun resolve(
        stored: StoredPlace?,
        latitude: Double,
        longitude: Double,
        languageTag: String,
        lookup: PlaceLookup,
        networkCountryCode: String?
    ): StoredPlace {
        val sameAreaPlace = stored?.takeIf { place ->
            place.distanceToNameFrom(latitude, longitude)?.let { it <= SAME_AREA_RADIUS_METERS } ?: false
        }
        val nearbyCountry = sameAreaPlace?.countryCode
        val fallbackCountry = nearbyCountry ?: normalizeCountryCode(networkCountryCode) ?: stored?.countryCode

        if (lookup is PlaceLookup.Found && lookup.name != null) {
            return StoredPlace(
                name = lookup.name,
                countryCode = normalizeCountryCode(lookup.countryCode) ?: fallbackCountry,
                nameLatitude = latitude,
                nameLongitude = longitude,
                nameLanguageTag = lookup.languageTag
            )
        }

        val foundCountry = (lookup as? PlaceLookup.Found)?.countryCode?.let(::normalizeCountryCode)
        return if (sameAreaPlace != null) {
            // Keep the nearby name, still tied to the place it was looked up for, so the next
            // fix retries the lookup instead of treating the old name as exact.
            sameAreaPlace.copy(countryCode = foundCountry ?: fallbackCountry)
        } else {
            StoredPlace(
                name = null,
                countryCode = foundCountry ?: fallbackCountry,
                nameLatitude = null,
                nameLongitude = null,
                // Remembered so a background process names this place in the user's language later.
                nameLanguageTag = languageTag
            )
        }
    }

    /** "eg" / " EG " → "EG"; anything that isn't two letters → null. */
    fun normalizeCountryCode(code: String?): String? {
        val trimmed = code?.trim() ?: return null
        if (trimmed.length != 2 || !trimmed.all { it in 'a'..'z' || it in 'A'..'Z' }) return null
        return trimmed.uppercase()
    }

    /** Great-circle distance in meters (haversine). */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = 6_371_008.8
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * earthRadius * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude in -90.0..90.0 && longitude in -180.0..180.0

    private fun StoredPlace.distanceToNameFrom(latitude: Double, longitude: Double): Double? {
        val lat = nameLatitude ?: return null
        val lon = nameLongitude ?: return null
        return distanceMeters(lat, lon, latitude, longitude)
    }
}
