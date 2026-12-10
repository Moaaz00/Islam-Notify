package com.islamnotify.alarm.data

import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmSettings
import com.islamnotify.alarm.domain.AlarmSound
import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmSettingsStoreTest {

    private class MemoryStorage(var value: String? = null) : AlarmSettingsStore.Storage {
        override fun read(): String? = value
        override fun write(value: String) {
            this.value = value
        }
    }

    @Test
    fun `nothing saved means the defaults (today's behaviour)`() {
        val settings = AlarmSettingsStore(MemoryStorage()).current()
        assertEquals(AlarmSettings(), settings)
        assertEquals(AlarmSound.Default, settings.soundFor(AlarmKind.PRAYER))
        assertEquals(3, settings.maxSnoozes)
        assertEquals(5, settings.snoozeMinutes) // 9c6d7b1 made 5 minutes the default
    }

    @Test
    fun `saved settings survive a restart`() {
        val storage = MemoryStorage()
        AlarmSettingsStore(storage).update {
            it.copy(
                prayerSound = AlarmSound.AppRecording("azhan_alminshawy"),
                fixedSound = AlarmSound.UserFile("mxfoyxbk_Test Tone A.mp3"),
                maxSnoozes = 0,
                snoozeMinutes = 25
            )
        }
        val reloaded = AlarmSettingsStore(storage).current()
        assertEquals(AlarmSound.AppRecording("azhan_alminshawy"), reloaded.soundFor(AlarmKind.PRAYER))
        assertEquals(AlarmSound.UserFile("mxfoyxbk_Test Tone A.mp3"), reloaded.soundFor(AlarmKind.FIXED))
        assertEquals(0, reloaded.maxSnoozes)
        assertEquals(25, reloaded.snoozeMinutes)
    }

    @Test
    fun `unreadable or out-of-range values fall back to the defaults`() {
        assertEquals(AlarmSettings(), AlarmSettingsStore.decode("not json"))
        assertEquals(AlarmSettings(), AlarmSettingsStore.decode("""{"maxSnoozes":4,"snoozeMinutes":7}"""))
        assertEquals(
            AlarmSettings(snoozeMinutes = 30),
            AlarmSettingsStore.decode("""{"snoozeMinutes":30,"futureField":true}""")
        )
    }

    @Test
    fun `an out-of-range update is not saved as is`() {
        val store = AlarmSettingsStore(MemoryStorage())
        store.update { it.copy(snoozeMinutes = 12, maxSnoozes = 9) }
        assertEquals(AlarmSettings(), store.current())
    }
}
