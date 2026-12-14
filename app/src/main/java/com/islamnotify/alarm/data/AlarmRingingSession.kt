package com.islamnotify.alarm.data

import kotlinx.coroutines.sync.Mutex
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.RingInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-process state of the ring that is happening right now. Owned by [AlarmRingingService],
 * read by the ringing screen, the notification and the azan code (which stays quiet meanwhile).
 *
 * An alarm counts as "active" (the scheduler leaves it alone) from the moment its broadcast
 * arrives until the service has saved its outcome and called [release].
 */
@Singleton
class AlarmRingingSession @Inject constructor() {
    // Serialize editor and list mutations with the ringing service's database updates.
    internal val mutationMutex = Mutex()

    data class State(
        /** Alarms ringing together (usually one; two when they share a minute). */
        val alarms: List<PrayerAlarm>,
        val startedAt: Long,
        val info: RingInfo?,
        /** Longest snooze allowed right now; 0 = snoozing isn't possible. */
        val maxSnoozeMinutes: Int,
        /** The snooze length shown on the button. */
        val selectedSnoozeMinutes: Int,
        val snoozesLeft: Int,
        val inCall: Boolean = false,
        /** Snooze/Stop/time limit happened; outcomes are being saved. The screen closes. */
        val ending: Boolean = false
    ) {
        val canSnooze: Boolean get() = !ending && maxSnoozeMinutes >= AlarmDefaults.SNOOZE_MIN_MINUTES
        val ids: Set<Long> get() = alarms.mapTo(HashSet()) { it.id }
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    /** Alarms whose broadcast arrived but whose ring hasn't been published yet (id -> arrival). */
    private val incoming = ConcurrentHashMap<Long, Long>()

    /** True while an alarm rings or is about to. The azan stays silent meanwhile. */
    val isRinging: Boolean
        get() = _state.value?.alarms?.isNotEmpty() == true ||
            incoming.values.any { System.currentTimeMillis() - it < INCOMING_TTL_MS }

    /** True if [id] is ringing or about to — the scheduler must not touch it. */
    fun isActive(id: Long): Boolean {
        if (_state.value?.ids?.contains(id) == true) return true
        val at = incoming[id] ?: return false
        return System.currentTimeMillis() - at < INCOMING_TTL_MS
    }

    fun markIncoming(id: Long) {
        incoming[id] = System.currentTimeMillis()
    }

    fun clearIncoming(id: Long) {
        incoming.remove(id)
    }

    fun publish(state: State) {
        _state.value = state
    }

    /** The ring is ending: the screen closes, the alarms stay "active" until [release]d. */
    fun beginEnding() = _state.update { it?.copy(ending = true) }

    /** [id]'s outcome is saved: the scheduler may handle it again. */
    fun release(id: Long) = _state.update { s -> s?.copy(alarms = s.alarms.filterNot { it.id == id }) }

    fun clear() {
        _state.value = null
    }

    fun setInCall(inCall: Boolean) = _state.update { it?.copy(inCall = inCall) }

    /** Moves the selected snooze by [steps] (±1) within the allowed range. */
    fun adjustSnooze(steps: Int) = _state.update { s ->
        if (s == null || !s.canSnooze) return@update s
        val next = s.selectedSnoozeMinutes + steps * AlarmDefaults.SNOOZE_STEP_MINUTES
        s.copy(selectedSnoozeMinutes = next.coerceIn(AlarmDefaults.SNOOZE_MIN_MINUTES, s.maxSnoozeMinutes))
    }

    private companion object {
        const val INCOMING_TTL_MS = 2 * 60_000L
    }
}
