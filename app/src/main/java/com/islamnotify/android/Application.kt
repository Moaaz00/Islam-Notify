package com.islamnotify.android

import android.app.Application
import androidx.core.os.UserManagerCompat
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.islamnotify.alarm.data.AlarmAppLanguage
import com.islamnotify.common.NotificationChannelInitializer
import com.islamnotify.common.data.LocationChangeWatcher
import com.islamnotify.common.data.PrayerInputsWatcher
import com.islamnotify.common.data.PrayerScheduleNotifier
import com.islamnotify.common.domain.PrayerScheduleListener
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.CrashReporterProvider
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class Application : Application(), Configuration.Provider{
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var crashReporter: CrashReporter

    @Inject
    lateinit var channelInitializer: NotificationChannelInitializer

    @Inject
    lateinit var prayerInputsWatcher: PrayerInputsWatcher

    @Inject
    lateinit var prayerScheduleNotifier: PrayerScheduleNotifier

    @Inject
    lateinit var locationChangeWatcher: LocationChangeWatcher

    /** For work started here that must not block onCreate; lives as long as the process. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Bridge the injected reporter to static/Room-instantiated code (see CrashReporterProvider).
        CrashReporterProvider.instance = crashReporter
        // Prayer Alarms: keeps a copy of the in-app language that alarms can use before unlock.
        registerActivityLifecycleCallbacks(AlarmAppLanguage.Tracker)
        // Create channels here (not just in the UI) so background workers that post foreground
        // notifications don't crash with "Bad notification for startForeground" on a fresh install.
        // Not before the first unlock after a restart (an alarm can start the process then): the
        // language helper and normal storage aren't available yet, and the channels already
        // exist (the alarm service creates its own if needed).
        if (UserManagerCompat.isUserUnlocked(this)) channelInitializer.createNotificationChannels()
        // Re-plans features on the prayer-schedule hook when location / method / adjustments change.
        // Reads normal storage, so only once the user has unlocked (BootReceiver starts it otherwise).
        // Non-blocking: collects on its own background scope.
        if (UserManagerCompat.isUserUnlocked(this)) {
            prayerInputsWatcher.start()
            // Restarts the notification, Azan and events work when the place really changes
            // (first place saved, mode or chosen city changed, travel).
            locationChangeWatcher.start()
            // Lets every feature on the prayer-schedule hook repair what the system dropped while
            // the app wasn't running (a force stop clears all alarms). Once per process; the
            // listeners are idempotent. Errors are contained per listener by the notifier.
            appScope.launch { prayerScheduleNotifier.notifyChanged(PrayerScheduleListener.Reason.APP_START) }
        }
    }
}