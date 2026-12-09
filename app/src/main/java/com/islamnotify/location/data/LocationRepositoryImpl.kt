package com.islamnotify.location.data

import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gets a position from [DeviceLocationSource], names it with [PlaceInfoSource] following
 * [PlaceNamePolicy], and saves both together.
 *
 * No android.* calls in here (it is unit-tested on the JVM). Breadcrumbs go to [CrashReporter] and
 * never contain coordinates, place names or country codes: no location leaves the device.
 */
@Singleton
class LocationRepositoryImpl @Inject constructor(
    private val deviceLocation: DeviceLocationSource,
    private val placeInfo: PlaceInfoSource,
    private val locationDataStore: LocationDataStore,
    private val crashReporter: CrashReporter
) : LocationRepository {

    /**
     * Serializes "read saved place → look up → save" so concurrent callers (the main screen and the
     * notification/sounds/events workers all start together) can't overwrite each other's result,
     * and the second one reuses the name the first one just looked up instead of asking again.
     */
    private val saveMutex = Mutex()

    override suspend fun getLastKnownLocation(): LocationResult {
        deviceLocation.unavailableCause()?.let { return savedLocationOrError(it) }

        val fix = deviceLocation.lastKnown()?.takeIfValid()
            ?: firstRunFix()
            ?: return savedLocationOrError(LocationFailureCause.GENERIC_ERROR)

        return saveFix(fix, fromForeground = false)
    }

    override suspend fun getCurrentLocation(): LocationResult {
        deviceLocation.unavailableCause()?.let { return savedLocationOrError(it) }

        val fix = deviceLocation.current()?.takeIfValid()
            ?: deviceLocation.lastKnown()?.takeIfValid()

        if (fix == null) {
            crashReporter.log("LocationRepository.getCurrentLocation: no position, using the saved one")
            return savedLocationOrError(LocationFailureCause.GENERIC_ERROR)
        }
        return saveFix(fix, fromForeground = true)
    }

    override suspend fun getCachedLocation(): LocationData? {
        return locationDataStore.getLocation().first()
    }

    /**
     * On a fresh install the provider usually has no last position yet and nothing is saved, so the
     * background workers started together with the main screen would fail and not plan anything
     * until the next app start. In that case (only) ask for a current position instead.
     */
    private suspend fun firstRunFix(): DeviceFix? {
        if (getCachedLocation() != null) return null
        crashReporter.log("LocationRepository.getLastKnownLocation: nothing saved yet, requesting a current position")
        return deviceLocation.current()?.takeIfValid()
    }

    private suspend fun saveFix(fix: DeviceFix, fromForeground: Boolean): LocationResult = saveMutex.withLock {
        val stored = try {
            locationDataStore.getStoredPlace()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Not reported: may carry location data. Treated as "nothing saved".
            null
        }

        // The screen decides the name's language. Background callers keep the language of the saved
        // name: their process may not know the app's language yet (see currentLanguageTag), and
        // naming the place in the system language there would make the name switch languages.
        val language = if (fromForeground) {
            placeInfo.currentLanguageTag()
        } else {
            stored?.nameLanguageTag ?: placeInfo.currentLanguageTag()
        }
        val place = if (stored != null &&
            PlaceNamePolicy.canReuseWithoutLookup(stored, fix.latitude, fix.longitude, language)
        ) {
            stored
        } else {
            val lookup = placeInfo.lookup(fix.latitude, fix.longitude, language)
            if (lookup is PlaceLookup.Unavailable) {
                crashReporter.log("LocationRepository: place lookup unavailable (${lookup.reason})")
            }
            val needsNetworkCountry = (lookup as? PlaceLookup.Found)?.countryCode == null
            PlaceNamePolicy.resolve(
                stored = stored,
                latitude = fix.latitude,
                longitude = fix.longitude,
                languageTag = language,
                lookup = lookup,
                networkCountryCode = if (needsNetworkCountry) placeInfo.networkCountryCode() else null
            )
        }

        val locationData = LocationData(
            latitude = fix.latitude,
            longitude = fix.longitude,
            locationName = place.name,
            countryCode = place.countryCode,
            timestamp = System.currentTimeMillis()
        )

        try {
            locationDataStore.saveLocation(fix.latitude, fix.longitude, place, locationData.timestamp)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The position is still good for this call; it just isn't saved for the next one.
            crashReporter.log("LocationRepository: saving the location failed")
        }

        LocationResult.Success(locationData)
    }

    private suspend fun savedLocationOrError(cause: LocationFailureCause): LocationResult {
        val saved = try {
            getCachedLocation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Not reported: may carry location data.
            null
        }

        return if (saved != null && PlaceNamePolicy.isValidCoordinate(saved.latitude, saved.longitude)) {
            LocationResult.Stale(saved, cause)
        } else {
            crashReporter.log("LocationRepository: no usable saved location (cause=$cause)")
            LocationResult.Error(cause)
        }
    }

    private fun DeviceFix.takeIfValid(): DeviceFix? =
        takeIf { PlaceNamePolicy.isValidCoordinate(latitude, longitude) }
}
