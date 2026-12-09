package com.islamnotify.warnings.domain

import com.islamnotify.athkar.domain.model.AthkarSettings
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.events.domain.EventFlags
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig

/** Whether each kind of alert is turned on, from the features' own settings. */
object AlertFeatures {

    /** Mirrors what SoundsWorker schedules: Azan/Iqama only while enabled, short sounds always. */
    fun prayerSoundsOn(config: SoundsConfig): Boolean = with(config) {
        listOf(
            fajrSoundState, iqamaFajrSoundState, sunriseSoundState, duhaSoundState,
            zuhrSoundState, iqamaZuhrSoundState, asrSoundState, iqamaAsrSoundState,
            sunsetSoundState, iqamaSunsetSoundState, ishaSoundState, iqamaIshaSoundState,
            midnightSoundState, lastThirdSoundState
        ).any { state ->
            when (state) {
                SoundStates.AZAN -> isAzanEnabled
                SoundStates.IQAMA -> isIqamaEnabled
                SoundStates.NOTIFY -> true
                SoundStates.MUTE -> false
            }
        }
    }

    fun eventRemindersOn(flags: EventFlags): Boolean =
        flags.isAllEnabled && EventsUtils.areAnySubEventsEnabled(flags)

    fun athkarRemindersOn(settings: AthkarSettings): Boolean =
        ReminderKind.entries.any { settings.reminder(it).enabled }
}
