package com.islamnotify.sounds.data

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.sounds.domain.PlaybackGate
import android.media.AudioAttributes as PlatformAudioAttributes

/**
 * Plays one prayer sound (azan, iqama or notification) politely towards the rest of the phone.
 * Must be used from the main thread.
 *
 * It never sounds over:
 * - a phone call, ringing or in progress, or an internet call (WhatsApp, Telegram, Meet...),
 *   detected from [AudioManager.getMode], which needs no phone permission;
 * - a recording (voice note, video, voice recorder), detected from the active recording
 *   configurations, which also need no permission;
 * - another app holding the audio focus (an alarm clock, an assistant, a voice note).
 *
 * While one of those blocks it, the sound waits (or pauses) and starts (or resumes) once it is
 * clear; [PlaybackGate] decides when waiting has lasted too long. A navigation prompt only lowers
 * the sound. An app that takes the audio for good (the user starts music or a video) ends it.
 *
 * The sound uses USAGE_ALARM on purpose: since Android 17 that is the only usage a background
 * service started by an exact alarm may still play and request focus with.
 */
class SoundsPlayer(
    private val context: Context,
    private val crashReporter: CrashReporter,
    /** The chosen sound first, then fallbacks tried in order if one cannot be played. */
    private val sounds: List<Uri>,
    /** A short notification sound lowers other audio; the azan and iqama pause it. */
    private val shortSound: Boolean,
    private val listener: Listener
) {
    interface Listener {
        /** The sound became audible, or stopped being audible (paused, ducked to wait...). */
        fun onAudibleChanged(audible: Boolean)

        /** Playback is over for good; the player is already released. */
        fun onEnded(reason: EndReason)
    }

    enum class EndReason {
        /** The whole sound was played. */
        COMPLETED,

        /** A call, recording or focus holder kept it from playing for too long. */
        INTERRUPTED,

        /** Another app took the audio for good (the user started music or a video). */
        FOCUS_TAKEN,

        /** None of the sounds could be played. */
        ERROR
    }

    private enum class Focus { NONE, PENDING, HELD, LOST_TRANSIENT }

    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val gate = PlaybackGate(SystemClock.elapsedRealtime())

    private var player: ExoPlayer? = null
    private var soundIndex = 0
    private var released = false
    private var audible = false

    private var focus = Focus.NONE
    private var focusRequest: AudioFocusRequest? = null
    private var lastFocusAttemptMs = 0L
    private var permanentLossAtMs: Long? = null
    private var ducked = false

    private var lastBlocker: String? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null
    private var playbackCallback: Any? = null // AudioManager.AudioPlaybackCallback on API 26+
    private var modeListener: Any? = null // AudioManager.OnModeChangedListener on API 31+

    fun start() {
        if (sounds.isEmpty()) {
            end(EndReason.ERROR, "no sound to play")
            return
        }
        watchAudioActivity()
        preparePlayer()
        tick.run()
    }

    /** Stops and releases everything; [Listener.onEnded] is not called. Safe to call twice. */
    fun stop() = release()

    // ------------------------------------------------------------------ decision

    /** Runs every second as well as on every event: also the clock for [PlaybackGate]'s limits. */
    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            evaluate()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun evaluate() {
        if (released) return
        val now = SystemClock.elapsedRealtime()
        val blocker = externalBlocker()
        if (blocker != lastBlocker) {
            Log.d(TAG, "blocker: ${blocker ?: "none"}")
            lastBlocker = blocker
        }

        permanentLossAtMs?.let { lostAt ->
            if (blocker == null) {
                // A calling app often takes the focus a moment before it switches the audio mode:
                // wait briefly before deciding the user just started other audio.
                if (now - lostAt < PERMANENT_LOSS_GRACE_MS) {
                    pauseSound()
                    return
                }
                end(EndReason.FOCUS_TAKEN, "another app took the audio focus for good")
                return
            }
            // Taken by a call or a recording: an interruption. The focus is asked for again
            // once it is over.
            permanentLossAtMs = null
        }

        if (blocker == null && focus == Focus.NONE) requestFocus(now)

        val blocked = blocker != null || focus != Focus.HELD
        when (gate.decide(blocked, now)) {
            PlaybackGate.Decision.PLAY -> playSound()
            PlaybackGate.Decision.WAIT -> pauseSound()
            PlaybackGate.Decision.GIVE_UP -> end(
                EndReason.INTERRUPTED,
                "blocked too long (${blocker ?: "audio focus $focus"}), started=${gate.hasStarted}"
            )
        }
    }

    /** What, outside the audio focus, keeps the sound from playing right now; null if nothing. */
    private fun externalBlocker(): String? {
        when (val mode = audioManager.mode) {
            AudioManager.MODE_RINGTONE -> return "phone ringing"
            AudioManager.MODE_IN_CALL, MODE_CALL_SCREENING, MODE_CALL_REDIRECT -> return "phone call (mode $mode)"
            AudioManager.MODE_IN_COMMUNICATION, MODE_COMMUNICATION_REDIRECT ->
                // Some calling apps forget to reset this mode after a call: only a mode backed by
                // call audio counts, or the azan could stay silent until the next restart.
                if (callAudioActive()) return "internet call (mode $mode)"
        }
        return if (recordingActive()) "recording" else null
    }

    private fun callAudioActive(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true // can't check: trust the mode
        val callPlayback = audioManager.activePlaybackConfigurations.any {
            it.audioAttributes.usage == PlatformAudioAttributes.USAGE_VOICE_COMMUNICATION
        }
        val callCapture = audioManager.activeRecordingConfigurations.any {
            it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION
        }
        return callPlayback || callCapture
    }

    private fun recordingActive(): Boolean =
        audioManager.activeRecordingConfigurations.any { countsAsRecording(it) }

    private fun countsAsRecording(config: AudioRecordingConfiguration): Boolean {
        // "Ok Google"-style hotword listening runs all the time and is never recorded.
        if (config.clientAudioSource == AUDIO_SOURCE_HOTWORD) return false
        // A silenced client (an app in the background, the microphone switched off) hears nothing.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && config.isClientSilenced) return false
        return true
    }

    // ------------------------------------------------------------------ audio focus

    private fun requestFocus(now: Long) {
        if (now - lastFocusAttemptMs < FOCUS_RETRY_MS) return
        lastFocusAttemptMs = now
        val gain = if (shortSound) {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        } else {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        }
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = focusRequest ?: AudioFocusRequest.Builder(gain)
                .setAudioAttributes(platformAttributes())
                .setAcceptsDelayedFocusGain(true)
                // No automatic ducking: the focus change arrives here, see onFocusChange.
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(focusListener, handler)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_ALARM, gain)
        }
        focus = when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> Focus.HELD
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> Focus.PENDING
            else -> Focus.NONE // refused (e.g. during a call on old versions): retried later
        }
        Log.d(TAG, "requestFocus: result=$result -> $focus")
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // Posted: on old versions the callback may come on another thread.
        handler.post { onFocusChange(change) }
    }

    private fun onFocusChange(change: Int) {
        if (released) return
        Log.d(TAG, "onFocusChange: $change")
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                focus = Focus.HELD
                permanentLossAtMs = null
                setDucked(false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> focus = Focus.LOST_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> setDucked(true)
            AudioManager.AUDIOFOCUS_LOSS -> {
                focus = Focus.NONE
                permanentLossAtMs = SystemClock.elapsedRealtime()
                lastFocusAttemptMs = 0L
            }
        }
        evaluate()
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
        focus = Focus.NONE
    }

    private fun setDucked(value: Boolean) {
        ducked = value
        player?.volume = if (ducked) DUCK_VOLUME else 1f
    }

    // ------------------------------------------------------------------ player

    private fun preparePlayer() {
        val uri = sounds.getOrNull(soundIndex) ?: return
        player = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_ALARM)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION)
                    .build(),
                /* handleAudioFocus = */ false // handled here, see the class doc
            )
            volume = if (ducked) DUCK_VOLUME else 1f
            addListener(playerListener)
            setMediaItem(MediaItem.fromUri(uri))
            playWhenReady = false
            prepare()
        }
    }

    private fun playSound() {
        player?.playWhenReady = true
    }

    private fun pauseSound() {
        player?.playWhenReady = false
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (released || isPlaying == audible) return
            audible = isPlaying
            listener.onAudibleChanged(isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) end(EndReason.COMPLETED, null)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (released) return
            val failed = sounds.getOrNull(soundIndex)
            Log.e(TAG, "cannot play $failed", error)
            crashReporter.recordNonFatal(error, "soundUri" to failed.toString(), "soundIndex" to soundIndex)
            player?.let {
                it.removeListener(this)
                it.release()
            }
            player = null
            soundIndex++
            if (soundIndex >= sounds.size) {
                end(EndReason.ERROR, "no playable sound")
                return
            }
            preparePlayer()
            evaluate()
        }
    }

    // ------------------------------------------------------------------ watching other apps

    private fun watchAudioActivity() {
        val recording = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                evaluate()
            }
        }
        audioManager.registerAudioRecordingCallback(recording, handler)
        recordingCallback = recording

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val playback = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    evaluate()
                }
            }
            audioManager.registerAudioPlaybackCallback(playback, handler)
            playbackCallback = playback
        }

        // Before API 31 there is no mode callback: the one-second tick polls the mode.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val mode = AudioManager.OnModeChangedListener { handler.post { evaluate() } }
            audioManager.addOnModeChangedListener(context.mainExecutor, mode)
            modeListener = mode
        }
    }

    private fun unwatchAudioActivity() {
        recordingCallback?.let { audioManager.unregisterAudioRecordingCallback(it) }
        recordingCallback = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (playbackCallback as? AudioManager.AudioPlaybackCallback)?.let {
                audioManager.unregisterAudioPlaybackCallback(it)
            }
        }
        playbackCallback = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeListener as? AudioManager.OnModeChangedListener)?.let {
                audioManager.removeOnModeChangedListener(it)
            }
        }
        modeListener = null
    }

    // ------------------------------------------------------------------ ending

    private fun end(reason: EndReason, why: String?) {
        if (released) return
        Log.d(TAG, "end: $reason${why?.let { " ($it)" } ?: ""}")
        if (reason != EndReason.COMPLETED) crashReporter.log("SoundsPlayer ended: $reason ($why)")
        release()
        listener.onEnded(reason)
    }

    private fun release() {
        if (released) return
        released = true
        handler.removeCallbacksAndMessages(null)
        unwatchAudioActivity()
        player?.let {
            it.removeListener(playerListener)
            it.release()
        }
        player = null
        abandonFocus()
    }

    private fun platformAttributes(): PlatformAudioAttributes =
        PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_ALARM)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    companion object {
        private const val TAG = "SoundsFlow"
        private const val TICK_MS = 1_000L
        private const val FOCUS_RETRY_MS = 2_000L
        private const val PERMANENT_LOSS_GRACE_MS = 1_500L
        private const val DUCK_VOLUME = 0.2f

        // Mode and source values newer than minSdk, inlined so they are readable on any version.
        private const val MODE_CALL_SCREENING = 4 // AudioManager.MODE_CALL_SCREENING, API 30
        private const val MODE_CALL_REDIRECT = 5 // AudioManager.MODE_CALL_REDIRECT, API 33
        private const val MODE_COMMUNICATION_REDIRECT = 6 // AudioManager.MODE_COMMUNICATION_REDIRECT, API 33
        private const val AUDIO_SOURCE_HOTWORD = 1999 // MediaRecorder.AudioSource.HOTWORD (hidden)
    }
}
