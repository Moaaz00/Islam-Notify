package com.islamnotify.sounds.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes

/** What a tap on a home row's sound button does. */
object SoundStateCycle {

    /**
     * The state after [current] for [prayerType]: the five prayers go Azan → notification sound →
     * silent → Azan; Sunrise and the last third switch between notification sound and silent.
     * Null for types that have no sound button.
     */
    /** True for the rows that have a sound button. */
    fun hasButton(prayerType: PrayerTypes): Boolean = next(prayerType, SoundStates.MUTE) != null

    fun next(prayerType: PrayerTypes, current: SoundStates): SoundStates? = when (prayerType) {
        PrayerTypes.FAJR, PrayerTypes.ZUHR, PrayerTypes.ASR, PrayerTypes.SUNSET, PrayerTypes.ISHA ->
            when (current) {
                SoundStates.AZAN -> SoundStates.NOTIFY
                SoundStates.NOTIFY -> SoundStates.MUTE
                else -> SoundStates.AZAN
            }

        PrayerTypes.SUNRISE, PrayerTypes.LAST_THIRD ->
            when (current) {
                SoundStates.NOTIFY -> SoundStates.MUTE
                else -> SoundStates.NOTIFY
            }

        else -> null
    }
}
