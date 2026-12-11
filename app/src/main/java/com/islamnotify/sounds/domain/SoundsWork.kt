package com.islamnotify.sounds.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import kotlinx.coroutines.flow.Flow

interface SoundsWork {
    fun startScheduling()
    /** Rebuilds enabled sounds after a saved method, DST or minute adjustment changes. */
    suspend fun onPrayerTimesChanged()
    fun cancel()
    fun getSoundsConfig(): Flow<SoundsConfig>
    suspend fun saveConfig(transform: (SoundsConfig) -> SoundsConfig)

    /**
     * Saves the next sound state of [prayerType] at once and returns it (null for a type without
     * a sound button). The sound alarms are rebuilt once, a second after the last of several
     * quick changes; that rebuild is durable work, so leaving the screen or the process dying in
     * between doesn't lose it.
     */
    suspend fun toggleSoundState(prayerType: PrayerTypes): SoundStates?
}