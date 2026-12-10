package com.islamnotify.location.presentation.search

import com.islamnotify.location.data.CityPreview
import com.islamnotify.location.data.CitySearchResult
import com.islamnotify.location.domain.model.CityCandidate
import com.islamnotify.location.domain.model.NamedPlace

/** What the city search screen shows. */
data class CitySearchUiState(
    val query: String = "",
    /** False when the phone has no geocoder: only the recent places can be picked. */
    val supported: Boolean = true,
    val status: CitySearchStatus = CitySearchStatus.Idle,
    /** Earlier places (newest first), shown while nothing is searched. */
    val recent: List<NamedPlace> = emptyList(),
    /** The place being previewed before "Use this city", or null while searching. */
    val selection: CitySelection? = null,
    /** Set once the city is saved: the screen closes. */
    val chosen: Boolean = false,
    /** Opened for one place (a Recent chip): Back from its preview closes the screen. */
    val openedForPlace: Boolean = false
)

/** The search part of the screen. */
sealed interface CitySearchStatus {
    /** Nothing to search yet (fewer than two letters). */
    data object Idle : CitySearchStatus
    data object Searching : CitySearchStatus
    data class Results(val cities: List<CityCandidate>) : CitySearchStatus
    data object NoResults : CitySearchStatus
    data object Offline : CitySearchStatus
    data object Failed : CitySearchStatus
    data object NotSupported : CitySearchStatus

    companion object {
        fun of(result: CitySearchResult): CitySearchStatus = when (result) {
            is CitySearchResult.Found -> Results(result.cities)
            CitySearchResult.NoResults -> NoResults
            CitySearchResult.Offline -> Offline
            CitySearchResult.Failed -> Failed
            CitySearchResult.NotSupported -> NotSupported
        }
    }
}

/** A place picked from the results or the recent list, checked before it is saved. */
data class CitySelection(
    val place: NamedPlace,
    /** The geocoder's country name, used only when the place has no country code. */
    val fallbackCountryName: String?,
    val preview: PreviewState = PreviewState.Loading,
    val saving: Boolean = false,
    val saveFailed: Boolean = false
)

sealed interface PreviewState {
    data object Loading : PreviewState
    data class Ready(val preview: CityPreview) : PreviewState
    /** The times couldn't be worked out; the city can still be used. */
    data object Unavailable : PreviewState
}
