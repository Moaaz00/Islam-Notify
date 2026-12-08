package com.islamnotify.alarm.presentation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.alarm.data.AlarmNotifications
import com.islamnotify.alarm.data.AlarmRingingService
import com.islamnotify.alarm.data.AlarmRingingSession
import com.islamnotify.alarm.data.AlarmPrayerTimes
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.NextRingCalculator
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.alarm.domain.freshStart
import com.islamnotify.common.data.PrayerInputs
import com.islamnotify.common.data.PrayerInputsReader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Tells the Alarms tab that the edit screen saved an alarm (for the "Alarm set for…" message). */
@Singleton
class AlarmSavedEvents @Inject constructor() {
    private val _events = MutableSharedFlow<Long?>(extraBufferCapacity = 1)
    /** The saved alarm's next ring (epoch millis), or null when it can't be scheduled yet. */
    val events: SharedFlow<Long?> = _events.asSharedFlow()
    fun saved(nextRingAt: Long?) {
        _events.tryEmit(nextRingAt)
    }
}

@HiltViewModel
class AlarmsViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val prayerTimes: AlarmPrayerTimes,
    private val notifications: AlarmNotifications,
    private val session: AlarmRingingSession,
    reader: PrayerInputsReader,
    savedEvents: AlarmSavedEvents
) : ViewModel() {

    data class AlarmItem(
        val alarm: PrayerAlarm,
        /** When it rings next (snooze included), or null when it can't be scheduled. */
        val ringAt: ZonedDateTime?,
        val snoozed: Boolean,
        val skipping: Boolean
    )

    data class UiState(
        val loading: Boolean = true,
        val items: List<AlarmItem> = emptyList(),
        val next: AlarmItem? = null,
        val warnings: List<AlarmWarning> = emptyList(),
        val hasLocation: Boolean = true
    )

    sealed interface Message {
        /** [ringAt] null: saved, but no prayer times yet to schedule it. */
        data class Saved(val ringAt: ZonedDateTime?) : Message
        data class Deleted(val alarm: PrayerAlarm) : Message
    }

    private val deviceWarnings = MutableStateFlow(AlarmWarnings.check(appContext))
    private var exactAllowed = AlarmWarnings.exactAlarmsAllowed(appContext)

    /** Keeps "Tomorrow" / "in 7 h" current while the screen is open. */
    private val minuteTicks = flow {
        while (true) {
            emit(Unit)
            delay(60_000)
        }
    }

    val state: StateFlow<UiState> = combine(
        repository.observeAll(), reader.changes(), deviceWarnings, minuteTicks
    ) { alarms, inputs, warnings, _ -> build(alarms, inputs, warnings) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private val _message = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = _message.asStateFlow()

    init {
        viewModelScope.launch {
            savedEvents.events.collect { ringAt ->
                _message.value = Message.Saved(ringAt?.let { toZoned(it) })
            }
        }
    }

    private fun build(alarms: List<PrayerAlarm>, inputs: PrayerInputs?, warnings: List<AlarmWarning>): UiState {
        val source = inputs?.let(prayerTimes::source) ?: NO_PRAYER_TIMES
        val now = ZonedDateTime.now()
        val nowMs = now.toInstant().toEpochMilli()
        val items = alarms.map { alarm ->
            val snoozedUntil = alarm.snoozedUntil?.takeIf { it > nowMs }
            // Computed live (also for switched-off alarms, to show when they would ring).
            val ringAt = snoozedUntil?.let(::toZoned)
                ?: NextRingCalculator.next(alarm.copy(enabled = true), now, source)?.ringAt
            AlarmItem(
                alarm = alarm,
                ringAt = ringAt,
                snoozed = snoozedUntil != null,
                skipping = alarm.skipUntil?.let { it > nowMs } == true
            )
        }
        val needsLocation = inputs == null && alarms.any { it.kind == AlarmKind.PRAYER }
        return UiState(
            loading = false,
            items = items,
            next = items.filter { it.alarm.enabled && it.ringAt != null }.minByOrNull { it.ringAt!! },
            warnings = warnings + if (needsLocation) listOf(AlarmWarning.NO_LOCATION) else emptyList(),
            hasLocation = inputs != null
        )
    }

    /** Called when the screen resumes (the user may have changed a setting meanwhile). */
    fun refreshDeviceWarnings() {
        deviceWarnings.value = AlarmWarnings.check(appContext)
        val nowExact = AlarmWarnings.exactAlarmsAllowed(appContext)
        if (nowExact && !exactAllowed) {
            // Alarms registered as inexact while the permission was off: register them exactly.
            viewModelScope.launch { scheduler.rescheduleAll() }
        }
        exactAllowed = nowExact
    }

    /** Ends the ring of [id] if it's ringing right now (switched off or deleted meanwhile). */
    private fun stopIfRinging(id: Long) {
        if (session.state.value?.ids?.contains(id) == true) {
            AlarmRingingService.send(appContext, AlarmRingingService.ACTION_STOP)
        }
    }

    fun setEnabled(alarm: PrayerAlarm, enabled: Boolean) = viewModelScope.launch {
        val updated = if (enabled) {
            alarm.freshStart()
        } else {
            alarm.copy(enabled = false)
        }
        repository.save(updated)
        if (!enabled) stopIfRinging(alarm.id)
        if (enabled) notifications.cancelStatus(alarm.id)
        scheduler.reschedule(alarm.id)
        if (enabled) {
            _message.value = Message.Saved(repository.get(alarm.id)?.nextRingAt?.let(::toZoned))
        }
    }

    fun skipNext(item: AlarmItem) = viewModelScope.launch {
        val ringAt = item.ringAt ?: return@launch
        if (item.snoozed) return@launch
        repository.save(item.alarm.copy(skipUntil = ringAt.toInstant().toEpochMilli(), nextRingAt = null))
        scheduler.reschedule(item.alarm.id)
    }

    fun unskip(alarm: PrayerAlarm) = viewModelScope.launch {
        repository.save(alarm.copy(skipUntil = null, nextRingAt = null))
        scheduler.reschedule(alarm.id)
    }

    fun delete(alarm: PrayerAlarm) = viewModelScope.launch {
        stopIfRinging(alarm.id)
        // Row first: a reschedule running meanwhile then finds nothing to register.
        repository.delete(alarm.id)
        scheduler.cancel(alarm.id)
        _message.value = Message.Deleted(alarm)
    }

    fun undoDelete(alarm: PrayerAlarm) = viewModelScope.launch {
        repository.restore(
            alarm.copy(
                snoozedUntil = null, snoozeCount = 0, ringingSince = null,
                nextRingAt = null, nextRingPrayerEpochDay = null
            )
        )
        scheduler.reschedule(alarm.id)
    }

    fun messageShown() {
        _message.value = null
    }

    private fun toZoned(ms: Long): ZonedDateTime =
        ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    private companion object {
        val NO_PRAYER_TIMES = PrayerDaySource { null }
    }
}
