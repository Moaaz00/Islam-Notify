package com.islamnotify.sounds.domain

import javax.inject.Inject

/**
 * The Azan and Iqama on/off switches: each change is saved, then the sound alarms are planned
 * again, so a sound turned on rings today. One already set while it was off is skipped when it
 * goes off.
 */
class SoundSwitches @Inject constructor(private val soundsWork: SoundsWork) {

    suspend fun setAzan(enabled: Boolean) = change { it.copy(isAzanEnabled = enabled) }

    suspend fun setIqama(enabled: Boolean) = change { it.copy(isIqamaEnabled = enabled) }

    private suspend fun change(transform: (SoundsConfig) -> SoundsConfig) {
        soundsWork.saveConfig(transform)
        soundsWork.startScheduling()
    }
}
