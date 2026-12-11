package com.islamnotify.location.data

import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.AutomaticLocationResult
import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.LocationResult
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.domain.model.SavedLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gets a position from [DeviceLocationSource], names it with [PlaceInfoSource] following
 * [PlaceNamePolicy], and saves both together. In chosen-city mode it returns the chosen city and
 * never reads or saves a position (only [useAutomatic] leaves that mode).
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
     * Serializes DataStore writes ("read saved place → write", choosing a city) so concurrent
     * callers can't overwrite each other's result and a position found after a city was chosen
     * can't replace the city. Never held across a network reverse-geocoding lookup.
     */
    private val saveMutex = Mutex()

    /** Runs non-blocking reverse-geocoding lookups so foreground callers never wait on the network. */
    private val lookupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val lookupLock = Any()
    private var activeLookup: PendingLookup? = null

    /**
     * Bumped the moment a city is chosen, before waiting for [saveMutex]: a position asked for
     * before that, or still being named, is dropped instead of saved.
     */
    private val cityChoices = AtomicLong()

    private val locatingLock = Any()
    private var locatingCalls = 0
    private val locating = MutableStateFlow(false)
    override val isLocating: StateFlow<Boolean> = locating.asStateFlow()

    override suspend fun getLastKnownLocation(): LocationResult {
        chosenCity()?.let { return LocationResult.Success(it) }
        deviceLocation.unavailableCause()?.let { return savedLocationOrError(it) }

        val fix = deviceLocation.lastKnown()?.takeIfValid()
            ?: firstRunFix()
            ?: return savedLocationOrError(LocationFailureCause.GENERIC_ERROR)

        return saveAutomaticFix(fix, fromForeground = false)
    }

    override suspend fun getCurrentLocation(): LocationResult {
        chosenCity()?.let { return LocationResult.Success(it) }
        deviceLocation.unavailableCause()?.let { return savedLocationOrError(it) }

        return whileLocating {
            val fix = deviceLocation.current()?.takeIfValid()
                ?: deviceLocation.lastKnown()?.takeIfValid()

            if (fix == null) {
                crashReporter.log("LocationRepository.getCurrentLocation: no position, using the saved one")
                savedLocationOrError(LocationFailureCause.GENERIC_ERROR)
            } else {
                saveAutomaticFix(fix, fromForeground = true)
            }
        }
    }

    override suspend fun getCachedLocation(): LocationData? {
        return locationDataStore.getLocation().first()
    }

    override fun observeSavedLocation(): Flow<SavedLocation?> = locationDataStore.getSavedLocation()

    override fun accessProblem(): LocationFailureCause? = deviceLocation.unavailableCause()

    /** Filtered here too: automatic fixes can move onto a place that is in the list. */
    override fun observeRecentPlaces(): Flow<List<NamedPlace>> =
        combine(locationDataStore.getRecentPlaces(), locationDataStore.getSavedLocation()) { recent, saved ->
            if (saved == null) {
                recent
            } else {
                RecentPlacesPolicy.afterChange(
                    recent = recent,
                    previous = null,
                    currentLatitude = saved.latitude,
                    currentLongitude = saved.longitude,
                    currentName = saved.name,
                    currentCountryCode = saved.countryCode
                )
            }
        }

    override suspend fun chooseCity(city: NamedPlace): Boolean {
        if (city.name.isBlank() || !PlaceNamePolicy.isValidCoordinate(city.latitude, city.longitude)) {
            crashReporter.log("LocationRepository: chosen city has no name or invalid coordinates, not saved")
            return false
        }
        // First of all, before waiting for the lock: positions in flight must not replace the city.
        cityChoices.incrementAndGet()
        return saveMutex.withLock { saveChosenCity(city) }
    }

    private suspend fun saveChosenCity(city: NamedPlace): Boolean {
        return try {
            val name = city.name.trim()
            val countryCode = PlaceNamePolicy.normalizeCountryCode(city.countryCode)
            val recent = RecentPlacesPolicy.afterChange(
                recent = locationDataStore.getRecentPlaces().first(),
                previous = savedPlaceAsNamed(
                    saved = locationDataStore.getSavedLocation().first(),
                    stored = locationDataStore.getStoredPlace()
                ),
                currentLatitude = city.latitude,
                currentLongitude = city.longitude,
                currentName = name,
                currentCountryCode = countryCode
            )
            locationDataStore.saveLocation(
                latitude = city.latitude,
                longitude = city.longitude,
                place = StoredPlace(
                    name = name,
                    countryCode = countryCode,
                    nameLatitude = city.latitude,
                    nameLongitude = city.longitude,
                    nameLanguageTag = city.languageTag
                ),
                timestamp = System.currentTimeMillis(),
                mode = LocationMode.CHOSEN_CITY,
                recentPlaces = recent
            )
            crashReporter.log("LocationRepository: city chosen")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Not reported: may carry location data.
            crashReporter.log("LocationRepository: saving the chosen city failed")
            false
        }
    }

    override suspend fun useAutomatic(): AutomaticLocationResult {
        val choicesAtStart = cityChoices.get()
        deviceLocation.unavailableCause()?.let { return AutomaticLocationResult.Failed(it) }

        return whileLocating {
            val fix = deviceLocation.current()?.takeIfValid()
                ?: deviceLocation.lastKnown()?.takeIfValid()

            if (fix == null) {
                crashReporter.log("LocationRepository.useAutomatic: no position")
                AutomaticLocationResult.Failed(LocationFailureCause.GENERIC_ERROR)
            } else {
                val saved = saveFix(fix, fromForeground = true, replaceCityIfNoChoiceSince = choicesAtStart)
                when {
                    saved == null && cityChoices.get() != choicesAtStart -> {
                        crashReporter.log("LocationRepository.useAutomatic: a city was chosen meanwhile, position dropped")
                        AutomaticLocationResult.Superseded
                    }
                    // Automatic only counts once it is saved: the mode and place didn't change.
                    saved == null || !saved.persisted -> AutomaticLocationResult.Failed(LocationFailureCause.GENERIC_ERROR)
                    else -> AutomaticLocationResult.Found(saved.locationData)
                }
            }
        }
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

    /** [saveFix] in automatic mode; if a city was chosen meanwhile, the city is the answer. */
    private suspend fun saveAutomaticFix(fix: DeviceFix, fromForeground: Boolean): LocationResult {
        saveFix(fix, fromForeground)?.let { return LocationResult.Success(it.locationData) }
        return chosenCity()?.let { LocationResult.Success(it) }
            ?: savedLocationOrError(LocationFailureCause.GENERIC_ERROR)
    }

    /**
     * Saves [fix] immediately as the automatic location so coordinates (and prayer times) never
     * wait on reverse geocoding. When a place-name lookup is needed, foreground callers return at
     * once and let the lookup fill in the name and country asynchronously; background callers
     * (notification/sounds/events workers) share and await that same lookup outside [saveMutex]
     * so notifications carry the city name without blocking foreground saves or city choices.
     *
     * Returns null, saving nothing, when a city is chosen (or the saved mode can't be read):
     * always, or with [replaceCityIfNoChoiceSince] only if a city was chosen after that value of
     * [cityChoices] was read (otherwise the fix replaces the city). A city chosen while the fix
     * is being named also drops the late name update.
     */
    private suspend fun saveFix(
        fix: DeviceFix,
        fromForeground: Boolean,
        replaceCityIfNoChoiceSince: Long? = null
    ): SavedFix? {
        val initial = saveMutex.withLock {
            val choicesAtEntry = cityChoices.get()
            if (replaceCityIfNoChoiceSince != null && replaceCityIfNoChoiceSince != choicesAtEntry) {
                return@withLock null
            }
            val saved = try {
                locationDataStore.getSavedLocation().first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not reported: may carry location data. The mode is unknown: never risk replacing a city.
                crashReporter.log("LocationRepository: reading the saved location failed, position not saved")
                return@withLock null
            }
            if (saved?.mode == LocationMode.CHOSEN_CITY && replaceCityIfNoChoiceSince == null) return@withLock null

            val stored = readOrNull { locationDataStore.getStoredPlace() }

            // The screen decides the name's language. Background callers keep the language of the saved
            // name: their process may not know the app's language yet (see currentLanguageTag), and
            // naming the place in the system language there would make the name switch languages.
            val language = if (fromForeground) {
                placeInfo.currentLanguageTag()
            } else {
                stored?.nameLanguageTag ?: placeInfo.currentLanguageTag()
            }
            val reused = stored != null &&
                PlaceNamePolicy.canReuseWithoutLookup(stored, fix.latitude, fix.longitude, language)
            val place = if (reused) {
                stored
            } else {
                PlaceNamePolicy.immediate(
                    stored = stored,
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    languageTag = language,
                    networkCountryCode = placeInfo.networkCountryCode()
                )
            }

            // Leaving a chosen city: it goes to the recent list.
            val recent = if (saved?.mode == LocationMode.CHOSEN_CITY) {
                readOrNull { locationDataStore.getRecentPlaces().first() }?.let { recentPlaces ->
                    RecentPlacesPolicy.afterChange(
                        recent = recentPlaces,
                        previous = savedPlaceAsNamed(saved, stored),
                        currentLatitude = fix.latitude,
                        currentLongitude = fix.longitude,
                        currentName = place.name,
                        currentCountryCode = place.countryCode
                    )
                }
            } else {
                null
            }

            if (cityChoices.get() != choicesAtEntry) return@withLock null

            val locationData = LocationData(
                latitude = fix.latitude,
                longitude = fix.longitude,
                locationName = place.name,
                countryCode = place.countryCode,
                timestamp = System.currentTimeMillis()
            )

            val persisted = try {
                locationDataStore.saveLocation(
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    place = place,
                    timestamp = locationData.timestamp,
                    mode = LocationMode.AUTOMATIC,
                    recentPlaces = recent
                )
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The position is still good for this call; it just isn't saved for the next one.
                crashReporter.log("LocationRepository: saving the location failed")
                false
            }

            InitialSave(
                savedFix = SavedFix(locationData, persisted),
                needsLookup = !reused,
                language = language,
                choicesAtEntry = choicesAtEntry,
                fallbackStored = stored
            )
        } ?: return null

        if (!initial.needsLookup) return initial.savedFix

        val lookupDeferred = startOrReuseLookup(fix.latitude, fix.longitude, initial.language)
        if (fromForeground) {
            if (initial.savedFix.persisted) {
                lookupScope.launch {
                    val lookup = lookupDeferred.await()
                    applyLookup(fix, initial.language, initial.choicesAtEntry, lookup)
                }
            }
            return initial.savedFix
        }

        // Background callers (notification/sounds/events workers) wait for the shared lookup outside
        // saveMutex so notifications carry the city name without blocking UI saves or city choices.
        val lookup = lookupDeferred.await()
        if (!initial.savedFix.persisted) {
            val needsNetworkCountry = (lookup as? PlaceLookup.Found)?.countryCode == null
            val resolved = PlaceNamePolicy.resolve(
                stored = initial.fallbackStored,
                latitude = fix.latitude,
                longitude = fix.longitude,
                languageTag = initial.language,
                lookup = lookup,
                networkCountryCode = if (needsNetworkCountry) placeInfo.networkCountryCode() else null
            )
            return SavedFix(
                initial.savedFix.locationData.copy(
                    locationName = resolved.name,
                    countryCode = resolved.countryCode
                ),
                persisted = false
            )
        }
        return applyLookup(fix, initial.language, initial.choicesAtEntry, lookup)
    }

    /** Shares one in-flight lookup for concurrent callers at the same spot and language. */
    private fun startOrReuseLookup(
        latitude: Double,
        longitude: Double,
        languageTag: String
    ): Deferred<PlaceLookup> = synchronized(lookupLock) {
        val existing = activeLookup
        if (existing != null &&
            existing.result.isActive &&
            existing.languageTag.equals(languageTag, ignoreCase = true) &&
            PlaceNamePolicy.distanceMeters(existing.latitude, existing.longitude, latitude, longitude) <=
                PlaceNamePolicy.REUSE_RADIUS_METERS
        ) {
            return existing.result
        }
        val deferred = lookupScope.async {
            val lookup = placeInfo.lookup(latitude, longitude, languageTag)
            if (lookup is PlaceLookup.Unavailable) {
                crashReporter.log("LocationRepository: place lookup unavailable (${lookup.reason})")
            }
            lookup
        }
        activeLookup = PendingLookup(latitude, longitude, languageTag, deferred)
        deferred
    }

    /**
     * Writes the resolved place name and country for [fix] if the saved place is still that
     * automatic fix (no city chosen meanwhile and no far move).
     */
    private suspend fun applyLookup(
        fix: DeviceFix,
        language: String,
        choicesAtEntry: Long,
        lookup: PlaceLookup
    ): SavedFix? = saveMutex.withLock {
        if (cityChoices.get() != choicesAtEntry) return@withLock null
        val saved = readOrNull { locationDataStore.getSavedLocation().first() } ?: return@withLock null
        if (saved.mode != LocationMode.AUTOMATIC) return@withLock null
        if (PlaceNamePolicy.distanceMeters(saved.latitude, saved.longitude, fix.latitude, fix.longitude) >
            PlaceNamePolicy.REUSE_RADIUS_METERS
        ) {
            return@withLock null
        }
        val stored = readOrNull { locationDataStore.getStoredPlace() }
        val needsNetworkCountry = (lookup as? PlaceLookup.Found)?.countryCode == null
        val place = PlaceNamePolicy.resolve(
            stored = stored,
            latitude = fix.latitude,
            longitude = fix.longitude,
            languageTag = language,
            lookup = lookup,
            networkCountryCode = if (needsNetworkCountry) placeInfo.networkCountryCode() else null
        )
        val locationData = LocationData(
            latitude = saved.latitude,
            longitude = saved.longitude,
            locationName = place.name,
            countryCode = place.countryCode,
            timestamp = saved.updatedAt
        )
        if (place == stored) return@withLock SavedFix(locationData, persisted = true)
        val persisted = try {
            locationDataStore.saveLocation(
                latitude = saved.latitude,
                longitude = saved.longitude,
                place = place,
                timestamp = saved.updatedAt,
                mode = LocationMode.AUTOMATIC,
                recentPlaces = null
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            crashReporter.log("LocationRepository: saving the location failed")
            false
        }
        SavedFix(locationData, persisted)
    }

    private class PendingLookup(
        val latitude: Double,
        val longitude: Double,
        val languageTag: String,
        val result: Deferred<PlaceLookup>
    )

    private class InitialSave(
        val savedFix: SavedFix,
        val needsLookup: Boolean,
        val language: String,
        val choicesAtEntry: Long,
        val fallbackStored: StoredPlace?
    )

    /** A named fix, and whether it could be written ([persisted]). */
    private class SavedFix(val locationData: LocationData, val persisted: Boolean)

    /** The chosen city while in chosen-city mode, else null. */
    private suspend fun chosenCity(): LocationData? {
        val saved = readOrNull { locationDataStore.getSavedLocation().first() } ?: return null
        if (saved.mode != LocationMode.CHOSEN_CITY) return null
        if (!PlaceNamePolicy.isValidCoordinate(saved.latitude, saved.longitude)) return null
        return LocationData(
            latitude = saved.latitude,
            longitude = saved.longitude,
            locationName = saved.name,
            countryCode = saved.countryCode,
            timestamp = saved.updatedAt
        )
    }

    /** [saved] as a recent-list entry, or null when nothing is saved or it has no name. */
    private fun savedPlaceAsNamed(saved: SavedLocation?, stored: StoredPlace?): NamedPlace? {
        val name = saved?.name ?: return null
        return NamedPlace(
            name = name,
            countryCode = saved.countryCode,
            latitude = saved.latitude,
            longitude = saved.longitude,
            languageTag = stored?.nameLanguageTag
        )
    }

    private suspend fun savedLocationOrError(cause: LocationFailureCause): LocationResult {
        val saved = readOrNull { getCachedLocation() }

        return if (saved != null && PlaceNamePolicy.isValidCoordinate(saved.latitude, saved.longitude)) {
            LocationResult.Stale(saved, cause)
        } else {
            crashReporter.log("LocationRepository: no usable saved location (cause=$cause)")
            LocationResult.Error(cause)
        }
    }

    /** A read error is treated as "nothing saved". Not reported: it may carry location data. */
    private suspend fun <T> readOrNull(read: suspend () -> T?): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private inline fun <T> whileLocating(block: () -> T): T {
        changeLocatingCalls(+1)
        try {
            return block()
        } finally {
            changeLocatingCalls(-1)
        }
    }

    private fun changeLocatingCalls(delta: Int) = synchronized(locatingLock) {
        locatingCalls += delta
        locating.value = locatingCalls > 0
    }

    private fun DeviceFix.takeIfValid(): DeviceFix? =
        takeIf { PlaceNamePolicy.isValidCoordinate(latitude, longitude) }
}
