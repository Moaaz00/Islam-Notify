package com.islamnotify.sounds.data

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.SoundAlarmAction
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig
import com.islamnotify.sounds.utils.SoundsUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundAlarmIntentsTest {

    @Test
    fun `actions map to the intent actions the worker and receiver use`() {
        assertEquals(SoundsUtils.ACTION_AZAN_SOUND, SoundAlarmIntents.intentAction(SoundAlarmAction.AZAN))
        assertEquals(SoundsUtils.ACTION_IQAMA_SOUND, SoundAlarmIntents.intentAction(SoundAlarmAction.IQAMA))
        assertEquals(SoundsUtils.ACTION_NOTIFY_SOUND, SoundAlarmIntents.intentAction(SoundAlarmAction.NOTIFY))
        SoundAlarmAction.entries.forEach {
            assertEquals(it, SoundAlarmIntents.actionOf(SoundAlarmIntents.intentAction(it)))
        }
        assertNull(SoundAlarmIntents.actionOf(SoundsUtils.ACTION_SOUNDS_MIDNIGHT_REQUEST))
        assertNull(SoundAlarmIntents.actionOf(null))
    }

    @Test
    fun `prayer type extra is read by name`() {
        PrayerTypes.entries.forEach { assertEquals(it, SoundAlarmIntents.prayerTypeOf(it.name)) }
        assertNull(SoundAlarmIntents.prayerTypeOf("NOT_A_PRAYER"))
        assertNull(SoundAlarmIntents.prayerTypeOf(null))
    }

    @Test
    fun `an alarm is stale when the prayer's saved sound changed`() {
        val config = SoundsConfig(zuhrSoundState = SoundStates.MUTE, asrSoundState = SoundStates.NOTIFY)
        assertTrue(SoundAlarmIntents.isStale(SoundsUtils.ACTION_AZAN_SOUND, "ZUHR", config))
        assertTrue(SoundAlarmIntents.isStale(SoundsUtils.ACTION_NOTIFY_SOUND, "ZUHR", config))
        assertTrue(SoundAlarmIntents.isStale(SoundsUtils.ACTION_AZAN_SOUND, "ASR", config))
        assertFalse(SoundAlarmIntents.isStale(SoundsUtils.ACTION_NOTIFY_SOUND, "ASR", config))
        assertFalse(SoundAlarmIntents.isStale(SoundsUtils.ACTION_AZAN_SOUND, "FAJR", config))
        assertFalse(SoundAlarmIntents.isStale(SoundsUtils.ACTION_IQAMA_SOUND, "IQAMA_FAJR", config))
    }

    @Test
    fun `an alarm that can't be read is never treated as stale`() {
        val zuhrMuted = SoundsConfig(zuhrSoundState = SoundStates.MUTE)
        assertFalse(SoundAlarmIntents.isStale(SoundsUtils.ACTION_AZAN_SOUND, null, zuhrMuted))
        assertFalse(SoundAlarmIntents.isStale(SoundsUtils.ACTION_AZAN_SOUND, "UNKNOWN", zuhrMuted))
        assertFalse(SoundAlarmIntents.isStale(null, "ZUHR", zuhrMuted))
        assertFalse(SoundAlarmIntents.isStale("SOMETHING_ELSE", "ZUHR", zuhrMuted))
    }
}
