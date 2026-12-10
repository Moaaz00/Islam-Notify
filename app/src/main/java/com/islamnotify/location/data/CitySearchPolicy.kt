package com.islamnotify.location.data

import com.islamnotify.location.domain.model.CityCandidate
import java.util.Locale

/** The fields of one geocoder address that the city search uses. Null when the address has none. */
data class AddressFields(
    val locality: String?,
    val adminArea: String?,
    val countryCode: String?,
    val countryName: String?,
    val latitude: Double?,
    val longitude: Double?
)

/**
 * Rules of the city search. Pure logic (no Android calls), so it is unit-tested on the JVM.
 *
 * Only cities and towns are offered: an address without a locality (a street, a region, a
 * country) is dropped. The geocoder often returns the same city several times (different streets
 * or postcodes), so rows with the same locality, region and country are shown once.
 */
object CitySearchPolicy {

    /** How many addresses to ask the geocoder for. */
    const val MAX_RESULTS = 10

    /** Searching starts from this many letters. */
    const val MIN_QUERY_LENGTH = 2

    /** Searching starts this long after typing stops. */
    const val DEBOUNCE_MILLIS = 350L

    /** The text to search for, or null while what was typed is too short to search. */
    fun searchableQuery(typed: String): String? {
        val query = typed.trim()
        return query.takeIf { it.codePointCount(0, it.length) >= MIN_QUERY_LENGTH }
    }

    /** The city rows for [addresses], in the geocoder's order, named in [languageTag]. */
    fun toCities(addresses: List<AddressFields>, languageTag: String): List<CityCandidate> {
        val seen = HashSet<List<String>>()
        return addresses.mapNotNull { address ->
            val name = address.locality.cleaned() ?: return@mapNotNull null
            val latitude = address.latitude ?: return@mapNotNull null
            val longitude = address.longitude ?: return@mapNotNull null
            if (!PlaceNamePolicy.isValidCoordinate(latitude, longitude)) return@mapNotNull null

            val adminArea = address.adminArea.cleaned()
            val countryCode = PlaceNamePolicy.normalizeCountryCode(address.countryCode)
            val countryName = address.countryName.cleaned()
            val key = listOf(name, adminArea.orEmpty(), countryCode ?: countryName.orEmpty())
                .map { it.lowercase(Locale.ROOT) }
            if (!seen.add(key)) return@mapNotNull null

            CityCandidate(
                name = name,
                adminArea = adminArea,
                countryCode = countryCode,
                countryName = countryName,
                latitude = latitude,
                longitude = longitude,
                languageTag = languageTag
            )
        }
    }

    /**
     * What to show under a result's [name] to tell it apart: its region and country, each once,
     * leaving out blanks and anything that only repeats the name ("Singapore, Singapore").
     */
    fun areaParts(name: String, adminArea: String?, country: String?): List<String> {
        val parts = mutableListOf<String>()
        listOf(adminArea, country).forEach { part ->
            val text = part.cleaned() ?: return@forEach
            if (text.equals(name.trim(), ignoreCase = true)) return@forEach
            if (parts.any { it.equals(text, ignoreCase = true) }) return@forEach
            parts += text
        }
        return parts
    }

    private fun String?.cleaned(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
