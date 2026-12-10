package com.islamnotify.android

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.islamnotify.common.data.PrayerScheduleNotifier
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.PrayerScheduleListener
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.notification.domain.NotificationWork
import com.islamnotify.sounds.domain.SoundsWork
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Android 12/12L sends this when the user allows exact alarms ("Alarms & reminders"). Everything
 * planned while they were off was registered inexactly, so every feature plans again through its
 * usual entry point: the always-on notification (if on), events, prayer sounds, and the features on
 * the prayer-schedule hook (alarms, athkar reminders).
 */
@AndroidEntryPoint
class ExactAlarmsAllowedReceiver : BroadcastReceiver() {
    @Inject lateinit var notificationWork: NotificationWork
    @Inject lateinit var eventsWork: EventsWork
    @Inject lateinit var soundsWork: SoundsWork
    @Inject lateinit var crashReporter: CrashReporter
    @Inject lateinit var prayerScheduleNotifier: PrayerScheduleNotifier

    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            intent.action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        ) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            crashReporter.log("ExactAlarmsAllowedReceiver: exact alarms allowed, planning again")
            try {
                if (notificationWork.isEnabled().first()) notificationWork.startWorkInBackground()
                eventsWork.startWork()
                // Re-registering replaces each inexact sound alarm (same PendingIntent).
                soundsWork.startScheduling()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "rescheduling failed", e)
                crashReporter.recordNonFatal(e)
            }

            // Own try: the hook's features must not depend on the code above succeeding.
            try {
                prayerScheduleNotifier.notifyChanged(PrayerScheduleListener.Reason.EXACT_ALARMS_ALLOWED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "prayer schedule hook failed", e)
                crashReporter.recordNonFatal(e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "ExactAlarmsAllowed"
    }
}
