package com.islamnotify.android

import java.time.ZoneId
import java.time.LocalDate
import java.time.Instant
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.events.domain.EventReminders
import com.islamnotify.calendar.domain.CalendarRepository
import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.islamnotify.alarm.data.AlarmRingingSession
import com.islamnotify.common.AppUtils
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.notification.domain.NotificationWork
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import com.islamnotify.R
import com.islamnotify.main.presentation.MainActivity
import com.islamnotify.notification.data.NotificationWorkImpl.Companion.TAG_ONE_TIME_WORK_REQUEST
import com.islamnotify.notification.data.NotificationWorker
import com.islamnotify.sounds.data.SoundAlarmIntents
import com.islamnotify.sounds.data.SoundsMediaService
import com.islamnotify.sounds.data.SoundsWorker
import com.islamnotify.sounds.domain.SoundsWork
import com.islamnotify.sounds.utils.SoundsUtils
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryLog
import kotlinx.coroutines.flow.first
import javax.inject.Inject

@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    // Reports any exception thrown inside a scope.launch that isn't caught locally
    // (e.g. the midnight-notification branch), which would otherwise be dropped silently.
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        crashReporter.recordNonFatal(throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    @Inject
    lateinit var notificationWork: NotificationWork

    @Inject
    lateinit var eventsWork: EventsWork

    @Inject
    lateinit var calendarRepository: CalendarRepository

    @Inject
    lateinit var soundsWork: SoundsWork

    @Inject
    lateinit var crashReporter: CrashReporter

    @Inject
    lateinit var alarmRingingSession: AlarmRingingSession

    @Inject
    lateinit var deliveryLog: DeliveryLog

    companion object {
        private var lastTriggerTime: Long = 0
        const val TAG_SOUNDS_UNIQUE_WORK_REQUEST = "TAG_SOUNDS_UNIQUE_WORK_REQUEST"
    }

    override fun onReceive(context: Context?, intent: Intent?) {

        if (intent?.action.equals(SoundsUtils.ACTION_SOUNDS_MIDNIGHT_REQUEST) && context != null) {
            val workRequest = OneTimeWorkRequestBuilder<SoundsWorker>().build()
            val workManager = WorkManager.getInstance(context)
            workManager.enqueueUniqueWork(
                TAG_SOUNDS_UNIQUE_WORK_REQUEST,
                ExistingWorkPolicy.REPLACE,
                workRequest
            )

            Log.d("SoundsFlow", "onReceive: Midnight Request received")
        }

        if (
            intent?.action.equals(SoundsUtils.ACTION_AZAN_SOUND) ||
            intent?.action.equals(SoundsUtils.ACTION_NOTIFY_SOUND) ||
            intent?.action.equals(SoundsUtils.ACTION_IQAMA_SOUND)
        ) {
            if (context == null) {
                Log.e("SoundsFlow", "onReceive: context is null")
                crashReporter.log("AlarmReceiver.onReceive: null context for sound action")
                return
            }

            val soundKey = DeliveryKey.sound(intent?.action.orEmpty(), intent?.getStringExtra(SoundsUtils.EXTRA_PRAYER_TYPE).orEmpty())

            // A ringing prayer alarm wins: skip this azan/iqama/notify sound.
            if (alarmRingingSession.isRinging) {
                deliveryLog.firedInBackground(soundKey) // the ringing service keeps the process alive
                Log.d("SoundsFlow", "onReceive: an alarm is ringing, skipping ${intent?.action}")
                return
            }


            val pendingResult = goAsync()

            scope.launch {
                val soundsConfig = soundsWork.getSoundsConfig().first()
                // The user changed this prayer's sound after the alarm was set, and the rebuild
                // (a second after the change) hasn't replaced it yet: the saved state wins.
                if (SoundAlarmIntents.isStale(
                        intent?.action,
                        intent?.getStringExtra(SoundsUtils.EXTRA_PRAYER_TYPE),
                        soundsConfig
                    )
                ) {
                    crashReporter.log("AlarmReceiver: stale ${intent?.action} skipped, the prayer's sound changed")
                    deliveryLog.fired(soundKey, userChange = true)
                    pendingResult.finish()
                    return@launch
                }
                if (intent?.action.equals(SoundsUtils.ACTION_AZAN_SOUND) && !soundsConfig.isAzanEnabled) {
                    Log.d(
                        "SoundsFlow",
                        "onReceive: azan is disabled. returning without starting azan"
                    )
                    deliveryLog.fired(soundKey, userChange = true)
                    pendingResult.finish()
                    return@launch
                }

                if (intent?.action.equals(SoundsUtils.ACTION_IQAMA_SOUND) && !soundsConfig.isIqamaEnabled) {
                    Log.d(
                        "SoundsFlow",
                        "onReceive: iqama is disabled. returning without starting iqama"
                    )
                    deliveryLog.fired(soundKey, userChange = true)
                    pendingResult.finish()
                    return@launch
                }

                if (SoundsUtils.shouldStartSoundWork(soundsConfig)) {
                    val serviceIntent = Intent(context, SoundsMediaService::class.java).apply {
                        val prayerType =
                            intent?.getStringExtra(SoundsUtils.EXTRA_PRAYER_TYPE) // prayer name
                        action = intent?.action // azhan/iqama/notify
                        putExtra(SoundsUtils.EXTRA_PRAYER_TYPE, prayerType)
                    }

                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            context.startForegroundService(serviceIntent)
                        } else {
                            context.startService(serviceIntent)
                        }
                        Log.d("SoundsFlow", "onReceive: Service started successfully")
                    } catch (e: Exception) {
                        Log.e("SoundsFlow", "onReceive: Service failed to start", e)
                        crashReporter.recordNonFatal(e)
                    } finally {
                        deliveryLog.fired(soundKey) // after starting the sound, so it isn't held up
                        pendingResult.finish()
                    }
                } else {
                    deliveryLog.fired(soundKey, userChange = true) // every sound is muted
                    pendingResult.finish()
                }
            }
        }

        if (intent?.action.equals(AppUtils.NOTIFICATION_ALARM_ACTION)) {
            if (lastTriggerTime != 0L && android.os.SystemClock.elapsedRealtime() - lastTriggerTime < 2_000) {
                Log.d(
                    "NotificationFlow",
                    "AlarmReceiver onReceive: an alarm has been already fired recently"
                )
                return
            }

            val pendingResult = goAsync()
            scope.launch {
                try {
                    val isEnabled = notificationWork.isEnabled().first()
                    if (isEnabled) {
                        Log.d(
                            "NotificationFlow",
                            "AlarmReceiver onReceive: Notification work started"
                        )
                        notificationWork.startWorkInBackground()
                        lastTriggerTime = android.os.SystemClock.elapsedRealtime()
                    } else {
                        Log.d(
                            "NotificationFlow",
                            "AlarmReceiver onReceive: Notification is disabled"
                        )
                    }
                } catch (e: Exception) {
                    Log.e("NotificationFlow", "AlarmReceiver onReceive: ", e)
                    crashReporter.recordNonFatal(e)
                } finally {
                    pendingResult.finish()
                }
            }
        }

        if (intent?.action.equals(AppUtils.NOTIFICATION_PROGRESS_ALARM_ACTION)) {
            val pendingResult = goAsync()
            scope.launch {
                try {
                    if (notificationWork.isEnabled().first()) {
                        notificationWork.refreshNotification()
                    }
                } catch (e: Exception) {
                    Log.e("NotificationFlow", "AlarmReceiver onReceive: progress refresh failed", e)
                    crashReporter.recordNonFatal(e)
                } finally {
                    pendingResult.finish()
                }
            }
        }

        if (intent?.action.equals(AppUtils.NOTIFICATION_MIDNIGHT_ALARM_ACTION)) {
            val pendingResult = goAsync()
            scope.launch {
                val isEnabled = notificationWork.isEnabled().first()
                if (context != null && isEnabled) {
                    notificationWork.startWorkInBackground()
                }
                pendingResult.finish()
            }
        }


        if (intent?.action.equals(EventsUtils.REQUEST_EVENTS_WORKER_ACTION)) {
            val pendingResult = goAsync()
            scope.launch {
                try {
                    eventsWork.startWork()
                    Log.d("EventsFlow", "AlarmReceiver onReceive: Request Worker success")
                } catch (e: Exception) {
                    Log.e("EventsFlow", "AlarmReceiver onReceive: Request Worker Failed", e)
                    crashReporter.recordNonFatal(e)
                } finally {
                    pendingResult.finish()
                }
            }
        }


        if (intent?.action == EventsUtils.EVENTS_ACTION && context != null) {
            val pendingResult = goAsync()
            scope.launch {
                try {
                    val notificationId = intent.getIntExtra(EventsUtils.INTENT_NOTIFICATION_ID_EXTRA, -1)
                    val zone = ZoneId.systemDefault()
                    val today = LocalDate.now(zone)
                    val triggerTime = intent.getLongExtra(EventsUtils.INTENT_TRIGGER_TIME_EXTRA, 0)
                    val expectedZone = intent.getStringExtra(EventsUtils.INTENT_ZONE_EXTRA)
                    if (expectedZone != null && expectedZone != zone.id) return@launch
                    if (triggerTime != 0L &&
                        (triggerTime > System.currentTimeMillis() || Instant.ofEpochMilli(triggerTime).atZone(zone).toLocalDate() != today)
                    ) return@launch
                    val prayerDate = LocalDate.ofEpochDay(
                        intent.getLongExtra(EventsUtils.INTENT_PRAYER_DATE_EXTRA, today.toEpochDay())
                    )
                    val hijriOffset = calendarRepository.getConfig().hijriOffset
                    val flags = eventsWork.getEventFlags().first()
                    if (!flags.isAllEnabled) return@launch
                    val event = EventReminders.forDate(prayerDate, hijriOffset, flags)
                        .firstOrNull { it.requestCode == notificationId && it.isToday && it.isEnabled }
                        ?: return@launch
                    val localizedContext = context.getLocalizedContext()
                    val title = localizedContext.getString(event.titleResId)
                    val subtitle = localizedContext.getString(event.subtitleResId)
                    val builder =
                        NotificationCompat.Builder(context, AppUtils.EVENTS_NOTIFICATION_CHANNEL_ID)

                    val bigTextStyle = NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText(subtitle)

                    // Tap opens the app (same intent as the prayer notification).
                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    val openAppPendingIntent = PendingIntent.getActivity(
                        context, 0, openAppIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )

                    builder.setSmallIcon(R.drawable.notification_icon)
                        .setColor(ContextCompat.getColor(context, R.color.light_green))
                        .setStyle(bigTextStyle)
                        .setCategory(NotificationCompat.CATEGORY_REMINDER)
                        .setWhen(System.currentTimeMillis())
                        .setContentTitle(title)
                        .setContentText(subtitle)
                        .setContentIntent(openAppPendingIntent)
                        .setAutoCancel(true)
                        // App-defined group with no summary: events display individually
                        // and are exempt from system auto-bundling.
                        .setGroup(AppUtils.GROUP_EVENTS)

                    val notificationManager = NotificationManagerCompat.from(context)

                    if (ActivityCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        return@launch
                    }

                    notificationManager.notify(
                        notificationId,
                        builder.build()
                    )

                    Log.d("EventsFlow", "AlarmReceiver onReceive: notification is sent")
                } catch (e: Exception) {
                    Log.e("EventsFlow", "AlarmReceiver onReceive: Notification Failed ", e)
                    crashReporter.recordNonFatal(e)
                } finally {
                    val key = DeliveryKey.event(intent.getIntExtra(EventsUtils.INTENT_NOTIFICATION_ID_EXTRA, 9999))
                    try {
                        deliveryLog.fired(key)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}

