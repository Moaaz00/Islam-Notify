package com.islamnotify.location.domain.model

/** A city or town found by the city search: one row of the results. */
data class CityCandidate(
    /** The city or town (the address's locality). */
    val name: String,
    /** Region, state or governorate, shown under the name to tell same-named cities apart. */
    val adminArea: String?,
    /** ISO 3166 country code in upper case, or null when the geocoder gave none. */
    val countryCode: String?,
    /** The country as the geocoder named it, in the search language. */
    val countryName: String?,
    val latitude: Double,
    val longitude: Double,
    /** BCP-47 tag of the language the names are written in. */
    val languageTag: String
) {
    /** What gets saved when the user picks this city. */
    fun toNamedPlace(): NamedPlace = NamedPlace(
        name = name,
        countryCode = countryCode,
        latitude = latitude,
        longitude = longitude,
        languageTag = languageTag
    )
}
