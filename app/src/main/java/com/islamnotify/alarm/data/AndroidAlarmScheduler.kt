package com.islamnotify.alarm.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import androidx.core.os.UserManagerCompat
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.NextRingCalculator
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.alarm.domain.RingBookkeeping
import com.islamnotify.alarm.domain.RingPlan
import com.islamnotify.alarm.domain.endOfRing
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Registers each alarm's next ring with [AlarmManager.setAlarmClock]: exact even in Doze, shown as
 * the system's "next alarm", respected by battery savers, and it lets the app start the ringing
 * service at that moment. Falls back to an inexact alarm only if exact alarms aren't allowed
 * (Android 12 with the permission turned off); the Alarms tab warns about that.
 *
 * Also notices rings that never happened (phone off, process killed while ringing) and reports
 * them as missed — see [RingBookkeeping].
 */
@Singleton
class AndroidAlarmScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
    private val repository: AlarmRepository,
    private val prayerTimes: AlarmPrayerTimes,
    private val session: AlarmRingingSession,
    private val notifications: AlarmNotifications,
    private val lockedStore: LockedBootStore,
    private val crashReporter: CrashReporter,
    private val deliveryLog: DeliveryLog
) : AlarmScheduler {

    /** Before the first unlock after a restart: Room/DataStore can't be read, only [lockedStore]. */
    private fun isLocked() = !UserManagerCompat.isUserUnlocked(context)

    private val mutex = Mutex()
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "background reschedule failed", t)
            crashReporter.recordNonFatal(t)
        }
    )

    override suspend fun rescheduleAll(afterBoot: Boolean): Boolean = mutex.withLock {
        if (isLocked()) return@withLock false // LockedBootReceiver handles that state
        applyLockedOutcomes()
        // Android 13+: picks up a language changed in the phone's settings without opening the app.
        // Best effort: must never keep the alarms below from being registered.
        runCatching { AlarmAppLanguage.refreshFromSystem(context) }
            .onFailure { Log.w(TAG, "refreshing the app language copy failed", it) }
        val alarms = repository.getAll()
        var failure: Exception? = null
        val source = try {
            if (alarms.any { it.kind == AlarmKind.PRAYER }) prayerTimes.currentSource() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
            null
        }
        Log.d(TAG, "rescheduleAll(afterBoot=$afterBoot): ${alarms.size} alarm(s), prayer times ${if (source == null) "unavailable" else "ok"}")
        val sourceFailed = failure != null
        for (alarm in alarms) {
            // Preserve existing prayer registrations on a transient storage failure.
            if (sourceFailed && alarm.kind == AlarmKind.PRAYER) continue
            try {
                schedule(alarm, source, afterBoot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                crashReporter.recordNonFatal(e)
                failure = e
            }
        }
        // Copies (and registrations) left by alarms that no longer exist must never ring.
        lockedStore.retainOnly(alarms.mapTo(HashSet()) { it.id }).forEach(::cancelRegistration)
        if (failure != null) Log.e(TAG, "Some alarms need rescheduling", failure)
        failure == null
    }

    private suspend fun sourceFor(alarm: PrayerAlarm): PrayerDaySource? =
        if (alarm.kind == AlarmKind.PRAYER && alarm.enabled) prayerTimes.currentSource() else null

    override suspend fun reschedule(alarmId: Long) = mutex.withLock {
        if (isLocked()) return@withLock // only the before-unlock operations below apply then
        applyLockedOutcomes()
        val alarm = repository.get(alarmId) ?: return@withLock cancelRegistration(alarmId)
        schedule(alarm, sourceFor(alarm), afterBoot = false)
    }

    override suspend fun cancel(alarmId: Long) = mutex.withLock {
        cancelRegistration(alarmId)
        notifications.cancelStatus(alarmId)
    }

    override suspend fun endSnooze(alarmId: Long) = mutex.withLock {
        notifications.cancelStatus(alarmId)
        if (isLocked()) return@withLock endLockedHeld(alarmId)
        applyLockedOutcomes() // a snooze set before unlock may not be in Room yet
        val alarm = repository.get(alarmId) ?: return@withLock
        if (alarm.snoozedUntil == null || session.isActive(alarmId)) return@withLock
        val ended = alarm.endOfRing()
        repository.save(ended)
        schedule(ended, sourceFor(ended), afterBoot = false)
    }

    override suspend fun reportRingFailed(alarmId: Long) = mutex.withLock {
        session.clearIncoming(alarmId)
        if (isLocked()) {
            val ring = lockedStore.ring(alarmId) ?: return@withLock
            endLockedHeld(alarmId)
            notifications.postMissed(ring.toAlarm(), ring.at)
            return@withLock
        }
        applyLockedOutcomes() // Room must know what happened before unlock first
        val alarm = repository.get(alarmId) ?: return@withLock
        val ringAt = alarm.snoozedUntil ?: alarm.nextRingAt ?: System.currentTimeMillis()
        val ended = alarm.endOfRing()
        repository.save(ended)
        notifications.postMissed(ended, ringAt)
        schedule(ended, sourceFor(ended), afterBoot = false)
    }

    /** Must be called with [mutex] held. */
    private suspend fun schedule(original: PrayerAlarm, source: PrayerDaySource?, afterBoot: Boolean) {
        if (session.isActive(original.id)) return // ringing or about to: the service owns it
        val nowMs = System.currentTimeMillis()

        val check = RingBookkeeping.check(original, nowMs, ignoreInFlightGrace = afterBoot)
        if (check is RingBookkeeping.Check.InFlight) {
            // If it really was in flight it will ring; if not (e.g. it came due just before a
            // reschedule after a late unlock), look again once the grace has passed.
            scope.launch {
                delay(RingBookkeeping.IN_FLIGHT_GRACE_MS + 10_000)
                reschedule(original.id)
            }
            return
        }
        check as RingBookkeeping.Check.Proceed
        var alarm = check.alarm
        if (check.missedAt != null && check.reportMissed) notifications.postMissed(alarm, check.missedAt)

        val activeSnooze = alarm.snoozedUntil
        alarm = when {
            !alarm.enabled -> {
                cancelRegistration(alarm.id)
                // Switched off while snoozed: drop the "Snoozed until…" notification (but keep a
                // "Missed alarm" just posted above).
                if (original.snoozedUntil != null && check.missedAt == null) notifications.cancelStatus(alarm.id)
                alarm.copy(nextRingAt = null, nextRingPrayerEpochDay = null, snoozedUntil = null, snoozeCount = 0)
            }
            activeSnooze != null -> {
                register(alarm, activeSnooze, followingAfter(alarm, alarm.nextRingAt, source))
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
                    alarm.copy(nextRingAt = at, nextRingPrayerEpochDay = plan.prayerDate?.toEpochDay())
                        .also { register(it, at, followingAfter(it, at, source)) }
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

    /** Registers [alarm]'s ring and keeps the before-unlock copy in step. */
    private fun register(alarm: PrayerAlarm, triggerAtMs: Long, following: RingPlan?) {
        lockedStore.putRing(
            alarm, triggerAtMs,
            following?.ringAt?.toInstant()?.toEpochMilli(),
            following?.prayerDate?.toEpochDay()
        )
        registerWithAlarmManager(alarm.id, triggerAtMs)
    }

    /** The regular ring after the one at [regularAt] (kept in the copy for before unlock). */
    private fun followingAfter(alarm: PrayerAlarm, regularAt: Long?, source: PrayerDaySource?): RingPlan? {
        if (regularAt == null || !alarm.isRepeating) return null
        val after = ZonedDateTime.ofInstant(Instant.ofEpochMilli(regularAt), ZoneId.systemDefault())
        return NextRingCalculator.next(alarm, after, source ?: NO_PRAYER_TIMES)
    }

    private fun registerWithAlarmManager(alarmId: Long, triggerAtMs: Long) {
        val operation = ringIntent(alarmId, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        var exact = canScheduleExact()
        try {
            if (exact) {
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
            exact = false
        }
        deliveryLog.planned(DeliveryKey.alarm(alarmId), triggerAtMs, exact)
    }

    /** Unregisters [alarmId] (delete, switch-off, ended one-time alarm, …) and drops its copy. */
    private fun cancelRegistration(alarmId: Long) {
        lockedStore.removeRing(alarmId)
        ringIntent(alarmId, PendingIntent.FLAG_NO_CREATE)?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
        deliveryLog.cancelled(DeliveryKey.alarm(alarmId))
    }

    // ------------------------------------------------------------------ before unlock

    /** After a locked restart: registers the copied ring again (no Room access). */
    fun registerLocked(ring: LockedRing) {
        lockedStore.putRing(ring.toAlarm(), ring.at, ring.followingAt, ring.followingPrayerEpochDay)
        registerWithAlarmManager(ring.id, ring.at)
    }

    /** Snoozed before unlock: registers the snooze and records it for after unlock. */
    suspend fun snoozeLocked(alarm: PrayerAlarm, snoozedUntil: Long) = mutex.withLock {
        val copy = lockedStore.ring(alarm.id)
        lockedStore.putRing(alarm, snoozedUntil, copy?.followingAt, copy?.followingPrayerEpochDay)
        registerWithAlarmManager(alarm.id, snoozedUntil)
        lockedStore.addOutcome(
            LockedOutcome(
                alarm.id, alarm.nextRingAt, snoozedUntil, alarm.snoozeCount,
                regularRingPrayerEpochDay = alarm.nextRingPrayerEpochDay
            )
        )
    }

    /**
     * Ended before unlock (stopped, missed, snooze dismissed): records it and unregisters the
     * ring. A repeating alarm gets its following ring right away from the copy, so it doesn't
     * depend on the user unlocking first.
     */
    suspend fun endLocked(alarmId: Long) = mutex.withLock { endLockedHeld(alarmId) }

    private fun endLockedHeld(alarmId: Long) {
        val ring = lockedStore.ring(alarmId) ?: return
        lockedStore.addOutcome(
            LockedOutcome(alarmId, ring.regularRingAt, ended = true, regularRingPrayerEpochDay = ring.regularRingPrayerEpochDay)
        )
        cancelRegistration(alarmId)
        ring.next(System.currentTimeMillis())?.let(::registerLocked)
    }

    /** Applies pending before-unlock outcomes now (a ring that started locked ends after unlock). */
    suspend fun applyPendingLockedOutcomes() = mutex.withLock { if (!isLocked()) applyLockedOutcomes() }

    /** Puts what happened before unlock into Room, so those rings don't count as missed. */
    private suspend fun applyLockedOutcomes() {
        val outcomes = lockedStore.outcomes()
        var handled = 0
        // Per alarm: whether its last outcome applied in THIS run ended the ring (see applyTo).
        val endedInRun = HashMap<Long, Boolean>()
        try {
            for (outcome in outcomes) {
                val alarm = repository.get(outcome.id)
                val updated = alarm?.let { outcome.applyTo(it, afterEndedInSameRun = endedInRun[outcome.id] == true) }
                if (updated != null) {
                    repository.save(updated)
                    endedInRun[outcome.id] = outcome.ended
                    Log.d(TAG, "applied before-unlock outcome for alarm ${outcome.id}: ${if (outcome.ended) "ended" else "snoozed"}")
                } else {
                    Log.d(TAG, "before-unlock outcome for alarm ${outcome.id} ignored (deleted or stale)")
                }
                handled++
            }
        } finally {
            // Only what was handled: if Room failed midway, the rest is tried again next time.
            lockedStore.dropOutcomes(handled)
        }
    }

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private companion object {
        const val TAG = "AlarmFlow"
        val NO_PRAYER_TIMES = PrayerDaySource { null }
    }
}
