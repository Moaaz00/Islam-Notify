package com.islamnotify.warnings.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.islamnotify.warnings.domain.MeasuredDelays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

class StatusHideStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "status_test.preferences_pb") }
    }
    private val store by lazy { StatusHideStore(dataStore) }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun nothingHidden() = runBlocking {
        assertEquals(emptyMap<String, Long>(), store.hidden.first())
    }

    @Test
    fun hideAndForget() = runBlocking {
        store.hide("notifications_off", 100L)
        store.hide("battery_measured_5", 200L)
        assertEquals(mapOf("notifications_off" to 100L, "battery_measured_5" to 200L), store.hidden.first())

        store.hide("notifications_off", 300L)
        assertEquals(300L, store.hidden.first()["notifications_off"])

        store.forget(setOf("notifications_off", "never_hidden"))
        assertEquals(mapOf("battery_measured_5" to 200L), store.hidden.first())
    }

    @Test
    fun otherKeysInTheFileAreIgnored() = runBlocking {
        dataStore.edit { it[stringPreferencesKey("something_else")] = "x" }
        store.hide("notifications_off", 1L)
        assertEquals(mapOf("notifications_off" to 1L), store.hidden.first())
    }

    @Test
    fun batteryEpisode_isKept_andNeverReadAsAHiddenCard() = runBlocking {
        val episodes = BatteryEpisodeStore(dataStore)
        assertNull(episodes.episode())
        episodes.save(MeasuredDelays(episodeStart = 10L, lastDelayAt = 20L))
        episodes.save(MeasuredDelays(episodeStart = 10L, lastDelayAt = 30L))
        assertEquals(MeasuredDelays(10L, 30L), episodes.episode())
        assertEquals(emptyMap<String, Long>(), store.hidden.first())
    }
}
