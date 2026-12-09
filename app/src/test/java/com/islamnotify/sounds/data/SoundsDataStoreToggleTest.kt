package com.islamnotify.sounds.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.islamnotify.location.data.FakeCrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SoundsDataStoreToggleTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val crashReporter = FakeCrashReporter()
    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "sounds_test.preferences_pb") }
    }
    private val store by lazy { SoundsDataStore(dataStore, crashReporter) }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `each toggle saves and returns the next state`() = runBlocking {
        assertEquals(SoundStates.NOTIFY, store.toggleSoundState(PrayerTypes.ZUHR))
        assertEquals(SoundStates.NOTIFY, store.getConfig().first().zuhrSoundState)
        assertEquals(SoundStates.MUTE, store.toggleSoundState(PrayerTypes.ZUHR))
        assertEquals(SoundStates.AZAN, store.toggleSoundState(PrayerTypes.ZUHR))
        assertEquals(SoundStates.MUTE, store.toggleSoundState(PrayerTypes.SUNRISE))
        assertEquals(SoundStates.NOTIFY, store.toggleSoundState(PrayerTypes.SUNRISE))
    }

    @Test
    fun `fifteen quick toggles are all applied, in order`() = runBlocking {
        val cycle = listOf(SoundStates.NOTIFY, SoundStates.MUTE, SoundStates.AZAN)
        val returned = (0 until 15).map { store.toggleSoundState(PrayerTypes.FAJR) }
        assertEquals(List(15) { cycle[it % 3] }, returned)
        assertEquals(SoundStates.AZAN, store.getConfig().first().fajrSoundState) // 15 = 5 full cycles
    }

    @Test
    fun `concurrent toggles are serialised, none is lost`() = runBlocking {
        // 16 steps from AZAN on a 3-state cycle: 16 % 3 = 1 → NOTIFY.
        (0 until 16).map { async(Dispatchers.IO) { store.toggleSoundState(PrayerTypes.ISHA) } }.awaitAll()
        assertEquals(SoundStates.NOTIFY, store.getConfig().first().ishaSoundState)
    }

    @Test
    fun `types without a sound button return null and write nothing`() = runBlocking {
        val before = store.getConfig().first()
        listOf(PrayerTypes.IQAMA_ZUHR, PrayerTypes.DUHA, PrayerTypes.MIDNIGHT, PrayerTypes.EMPTY).forEach {
            assertNull(store.toggleSoundState(it))
        }
        assertEquals(before, store.getConfig().first())
    }

    @Test
    fun `an unreadable saved state restarts from the default and is reported`() = runBlocking {
        dataStore.edit { it[SoundsDataStore.Keys.ASR_SOUND_STATE] = "LOUD" }
        assertEquals(SoundStates.NOTIFY, store.toggleSoundState(PrayerTypes.ASR)) // default AZAN → NOTIFY
        assertEquals(1, crashReporter.nonFatals.size)
        assertEquals(SoundsConfig().copy(asrSoundState = SoundStates.NOTIFY), store.getConfig().first())
    }
}
