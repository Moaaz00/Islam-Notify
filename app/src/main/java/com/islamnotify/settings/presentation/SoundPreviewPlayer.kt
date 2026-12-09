package com.islamnotify.settings.presentation

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import com.islamnotify.common.domain.CrashReporterProvider

/**
 * Plays a sound preview in the sound picker like a well-behaved media app: it takes the audio
 * focus for as long as it plays (music pauses, then resumes), and it stops as soon as another app
 * needs the audio (a call rings, a navigation prompt, an azan starts).
 */
class SoundPreviewPlayer(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var player: MediaPlayer? = null
    private var onDone: (() -> Unit)? = null

    private val focusRequest = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(
            AudioAttributesCompat.Builder()
                .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setOnAudioFocusChangeListener { change ->
            if (change != AudioManager.AUDIOFOCUS_GAIN) stop()
        }
        .build()

    /** Plays [uri]; [onFinished] runs when it ends or is stopped for any reason. */
    fun play(uri: Uri, onFinished: () -> Unit) {
        stop()
        if (AudioManagerCompat.requestAudioFocus(audioManager, focusRequest) !=
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        ) {
            Log.d(TAG, "preview: audio focus refused (a call?), not playing")
            onFinished()
            return
        }
        onDone = onFinished
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(appContext, uri)
                setOnCompletionListener { stop() }
                prepare()
                start()
            }
        } catch (e: Exception) {
            CrashReporterProvider.instance?.recordNonFatal(e)
            stop()
        }
    }

    /** Stops the preview, if any, and gives the audio focus back. */
    fun stop() {
        player?.let {
            runCatching { if (it.isPlaying) it.stop() }
            it.release()
        }
        player = null
        AudioManagerCompat.abandonAudioFocusRequest(audioManager, focusRequest)
        onDone?.let {
            onDone = null
            it()
        }
    }

    private companion object {
        const val TAG = "SoundsFlow"
    }
}
