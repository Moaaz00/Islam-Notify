package com.islamnotify.location.domain.model

/** Where the saved location comes from. */
enum class LocationMode {
    /** The device's position, refreshed when the app opens. */
    AUTOMATIC,

    /** A city the user picked. Device positions never replace it. */
    CHOSEN_CITY
}
