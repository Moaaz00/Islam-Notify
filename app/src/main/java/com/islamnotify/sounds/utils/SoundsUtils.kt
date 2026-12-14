package com.islamnotify.sounds.utils

import android.util.Log
import com.islamnotify.common.domain.CrashReporterProvider
import com.islamnotify.prayer_times.domain.model.PrayerEntities
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.data.PrayersSoundData
import com.islamnotify.sounds.domain.stateFor
import java.time.DayOfWeek
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig

object SoundsUtils {

    const val ACTION_AZAN_SOUND = "ACTION_AZAN_SOUND"
    const val ACTION_IQAMA_SOUND = "ACTION_IQAMA_SOUND"
    const val ACTION_NOTIFY_SOUND = "ACTION_NOTIFY_SOUND"
    const val ACTION_SOUNDS_MIDNIGHT_REQUEST = "ACTION_SOUNDS_MIDNIGHT_REQUEST"
    const val REQUEST_CODE_SOUNDS_MIDNIGHT_REQUEST = 10101
    const val MIDNIGHT_WORK_REQUEST_TAG = "MIDNIGHT_WORK_REQUEST_TAG"
    const val EXTRA_PRAYER_TYPE = "prayerType"
    const val SOUNDS_NOTIFICATION_ID = 10000


    fun PrayerEntities.toSoundDataList(
        soundConfig: SoundsConfig,
        now: Long = System.currentTimeMillis()
    ): List<PrayersSoundData> {
        return PrayerTypes.entries.mapNotNull { type ->
            val state = soundConfig.stateFor(type) ?: return@mapNotNull null
            val times = days.mapNotNull { day ->
                if (type == PrayerTypes.IQAMA_ZUHR && day.date.dayOfWeek == DayOfWeek.FRIDAY) {
                    null
                } else {
                    day[type]?.toInstant()?.toEpochMilli()
                }
            }
            // A past time lets the worker cancel a registration moved into the past by an edit.
            val next = times.filter { it > now }.minOrNull() ?: times.maxOrNull()
            next?.let { PrayersSoundData(type, it, state) }
        }
    }

    fun shouldStartSoundWork(soundsConfig: SoundsConfig): Boolean {
        try{
            soundsConfig.apply {
                val azanEnabled = isAzanEnabled
                val iqamaEnabled = isIqamaEnabled
                val allMuted =
                    fajrSoundState == SoundStates.MUTE &&
                            iqamaFajrSoundState == SoundStates.MUTE &&
                            sunriseSoundState == SoundStates.MUTE &&
                            duhaSoundState == SoundStates.MUTE &&
                            zuhrSoundState == SoundStates.MUTE &&
                            iqamaZuhrSoundState == SoundStates.MUTE &&
                            asrSoundState == SoundStates.MUTE &&
                            iqamaAsrSoundState == SoundStates.MUTE &&
                            sunsetSoundState == SoundStates.MUTE &&
                            iqamaSunsetSoundState == SoundStates.MUTE &&
                            ishaSoundState == SoundStates.MUTE &&
                            iqamaIshaSoundState == SoundStates.MUTE &&
                            midnightSoundState == SoundStates.MUTE &&
                            lastThirdSoundState == SoundStates.MUTE

                return azanEnabled || iqamaEnabled || !allMuted
            }
        }catch (e: Exception){
            Log.e("SoundsFlow", "shouldStartSound: ", e)
            CrashReporterProvider.instance?.recordNonFatal(e)
            return false
        }
    }
}