package com.islamnotify.warnings.domain

import com.islamnotify.athkar.domain.model.AthkarSettings
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderSetting
import com.islamnotify.events.domain.EventFlags
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertFeaturesTest {

    private fun allStates(state: SoundStates, base: SoundsConfig = SoundsConfig()) = base.copy(
        fajrSoundState = state, iqamaFajrSoundState = state, sunriseSoundState = state, duhaSoundState = state,
        zuhrSoundState = state, iqamaZuhrSoundState = state, asrSoundState = state, iqamaAsrSoundState = state,
        sunsetSoundState = state, iqamaSunsetSoundState = state, ishaSoundState = state, iqamaIshaSoundState = state,
        midnightSoundState = state, lastThirdSoundState = state
    )

    @Test
    fun defaults_scheduleSounds() {
        assertTrue(AlertFeatures.prayerSoundsOn(SoundsConfig()))
    }

    @Test
    fun allMuted_noSounds() {
        assertFalse(AlertFeatures.prayerSoundsOn(allStates(SoundStates.MUTE)))
    }

    @Test
    fun azanStates_countOnlyWhileAzanIsEnabled() {
        val azanOnly = allStates(SoundStates.AZAN)
        assertTrue(AlertFeatures.prayerSoundsOn(azanOnly.copy(isAzanEnabled = true)))
        assertFalse(AlertFeatures.prayerSoundsOn(azanOnly.copy(isAzanEnabled = false)))
    }

    @Test
    fun iqamaStates_countOnlyWhileIqamaIsEnabled() {
        val iqamaOnly = allStates(SoundStates.IQAMA)
        assertTrue(AlertFeatures.prayerSoundsOn(iqamaOnly.copy(isIqamaEnabled = true)))
        assertFalse(AlertFeatures.prayerSoundsOn(iqamaOnly.copy(isIqamaEnabled = false)))
    }

    @Test
    fun oneShortSound_isEnough_evenWithAzanAndIqamaOff() {
        val config = allStates(SoundStates.MUTE).copy(
            isAzanEnabled = false, isIqamaEnabled = false, lastThirdSoundState = SoundStates.NOTIFY
        )
        assertTrue(AlertFeatures.prayerSoundsOn(config))
    }

    @Test
    fun events_needTheMasterSwitchAndOneEvent() {
        assertTrue(AlertFeatures.eventRemindersOn(EventFlags()))
        assertFalse(AlertFeatures.eventRemindersOn(EventFlags(isAllEnabled = false)))
        val none = EventFlags(
            mondayFasting = false, thursdayFasting = false, whiteDaysFasting = false, arafaFasting = false,
            tasuaFasting = false, ashoraFasting = false, shawwalFasting = false, ramadanEvent = false,
            ramdanLast10DaysEvent = false, dhuAlHijjahFirst10DaysEvent = false, fridayEvent = false,
            eidAlFitrEvent = false, eidAlAdhaEvent = false, muharramEvent = false, rajabEvent = false,
            dhuAlQidaEvent = false, dhuAlHijjahEvent = false
        )
        assertFalse(AlertFeatures.eventRemindersOn(none))
        assertTrue(AlertFeatures.eventRemindersOn(none.copy(fridayEvent = true)))
    }

    @Test
    fun athkar_anyReminderOn() {
        assertFalse(AlertFeatures.athkarRemindersOn(AthkarSettings()))
        val evening = ReminderSetting.default(ReminderKind.EVENING).copy(enabled = true)
        assertTrue(AlertFeatures.athkarRemindersOn(AthkarSettings(evening = evening)))
    }
}
