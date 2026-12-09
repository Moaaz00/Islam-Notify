package com.islamnotify.alarm.data

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import androidx.core.os.UserManagerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.sounds.data.UserSoundLibrary
import android.media.AudioAttributes as PlatformAudioAttributes
import androidx.media3.common.AudioAttributes as Media3AudioAttributes

/**
 * Plays one ring: looping sound on the alarm stream (optionally rising over 30 s), vibration,
 * audio focus, and call handling. Must be used from the main thread.
 *
 * Calls are detected from [AudioManager.getMode], which covers phone and internet calls without
 * any phone permission:
 * - phone ringing (incoming call): sound and vibration pause so the call can be heard;
 * - in a call: a soft beep in the earpiece every few seconds instead of the alarm;
 * - back to normal: the alarm sound and vibration resume.
 * Other audio-focus losses (music, navigation, another alarm) are ignored: the alarm keeps ringing.
 */
class AlarmAudio(
    private val context: Context,
    private val crashReporter: CrashReporter,
    private val onCallStateChanged: (inCall: Boolean) -> Unit
) {
    private enum class Mode { NORMAL, PHONE_RINGING, IN_CALL }

    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var player: ExoPlayer? = null
    private var candidates: List<Uri> = emptyList()
    private var candidateIndex = 0
    private var vibrate = true
    private var gentleStart = true
    private var volume = 1f
    private var mode = Mode.NORMAL
    private var vibrating = false
    private var focusRequest: AudioFocusRequest? = null
    private var toneGenerator: ToneGenerator? = null
    private var modeListener: Any? = null // AudioManager.OnModeChangedListener on API 31+
    private var released = false
    private var rampScheduled = false
    private var focusGranted = false

    fun start(sound: AlarmSound, vibrate: Boolean, gentleStart: Boolean) {
        this.vibrate = vibrate
        this.gentleStart = gentleStart
        candidates = soundCandidates(sound)
        volume = if (gentleStart) RAMP_START else 1f
        requestFocus()
        watchCallState()
        applyMode(currentMode(), force = true)
    }

    fun stop() {
        if (released) return
        released = true
        handler.removeCallbacksAndMessages(null)
        stopBeeps()
        stopVibration()
        player?.release()
        player = null
        unwatchCallState()
        abandonFocus()
    }

    // ------------------------------------------------------------------ modes

    private fun currentMode(): Mode = when (audioManager.mode) {
        AudioManager.MODE_RINGTONE -> Mode.PHONE_RINGING
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> Mode.IN_CALL
        MODE_CALL_SCREENING, MODE_CALL_REDIRECT, MODE_COMMUNICATION_REDIRECT -> Mode.IN_CALL
        else -> Mode.NORMAL
    }

    private fun applyMode(newMode: Mode, force: Boolean = false) {
        if (released || (!force && newMode == mode)) return
        mode = newMode
        Log.d(TAG, "applyMode: $newMode")
        when (newMode) {
            Mode.NORMAL -> {
                stopBeeps()
                if (!focusGranted) requestFocus() // may have been refused during a call
                playSound()
                if (vibrate) startVibration()
            }
            Mode.PHONE_RINGING -> {
                player?.pause()
                stopVibration()
                stopBeeps()
            }
            Mode.IN_CALL -> {
                player?.pause()
                stopVibration()
                startBeeps()
            }
        }
        onCallStateChanged(newMode != Mode.NORMAL)
    }

    private fun watchCallState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { handler.post { applyMode(currentMode()) } }
            audioManager.addOnModeChangedListener(context.mainExecutor, listener)
            modeListener = listener
        } else {
            handler.postDelayed(object : Runnable {
                override fun run() {
                    if (released) return
                    applyMode(currentMode())
                    handler.postDelayed(this, MODE_POLL_MS)
                }
            }, MODE_POLL_MS)
        }
    }

    private fun unwatchCallState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeListener as? AudioManager.OnModeChangedListener)?.let {
                audioManager.removeOnModeChangedListener(it)
            }
        }
        modeListener = null
    }

    // ------------------------------------------------------------------ sound

    private fun playSound() {
        val existing = player
        if (existing != null) {
            existing.play()
            return
        }
        val uri = candidates.getOrNull(candidateIndex) ?: run {
            Log.e(TAG, "no playable alarm sound; vibration only")
            return
        }
        val exo = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                Media3AudioAttributes.Builder()
                    .setUsage(C.USAGE_ALARM)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION)
                    .build(),
                /* handleAudioFocus = */ false // focus is managed here, see class doc
            )
            repeatMode = Player.REPEAT_MODE_ALL
            volume = this@AlarmAudio.volume
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e(TAG, "cannot play $uri, trying the next sound", error)
                    crashReporter.recordNonFatal(error, "alarmSoundIndex" to candidateIndex)
                    player?.release()
                    player = null
                    candidateIndex++
                    if (!released && mode == Mode.NORMAL) playSound()
                }
            })
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
        player = exo
        if (gentleStart && volume < 1f) scheduleRamp()
    }

    /** Once per ring: a fallback to the next sound keeps the same ramp. */
    private fun scheduleRamp() {
        if (rampScheduled) return
        rampScheduled = true
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (released) return
                volume = (volume + RAMP_STEP).coerceAtMost(1f)
                player?.volume = volume
                if (volume < 1f) handler.postDelayed(this, RAMP_INTERVAL_MS)
            }
        }, RAMP_INTERVAL_MS)
    }

    /**
     * The chosen sound first, then safe fallbacks so something always plays. Each failing
     * candidate costs ~3 s of silence, so the order matters:
     * - before the first unlock after a restart, phone sounds can't be read at all: only the
     *   app's own recordings and the user's added sounds (kept in device-protected storage, see
     *   UserSoundLibrary) are tried;
     * - otherwise the actual default alarm tone comes before Settings' alias for it (the alias
     *   fails to open in ExoPlayer on tested devices).
     */
    private fun soundCandidates(sound: AlarmSound): List<Uri> {
        val appFallback = "android.resource://${context.packageName}/${R.raw.notify_sound}".toUri()
        val resolved = if (sound is AlarmSound.Default) AlarmDefaults.DEFAULT_SOUND else sound
        if (!UserManagerCompat.isUserUnlocked(context)) {
            val chosenLocked = when (resolved) {
                is AlarmSound.AppRecording -> rawUri(resolved.entryName)
                is AlarmSound.UserFile -> userFileUri(resolved.fileName)
                else -> null
            }
            return listOfNotNull(chosenLocked, appFallback).distinct()
        }
        val actualDefault = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
        val chosen = when (resolved) {
            is AlarmSound.AppRecording -> rawUri(resolved.entryName)
            is AlarmSound.DeviceTone ->
                if (resolved.uri == AlarmDefaults.DEVICE_DEFAULT_ALARM_URI) actualDefault else resolved.uri.toUri()
            is AlarmSound.UserFile -> userFileUri(resolved.fileName)
            AlarmSound.Default -> null
        }
        return listOfNotNull(
            chosen,
            actualDefault,
            Settings.System.DEFAULT_ALARM_ALERT_URI,
            // Last resort, always readable: one of the app's own sounds (never the phone ringtone).
            appFallback
        ).distinct()
    }

    /** Null when the file was deleted: the next candidate plays instead. */
    private fun userFileUri(fileName: String): Uri? =
        UserSoundLibrary.file(context, fileName)?.let(Uri::fromFile)

    @Suppress("DiscouragedApi") // recordings are stored by entry name because ids change between builds
    private fun rawUri(entryName: String): Uri? {
        val id = context.resources.getIdentifier(entryName, "raw", context.packageName)
        return if (id == 0) null else "android.resource://${context.packageName}/$id".toUri()
    }

    // ------------------------------------------------------------------ vibration

    private fun startVibration() {
        val v = vibrator ?: return
        if (vibrating || !v.hasVibrator()) return
        vibrating = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = if (v.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(
                    VIBRATION_PATTERN,
                    intArrayOf(0, VIBRATION_AMPLITUDE, 0),
                    0
                )
            } else {
                VibrationEffect.createWaveform(VIBRATION_PATTERN, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                v.vibrate(effect, attrs)
            } else {
                val attrs = PlatformAudioAttributes.Builder()
                    .setUsage(PlatformAudioAttributes.USAGE_ALARM)
                    .setContentType(PlatformAudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                v.vibrate(effect, attrs)
            }
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(VIBRATION_PATTERN, 0)
        }
    }

    private fun stopVibration() {
        if (!vibrating) return
        vibrating = false
        vibrator?.cancel()
    }

    // ------------------------------------------------------------------ in-call beeps

    private val beep = object : Runnable {
        override fun run() {
            if (released || mode != Mode.IN_CALL) return
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, BEEP_MS)
            } catch (e: RuntimeException) {
                Log.w(TAG, "in-call beep failed", e)
            }
            handler.postDelayed(this, BEEP_INTERVAL_MS)
        }
    }

    private fun startBeeps() {
        if (toneGenerator == null) {
            toneGenerator = try {
                ToneGenerator(AudioManager.STREAM_VOICE_CALL, IN_CALL_BEEP_VOLUME)
            } catch (e: RuntimeException) {
                Log.w(TAG, "no tone generator", e)
                null
            }
        }
        handler.removeCallbacks(beep)
        handler.post(beep)
    }

    private fun stopBeeps() {
        handler.removeCallbacks(beep)
        toneGenerator?.release()
        toneGenerator = null
    }

    // ------------------------------------------------------------------ focus

    private fun requestFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_ALARM)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setOnAudioFocusChangeListener { /* ignored on purpose, see class doc */ }
                .build()
            focusRequest = request
            focusGranted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            focusGranted = audioManager.requestAudioFocus(
                null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    private companion object {
        const val TAG = "AlarmFlow"
        const val RAMP_START = 0.1f
        const val RAMP_INTERVAL_MS = 1_000L
        const val RAMP_STEP = 0.03f // 0.1 -> 1.0 in 30 s
        const val MODE_POLL_MS = 2_000L
        const val BEEP_MS = 300
        const val BEEP_INTERVAL_MS = 4_000L
        const val IN_CALL_BEEP_VOLUME = 50 // 0..100, relative to the call volume
        // Gentle 1.5 s vibration, 1.5 s silence, repeating at moderate amplitude (~53%).
        val VIBRATION_PATTERN = longArrayOf(0L, 1_500L, 1_500L)
        const val VIBRATION_AMPLITUDE = 135

        // AudioManager modes added after minSdk; values are stable platform constants.
        const val MODE_CALL_SCREENING = 4 // API 30
        const val MODE_CALL_REDIRECT = 5 // API 33
        const val MODE_COMMUNICATION_REDIRECT = 6 // API 33
    }
}
