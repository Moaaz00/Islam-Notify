package com.islamnotify.android

import android.app.Application
import androidx.core.os.UserManagerCompat
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.common.NotificationChannelInitializer
import com.islamnotify.common.data.PrayerInputsWatcher
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.CrashReporterProvider
import dagger.hilt.android.HiltAndroidApp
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
    lateinit var alarmScheduler: AlarmScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Bridge the injected reporter to static/Room-instantiated code (see CrashReporterProvider).
        CrashReporterProvider.instance = crashReporter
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
            // Prayer Alarms: repairs any alarm left unregistered (process killed mid-ring, a ring
            // that couldn't start, force stop). Idempotent; leaves ringing/snoozed alarms as they are.
            alarmScheduler.rescheduleAllOnStart()
        }
    }
}