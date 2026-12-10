package com.islamnotify.location.domain.model

/** Outcome of switching to (or refreshing) the automatic location. */
sealed interface AutomaticLocationResult {
    /** A position was found and saved as the automatic location. */
    data class Found(val locationData: LocationData) : AutomaticLocationResult

    /** No position: nothing was saved, the mode and the saved place are unchanged. */
    data class Failed(val cause: LocationFailureCause) : AutomaticLocationResult

    /** The user chose a city while the position was being found: the position was dropped. */
    data object Superseded : AutomaticLocationResult
}
