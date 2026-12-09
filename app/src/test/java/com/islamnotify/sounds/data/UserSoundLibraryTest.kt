package com.islamnotify.sounds.data

import org.junit.Assert.assertEquals
import org.junit.Test

class UserSoundLibraryTest {

    @Test
    fun `title drops the stamp and the extension`() {
        assertEquals("Surah Al-Mulk", UserSoundLibrary.title("lq3k2x_Surah Al-Mulk.mp3"))
        assertEquals("أذان مكة", UserSoundLibrary.title("lq3k2x_أذان مكة.m4a"))
        assertEquals("my_sound", UserSoundLibrary.title("lq3k2x_my_sound.ogg"))
        assertEquals("no extension", UserSoundLibrary.title("lq3k2x_no extension"))
    }

    @Test
    fun `phone tones are named by their title, keeping the file's extension`() {
        assertEquals("Copycat.ogg", UserSoundLibrary.nameFor("Copycat", "sound_picker_track_57.ogg", "57"))
        assertEquals("Copycat.ogg", UserSoundLibrary.nameFor("Copycat.ogg", "sound_picker_track_57.ogg", "57"))
        assertEquals("Copycat", UserSoundLibrary.nameFor("Copycat", null, "57"))
    }

    @Test
    fun `without a title the file name is kept`() {
        assertEquals("Test Tone A.mp3", UserSoundLibrary.nameFor(null, "Test Tone A.mp3", "msf:12"))
        assertEquals("Test Tone A.mp3", UserSoundLibrary.nameFor("  ", "Test Tone A.mp3", "msf:12"))
        assertEquals("msf:12", UserSoundLibrary.nameFor(null, null, "msf:12"))
    }
}
