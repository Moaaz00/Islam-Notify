package com.islamnotify.location.domain

import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationResult

/**
 * The device's location, named. Results never throw. A position that was found is
 * [LocationResult.Success]; when none is found, the saved one is returned as
 * [LocationResult.Stale], or [LocationResult.Error] if nothing is saved.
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
}
