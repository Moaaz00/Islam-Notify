package com.islamnotify.sounds.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoundStateCycleTest {

    private val prayers = listOf(PrayerTypes.FAJR, PrayerTypes.ZUHR, PrayerTypes.ASR, PrayerTypes.SUNSET, PrayerTypes.ISHA)
    private val shortOnly = listOf(PrayerTypes.SUNRISE, PrayerTypes.LAST_THIRD)

    @Test
    fun `the five prayers go azan, notification sound, silent, azan`() {
        prayers.forEach { type ->
            assertEquals(SoundStates.NOTIFY, SoundStateCycle.next(type, SoundStates.AZAN))
            assertEquals(SoundStates.MUTE, SoundStateCycle.next(type, SoundStates.NOTIFY))
            assertEquals(SoundStates.AZAN, SoundStateCycle.next(type, SoundStates.MUTE))
            assertEquals(SoundStates.AZAN, SoundStateCycle.next(type, SoundStates.IQAMA))
        }
    }

    @Test
    fun `sunrise and the last third switch between notification sound and silent`() {
        shortOnly.forEach { type ->
            assertEquals(SoundStates.MUTE, SoundStateCycle.next(type, SoundStates.NOTIFY))
            assertEquals(SoundStates.NOTIFY, SoundStateCycle.next(type, SoundStates.MUTE))
            assertEquals(SoundStates.NOTIFY, SoundStateCycle.next(type, SoundStates.AZAN))
            assertEquals(SoundStates.NOTIFY, SoundStateCycle.next(type, SoundStates.IQAMA))
        }
    }

    @Test
    fun `only the seven home rows have a sound button`() {
        PrayerTypes.entries.forEach { type ->
            assertEquals(type.toString(), type in prayers || type in shortOnly, SoundStateCycle.hasButton(type))
        }
    }

    @Test
    fun `types without a sound button have no next state`() {
        (PrayerTypes.entries - prayers.toSet() - shortOnly.toSet()).forEach { type ->
            SoundStates.entries.forEach { state -> assertNull(SoundStateCycle.next(type, state)) }
        }
    }
}
