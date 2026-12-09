package com.islamnotify.location.presentation.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.islamnotify.common.Screen
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.location.data.CityPreviewSource
import com.islamnotify.location.data.CitySearchPolicy
import com.islamnotify.location.data.PlaceInfoSource
import com.islamnotify.location.data.PlaceSearchSource
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.CityCandidate
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.presentation.toNamedPlace
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * City search: type, pick a result (or a recent place), check today's times, then "Use this city"
 * saves it as the chosen city. Searching waits [CitySearchPolicy.DEBOUNCE_MILLIS] after typing
 * stops and starts from [CitySearchPolicy.MIN_QUERY_LENGTH] letters.
 */
@HiltViewModel
class CitySearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val locationRepository: LocationRepository,
    private val searchSource: PlaceSearchSource,
    placeInfoSource: PlaceInfoSource,
    private val previewSource: CityPreviewSource,
    private val crashReporter: CrashReporter
) : ViewModel() {

    /** Read while the screen's activity is alive, so it is the app's language. */
    private val languageTag = placeInfoSource.currentLanguageTag()

    private val _state = MutableStateFlow(CitySearchUiState(supported = searchSource.isSupported()))
    val state: StateFlow<CitySearchUiState> = _state.asStateFlow()

    /** Bumped by Retry: searches the same text again. */
    private val retries = MutableStateFlow(0)

    private var previewJob: Job? = null

    init {
        // Opened for one place (Screen.PlacePreview): straight to its preview.
        if (savedStateHandle.contains(PLACE_ARGUMENT)) {
            val place = savedStateHandle.toRoute<Screen.PlacePreview>().toNamedPlace()
            _state.update { it.copy(openedForPlace = true) }
            select(place)
        }
        viewModelScope.launch {
            locationRepository.observeRecentPlaces()
                .catch { e ->
                    crashReporter.recordNonFatal(e)
                    emit(emptyList())
                }
                .collect { recent -> _state.update { it.copy(recent = recent) } }
        }
        viewModelScope.launch {
            var lastQuery: String? = null
            _state.map { CitySearchPolicy.searchableQuery(it.query) }
                .distinctUntilChanged()
                .combine(retries) { query, _ -> query }
                .collectLatest { query ->
                    // Retry searches the same text again at once; new text waits for typing to stop.
                    val retrying = query != null && query == lastQuery
                    lastQuery = query
                    search(query, debounce = !retrying)
                }
        }
    }

    fun onQueryChange(text: String) {
        _state.update { it.copy(query = text) }
    }

    fun retry() {
        retries.update { it + 1 }
    }

    fun select(city: CityCandidate) = select(city.toNamedPlace(), city.countryName)

    fun select(place: NamedPlace) = select(place, fallbackCountryName = null)

    /** Back from the preview to the results, keeping the search. Not while the city is being saved. */
    fun searchAgain() {
        if (_state.value.selection?.saving == true) return
        previewJob?.cancel()
        // From here on it is an ordinary search: Back from the next preview returns to the results.
        _state.update { it.copy(selection = null, openedForPlace = false) }
    }

    fun useCity() {
        val selection = _state.value.selection ?: return
        if (selection.saving) return
        _state.update { it.copy(selection = selection.copy(saving = true, saveFailed = false)) }
        viewModelScope.launch {
            val saved = locationRepository.chooseCity(selection.place)
            _state.update { state ->
                val current = state.selection
                when {
                    saved -> state.copy(chosen = true)
                    current == null || current.place != selection.place -> state
                    else -> state.copy(selection = current.copy(saving = false, saveFailed = true))
                }
            }
        }
    }

    private fun select(place: NamedPlace, fallbackCountryName: String?) {
        previewJob?.cancel()
        _state.update { it.copy(selection = CitySelection(place, fallbackCountryName)) }
        previewJob = viewModelScope.launch {
            val preview = previewSource.preview(place.latitude, place.longitude, place.countryCode)
            val previewState = if (preview == null) PreviewState.Unavailable else PreviewState.Ready(preview)
            _state.update { state ->
                val current = state.selection
                if (current?.place == place) state.copy(selection = current.copy(preview = previewState)) else state
            }
        }
    }

    private suspend fun search(query: String?, debounce: Boolean) {
        if (query == null) {
            _state.update { it.copy(status = CitySearchStatus.Idle) }
            return
        }
        if (!_state.value.supported) {
            _state.update { it.copy(status = CitySearchStatus.NotSupported) }
            return
        }
        if (debounce) delay(CitySearchPolicy.DEBOUNCE_MILLIS)
        _state.update { it.copy(status = CitySearchStatus.Searching) }
        val status = try {
            CitySearchStatus.of(searchSource.search(query, languageTag))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The source never throws by contract; keep the screen usable if it ever does. The
            // query is not attached: it can name where the user lives.
            crashReporter.recordNonFatal(e)
            CitySearchStatus.Failed
        }
        _state.update {
            // The geocoder can't be used after all: show it like a phone without one.
            if (status == CitySearchStatus.NotSupported) it.copy(status = status, supported = false)
            else it.copy(status = status)
        }
    }

    private companion object {
        /** A field of Screen.PlacePreview, present only on that route. */
        const val PLACE_ARGUMENT = "latitude"
    }
}
