package com.islamnotify.alarm.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.NextRingCalculator
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.common.domain.CrashReporter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registers each alarm's next ring with [AlarmManager.setAlarmClock]: exact even in Doze, shown as
 * the system's "next alarm", respected by battery savers, and it lets the app start the ringing
 * service at that moment. Falls back to an inexact alarm only if exact alarms aren't allowed
 * (Android 12 with the permission turned off); the Alarms screen warns about that.
 *
 * Also notices rings that never happened (phone off, process killed while ringing) and reports
 * them as missed.
 */
@Singleton
class AndroidAlarmScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
    private val repository: AlarmRepository,
    private val prayerTimes: AlarmPrayerTimes,
    private val session: AlarmRingingSession,
    private val notifications: AlarmNotifications,
    private val crashReporter: CrashReporter
) : AlarmScheduler {

    private val mutex = Mutex()

    override suspend fun rescheduleAll() = mutex.withLock {
        val source = prayerTimes.currentSource()
        val alarms = repository.getAll()
        Log.d(TAG, "rescheduleAll: ${alarms.size} alarm(s), prayer times ${if (source == null) "unavailable" else "ok"}")
        alarms.forEach { schedule(it, source) }
    }

    override suspend fun reschedule(alarmId: Long) = mutex.withLock {
        val alarm = repository.get(alarmId) ?: return@withLock cancelRegistration(alarmId)
        schedule(alarm, prayerTimes.currentSource())
    }

    override suspend fun cancel(alarmId: Long) = mutex.withLock {
        cancelRegistration(alarmId)
        notifications.cancelStatus(alarmId)
    }

    override suspend fun endSnooze(alarmId: Long) = mutex.withLock {
        notifications.cancelStatus(alarmId)
        val alarm = repository.get(alarmId) ?: return@withLock
        if (alarm.snoozedUntil == null || session.isActive(alarmId)) return@withLock
        val ended = alarm.endOfRing()
        repository.save(ended)
        schedule(ended, prayerTimes.currentSource())
    }

    /** Must be called with [mutex] held. */
    private suspend fun schedule(original: PrayerAlarm, source: PrayerDaySource?) {
        if (session.isActive(original.id)) return // ringing or about to: the service owns it
        val nowMs = System.currentTimeMillis()

        var alarm = original
        var missedAt: Long? = null
        val snoozedUntil = alarm.snoozedUntil
        val nextRingAt = alarm.nextRingAt
        when {
            // Process died while ringing.
            alarm.ringingSince != null -> {
                missedAt = alarm.ringingSince
                alarm = alarm.endOfRing()
            }
            snoozedUntil != null && snoozedUntil <= nowMs - IN_FLIGHT_GRACE_MS -> {
                missedAt = snoozedUntil
                alarm = alarm.endOfRing()
            }
            // A ring due a moment ago may still be on its way to the receiver: leave it alone.
            snoozedUntil != null && snoozedUntil <= nowMs -> return
            snoozedUntil == null && nextRingAt != null && nextRingAt <= nowMs - IN_FLIGHT_GRACE_MS && alarm.enabled -> {
                missedAt = nextRingAt
                alarm = alarm.endOfRing()
            }
            snoozedUntil == null && nextRingAt != null && nextRingAt <= nowMs && alarm.enabled -> return
        }
        if (missedAt != null && nowMs - missedAt < MISSED_REPORT_WINDOW_MS) {
            notifications.postMissed(alarm, missedAt)
        }

        val activeSnooze = alarm.snoozedUntil
        alarm = when {
            !alarm.enabled -> {
                cancelRegistration(alarm.id)
                alarm.copy(nextRingAt = null, nextRingPrayerEpochDay = null, snoozedUntil = null, snoozeCount = 0)
            }
            activeSnooze != null -> {
                register(alarm.id, activeSnooze)
                alarm
            }
            else -> {
                val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault())
                val plan = NextRingCalculator.next(alarm, now, source ?: NO_PRAYER_TIMES)
                if (plan == null) {
                    cancelRegistration(alarm.id)
                    alarm.copy(nextRingAt = null, nextRingPrayerEpochDay = null)
                } else {
                    val at = plan.ringAt.toInstant().toEpochMilli()
                    register(alarm.id, at)
                    alarm.copy(nextRingAt = at, nextRingPrayerEpochDay = plan.prayerDate?.toEpochDay())
                }
            }
        }
        if (alarm != original) repository.save(alarm)
    }

    private fun ringIntent(alarmId: Long, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        AlarmNotifications.slotOf(alarmId),
        Intent(context, AlarmRingReceiver::class.java)
            .setAction(AlarmRingReceiver.ACTION_RING)
            // The data URI makes every alarm's PendingIntent distinct even if two slots collide.
            .setData("islamnotify-alarm://ring/$alarmId".toUri())
            .putExtra(AlarmRingReceiver.EXTRA_ALARM_ID, alarmId),
        flags or PendingIntent.FLAG_IMMUTABLE
    )

    private fun register(alarmId: Long, triggerAtMs: Long) {
        val operation = ringIntent(alarmId, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if (canScheduleExact()) {
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAtMs, notifications.openAlarmsIntent()),
                    operation
                )
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            }
            Log.d(TAG, "registered alarm $alarmId at ${Instant.ofEpochMilli(triggerAtMs)}")
        } catch (e: SecurityException) {
            // Exact-alarm permission revoked between the check and the call.
            crashReporter.recordNonFatal(e)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
        }
    }

    private fun cancelRegistration(alarmId: Long) {
        ringIntent(alarmId, PendingIntent.FLAG_NO_CREATE)?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private companion object {
        const val TAG = "AlarmFlow"
        const val IN_FLIGHT_GRACE_MS = 60_000L
        const val MISSED_REPORT_WINDOW_MS = 2 * 60 * 60_000L
        val NO_PRAYER_TIMES = PrayerDaySource { null }
    }
}

/**
 * The ring is over (stopped, missed, or ended while snoozed): clears ring state so the next
 * regular ring is computed fresh. A one-time alarm switches itself off.
 */
internal fun PrayerAlarm.endOfRing(): PrayerAlarm = copy(
    snoozeCount = 0,
    snoozedUntil = null,
    ringingSince = null,
    nextRingAt = null,
    nextRingPrayerEpochDay = null,
    enabled = enabled && isRepeating
)
