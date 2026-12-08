package com.islamnotify.alarm.data

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.alarm.domain.RingInfo
import com.islamnotify.alarm.domain.SnoozePolicy
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.sounds.data.SoundsMediaService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZonedDateTime
import javax.inject.Inject

/**
 * Plays a ring and owns it until it ends. Every way a ring can end — Snooze or Stop from the
 * screen, the notification or the volume keys, or the [AlarmDefaults.RING_MINUTES] time limit —
 * goes through [endRing], which saves the outcome and asks the scheduler for the next ring.
 *
 * When the time limit passes without an answer, the alarm snoozes itself while it still can
 * (allowance left and before the prayer's end); otherwise it ends as missed.
 */
@AndroidEntryPoint
class AlarmRingingService : Service() {

    @Inject lateinit var repository: AlarmRepository
    @Inject lateinit var scheduler: AlarmScheduler
    @Inject lateinit var prayerTimes: AlarmPrayerTimes
    @Inject lateinit var session: AlarmRingingSession
    @Inject lateinit var notifications: AlarmNotifications
    @Inject lateinit var crashReporter: CrashReporter

    private enum class Outcome { SNOOZE, STOP, TIME_LIMIT }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private var audio: AlarmAudio? = null
    private var timeLimitJob: Job? = null
    private var refreshJob: Job? = null
    private var notificationJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var source: PrayerDaySource = NO_PRAYER_TIMES

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val id = intent.getLongExtra(AlarmRingReceiver.EXTRA_ALARM_ID, -1L)
                if (!enterForeground() || id < 0) {
                    if (session.state.value == null) stopRinging()
                    return START_NOT_STICKY
                }
                scope.launch { mutex.withLock { addAlarm(id) } }
            }
            ACTION_SNOOZE -> scope.launch { mutex.withLock { endRing(Outcome.SNOOZE) } }
            ACTION_STOP -> scope.launch { mutex.withLock { endRing(Outcome.STOP) } }
            else -> if (session.state.value == null) stopSelf()
        }
        // Not sticky: if the system kills the ring, the saved "ringing since" is reported as
        // missed later instead of a ring restarting at a random moment.
        return START_NOT_STICKY
    }

    /** Must run within seconds of startForegroundService, before anything slow. */
    private fun enterForeground(): Boolean = try {
        ServiceCompat.startForeground(
            this,
            AlarmNotifications.RING_NOTIFICATION_ID,
            session.state.value?.let(notifications::ringing) ?: notifications.provisionalRinging(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        true
    } catch (e: Exception) {
        Log.e(TAG, "startForeground failed", e)
        crashReporter.recordNonFatal(e)
        false
    }

    // ------------------------------------------------------------------ start

    private suspend fun addAlarm(id: Long) {
        session.clearIncoming(id)
        val current = session.state.value
        if (current?.ids?.contains(id) == true) return
        val alarm = repository.get(id)?.takeIf { it.enabled }
        if (alarm == null) {
            Log.w(TAG, "alarm $id is gone or off; not ringing")
            if (current == null) stopRinging()
            return
        }
        val now = System.currentTimeMillis()
        val ringing = alarm.copy(ringingSince = now)
        repository.save(ringing)
        notifications.cancelStatus(id)

        if (current == null) {
            source = prayerTimes.currentSource() ?: NO_PRAYER_TIMES
            publish(listOf(ringing), startedAt = now, previous = null)
            startRingingEffects(ringing)
        } else {
            // Two alarms in the same minute ring as one.
            publish(current.alarms + ringing, startedAt = current.startedAt, previous = current)
        }
    }

    private fun startRingingEffects(alarm: PrayerAlarm) {
        // The app's azan only pauses when it loses audio focus; stop it for good.
        sendBroadcast(Intent(SoundsMediaService.CANCEL_AZAN_ACTION).setPackage(packageName))

        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { acquire((AlarmDefaults.RING_MINUTES + 1) * 60_000L) }

        audio = AlarmAudio(this, crashReporter) { inCall -> session.setInCall(inCall) }.also {
            it.start(alarm.sound, alarm.vibrate, alarm.gentleStart)
        }

        timeLimitJob = scope.launch {
            delay(AlarmDefaults.RING_MINUTES * 60_000L)
            mutex.withLock { endRing(Outcome.TIME_LIMIT) }
        }
        // Keeps "in N min" and the snooze limit current while ringing.
        refreshJob = scope.launch {
            while (isActive) {
                delay(REFRESH_MS)
                mutex.withLock {
                    session.state.value?.let { publish(it.alarms, it.startedAt, previous = it) }
                }
            }
        }
        // Mirrors the screen state (snooze length, call state) into the notification.
        notificationJob = scope.launch {
            session.state.filterNotNull()
                .map { notifications.ringing(it) }
                .collect { notifications.updateRinging(it) }
        }
    }

    private fun publish(alarms: List<PrayerAlarm>, startedAt: Long, previous: AlarmRingingSession.State?) {
        val now = ZonedDateTime.now()
        val primary = alarms.firstOrNull { it.kind == AlarmKind.PRAYER } ?: alarms.first()
        val info = RingInfo.compute(primary, primary.prayerDate(), now, source)
        val maxMinutes = alarms.minOf { a ->
            SnoozePolicy.maxMinutes(a, now, SnoozePolicy.deadline(a, a.prayerDate(), now, source))
        }
        val selected = SnoozePolicy.clamp(previous?.selectedSnoozeMinutes ?: primary.lastSnoozeMinutes, maxMinutes)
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

    // ------------------------------------------------------------------ end

    private suspend fun endRing(outcome: Outcome) {
        val state = session.state.value ?: run { stopRinging(); return }
        Log.d(TAG, "endRing: $outcome for ${state.ids}")
        stopRingingEffects()
        // Cleared before rescheduling: the scheduler skips alarms the session still reports as
        // ringing. Also closes the ringing screen.
        session.clear()
        val now = ZonedDateTime.now()
        for (ringing in state.alarms) {
            val alarm = repository.get(ringing.id) ?: continue
            try {
                when (outcome) {
                    Outcome.SNOOZE ->
                        if (state.canSnooze) snooze(alarm, state.selectedSnoozeMinutes, manual = true)
                        else finish(alarm, missed = false)
                    Outcome.STOP -> finish(alarm, missed = false)
                    Outcome.TIME_LIMIT -> {
                        val max = SnoozePolicy.maxMinutes(
                            alarm, now, SnoozePolicy.deadline(alarm, alarm.prayerDate(), now, source)
                        )
                        if (max >= AlarmDefaults.SNOOZE_MIN_MINUTES) {
                            snooze(alarm, SnoozePolicy.clamp(alarm.lastSnoozeMinutes, max), manual = false)
                        } else {
                            finish(alarm, missed = true)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "ending ring of ${alarm.id} failed", e)
                crashReporter.recordNonFatal(e)
            }
        }
        stopRinging()
    }

    private suspend fun snooze(alarm: PrayerAlarm, minutes: Int, manual: Boolean) {
        val snoozed = alarm.copy(
            snoozeCount = alarm.snoozeCount + 1,
            snoozedUntil = System.currentTimeMillis() + minutes * 60_000L,
            ringingSince = null,
            lastSnoozeMinutes = if (manual) minutes else alarm.lastSnoozeMinutes
        )
        repository.save(snoozed)
        scheduler.reschedule(alarm.id)
        notifications.postSnoozed(snoozed, automatic = !manual)
    }

    private suspend fun finish(alarm: PrayerAlarm, missed: Boolean) {
        val ringStart = alarm.ringingSince ?: System.currentTimeMillis()
        val ended = alarm.endOfRing()
        repository.save(ended)
        scheduler.reschedule(alarm.id)
        if (missed) notifications.postMissed(ended, ringStart) else notifications.cancelStatus(alarm.id)
    }

    private fun stopRingingEffects() {
        timeLimitJob?.cancel()
        refreshJob?.cancel()
        notificationJob?.cancel()
        audio?.stop()
        audio = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun stopRinging() {
        stopRingingEffects()
        session.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopRingingEffects()
        // If the system destroyed us mid-ring, the saved "ringing since" is reported as missed by
        // the scheduler's next run.
        session.clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun PrayerAlarm.prayerDate(): LocalDate? = nextRingPrayerEpochDay?.let(LocalDate::ofEpochDay)

    companion object {
        const val ACTION_START = "com.islamnotify.alarm.action.START_RING"
        const val ACTION_SNOOZE = "com.islamnotify.alarm.action.SNOOZE"
        const val ACTION_STOP = "com.islamnotify.alarm.action.STOP"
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

        /** Snooze / Stop from the ringing screen. */
        fun send(context: Context, action: String) {
            context.startService(Intent(context, AlarmRingingService::class.java).setAction(action))
        }
    }
}
