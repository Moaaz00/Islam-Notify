package com.islamnotify.alarm.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Receives the alarm clock firing, and "Dismiss" on a snoozed alarm's notification. */
@AndroidEntryPoint
class AlarmRingReceiver : BroadcastReceiver() {

    @Inject lateinit var session: AlarmRingingSession
    @Inject lateinit var scheduler: AlarmScheduler
    @Inject lateinit var crashReporter: CrashReporter
    @Inject lateinit var deliveryLog: DeliveryLog

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        if (alarmId < 0) return
        when (intent.action) {
            ACTION_RING -> {
                Log.d(TAG, "ring: alarm $alarmId")
                // Mark first, so a concurrent reschedule doesn't treat this ring as missed.
                session.markIncoming(alarmId)
                deliveryLog.firedInBackground(DeliveryKey.alarm(alarmId)) // the ringing service keeps the process alive
                try {
                    // Allowed from the background: an alarm-clock alarm just fired for this app.
                    AlarmRingingService.start(context, alarmId)
                } catch (e: Exception) {
                    // E.g. Android 12 with exact alarms off: an inexact alarm doesn't allow
                    // starting a foreground service. Report it as missed and register the next ring.
                    Log.e(TAG, "could not start the ringing service", e)
                    crashReporter.recordNonFatal(e)
                    val pending = goAsync()
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        try {
                            scheduler.reportRingFailed(alarmId)
                        } catch (e2: Exception) {
                            crashReporter.recordNonFatal(e2)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
            ACTION_DISMISS_SNOOZE -> {
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        scheduler.endSnooze(alarmId)
                    } catch (e: Exception) {
                        crashReporter.recordNonFatal(e)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_RING = "com.islamnotify.alarm.action.RING"
        const val ACTION_DISMISS_SNOOZE = "com.islamnotify.alarm.action.DISMISS_SNOOZE"
        const val EXTRA_ALARM_ID = "com.islamnotify.alarm.extra.ALARM_ID"
        private const val TAG = "AlarmFlow"
    }
}
