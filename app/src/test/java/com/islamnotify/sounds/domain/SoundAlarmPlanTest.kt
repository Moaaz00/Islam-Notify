package com.islamnotify.sounds.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundAlarmPlanTest {

    @Test
    fun `adjusting a trigger into the past removes its old registration`() {
        assertEquals(SoundAlarmUpdate.REGISTER, soundAlarmUpdate(triggerAt = 101, now = 100, prayerTimesChanged = true))
        assertEquals(SoundAlarmUpdate.CANCEL, soundAlarmUpdate(triggerAt = 99, now = 100, prayerTimesChanged = true))
        assertEquals(SoundAlarmUpdate.CANCEL, soundAlarmUpdate(triggerAt = 100, now = 100, prayerTimesChanged = true))
    }

    @Test
    fun `ordinary rebuilds allow an already due sound to finish delivery`() {
        assertEquals(SoundAlarmUpdate.KEEP, soundAlarmUpdate(triggerAt = 99, now = 100, prayerTimesChanged = false))
        assertEquals(SoundAlarmUpdate.REGISTER, soundAlarmUpdate(triggerAt = 101, now = 100, prayerTimesChanged = false))
    }


    @Test
    fun `each state needs its own alarm, silent needs none`() {
        assertEquals(SoundAlarmAction.AZAN, SoundStates.AZAN.alarmAction())
        assertEquals(SoundAlarmAction.IQAMA, SoundStates.IQAMA.alarmAction())
        assertEquals(SoundAlarmAction.NOTIFY, SoundStates.NOTIFY.alarmAction())
        assertNull(SoundStates.MUTE.alarmAction())
    }

    @Test
    fun `stale alarms are every action except the state's own`() {
        assertEquals(listOf(SoundAlarmAction.IQAMA, SoundAlarmAction.NOTIFY), SoundStates.AZAN.staleAlarmActions())
        assertEquals(listOf(SoundAlarmAction.AZAN, SoundAlarmAction.NOTIFY), SoundStates.IQAMA.staleAlarmActions())
        assertEquals(listOf(SoundAlarmAction.AZAN, SoundAlarmAction.IQAMA), SoundStates.NOTIFY.staleAlarmActions())
        assertEquals(SoundAlarmAction.entries, SoundStates.MUTE.staleAlarmActions())
    }

    @Test
    fun `stateFor reads the field of every prayer type`() {
        // One field set to NOTIFY at a time, everything else MUTE: only that type may read NOTIFY.
        val allMuted = SoundsConfig(
            fajrSoundState = SoundStates.MUTE, iqamaFajrSoundState = SoundStates.MUTE,
            sunriseSoundState = SoundStates.MUTE, duhaSoundState = SoundStates.MUTE,
            zuhrSoundState = SoundStates.MUTE, iqamaZuhrSoundState = SoundStates.MUTE,
            asrSoundState = SoundStates.MUTE, iqamaAsrSoundState = SoundStates.MUTE,
            sunsetSoundState = SoundStates.MUTE, iqamaSunsetSoundState = SoundStates.MUTE,
            ishaSoundState = SoundStates.MUTE, iqamaIshaSoundState = SoundStates.MUTE,
            midnightSoundState = SoundStates.MUTE, lastThirdSoundState = SoundStates.MUTE
        )
        val setters: Map<PrayerTypes, (SoundsConfig) -> SoundsConfig> = mapOf(
            PrayerTypes.FAJR to { c -> c.copy(fajrSoundState = SoundStates.NOTIFY) },
            PrayerTypes.IQAMA_FAJR to { c -> c.copy(iqamaFajrSoundState = SoundStates.NOTIFY) },
            PrayerTypes.SUNRISE to { c -> c.copy(sunriseSoundState = SoundStates.NOTIFY) },
            PrayerTypes.DUHA to { c -> c.copy(duhaSoundState = SoundStates.NOTIFY) },
            PrayerTypes.ZUHR to { c -> c.copy(zuhrSoundState = SoundStates.NOTIFY) },
            PrayerTypes.IQAMA_ZUHR to { c -> c.copy(iqamaZuhrSoundState = SoundStates.NOTIFY) },
            PrayerTypes.ASR to { c -> c.copy(asrSoundState = SoundStates.NOTIFY) },
            PrayerTypes.IQAMA_ASR to { c -> c.copy(iqamaAsrSoundState = SoundStates.NOTIFY) },
            PrayerTypes.SUNSET to { c -> c.copy(sunsetSoundState = SoundStates.NOTIFY) },
            PrayerTypes.IQAMA_SUNSET to { c -> c.copy(iqamaSunsetSoundState = SoundStates.NOTIFY) },
            PrayerTypes.ISHA to { c -> c.copy(ishaSoundState = SoundStates.NOTIFY) },
            PrayerTypes.IQAMA_ISHA to { c -> c.copy(iqamaIshaSoundState = SoundStates.NOTIFY) },
            PrayerTypes.MIDNIGHT to { c -> c.copy(midnightSoundState = SoundStates.NOTIFY) },
            PrayerTypes.LAST_THIRD to { c -> c.copy(lastThirdSoundState = SoundStates.NOTIFY) }
        )
        assertEquals((PrayerTypes.entries - PrayerTypes.EMPTY).toSet(), setters.keys)
        setters.forEach { (type, set) ->
            val config = set(allMuted)
            PrayerTypes.entries.filter { it != PrayerTypes.EMPTY }.forEach { other ->
                val expected = if (other == type) SoundStates.NOTIFY else SoundStates.MUTE
                assertEquals("$type set, reading $other", expected, config.stateFor(other))
            }
        }
        assertNull(allMuted.stateFor(PrayerTypes.EMPTY))
    }

    @Test
    fun `an alarm is wanted only while the prayer's saved state asks for it`() {
        val config = SoundsConfig(zuhrSoundState = SoundStates.NOTIFY, asrSoundState = SoundStates.MUTE)
        assertTrue(config.wantsSoundAlarm(SoundAlarmAction.NOTIFY, PrayerTypes.ZUHR))
        assertFalse(config.wantsSoundAlarm(SoundAlarmAction.AZAN, PrayerTypes.ZUHR))
        SoundAlarmAction.entries.forEach { assertFalse(config.wantsSoundAlarm(it, PrayerTypes.ASR)) }
        assertTrue(config.wantsSoundAlarm(SoundAlarmAction.IQAMA, PrayerTypes.IQAMA_ASR))
        assertFalse(config.wantsSoundAlarm(SoundAlarmAction.AZAN, PrayerTypes.EMPTY))
    }
}
