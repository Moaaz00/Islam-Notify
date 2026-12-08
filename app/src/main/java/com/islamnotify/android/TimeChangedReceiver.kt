package com.islamnotify.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.islamnotify.common.data.PrayerScheduleNotifier
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.PrayerScheduleListener
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.notification.domain.NotificationWork
import com.islamnotify.sounds.domain.SoundsWork
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class TimeChangedReceiver : BroadcastReceiver() {
    @Inject
    lateinit var notificationWork: NotificationWork
    @Inject
    lateinit var eventsWork: EventsWork
    @Inject
    lateinit var soundsWork: SoundsWork
    @Inject
    lateinit var crashReporter: CrashReporter
    @Inject
    lateinit var prayerScheduleNotifier: PrayerScheduleNotifier

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action.equals(Intent.ACTION_TIME_CHANGED) || intent?.action.equals(Intent.ACTION_TIMEZONE_CHANGED)) {
            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val isEnabled = notificationWork.isEnabled().first()
                    if (isEnabled) {
                        Log.d(
                            "NotificationFlow",
                            "TimeChangedReceiver onReceive: Notification work started"
                        )
                        notificationWork.startWorkInBackground()
                    } else {
                        Log.d(
                            "NotificationFlow",
                            "TimeChangedReceiver onReceive: Notification is disabled"
                        )
                    }

                    eventsWork.startWork()
                    soundsWork.cancel()
                    soundsWork.startScheduling()
                } catch (e: Exception) {
                    Log.e("NotificationFlow", "TimeChangedReceiver onReceive: ", e)
                    crashReporter.recordNonFatal(e)
                }

                // Own try: features on the prayer-schedule hook (alarms, …) must not depend on the
                // code above succeeding.
                try {
                    prayerScheduleNotifier.notifyChanged(PrayerScheduleListener.Reason.TIME_OR_ZONE_CHANGED)
                } catch (e: Exception) {
                    Log.e("PrayerSchedule", "TimeChangedReceiver: prayer schedule hook failed", e)
                    crashReporter.recordNonFatal(e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

}