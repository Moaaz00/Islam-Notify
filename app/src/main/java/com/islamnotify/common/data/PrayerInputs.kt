package com.islamnotify.common.data

import com.islamnotify.location.data.LocationDataStore
import com.islamnotify.prayer_times.data.PrayerDataStore
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.dstShiftMinutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Everything that decides prayer times. Equal [fingerprint]s mean equal prayer times. */
data class PrayerInputs(
    val latitude: Double,
    val longitude: Double,
    val config: PrayerConfig,
    val zone: ZoneId
) {
    val fingerprint: String
        get() = with(config) {
            listOf(
                String.format(Locale.US, "%.4f,%.4f", latitude, longitude),
                zone.id,
                method.name,
                fajrOffset, iqamaFajrOffset, sunriseOffset, duhaSunriseOffset,
                zuhrOffset, iqamaZuhrOffset, asrOffset, iqamaAsrOffset,
                sunsetOffset, iqamaSunsetOffset, ishaOffset, iqamaIshaOffset,
                midnightOffset, lastThirdOffset
            ).joinToString("|") +
                // Only when on: keeps the (persisted) fingerprint of everyone else unchanged.
                if (dstShiftMinutes != 0) "|dst$dstShiftMinutes" else ""
        }

    companion object {
        /** Fingerprint used while no location has been saved yet. */
        const val NO_LOCATION = "no-location"
    }
}

/**
 * Reads [PrayerInputs] from *saved* data only (saved location + saved prayer settings): no GPS,
 * no geocoding, no network, no writes — unlike LocationRepository.getLastKnownLocation().
 */
@Singleton
class PrayerInputsReader @Inject constructor(
    private val locationDataStore: LocationDataStore,
    private val prayerDataStore: PrayerDataStore
) {

    /** Current inputs, or null while no location has been saved. */
    suspend fun current(zone: ZoneId = ZoneId.systemDefault()): PrayerInputs? {
        val location = locationDataStore.getLocation().first() ?: return null
        val config = prayerDataStore.getPrayerConfig(location.countryCode).first()
        return PrayerInputs(location.latitude, location.longitude, config, zone)
    }

    /** Emits whenever the saved location or prayer settings change (null without a location). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun changes(): Flow<PrayerInputs?> =
        locationDataStore.getLocation().flatMapLatest { location ->
            if (location == null) {
                flowOf(null)
            } else {
                prayerDataStore.getPrayerConfig(location.countryCode).map { config ->
                    PrayerInputs(location.latitude, location.longitude, config, ZoneId.systemDefault())
                }
            }
        }
}
