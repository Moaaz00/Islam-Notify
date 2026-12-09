package com.islamnotify.location.domain.model

/** A named place: a city picked in the search, or an earlier location kept in the recent list. */
data class NamedPlace(
    val name: String,
    val countryCode: String?,
    val latitude: Double,
    val longitude: Double,
    /** BCP-47 tag of the language [name] is written in, or null when unknown. */
    val languageTag: String?
)
