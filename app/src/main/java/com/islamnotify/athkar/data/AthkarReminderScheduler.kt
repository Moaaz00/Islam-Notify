package com.islamnotify.athkar.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.islamnotify.athkar.domain.AthkarDay
import com.islamnotify.athkar.domain.AthkarRepository
import com.islamnotify.athkar.domain.AthkarSessionSource
import com.islamnotify.athkar.domain.Counting
import com.islamnotify.athkar.domain.ReminderTimes
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps one pending alarm per enabled reminder, for its next time. Each time it fires the
 * reminder is posted (unless that list is already finished today) and the next one is set.
 */
@Singleton
class AthkarReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dataStore: AthkarDataStore,
    private val prayerTimes: AthkarPrayerTimes,
    private val repository: AthkarRepository,
    private val sessionSource: AthkarSessionSource,
    private val notifications: AthkarNotifications,
    private val crashReporter: CrashReporter,
    private val deliveryLog: DeliveryLog
) {
    private val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)
    private val mutex = Mutex()

    suspend fun rescheduleAll() = mutex.withLock {
        ReminderKind.entries.forEach { scheduleLocked(it, ZonedDateTime.now()) }
    }

    suspend fun reschedule(kind: ReminderKind) = mutex.withLock { scheduleLocked(kind, ZonedDateTime.now()) }

    /** Called by [AthkarReminderReceiver] when a reminder's alarm goes off. */
    suspend fun onReminderDue(kind: ReminderKind) {
        val now = ZonedDateTime.now()
        deliveryLog.fired(DeliveryKey.athkar(kind.name))
        try {
            if (dataStore.settings.first().reminder(kind).enabled) postUnlessFinished(kind, now)
        } catch (e: Exception) {
            crashReporter.recordNonFatal(e, "where" to "athkar_reminder_post", "kind" to kind.name)
        }
        // From a minute on, so the reminder that just fired is never picked again.
        mutex.withLock { scheduleLocked(kind, now.plusMinutes(1)) }
    }

    private suspend fun postUnlessFinished(kind: ReminderKind, now: ZonedDateTime) {
        val list = repository.observeLists().first().firstOrNull { it.builtInKey == kind.listKey } ?: return
        val items = repository.observeItems(list.id).first()
        val date = sessionSource.current(now).date
        val counts = repository.observeProgress(list.id, AthkarDay.sessionKey(date, null)).first()
        val finished = items.isNotEmpty() && items.all { Counting.state(it, counts[it.id] ?: 0).isDone }
        if (finished) return
        val builtIn = repository.content().list(kind.listKey)
        notifications.show(kind, list.id, builtIn?.nameAr.orEmpty(), builtIn?.nameEn.orEmpty(), items.size)
    }

    private suspend fun scheduleLocked(kind: ReminderKind, from: ZonedDateTime) {
        try {
            val setting = dataStore.settings.first().reminder(kind)
            val next = ReminderTimes.next(from, setting) { date ->
                prayerTimes.timesFor(date, from.zone)?.get(kind.anchor)
            }
            if (next == null) cancelAlarm(kind) else register(kind, next.toInstant().toEpochMilli())
            Log.d(TAG, "$kind -> ${next ?: "off"}")
        } catch (e: Exception) {
            crashReporter.recordNonFatal(e, "where" to "athkar_reminder_schedule", "kind" to kind.name)
        }
    }

    private fun alarmIntent(kind: ReminderKind, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        AthkarNotifications.alarmRequestCode(kind),
        Intent(context, AthkarReminderReceiver::class.java)
            .setAction(AthkarReminderReceiver.ACTION_REMINDER)
            .putExtra(AthkarReminderReceiver.EXTRA_KIND, kind.name),
        flags or PendingIntent.FLAG_IMMUTABLE
    )

    private fun register(kind: ReminderKind, triggerAtMs: Long) {
        val operation = alarmIntent(kind, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        var exact = canScheduleExact()
        try {
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            }
        } catch (e: SecurityException) {
            // Exact-alarm access withdrawn between the check and the call.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            exact = false
        }
        deliveryLog.planned(DeliveryKey.athkar(kind.name), triggerAtMs, exact)
    }

    private fun cancelAlarm(kind: ReminderKind) {
        alarmIntent(kind, PendingIntent.FLAG_NO_CREATE)?.let {
            alarmManager.cancel(it)
            it.cancel()
            deliveryLog.cancelled(DeliveryKey.athkar(kind.name))
        }
    }

    private fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private companion object {
        const val TAG = "AthkarReminders"
    }
}
