package com.islamnotify.location.data

import android.util.Log
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.data.PrayerDataStore
import com.islamnotify.prayer_times.data.PrayerDayCalculator
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime
import javax.inject.Inject

/** Today's five prayer times for a city and the method they use, shown before "Use this city". */
data class CityPreview(
    val method: CalculationMethod,
    /** Fajr, Dhuhr, Asr, Maghrib and Isha, in that order, in the phone's time zone. */
    val times: List<Pair<PrayerTypes, ZonedDateTime>>
) {
    companion object {
        /** The prayers the preview shows, in order. */
        val PRAYERS = listOf(
            PrayerTypes.FAJR,
            PrayerTypes.ZUHR,
            PrayerTypes.ASR,
            PrayerTypes.SUNSET,
            PrayerTypes.ISHA
        )

        /**
         * The preview for the point on [now]'s date, in [now]'s zone, with [config]: the same
         * calculation, method and minute adjustments as the Home screen.
         */
        fun of(
            calculator: PrayerDayCalculator,
            latitude: Double,
            longitude: Double,
            config: PrayerConfig,
            now: ZonedDateTime
        ): CityPreview {
            val day = calculator.calculate(now.toLocalDate(), latitude, longitude, config, now.zone)
            return CityPreview(
                method = config.method,
                times = PRAYERS.map { prayer ->
                    prayer to checkNotNull(day[prayer]) { "no time for $prayer" }
                }
            )
        }
    }
}

/** Builds [CityPreview]s from the user's prayer settings. Reads the settings only, never writes them. */
class CityPreviewSource @Inject constructor(
    private val prayerDataStore: PrayerDataStore,
    private val calculator: PrayerDayCalculator,
    private val crashReporter: CrashReporter
) {

    /**
     * The preview for a city in [countryCode] at ([latitude], [longitude]) today, with the method
     * the app would pick there (or the user's own, when they chose one). Null if it can't be built.
     */
    suspend fun preview(
        latitude: Double,
        longitude: Double,
        countryCode: String?,
        now: ZonedDateTime = ZonedDateTime.now()
    ): CityPreview? = try {
        // PrayerDataStore.getPrayerConfig, not the repository's: that one also saves the
        // automatic method, which must change only once a city is really chosen.
        val config = prayerDataStore.getPrayerConfig(countryCode).first()
        CityPreview.of(calculator, latitude, longitude, config, now)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "preview failed: ${e.javaClass.simpleName}")
        crashReporter.recordNonFatal(e)
        null
    }

    private companion object {
        const val TAG = "CityPreview"
    }
}
