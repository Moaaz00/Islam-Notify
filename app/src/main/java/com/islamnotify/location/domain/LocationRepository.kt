package com.islamnotify.location.domain

import com.islamnotify.location.domain.model.AutomaticLocationResult
import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationResult
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.domain.model.SavedLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The location prayer times are calculated for: the device's position, named (automatic mode), or
 * a city the user chose (chosen-city mode). Results never throw. A position that was found is
 * [LocationResult.Success]; when none is found, the saved one is returned as
 * [LocationResult.Stale], or [LocationResult.Error] if nothing is saved.
 *
 * In chosen-city mode the device's position is never read and never saved: every call returns the
 * chosen city as [LocationResult.Success]. Only [useAutomatic] leaves that mode.
 *
 * About [LocationData.locationName]: a connection problem never replaces a known name with null,
 * and a name is never shown for a place far (> 25 km) from where it was looked up. It is null
 * only when no name is known for this area yet; a later call fills it in once a lookup succeeds.
 */
interface LocationRepository {

    /**
     * For background work: the provider's last known position (no new GPS request), or, on a fresh
     * install with nothing saved yet, a current position.
     */
    suspend fun getLastKnownLocation(): LocationResult

    /** For the screen: a current position (a recent one is reused), else the last known one. */
    suspend fun getCurrentLocation(): LocationResult

    /** The saved location only: no position request, no network. */
    suspend fun getCachedLocation(): LocationData?

    /** The saved location with its mode; null while no location is saved. No position request. */
    fun observeSavedLocation(): Flow<SavedLocation?>

    /** True while a position is being found for the screen ([getCurrentLocation], [useAutomatic]). */
    val isLocating: StateFlow<Boolean>

    /** Why no position can be read right now (permission, location switched off), or null if it can. */
    fun accessProblem(): LocationFailureCause?

    /** Earlier places, newest first, never including the current one. */
    fun observeRecentPlaces(): Flow<List<NamedPlace>>

    /**
     * Saves [city] as the location, in chosen-city mode. The previous place goes to the recent list,
     * and a position still being found is dropped. Returns false if it couldn't be saved.
     */
    suspend fun chooseCity(city: NamedPlace): Boolean

    /**
     * Finds the device's position and, only if one is found, saves it in automatic mode. Until then
     * the mode and the saved place stay as they are.
     */
    suspend fun useAutomatic(): AutomaticLocationResult
}
