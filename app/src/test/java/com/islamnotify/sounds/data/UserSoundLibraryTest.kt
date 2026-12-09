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
}
