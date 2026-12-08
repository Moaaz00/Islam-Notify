package com.islamnotify.prayer_times.domain

import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.prayer_times.domain.model.PrayerTimes

/** Prayer times of an arbitrary date (the calendar), calculated from the saved location. */
sealed interface DatePrayerResult {
    data class Success(val prayerTimes: PrayerTimes, val locationData: LocationData) : DatePrayerResult

    /** The app has never found a location (the main screen is in charge of finding it). */
    data object NoLocation : DatePrayerResult
    data object Error : DatePrayerResult
}
