package com.islamnotify.main.presentation

import com.islamnotify.R
import com.islamnotify.sounds.domain.SoundStates
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundStateLabelTest {

    @Test
    fun `each state the home buttons cycle through has its own name`() {
        assertEquals(R.string.home_sound_azan, soundStateLabel(SoundStates.AZAN))
        assertEquals(R.string.home_sound_notify, soundStateLabel(SoundStates.NOTIFY))
        assertEquals(R.string.home_sound_silent, soundStateLabel(SoundStates.MUTE))
    }
}
