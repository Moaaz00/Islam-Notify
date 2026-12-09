package com.islamnotify.prayer_times.domain.model

import com.batoulapps.adhan2.CalculationMethod
import java.time.Instant
import java.time.ZoneId

data class PrayerConfig(
    var fajrOffset: Int = 0,
    var iqamaFajrOffset: Int = 25,
    var sunriseOffset: Int = 0,
    var duhaSunriseOffset: Int = 20,
    var zuhrOffset: Int = 0,
    var iqamaZuhrOffset: Int = 20,
    var asrOffset: Int = 0,
    var iqamaAsrOffset: Int = 20,
    var sunsetOffset: Int = 0,
    var iqamaSunsetOffset: Int = 15,
    var ishaOffset: Int = 0,
    var iqamaIshaOffset: Int = 20,
    var midnightOffset: Int = 0,
    var lastThirdOffset: Int = 0,
    /**
     * Daylight saving time (التوقيت الصيفي), switched by the user: every calculated time moves
     * [DST_SHIFT_MINUTES] later, on top of the per-prayer minutes. For places whose phone clock
     * doesn't follow the local summer time on its own. See [dstShiftMinutes].
     */
    var isDaylightSavingEnabled: Boolean = false,

    // Currently Active Calculation Method. Equals autoCalculationMethod if auto is enabled, and equals manualCalculationMethod otherwise
    var method: CalculationMethod = CalculationMethod.MUSLIM_WORLD_LEAGUE,
    // which calculation method to use if auto calculation is enabled
    var autoCalculationMethod: CalculationMethod? = null,
    // which calculation method to use if auto calculation is disabled
    var manualCalculationMethod: CalculationMethod = CalculationMethod.MUSLIM_WORLD_LEAGUE,

    var showNextLastThird: Boolean = true,
    var showNextMidnight: Boolean = true,
    var showNextDuha: Boolean = true,
    var showNextSunrise: Boolean = true,
    var showNextIqama: Boolean = true,
    var isAutoCalculationMethodEnabled: Boolean = true
 )

const val DST_SHIFT_MINUTES = 60

/** Minutes added to every calculated time for [PrayerConfig.isDaylightSavingEnabled]. */
val PrayerConfig.dstShiftMinutes: Int get() = if (isDaylightSavingEnabled) DST_SHIFT_MINUTES else 0

/**
 * The switch is on while the phone's time zone already observes summer time at [now]: the hour
 * may then be added twice. Only a warning, never switched off automatically: outdated time zone
 * rules on the phone are exactly why the switch exists.
 */
fun PrayerConfig.mayAddSummerHourTwice(zone: ZoneId, now: Instant): Boolean =
    isDaylightSavingEnabled && zone.rules.isDaylightSavings(now)

/**
 * The events counted down to ("next prayer"), filtered by the user's settings. The order breaks
 * ties between events at the same minute, so every "next event" calculation must use this list.
 */
fun PrayerConfig.nextEventTypes(): List<PrayerTypes> = buildList {
    addAll(listOf(PrayerTypes.FAJR, PrayerTypes.ZUHR, PrayerTypes.ASR, PrayerTypes.SUNSET, PrayerTypes.ISHA))

    if (showNextIqama) {
        addAll(
            listOf(
                PrayerTypes.IQAMA_FAJR,
                PrayerTypes.IQAMA_ZUHR,
                PrayerTypes.IQAMA_ASR,
                PrayerTypes.IQAMA_SUNSET,
                PrayerTypes.IQAMA_ISHA
            )
        )
    }

    if (showNextLastThird) add(PrayerTypes.LAST_THIRD)
    if (showNextMidnight) add(PrayerTypes.MIDNIGHT)
    if (showNextDuha) add(PrayerTypes.DUHA)
    if (showNextSunrise) add(PrayerTypes.SUNRISE)
}
