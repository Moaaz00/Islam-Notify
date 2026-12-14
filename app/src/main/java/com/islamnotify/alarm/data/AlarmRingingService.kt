package com.islamnotify.alarm.data

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.os.UserManagerCompat
import androidx.core.content.ContextCompat
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.alarm.domain.RingInfo
import com.islamnotify.alarm.domain.SnoozePolicy
import com.islamnotify.alarm.domain.endOfRing
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.sounds.data.SoundsMediaService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * Plays a ring and owns it until it ends. Every way a ring can end — Snooze or Stop from the
 * screen, the notification or the volume keys, or the [AlarmDefaults.RING_MINUTES] time limit —
 * goes through [endRing], which saves each alarm's outcome and asks the scheduler for its next ring.
 *
 * When the time limit passes without an answer, the alarm snoozes itself while it still can
 * (allowance left and before the prayer's end); otherwise it ends as missed.
 *
 * Everything that touches the ring runs under [mutex] on the main thread, in arrival order.
 */
@AndroidEntryPoint
class AlarmRingingService : Service() {

    @Inject lateinit var repository: AlarmRepository
    @Inject lateinit var scheduler: AlarmScheduler
    @Inject lateinit var prayerTimes: AlarmPrayerTimes
    @Inject lateinit var session: AlarmRingingSession
    @Inject lateinit var notifications: AlarmNotifications
    @Inject lateinit var crashReporter: CrashReporter
    /** The same scheduler, for the before-unlock operations (no Room then). */
    @Inject lateinit var lockedScheduler: AndroidAlarmScheduler
    @Inject lateinit var lockedStore: LockedBootStore
    @Inject lateinit var alarmSettings: AlarmSettingsStore

    /** Before the first unlock after a restart: no Room/DataStore, the device-protected copy instead. */
    private fun isLocked() = !UserManagerCompat.isUserUnlocked(this)

    private enum class Outcome { SNOOZE, STOP, TIME_LIMIT }

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "ringing service failed", t)
            crashReporter.recordNonFatal(t)
            stopIfIdle()
        }
    )
    private val mutex get() = session.mutationMutex
    /** ACTION_START requests received but not yet handled; the service must not stop meanwhile. */
    private val pendingStarts = AtomicInteger(0)
    private var audio: AlarmAudio? = null
    private var timeLimitJob: Job? = null
    private var refreshJob: Job? = null
    private var notificationJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var source: PrayerDaySource = NO_PRAYER_TIMES
    private var timeLimitGeneration = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val id = intent.getLongExtra(AlarmRingReceiver.EXTRA_ALARM_ID, -1L)
                // Right away: the device may sleep again before the alarm is loaded.
                ensureWakeLock()
                // The ringing channel may not exist yet (new in this version; before unlock
                // Application skips channel setup), and startForeground needs it.
                notifications.ensureChannels()
                val foreground = enterForeground()
                if (!foreground || id < 0) {
                    if (id < 0) {
                        stopIfIdle()
                        return START_NOT_STICKY
                    }
                    // Report it as missed and register the next ring; stay alive until that's done.
                    pendingStarts.incrementAndGet()
                    scope.launch {
                        try {
                            mutex.withLock { scheduler.reportRingFailed(id) }
                        } finally {
                            pendingStarts.decrementAndGet()
                            stopIfIdle()
                        }
                    }
                    return START_NOT_STICKY
                }
                pendingStarts.incrementAndGet()
                scope.launch {
                    try {
                        mutex.withLock {
                            try {
                                addAlarm(id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // Don't leave it stuck as "ringing" with nothing registered.
                                Log.e(TAG, "starting the ring of $id failed", e)
                                crashReporter.recordNonFatal(e)
                                if (session.state.value?.ids?.contains(id) != true) {
                                    withContext(NonCancellable) { scheduler.reportRingFailed(id) }
                                }
                            }
                        }
                    } finally {
                        pendingStarts.decrementAndGet()
                        stopIfIdle()
                    }
                }
            }
            ACTION_SNOOZE -> scope.launch { mutex.withLock { endRing(Outcome.SNOOZE) } }
            ACTION_STOP -> scope.launch { mutex.withLock { endRing(Outcome.STOP) } }
            ACTION_REPOST_NOTIFICATION -> scope.launch {
                mutex.withLock {
                    val state = session.state.value ?: return@withLock stopIfIdle()
                    if (state.ending) return@withLock
                    val notification = notifications.ringing(state, onlyAlertOnce = true)
                    if (!enterForeground(notification)) notifications.updateRinging(notification)
                }
            }
            ACTION_REMOVE_ALARM -> {
                val id = intent.getLongExtra(AlarmRingReceiver.EXTRA_ALARM_ID, -1L)
                scope.launch { mutex.withLock { removeChangedAlarm(id) } }
            }
            else -> stopIfIdle()
        }
        // Not sticky: if the system kills the ring, the saved "ringing since" is reported as
        // missed later instead of a ring restarting at a random moment.
        return START_NOT_STICKY
    }

    /** Must run within seconds of startForegroundService, before anything slow. */
    private fun enterForeground(
        notification: android.app.Notification = session.state.value?.takeIf { !it.ending }
            ?.let { notifications.ringing(it, onlyAlertOnce = true) }
            ?: notifications.provisionalRinging()
    ): Boolean = try {
        ServiceCompat.startForeground(
            this,
            AlarmNotifications.RING_NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        true
    } catch (e: Exception) {
        Log.e(TAG, "startForeground failed", e)
        crashReporter.recordNonFatal(e)
        false
    }

    // ------------------------------------------------------------------ start

    private suspend fun availablePrayerTimes(): PrayerDaySource = try {
        prayerTimes.currentSource() ?: NO_PRAYER_TIMES
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        crashReporter.recordNonFatal(e)
        NO_PRAYER_TIMES
    }

    private suspend fun addAlarm(id: Long) {
        val current = session.state.value
        if (current?.ids?.contains(id) == true) {
            session.clearIncoming(id)
            return
        }
        val locked = isLocked()
        val alarm = if (locked) {
            lockedStore.ring(id)?.toAlarm()
        } else {
            repository.get(id)?.takeIf { it.enabled }
        }
        if (alarm == null) {
            Log.w(TAG, "alarm $id is gone or off; not ringing")
            session.clearIncoming(id)
            return
        }
        if (!notifications.canPostRinging()) {
            // Without a notification there'd be no screen and no buttons: a ring nobody can stop.
            Log.w(TAG, "notifications blocked; alarm $id can't ring")
            scheduler.reportRingFailed(id)
            return
        }

        val now = System.currentTimeMillis()
        val ringing = alarm.copy(ringingSince = now)
        if (!locked) {
            repository.save(ringing)
            // Repair an interrupted ring, including a one-time alarm edited while ringing.
            try {
                RingRecoveryWorker.enqueue(this, ringing.id, now)
            } catch (e: Exception) {
                crashReporter.recordNonFatal(e)
            }
        }
        notifications.cancelStatus(id)

        if (current == null) {
            // Before unlock prayer times can't be read: no info line and no prayer-end limit.
            source = if (locked) NO_PRAYER_TIMES else availablePrayerTimes()
            publish(listOf(ringing), startedAt = now, previous = null)
            session.clearIncoming(id) // only now: until published, "incoming" keeps it active
            startRingingEffects(ringing)
        } else {
            // Two alarms in the same minute ring as one; the newcomer gets a full ring.
            publish(current.alarms + ringing, startedAt = current.startedAt, previous = current)
            session.clearIncoming(id)
            restartTimeLimit()
        }
    }

    private fun startRingingEffects(alarm: PrayerAlarm) {
        // The app's azan only pauses when it loses audio focus; stop it for good.
        sendBroadcast(Intent(SoundsMediaService.CANCEL_AZAN_ACTION).setPackage(packageName))
        ensureWakeLock()

        restartTimeLimit() // first: even if starting the sound fails, the ring still ends
        // Mirrors the screen state (snooze length, call state) into the notification.
        // Started BEFORE audio and promoted via startForeground on the first real state so it is
        // serialized strictly after the provisional startForeground inside ActivityManagerService
        // (a direct NotificationManager.notify() can race ahead and get overwritten by the
        // provisional "Alarm" notification with no actions).
        var promotedReal = false
        notificationJob = scope.launch {
            session.state.filterNotNull()
                .filter { !it.ending }
                .collect { state ->
                    val notification = notifications.ringing(state, onlyAlertOnce = promotedReal)
                    if (!promotedReal) {
                        promotedReal = true
                        if (!enterForeground(notification)) notifications.updateRinging(notification)
                    } else {
                        notifications.updateRinging(notification)
                    }
                }
        }
        playAlarm(alarm)
        // Keeps "in N min" and the snooze limit current while ringing.
        refreshJob = scope.launch {
            while (isActive) {
                delay(REFRESH_MS)
                mutex.withLock {
                    session.state.value?.takeIf { !it.ending }?.let { publish(it.alarms, it.startedAt, previous = it) }
                }
            }
        }
    }

    private fun playAlarm(alarm: PrayerAlarm) {
        audio = AlarmAudio(this, crashReporter) { inCall -> session.setInCall(inCall) }.also {
            it.start(alarm.sound, alarm.vibrate, alarm.gentleStart)
        }
    }

    private fun restartTimeLimit() {
        timeLimitJob?.cancel()
        // A limit that already fired may be queued behind the mutex; the generation makes sure only
        // the latest limit can end the ring (e.g. not one an alarm that just joined restarted).
        val generation = ++timeLimitGeneration
        renewWakeLock() // a joined ring lasts longer than the first wake-lock timeout
        timeLimitJob = scope.launch {
            delay(AlarmDefaults.RING_MINUTES * 60_000L)
            // A separate job: endRing cancels timeLimitJob, which must not be the job running it.
            scope.launch {
                mutex.withLock { if (generation == timeLimitGeneration) endRing(Outcome.TIME_LIMIT) }
            }
        }
    }

    private fun publish(alarms: List<PrayerAlarm>, startedAt: Long, previous: AlarmRingingSession.State?) {
        val now = ZonedDateTime.now()
        val primary = alarms.firstOrNull { it.kind == AlarmKind.PRAYER } ?: alarms.first()
        val info = RingInfo.compute(primary, primary.prayerDate(), now, source)
        val maxMinutes = alarms.minOf { maxSnoozeMinutes(it, now) }
        val selected = SnoozePolicy.clamp(previous?.selectedSnoozeMinutes ?: snoozeMinutes(), maxMinutes)
        session.publish(
            AlarmRingingSession.State(
                alarms = alarms,
                startedAt = startedAt,
                info = info,
                maxSnoozeMinutes = maxMinutes,
                selectedSnoozeMinutes = selected,
                snoozesLeft = alarms.minOf { it.maxSnoozes - it.snoozeCount }.coerceAtLeast(0),
                inCall = previous?.inCall ?: false
            )
        )
    }

    /** The snooze length of every alarm (Settings → Alarm settings); readable before unlock. */
    private fun snoozeMinutes(): Int = alarmSettings.current().snoozeMinutes

    /** Allowance and prayer-end limit, measured from the ring's scheduled time. */
    private fun maxSnoozeMinutes(alarm: PrayerAlarm, now: ZonedDateTime): Int {
        val scheduledRing = alarm.nextRingAt?.let(::toZoned) ?: now
        val deadline = SnoozePolicy.deadline(alarm, alarm.prayerDate(), scheduledRing, source)
        return SnoozePolicy.maxMinutes(alarm, now, deadline)
    }

    // ------------------------------------------------------------------ end

    private suspend fun removeChangedAlarm(id: Long) {
        val state = session.state.value ?: return stopIfIdle()
        val ringing = state.alarms.firstOrNull { it.id == id } ?: return
        val current = repository.get(id)
        if (current?.enabled == true && current.ringingSince == ringing.ringingSince) return

        val remaining = state.alarms.filterNot { it.id == id }
        if (remaining.isEmpty()) {
            stopRinging()
        } else {
            publish(remaining, startedAt = state.startedAt, previous = state)
            if (state.alarms.first().id == id) {
                audio?.stop()
                playAlarm(remaining.first())
            }
        }
        if (current?.enabled == false) finishQuietly(current)
        else if (current != null) scheduler.reschedule(id)
    }

    private suspend fun endRing(outcome: Outcome) {
        val state = session.state.value ?: return stopIfIdle()
        if (state.ending) return
        Log.d(TAG, "endRing: $outcome for ${state.ids}")
        stopRingingEffects()
        session.beginEnding() // closes the screen; alarms stay "active" until released one by one
        val now = ZonedDateTime.now()
        val locked = isLocked()
        // Outcomes must be saved even if the service is being torn down meanwhile.
        withContext(NonCancellable) {
            if (!locked) {
                // A ring that started before unlock: first bring Room up to date with what
                // happened before unlock, and use the prayer times that can be read now.
                lockedScheduler.applyPendingLockedOutcomes()
                if (source === NO_PRAYER_TIMES) source = availablePrayerTimes()
            }
            for (ringing in state.alarms) {
                if (locked) {
                    try {
                        endLocked(ringing, outcome, state, now) // releases the alarm itself
                    } catch (e: Exception) {
                        Log.e(TAG, "ending locked ring of ${ringing.id} failed", e)
                        crashReporter.recordNonFatal(e)
                    } finally {
                        session.release(ringing.id)
                    }
                    continue
                }
                try {
                    val alarm = repository.get(ringing.id) ?: continue // deleted while ringing
                    if (!alarm.enabled) {
                        // Switched off while ringing: just end it (no snooze, no notification).
                        finishQuietly(alarm)
                        continue
                    }
                    if (alarm.ringingSince == null && alarm.nextRingAt == null) {
                        // A timing edit reset the row while this occurrence was still ringing.
                        session.release(alarm.id)
                        scheduler.reschedule(alarm.id)
                        continue
                    }
                    // Re-checked now (the screen's numbers can be up to 30 s old).
                    val max = maxSnoozeMinutes(alarm, now)
                    when (outcome) {
                        Outcome.SNOOZE -> {
                            val minutes = SnoozePolicy.clamp(state.selectedSnoozeMinutes, max)
                            if (minutes > 0) snooze(alarm, minutes, manual = true, now) else finish(alarm, missed = false)
                        }
                        Outcome.STOP -> finish(alarm, missed = false)
                        Outcome.TIME_LIMIT ->
                            if (max >= AlarmDefaults.SNOOZE_MIN_MINUTES) {
                                snooze(alarm, SnoozePolicy.clamp(snoozeMinutes(), max), manual = false, now)
                            } else {
                                finish(alarm, missed = true)
                            }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "ending ring of ${ringing.id} failed", e)
                    crashReporter.recordNonFatal(e)
                } finally {
                    session.release(ringing.id)
                }
            }
        }
        stopRinging()
    }

    private suspend fun snooze(alarm: PrayerAlarm, minutes: Int, manual: Boolean, now: ZonedDateTime) {
        val snoozed = alarm.copy(
            snoozeCount = alarm.snoozeCount + 1,
            snoozedUntil = now.toInstant().toEpochMilli() + minutes * 60_000L,
            ringingSince = null,
            lastSnoozeMinutes = if (manual) minutes else alarm.lastSnoozeMinutes
        )
        repository.save(snoozed)
        session.release(alarm.id) // before rescheduling: the scheduler skips active alarms
        scheduler.reschedule(alarm.id)
        notifications.postSnoozed(snoozed, automatic = !manual)
    }

    /** Before unlock: no Room. The outcome goes to the device-protected copy, applied after unlock. */
    private suspend fun endLocked(alarm: PrayerAlarm, outcome: Outcome, state: AlarmRingingSession.State, now: ZonedDateTime) {
        val max = SnoozePolicy.maxMinutes(alarm, now, null)
        val minutes = when (outcome) {
            Outcome.SNOOZE -> SnoozePolicy.clamp(state.selectedSnoozeMinutes, max)
            Outcome.TIME_LIMIT -> SnoozePolicy.clamp(snoozeMinutes(), max)
            Outcome.STOP -> 0
        }
        if (minutes > 0) {
            val snoozedUntil = now.toInstant().toEpochMilli() + minutes * 60_000L
            val snoozed = alarm.copy(
                snoozeCount = alarm.snoozeCount + 1,
                snoozedUntil = snoozedUntil,
                ringingSince = null,
                lastSnoozeMinutes = if (outcome == Outcome.SNOOZE) minutes else alarm.lastSnoozeMinutes
            )
            lockedScheduler.snoozeLocked(snoozed, snoozedUntil)
            session.release(alarm.id) // only after the copy is updated
            notifications.postSnoozed(snoozed, automatic = outcome == Outcome.TIME_LIMIT)
        } else {
            lockedScheduler.endLocked(alarm.id)
            session.release(alarm.id)
            if (outcome == Outcome.TIME_LIMIT) {
                notifications.postMissed(alarm, alarm.ringingSince ?: now.toInstant().toEpochMilli())
            } else {
                notifications.cancelStatus(alarm.id)
            }
        }
    }

    private suspend fun finishQuietly(alarm: PrayerAlarm) {
        repository.save(alarm.endOfRing())
        session.release(alarm.id)
        scheduler.reschedule(alarm.id)
        notifications.cancelStatus(alarm.id)
    }

    private suspend fun finish(alarm: PrayerAlarm, missed: Boolean) {
        val ringStart = alarm.ringingSince ?: System.currentTimeMillis()
        val ended = alarm.endOfRing()
        repository.save(ended)
        session.release(alarm.id)
        scheduler.reschedule(alarm.id)
        if (missed) notifications.postMissed(ended, ringStart) else notifications.cancelStatus(alarm.id)
    }

    // ------------------------------------------------------------------ teardown

    private fun stopRingingEffects() {
        timeLimitJob?.cancel()
        timeLimitGeneration++
        refreshJob?.cancel()
        notificationJob?.cancel()
        audio?.stop()
        audio = null
        // Kept while a new ring is about to start (it took the lock in onStartCommand).
        if (pendingStarts.get() == 0) {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    private fun stopRinging() {
        stopRingingEffects()
        session.clear()
        stopIfIdle()
    }

    /** Stops the service unless something rings or a new ring is about to start. */
    private fun stopIfIdle() {
        if (session.state.value != null || pendingStarts.get() > 0) return
        wakeLock?.let { if (it.isHeld) it.release() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureWakeLock() {
        if (wakeLock?.isHeld == true) return
        renewWakeLock()
    }

    /** A fresh lock with a full ring's timeout (the old one, if any, is released). */
    private fun renewWakeLock() {
        val old = wakeLock
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply {
                setReferenceCounted(false)
                acquire((AlarmDefaults.RING_MINUTES + 1) * 60_000L)
            }
        old?.let { if (it.isHeld) it.release() }
    }

    override fun onDestroy() {
        stopRingingEffects()
        wakeLock?.let { if (it.isHeld) it.release() } // nothing can use it any more
        wakeLock = null
        // If the system destroyed us mid-ring, the saved "ringing since" is reported as missed by
        // the scheduler's next run (at the latest the next app start).
        session.clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun PrayerAlarm.prayerDate(): LocalDate? = nextRingPrayerEpochDay?.let(LocalDate::ofEpochDay)

    private fun toZoned(ms: Long): ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    companion object {
        const val ACTION_START = "com.islamnotify.alarm.action.START_RING"
        const val ACTION_SNOOZE = "com.islamnotify.alarm.action.SNOOZE"
        const val ACTION_STOP = "com.islamnotify.alarm.action.STOP"
        const val ACTION_REPOST_NOTIFICATION = "com.islamnotify.alarm.action.REPOST_NOTIFICATION"
        private const val ACTION_REMOVE_ALARM = "com.islamnotify.alarm.action.REMOVE_ALARM"
        private const val TAG = "AlarmFlow"
        private const val WAKE_LOCK_TAG = "IslamNotify:AlarmRing"
        private const val REFRESH_MS = 30_000L
        private val NO_PRAYER_TIMES = PrayerDaySource { null }

        fun start(context: Context, alarmId: Long) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AlarmRingingService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(AlarmRingReceiver.EXTRA_ALARM_ID, alarmId)
            )
        }

        /** Remove a disabled, deleted or rescheduled alarm from the active ring. */
        fun removeAlarm(context: Context, id: Long) {
            context.startService(
                Intent(context, AlarmRingingService::class.java)
                    .setAction(ACTION_REMOVE_ALARM)
                    .putExtra(AlarmRingReceiver.EXTRA_ALARM_ID, id)
            )
        }

        /** Snooze / Stop from the ringing screen. */
        fun send(context: Context, action: String) {
            context.startService(Intent(context, AlarmRingingService::class.java).setAction(action))
        }
    }
}
