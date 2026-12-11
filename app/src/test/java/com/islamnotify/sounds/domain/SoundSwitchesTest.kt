package com.islamnotify.sounds.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Azan/Iqama switches save first, then plan the sound alarms again from the saved state. */
class SoundSwitchesTest {

    /** Records the calls in order, with the config as saved at each one. */
    private class FakeSoundsWork : SoundsWork {
        val config = MutableStateFlow(SoundsConfig())
        val calls = mutableListOf<String>()

        override fun startScheduling() {
            calls += "schedule(azan=${config.value.isAzanEnabled}, iqama=${config.value.isIqamaEnabled})"
        }

        override suspend fun saveConfig(transform: (SoundsConfig) -> SoundsConfig) {
            config.value = transform(config.value)
            calls += "save"
        }

        override suspend fun onPrayerTimesChanged() = error("not used")
        override fun cancel() = error("not used")
        override fun getSoundsConfig(): Flow<SoundsConfig> = config
        override suspend fun toggleSoundState(prayerType: PrayerTypes): SoundStates? = error("not used")
    }

    @Test
    fun azanSwitch_savesThenPlansAgain_bothWays() = runBlocking {
        val work = FakeSoundsWork()
        val switches = SoundSwitches(work)

        switches.setAzan(false)
        switches.setAzan(true)

        assertEquals(
            listOf("save", "schedule(azan=false, iqama=false)", "save", "schedule(azan=true, iqama=false)"),
            work.calls
        )
    }

    @Test
    fun iqamaSwitch_savesThenPlansAgain_andLeavesTheAzanAlone() = runBlocking {
        val work = FakeSoundsWork()
        val switches = SoundSwitches(work)

        switches.setIqama(true)

        assertEquals(listOf("save", "schedule(azan=true, iqama=true)"), work.calls)
        assertEquals(SoundsConfig(isAzanEnabled = true, isIqamaEnabled = true), work.config.value)
    }
}
