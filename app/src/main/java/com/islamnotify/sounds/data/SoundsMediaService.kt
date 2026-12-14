package com.islamnotify.sounds.data

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media.VolumeProviderCompat
import com.islamnotify.R
import com.islamnotify.common.AppUtils
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.main.presentation.MainActivity
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.PrayerSoundTypes
import com.islamnotify.sounds.domain.SoundsConfig
import com.islamnotify.sounds.utils.SoundsUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Foreground service that plays a prayer sound: the notification, the wake lock and the ways to
 * stop it (cancel action, volume keys, media buttons). How the sound behaves towards calls,
 * recordings and other apps is [SoundsPlayer]'s job.
 */
@AndroidEntryPoint
class SoundsMediaService() : Service() {

    @Inject
    lateinit var soundsDataStore: SoundsDataStore

    @Inject
    lateinit var crashReporter: com.islamnotify.common.domain.CrashReporter
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager by lazy {
        getSystemService(AUDIO_SERVICE) as AudioManager
    }

    private var soundsPlayer: SoundsPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSessionCompat? = null
    private var action: String? = null

    /** The sound can be heard right now: only then do volume keys and media buttons stop it. */
    private var audible = false

    private val cancelAzanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action.equals(CANCEL_AZAN_ACTION)) {
                Log.d(TAG, "Cancel Azan Receiver: service stopped")
                stopByUser("cancel action")
            }
        }
    }

    private var volumeObserver: ContentObserver? = null
    private val lastVolumes = mutableMapOf<Int, Int>()
    private val monitoredStreams = listOf(
        AudioManager.STREAM_ALARM,
        AudioManager.STREAM_MUSIC,
        AudioManager.STREAM_RING,
        AudioManager.STREAM_NOTIFICATION
    )

    /**
     * Volumes are kept per output device, so plugging headphones or connecting a Bluetooth
     * speaker or car changes the volume readings without any key being pressed.
     */
    private var lastRouteChangeMs = 0L
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = onRouteChanged()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = onRouteChanged()
    }
    private var deviceCallbackRegistered = false


    companion object {
        const val TAG = "SoundsFlow"
        const val WAKE_LOCK_TAG = "IslamNotify:SoundsWakeLock"
        const val MEDIA_SESSION_TAG = "IslamNotify:MediaSession"
        /** Also sent by the alarm feature: a ringing alarm stops the azan for good. */
        const val CANCEL_AZAN_ACTION = "com.islamnotify.action.CANCEL_AZAN_INTENT"

        /** Longest wait for a call to end + the longest recording + interruptions, with margin. */
        private val WAKE_LOCK_TIMEOUT = TimeUnit.MINUTES.toMillis(20)
        private const val ROUTE_CHANGE_GRACE_MS = 2_000L
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(CANCEL_AZAN_ACTION)
        ContextCompat.registerReceiver(this, cancelAzanReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        action = intent?.action
        val localizedContext = this.getLocalizedContext()

        // to specify the prayer name
        val prayerName: String =
            intent?.getStringExtra(SoundsUtils.EXTRA_PRAYER_TYPE) ?: PrayerTypes.EMPTY.name
        val notificationData: NotificationData? = formatPrayerType(prayerName)

        val title = notificationData?.title
            ?: localizedContext.getString(R.string.sounds_default_notification_title)
        val subtitle = notificationData?.subtitle ?: String()

        val bigTextStyle = NotificationCompat.BigTextStyle()
            .setBigContentTitle(title)
            .bigText(subtitle)

        val cancelAzanIntent = Intent(CANCEL_AZAN_ACTION).apply {
            setPackage(packageName)
        }

        val cancelAzanPendingIntent = PendingIntent.getBroadcast(
            this,
            10999,
            cancelAzanIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Tap opens the app (same intent as the prayer notification); the azan keeps
        // playing — stopping it stays on the explicit cancel action below.
        // this.flags: onStartCommand's `flags` parameter shadows the Intent property here.
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder: NotificationCompat.Builder =
            NotificationCompat.Builder(this, AppUtils.SOUNDS_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.notification_icon)
                .setContentTitle(title)
                .setColor(ContextCompat.getColor(this, R.color.light_green))
                .setContentText(subtitle)
                .setStyle(bigTextStyle)
                .addAction(
                    R.drawable.ic_stop_sounds,
                    localizedContext.getString(R.string.sounds_cancel_azan),
                    cancelAzanPendingIntent
                )
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppPendingIntent)
                // Own group key, no summary: exempt from system auto-bundling.
                .setGroup(AppUtils.GROUP_AZAN)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    SoundsUtils.SOUNDS_NOTIFICATION_ID,
                    builder.build(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(SoundsUtils.SOUNDS_NOTIFICATION_ID, builder.build())
            }
        } catch (e: Exception) {
            // Without a foreground service the sound must not start at all: since Android 15
            // the focus request fails, and the system may kill the process mid-azan.
            Log.e(TAG, "Service didn't start", e)
            crashReporter.recordNonFatal(e)
            finish(detachNotification = false)
            return START_NOT_STICKY
        }

        if (intent == null || action == null) {
            Log.e(TAG, "onStartCommand: intent or action is null")
            crashReporter.log("SoundsMediaService.onStartCommand: null intent/action, stopping service")
            finish(detachNotification = false)
            return START_NOT_STICKY
        }

        val startAction = action ?: String()
        scope.launch {
            val soundsConfig = soundsDataStore.getConfig().first()
            if (action != startAction) return@launch // a newer sound arrived meanwhile
            val playInMute = soundsConfig.isPlayWhileMute

            if (playInMute) {
                startPlayback(startAction, soundsConfig)
            } else {
                when (audioManager.ringerMode) {
                    AudioManager.RINGER_MODE_NORMAL -> startPlayback(startAction, soundsConfig)

                    AudioManager.RINGER_MODE_VIBRATE -> {
                        vibrate()
                        finish(detachNotification = true)
                    }

                    else -> finish(detachNotification = true)
                }
            }
        }

        // Never replayed after the process dies: an azan that starts again minutes later, at a
        // random moment, is worse than the one that was cut.
        return START_NOT_STICKY
    }


    private fun startPlayback(action: String, soundsConfig: SoundsConfig) {
        stopPlayback() // a newer sound replaces the one playing

        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT)
            }

        mediaSession = createMediaSession()
        setupAdditionalVolumeInterceptor()

        val player = SoundsPlayer(
            context = this,
            crashReporter = crashReporter,
            sounds = soundCandidates(action, soundsConfig),
            shortSound = action == SoundsUtils.ACTION_NOTIFY_SOUND,
            listener = object : SoundsPlayer.Listener {
                override fun onAudibleChanged(audible: Boolean) = onSoundAudible(audible)

                override fun onEnded(reason: SoundsPlayer.EndReason) {
                    Log.d(TAG, "playback ended: $reason")
                    soundsPlayer = null
                    // Cut short by a call, a recording or another app: the notification stays,
                    // so the user still learns that it's prayer time.
                    val completed = reason == SoundsPlayer.EndReason.COMPLETED
                    finish(detachNotification = !completed || action == SoundsUtils.ACTION_NOTIFY_SOUND)
                }
            }
        )
        // Assigned before start(): start() may already end it (no playable sound).
        soundsPlayer = player
        player.start()
    }

    /**
     * The chosen sound, then the default recording for the same kind (see PrayerSounds.playableUris);
     * SoundsPlayer moves to the next one when a sound can't be played.
     */
    private fun soundCandidates(action: String, soundsConfig: SoundsConfig): List<Uri> {
        val uris = when (action) {
            SoundsUtils.ACTION_AZAN_SOUND ->
                PrayerSounds.playableUris(this, soundsConfig.azanSoundUriString, PrayerSoundTypes.AZAN)
            SoundsUtils.ACTION_IQAMA_SOUND ->
                PrayerSounds.playableUris(this, soundsConfig.iqamaSoundUriString, PrayerSoundTypes.IQAMA)
            else ->
                PrayerSounds.playableUris(this, soundsConfig.notifySoundUriString, PrayerSoundTypes.OTHER)
        }
        return uris.ifEmpty { listOf("android.resource://${packageName}/${R.raw.notify_sound}".toUri()) }
    }

    private fun onSoundAudible(audible: Boolean) {
        Log.d(TAG, "audible: $audible")
        this.audible = audible
        // Only a session that is playing receives the volume keys: while the sound waits (during
        // a call, for example) the keys must go to the call, not stop the azan.
        mediaSession?.let {
            it.isActive = audible
            updateMediaSessionState(
                if (audible) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
            )
        }
        if (audible) snapshotVolumes()
    }

    private fun createMediaSession() = MediaSessionCompat(this, MEDIA_SESSION_TAG).apply {
        val volumeProvider = object : VolumeProviderCompat(
            VOLUME_CONTROL_RELATIVE,
            100,
            audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        ) {
            override fun onAdjustVolume(direction: Int) {
                Log.d(TAG, "Volume Key Pressed -> Stopping Service")
                handler.post { stopByUser("volume key") }
            }
        }
        setPlaybackToRemote(volumeProvider)

        setCallback(object : MediaSessionCompat.Callback() {
            override fun onStop() {
                Log.d(TAG, "Media Session onStop: media session stopped")
                stopByUser("media button stop")
            }

            override fun onPause() {
                Log.d(TAG, "Media Session onPause: stopping service")
                stopByUser("media button pause")
            }
        })
        // Inactive until the sound is actually heard, see onSoundAudible.
        isActive = false
    }


    private fun setupAdditionalVolumeInterceptor() {
        snapshotVolumes()
        if (!deviceCallbackRegistered) {
            audioManager.registerAudioDeviceCallback(deviceCallback, handler)
            deviceCallbackRegistered = true
        }

        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                val sinceRouteChange = SystemClock.elapsedRealtime() - lastRouteChangeMs
                if (!audible || sinceRouteChange < ROUTE_CHANGE_GRACE_MS) {
                    // Not a reaction to the azan: a change during a call, or a new output device.
                    snapshotVolumes()
                    return
                }
                for (stream in monitoredStreams) {
                    val currentVolume: Int = audioManager.getStreamVolume(stream)
                    val lastVolume: Int = lastVolumes[stream] ?: currentVolume

                    if (currentVolume != lastVolume) {
                        lastVolumes[stream] = currentVolume
                        Log.d(TAG, "Content Observer (additional volume interceptor) onChange: stream $stream volume changed, stopping the service.")
                        stopByUser("volume changed")
                        break
                    }
                }
            }
        }
        volumeObserver = observer
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
    }

    private fun snapshotVolumes() {
        for (stream in monitoredStreams) {
            lastVolumes[stream] = audioManager.getStreamVolume(stream)
        }
    }

    private fun onRouteChanged() {
        lastRouteChangeMs = SystemClock.elapsedRealtime()
        snapshotVolumes()
    }


    private fun updateMediaSessionState(state: Int) {
        val mediaSessionState = PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_STOP or PlaybackStateCompat.ACTION_PLAY)
            .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1.0f)
            .build()

        mediaSession?.setPlaybackState(mediaSessionState)
    }


    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager =
                getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }

        if (vibrator.hasVibrator()) {
            val pattern = longArrayOf(0, 700, 500, 700)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }
    }

    override fun onBind(p0: Intent?): IBinder? = null

    private fun formatPrayerType(prayerName: String): NotificationData? {
        val localizedContext = this.getLocalizedContext()
        val isFriday = AppUtils.isTodayFriday()

        val (titleRes, subtitleRes) = when (prayerName) {
            PrayerTypes.FAJR.name ->
                R.string.sounds_fajr_notification_title to R.string.sounds_fajr_notification_subtitle

            PrayerTypes.IQAMA_FAJR.name ->
                R.string.sounds_iqama_fajr_notification_title to R.string.sounds_fajr_notification_subtitle

            PrayerTypes.SUNRISE.name ->
                R.string.sounds_sunrise_notification_title to R.string.sounds_sunrise_notification_subtitle

            PrayerTypes.DUHA.name ->
                R.string.sounds_duha_notification_title to R.string.sounds_duha_notification_subtitle

            PrayerTypes.ZUHR.name -> if (isFriday) {
                R.string.sounds_jummah_notification_title to R.string.sounds_jummah_notification_subtitle
            } else {
                R.string.sounds_zuhr_notification_title to R.string.sounds_zuhr_notification_subtitle
            }

            PrayerTypes.IQAMA_ZUHR.name ->
                R.string.sounds_iqama_zuhr_notification_title to R.string.sounds_zuhr_notification_subtitle

            PrayerTypes.ASR.name ->
                R.string.sounds_asr_notification_title to R.string.sounds_asr_notification_subtitle

            PrayerTypes.IQAMA_ASR.name ->
                R.string.sounds_iqama_asr_notification_title to R.string.sounds_asr_notification_subtitle

            PrayerTypes.SUNSET.name ->
                R.string.sounds_sunset_notification_title to R.string.sounds_sunset_notification_subtitle

            PrayerTypes.IQAMA_SUNSET.name ->
                R.string.sounds_iqama_sunset_notification_title to R.string.sounds_sunset_notification_subtitle

            PrayerTypes.ISHA.name ->
                R.string.sounds_isha_notification_title to R.string.sounds_isha_notification_subtitle

            PrayerTypes.IQAMA_ISHA.name ->
                R.string.sounds_iqama_isha_notification_title to R.string.sounds_isha_notification_subtitle

            PrayerTypes.MIDNIGHT.name ->
                R.string.sounds_midnight_notification_title to R.string.sounds_midnight_notification_subtitle

            PrayerTypes.LAST_THIRD.name ->
                R.string.sounds_last_third_notification_title to R.string.sounds_last_third_notification_subtitle

            else -> return null
        }

        return NotificationData(
            title = "${localizedContext.getString(R.string.sounds_notification_starting_sentence)} ${
                localizedContext.getString(
                    titleRes
                )
            }",
            subtitle = localizedContext.getString(subtitleRes)
        )
    }

    /** Releases the player, the session, the watchers and the wake lock. Safe to call twice. */
    private fun stopPlayback() {
        soundsPlayer?.stop()
        soundsPlayer = null
        audible = false

        mediaSession?.let {
            it.isActive = false
            it.release()
        }
        mediaSession = null

        volumeObserver?.let { contentResolver.unregisterContentObserver(it) }
        volumeObserver = null
        if (deviceCallbackRegistered) {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
            deviceCallbackRegistered = false
        }

        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        Log.d(TAG, "stopPlayback: finished")
    }

    /** The user stopped the sound (cancel action, volume key, media button). */
    private fun stopByUser(how: String) {
        Log.d(TAG, "stopped by the user: $how")
        finish(detachNotification = action == SoundsUtils.ACTION_NOTIFY_SOUND)
    }

    /**
     * Stops the sound and the service. A detached notification stays in the shade after the
     * service is gone; otherwise it goes away with the service.
     */
    private fun finish(detachNotification: Boolean) {
        stopPlayback()
        if (detachNotification) stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        stopPlayback()
        try {
            this.unregisterReceiver(cancelAzanReceiver)
        }catch (e: Exception){
            Log.w(TAG, "onDestroy: receiver already registered")
            crashReporter.recordNonFatal(e)
        }
        super.onDestroy()
    }

    override fun onTimeout(startId: Int) {
        scope.cancel()
        finish(detachNotification = true)
        super.onTimeout(startId)
    }
}

data class NotificationData(
    var title: String,
    var subtitle: String
)
