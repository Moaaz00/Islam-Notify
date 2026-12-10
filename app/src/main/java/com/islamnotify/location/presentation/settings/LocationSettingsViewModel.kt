package com.islamnotify.location.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.prayer_times.data.PrayerDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** What the location sheet and page show, apart from "Use my location" (its own controller). */
data class LocationSettingsUiState(
    val loaded: Boolean = false,
    val saved: SavedLocation? = null,
    /** The chosen city's calculation method; null in automatic mode. */
    val method: CalculationMethod? = null,
    val recent: List<NamedPlace> = emptyList(),
    /** Read when the screen opens or comes back: access removed, location switched off. */
    val accessProblem: LocationFailureCause? = null,
    /** The [LocationSettingsViewModel.reload] mark of the read this state comes from. */
    val readMark: Long = 0L
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LocationSettingsViewModel @Inject constructor(
    private val locationRepository: LocationRepository,
    prayerDataStore: PrayerDataStore,
    crashReporter: CrashReporter
) : ViewModel() {

    private val accessProblem = MutableStateFlow(locationRepository.accessProblem())

    private val saved = locationRepository.observeSavedLocation()
        .catch { e ->
            crashReporter.recordNonFatal(e)
            emit(null)
        }

    // Read only (no saving): the method the times of the chosen city use.
    private val method = saved.flatMapLatest { location ->
        if (location?.mode == LocationMode.CHOSEN_CITY) {
            prayerDataStore.getPrayerConfig(location.countryCode).map { it.method }
        } else {
            flowOf(null)
        }
    }.catch { e ->
        crashReporter.recordNonFatal(e)
        emit(null)
    }

    private val recent = locationRepository.observeRecentPlaces()
        .catch { e ->
            crashReporter.recordNonFatal(e)
            emit(emptyList())
        }

    /**
     * Each value starts the reads again, so every state carries the mark of the read it came from.
     * The marks are System.nanoTime() values: the clock runs on across processes, so a mark saved
     * before the process was killed is older than every read of the new process.
     */
    private val reads = MutableStateFlow(System.nanoTime())

    val state: StateFlow<LocationSettingsUiState> = reads.flatMapLatest { mark ->
        combine(saved, method, recent, accessProblem) { saved, method, recent, problem ->
            LocationSettingsUiState(
                loaded = true,
                saved = saved,
                method = method,
                recent = recent,
                accessProblem = problem,
                readMark = mark
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LocationSettingsUiState())

    /** The screen was opened or shown again. */
    fun refresh() {
        accessProblem.value = locationRepository.accessProblem()
    }

    /**
     * Reads everything shown again, and returns the read's mark: a state with that mark or a newer
     * one shows the saved place as it is now. [state] keeps its last value while no one watches
     * (and this ViewModel outlives the sheet), so a sheet opened again would otherwise first get
     * what it showed last time.
     */
    fun reload(): Long {
        refresh()
        val mark = LocationSheetRules.nextReadMark(System.nanoTime(), reads.value)
        reads.value = mark
        return mark
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
