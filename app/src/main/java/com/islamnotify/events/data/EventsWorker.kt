package com.islamnotify.events.data

import com.islamnotify.events.domain.EventReminders
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.islamnotify.android.AlarmReceiver
import com.islamnotify.calendar.domain.CalendarRepository
import com.islamnotify.common.AppUtils
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.prayer_times.domain.LocationPrayerResult
import com.islamnotify.prayer_times.domain.PrayerDataUseCase
import com.islamnotify.prayer_times.domain.model.PrayerEntities
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryLog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

@HiltWorker
class EventsWorker @AssistedInject constructor(
    @Assisted val context: Context,
    @Assisted val workerParams: WorkerParameters,
    val prayerDataUseCase: PrayerDataUseCase,
    val alarmManager: AlarmManager,
    val dataStore: EventsDataStore,
    val calendarRepository: CalendarRepository,
    val crashReporter: CrashReporter,
    val deliveryLog: DeliveryLog
) : CoroutineWorker(context, workerParams) {


    override suspend fun doWork(): Result {
        try {
            val flags = dataStore.getEventsFlags().first()
            if (!flags.isAllEnabled || !EventsUtils.areAnySubEventsEnabled(flags)) return Result.success()
            scheduleEventsAlarm()
            currentCoroutineContext().ensureActive()
            scheduleMidnightCheck()
            Log.d("EventsFlow", "doWork: worker success")
            return Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("EventsFlow", "doWork: ", e)
            crashReporter.recordNonFatal(e)
            return if (runAttemptCount >= 2) Result.failure() else Result.retry()
        }
    }


    private fun scheduleMidnightCheck(){
        val midnight = AppUtils.getMidnightTomorrowPlusSeconds(3)
        val intent = Intent(context, AlarmReceiver::class.java)
        intent.action = EventsUtils.REQUEST_EVENTS_WORKER_ACTION

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            EventsUtils.REQUEST_EVENTS_WORKER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // fallback work manager for midnight schedule
        if (midnight > System.currentTimeMillis()) {
            val oneTimeWorkRequest = OneTimeWorkRequestBuilder<EventsWorker>()
                .setInitialDelay(
                    midnight - System.currentTimeMillis() + 10_000,
                    TimeUnit.MILLISECONDS
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                EventsUtils.MIDNIGHT_WORK_REQUEST_TAG,
                ExistingWorkPolicy.REPLACE,
                oneTimeWorkRequest
            )
        }

        val canScheduleExactAlarms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canScheduleExactAlarms) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                midnight,
                pendingIntent
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                midnight,
                pendingIntent
            )
        }

        Log.d("EventsFlow", "scheduling midnight worker request")
    }


    private suspend fun scheduleEventsAlarm() {
        val zone = ZoneId.systemDefault()
        val date = LocalDate.now(zone)
        val hijriOffset = calendarRepository.getConfig().hijriOffset
        val flags = dataStore.getEventsFlags().first()
        val eventsList = EventReminders.forDate(date, hijriOffset, flags)

        val prayerData: PrayerEntities? =
            when (val result = prayerDataUseCase.getPrayerDataWithLastLocation()) {
                is LocationPrayerResult.PrayerError -> {
                    null
                }

                is LocationPrayerResult.LocationError -> {
                    null
                }

                is LocationPrayerResult.LocationStale -> {
                    result.prayerData
                }

                is LocationPrayerResult.Success -> {
                    result.prayerData
                }

                else -> {
                    null
                }
            }

        val now = System.currentTimeMillis()
        val times = prayerData?.days?.firstOrNull { it.date == date }
        for (event in eventsList) {
            currentCoroutineContext().ensureActive()
            val fallbackHour = when (event.trigger) {
                PrayerTypes.SUNRISE -> 6
                PrayerTypes.SUNSET -> 19
                else -> 20
            }
            val trigger = times?.get(event.trigger) ?: date.atTime(fallbackHour, 0).atZone(zone)
            val triggerAt = trigger.toInstant().toEpochMilli() + 10_000
            if (flags.isAllEnabled && event.isToday && event.isEnabled && triggerAt > now) {
                scheduleAlarm(event.requestCode, triggerAt, date, zone)
            } else {
                val intent = Intent(context, AlarmReceiver::class.java).setAction(EventsUtils.EVENTS_ACTION)
                PendingIntent.getBroadcast(
                    context, event.requestCode, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
                )?.let { alarmManager.cancel(it) }
            }
        }
    }

    private fun scheduleAlarm(
        requestCode: Int,
        triggerTime: Long,
        prayerDate: LocalDate,
        zone: ZoneId
    ) {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(EventsUtils.EVENTS_ACTION)
            .putExtra(EventsUtils.INTENT_NOTIFICATION_ID_EXTRA, requestCode)
            .putExtra(EventsUtils.INTENT_PRAYER_DATE_EXTRA, prayerDate.toEpochDay())
            .putExtra(EventsUtils.INTENT_TRIGGER_TIME_EXTRA, triggerTime)
            .putExtra(EventsUtils.INTENT_ZONE_EXTRA, zone.id)

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val canScheduleExactAlarms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canScheduleExactAlarms) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerTime,
                pendingIntent
            )
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
        }
        deliveryLog.planned(DeliveryKey.event(requestCode), triggerTime, canScheduleExactAlarms)

        Log.d("EventsFlow", "scheduled an alarm for an event with the request code: $requestCode")

    }
}
