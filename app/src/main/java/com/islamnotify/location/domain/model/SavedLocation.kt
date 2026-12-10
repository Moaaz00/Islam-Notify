package com.islamnotify.location.domain.model

/** The saved location and where it comes from. */
data class SavedLocation(
    val latitude: Double,
    val longitude: Double,
    /** Null while no name is known for this place yet. */
    val name: String?,
    val countryCode: String?,
    /**
     * Epoch millis of the last successful save: the last position found (automatic) or the moment
     * the city was chosen. Reading the saved place, or a failed attempt, never changes it.
     */
    val updatedAt: Long,
    val mode: LocationMode,
    /**
     * BCP-47 tag of the language [name] is written in. Null when unknown (saved by older versions).
     * After the app's language changes, the name stays in the old language until it is looked up again.
     */
    val nameLanguageTag: String? = null
)
