package com.islamnotify.alarm.presentation

import kotlinx.coroutines.sync.withLock
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.alarm.data.AlarmNotifications
import com.islamnotify.alarm.data.AlarmRingingService
import com.islamnotify.alarm.data.AlarmRingingSession
import com.islamnotify.alarm.data.AlarmPrayerTimes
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
        val prayerEpochDay: Long?,
        val skipping: Boolean
    )

    data class UiState(
        val loading: Boolean = true,
        val items: List<AlarmItem> = emptyList(),
        val next: AlarmItem? = null,
        val hasLocation: Boolean = true
    )

    sealed interface Message {
        /** [ringAt] null: saved, but no prayer times yet to schedule it. */
        data class Saved(val ringAt: ZonedDateTime?) : Message
        data class Deleted(val alarm: PrayerAlarm) : Message
    }

    /** Keeps "Tomorrow" / "in 7 h" current while the screen is open. */
    private val minuteTicks = flow {
        while (true) {
            emit(Unit)
            delay(60_000)
        }
    }

    val state: StateFlow<UiState> = combine(
        repository.observeAll(), reader.changes(), minuteTicks
    ) { alarms, inputs, _ -> build(alarms, inputs) }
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

    private fun build(alarms: List<PrayerAlarm>, inputs: PrayerInputs?): UiState {
        val source = inputs?.let(prayerTimes::source) ?: NO_PRAYER_TIMES
        val now = ZonedDateTime.now()
        val nowMs = now.toInstant().toEpochMilli()
        val items = alarms.map { alarm ->
            val snoozedUntil = alarm.snoozedUntil?.takeIf { it > nowMs }
            // Computed live (also for switched-off alarms, to show when they would ring).
            val enabled = alarm.copy(enabled = true)
            val plan = NextRingCalculator.next(enabled, now, source)
            val ringAt = snoozedUntil?.let(::toZoned) ?: plan?.ringAt
            val skipped = alarm.skippedPrayerEpochDay
            val skipping = if (skipped == null) {
                alarm.skipUntil?.let { it > nowMs } == true
            } else {
                val unskipped = enabled.copy(skipUntil = null, skippedPrayerEpochDay = null)
                NextRingCalculator.next(unskipped, now, source)?.prayerDate?.toEpochDay() == skipped
            }
            AlarmItem(
                alarm = alarm,
                ringAt = ringAt,
                snoozed = snoozedUntil != null,
                prayerEpochDay = plan?.prayerDate?.toEpochDay(),
                skipping = skipping
            )
        }
        return UiState(
            loading = false,
            items = items,
            next = items.filter { it.alarm.enabled && it.ringAt != null }.minByOrNull { it.ringAt!! },
            hasLocation = inputs != null
        )
    }


    fun setEnabled(alarm: PrayerAlarm, enabled: Boolean) = viewModelScope.launch {
        session.mutationMutex.withLock {
            val current = repository.get(alarm.id) ?: return@withLock
            val updated = if (enabled) current.freshStart() else current.copy(enabled = false)
            repository.save(updated)
            if (session.state.value?.ids?.contains(alarm.id) == true) {
                AlarmRingingService.removeAlarm(appContext, alarm.id)
            }
            if (enabled) notifications.cancelStatus(alarm.id)
            scheduler.reschedule(alarm.id)
            if (enabled) {
                _message.value = Message.Saved(repository.get(alarm.id)?.nextRingAt?.let(::toZoned))
            }
        }
    }

    fun skipNext(item: AlarmItem) = viewModelScope.launch {
        val ringAt = item.ringAt ?: return@launch
        if (item.snoozed) return@launch
        repository.save(item.alarm.copy(
            skipUntil = ringAt.toInstant().toEpochMilli(),
            skippedPrayerEpochDay = item.prayerEpochDay,
            nextRingAt = null
        ))
        scheduler.reschedule(item.alarm.id)
    }

    fun unskip(alarm: PrayerAlarm) = viewModelScope.launch {
        repository.save(alarm.copy(skipUntil = null, skippedPrayerEpochDay = null, nextRingAt = null))
        scheduler.reschedule(alarm.id)
    }

    fun delete(alarm: PrayerAlarm) = viewModelScope.launch {
        session.mutationMutex.withLock {
            repository.delete(alarm.id)
            scheduler.cancel(alarm.id)
            if (session.state.value?.ids?.contains(alarm.id) == true) {
                AlarmRingingService.removeAlarm(appContext, alarm.id)
            }
            _message.value = Message.Deleted(alarm)
        }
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
