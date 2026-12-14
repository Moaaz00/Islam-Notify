package com.islamnotify.prayer_times.data

import com.islamnotify.common.data.PrayerInputs
import android.util.Log
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.PrayerDataRepository
import com.islamnotify.prayer_times.domain.PrayerDataResult
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class PrayerDataRepositoryImpl @Inject constructor(
    val prayerDataLocal: PrayerDataLocal,
    val prayerDataStore: PrayerDataStore,
    val crashReporter: CrashReporter
) : PrayerDataRepository {

    override suspend fun getPrayerDataForToday(
        latitude: Double,
        longitude: Double,
        countryCode: String?,
        preferCache: Boolean
    ): PrayerDataResult = load(null, latitude, longitude, countryCode, preferCache)

    override suspend fun getPrayerTimesForDate(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        countryCode: String?
    ): PrayerDataResult = load(date, latitude, longitude, countryCode, preferCache = false)

    private suspend fun load(
        requestedDate: LocalDate?,
        latitude: Double,
        longitude: Double,
        countryCode: String?,
        preferCache: Boolean
    ): PrayerDataResult {
        return try {
            val config = prayerDataStore.getPrayerConfig(countryCode).first()
            val prayerTimes = withContext(Dispatchers.Default) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val date = requestedDate ?: today
                val inputs = PrayerInputs(latitude, longitude, config, zone)
                val raw = cacheOperation { prayerDataStore.readPrayerTimes() }
                val cached = PrayerTimeCache.decode(inputs, raw)
                val result = prayerDataLocal.fetchPrayerTimes(
                    latitude, longitude, zone, config.method, config, date, cached, preferCache
                )
                // Browsing the calendar must never evict the startup snapshot.
                if (date == today && result.days != cached.values.toList()) {
                    cacheOperation { prayerDataStore.savePrayerTimes(PrayerTimeCache.encode(inputs, result.days)) }
                }
                result
            }
            PrayerDataResult.Success(prayerTimes)
        } catch (e: CancellationException) {
            // The calendar cancels this when the user taps another day — not a failure.
            throw e
        } catch (e: Exception) {
            // No location context attached (no country code / coordinates) — privacy.
            Log.e("FetchPrayerTimes", "getPrayerTimesForDate failed", e)
            crashReporter.recordNonFatal(e)
            PrayerDataResult.Error
        }
    }


    private suspend fun <T> cacheOperation(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        crashReporter.recordNonFatal(e)
        null
    }

    override suspend fun getPrayerConfig(countryCode: String?): PrayerConfig {
        countryCode?.let {prayerDataStore.saveAutoCalculationMethod(countryCode)}
        return prayerDataStore.getPrayerConfig(countryCode).first()
    }

    override suspend fun savePrayerConfig(prayerConfig: PrayerConfig) {
        prayerDataStore.savePrayerConfig(prayerConfig)
    }
}
