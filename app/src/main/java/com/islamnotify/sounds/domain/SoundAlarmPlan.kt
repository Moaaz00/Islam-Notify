package com.islamnotify.sounds.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes

/** The kinds of sound alarm a prayer can have; each is a separate alarm. */
enum class SoundAlarmAction { AZAN, IQAMA, NOTIFY }

/** A timing edit can move a still-pending alarm into the past. Other rebuilds leave late deliveries alone. */
internal enum class SoundAlarmUpdate { REGISTER, CANCEL, KEEP }

internal fun soundAlarmUpdate(triggerAt: Long, now: Long, prayerTimesChanged: Boolean): SoundAlarmUpdate = when {
    triggerAt > now -> SoundAlarmUpdate.REGISTER
    prayerTimesChanged -> SoundAlarmUpdate.CANCEL
    else -> SoundAlarmUpdate.KEEP
}

/** The alarm a prayer in this state needs; null when it is silent. */
fun SoundStates.alarmAction(): SoundAlarmAction? = when (this) {
    SoundStates.AZAN -> SoundAlarmAction.AZAN
    SoundStates.IQAMA -> SoundAlarmAction.IQAMA
    SoundStates.NOTIFY -> SoundAlarmAction.NOTIFY
    SoundStates.MUTE -> null
}

/**
 * Alarms a prayer in this state must not have. They are left over from an earlier state (the
 * user changed the sound) and would otherwise still go off.
 */
fun SoundStates.staleAlarmActions(): List<SoundAlarmAction> =
    SoundAlarmAction.entries.filter { it != alarmAction() }

/** The saved sound state of [prayerType]; null for [PrayerTypes.EMPTY]. */
fun SoundsConfig.stateFor(prayerType: PrayerTypes): SoundStates? = when (prayerType) {
    PrayerTypes.FAJR -> fajrSoundState
    PrayerTypes.IQAMA_FAJR -> iqamaFajrSoundState
    PrayerTypes.SUNRISE -> sunriseSoundState
    PrayerTypes.DUHA -> duhaSoundState
    PrayerTypes.ZUHR -> zuhrSoundState
    PrayerTypes.IQAMA_ZUHR -> iqamaZuhrSoundState
    PrayerTypes.ASR -> asrSoundState
    PrayerTypes.IQAMA_ASR -> iqamaAsrSoundState
    PrayerTypes.SUNSET -> sunsetSoundState
    PrayerTypes.IQAMA_SUNSET -> iqamaSunsetSoundState
    PrayerTypes.ISHA -> ishaSoundState
    PrayerTypes.IQAMA_ISHA -> iqamaIshaSoundState
    PrayerTypes.MIDNIGHT -> midnightSoundState
    PrayerTypes.LAST_THIRD -> lastThirdSoundState
    PrayerTypes.EMPTY -> null
}

/**
 * Checked when a sound alarm goes off: false when the prayer's saved state no longer asks for
 * [action] (the user changed it after the alarm was set and the reschedule hasn't run yet).
 */
fun SoundsConfig.wantsSoundAlarm(action: SoundAlarmAction, prayerType: PrayerTypes): Boolean =
    stateFor(prayerType)?.alarmAction() == action
