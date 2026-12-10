package com.islamnotify.alarm.presentation

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.islamnotify.alarm.data.AlarmNotifications
import com.islamnotify.alarm.data.AlarmPrayerTimes
import com.islamnotify.alarm.data.AlarmSettingsStore
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmPreset
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.domain.NextRingCalculator
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.alarm.domain.freshStart
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.common.Screen
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.data.UserSoundLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlin.math.abs

/** Before / At / After a prayer. */
enum class OffsetDirection { BEFORE, AT, AFTER }

@HiltViewModel
class AlarmEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val appContext: Context,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val prayerTimes: AlarmPrayerTimes,
    private val savedEvents: AlarmSavedEvents,
    private val notifications: AlarmNotifications,
    private val alarmSettings: AlarmSettingsStore
) : ViewModel() {

    data class State(
        val loaded: Boolean = false,
        val isNew: Boolean = true,
        val draft: PrayerAlarm = PrayerAlarm(kind = AlarmKind.PRAYER),
        /** Minutes shown in the stepper; kept while "At" is selected, so switching back restores it. */
        val minutes: Int = 10,
        val direction: OffsetDirection = OffsetDirection.BEFORE,
        /** When the draft would ring next; null when it can't be computed (no location yet). */
        val preview: ZonedDateTime? = null,
        /** Today's prayer times for the picker; empty without a saved location. */
        val todayTimes: Map<PrayerTypes, ZonedDateTime> = emptyMap(),
        val saving: Boolean = false
    ) {
        val hasLocation: Boolean get() = todayTimes.isNotEmpty()
    }

    /**
     * One-shot results for the screen (it closes on them). [SAVED_TURNED_ON]: a new alarm saved on,
     * or an edit that switched an alarm on (the moment to ask for lock-screen alarms).
     */
    enum class Event { SAVED, SAVED_TURNED_ON, DELETED }

    private val _events = kotlinx.coroutines.channels.Channel<Event>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val events: kotlinx.coroutines.flow.Flow<Event> = _events.receiveAsFlow()

    private val route = savedStateHandle.toRoute<Screen.AlarmEdit>()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var source: PrayerDaySource = PrayerDaySource { null }
    /** The draft as first shown, to know whether leaving would lose changes. */
    private var initialDraft: PrayerAlarm? = null

    init {
        viewModelScope.launch {
            source = prayerTimes.currentSource() ?: PrayerDaySource { null }
            val today = source.dayOf(LocalDate.now())?.times.orEmpty()
            val draft = if (route.id != 0L) {
                repository.get(route.id) ?: withSettings(newDraft())
            } else {
                withSettings(newDraft())
            }
            initialDraft = draft
            _state.value = State(
                loaded = true,
                isNew = route.id == 0L,
                draft = draft,
                minutes = abs(draft.offsetMinutes).takeIf { it > 0 } ?: 10,
                direction = when {
                    draft.offsetMinutes < 0 -> OffsetDirection.BEFORE
                    draft.offsetMinutes > 0 -> OffsetDirection.AFTER
                    else -> OffsetDirection.AT
                },
                todayTimes = today
            ).withPreview()
        }
    }

    private fun newDraft(): PrayerAlarm {
        val preset = route.preset?.let { name -> AlarmPreset.entries.find { it.name == name } }
        if (preset != null) {
            return PrayerAlarm(
                kind = AlarmKind.PRAYER,
                prayer = preset.prayer,
                offsetMinutes = preset.offsetMinutes,
                repeatDays = DayOfWeek.values().toSet(),
                name = AlarmText.presetName(appContext.getLocalizedContext(), preset),
                nameIsCustom = true
            )
        }
        return if (route.kind == AlarmKind.FIXED.name) {
            val inAnHour = LocalTime.now().plusHours(1)
            PrayerAlarm(kind = AlarmKind.FIXED, hour = inAnHour.hour, minute = 0)
        } else {
            PrayerAlarm(kind = AlarmKind.PRAYER, prayer = PrayerTypes.FAJR, offsetMinutes = -10)
        }
    }

    /**
     * A new alarm starts with the global sound for its kind and snooze limit (Settings → Alarm
     * settings). An added sound deleted since then falls back to the phone's alarm tone.
     */
    private suspend fun withSettings(draft: PrayerAlarm): PrayerAlarm {
        val settings = alarmSettings.current()
        val sound = settings.soundFor(draft.kind).let { sound ->
            val missing = sound is AlarmSound.UserFile && withContext(Dispatchers.IO) {
                UserSoundLibrary.file(appContext, sound.fileName) == null
            }
            if (missing) AlarmSound.Default else sound
        }
        return draft.copy(sound = sound, maxSnoozes = settings.maxSnoozes)
    }

    // ------------------------------------------------------------------ edits

    fun setPrayer(type: PrayerTypes) = edit { it.copy(prayer = type) }

    fun setDirection(direction: OffsetDirection) {
        _state.update { s -> s.copy(direction = direction).withOffset() }
    }

    /** ± [delta] minutes on the stepper (5 per tap, 1 per long-press). */
    fun changeMinutes(delta: Int) {
        _state.update { s ->
            val next = (s.minutes + delta).coerceIn(1, AlarmDefaults.MAX_OFFSET_MINUTES)
            s.copy(minutes = next).withOffset()
        }
    }

    fun setTime(hour: Int, minute: Int) = edit { it.copy(hour = hour, minute = minute) }

    fun toggleDay(day: DayOfWeek) = edit {
        it.copy(repeatDays = if (day in it.repeatDays) it.repeatDays - day else it.repeatDays + day)
    }

    fun setSound(sound: AlarmSound) = edit { it.copy(sound = sound) }
    fun setVibrate(on: Boolean) = edit { it.copy(vibrate = on) }
    fun setGentleStart(on: Boolean) = edit { it.copy(gentleStart = on) }
    fun setMaxSnoozes(count: Int) = edit { it.copy(maxSnoozes = count) }

    /** A blank name goes back to the automatic one (the prayer's name). */
    fun setName(text: String) = edit { it.copy(name = text, nameIsCustom = text.isNotBlank()) }

    private fun edit(transform: (PrayerAlarm) -> PrayerAlarm) {
        _state.update { s -> s.copy(draft = transform(s.draft)).withPreview() }
    }

    private fun State.withOffset(): State {
        val signed = when (direction) {
            OffsetDirection.BEFORE -> -minutes
            OffsetDirection.AT -> 0
            OffsetDirection.AFTER -> minutes
        }
        return copy(draft = draft.copy(offsetMinutes = signed)).withPreview()
    }

    private fun State.withPreview(): State {
        // Exactly what saving will schedule.
        val ring = NextRingCalculator.next(toSave(draft, isNew), ZonedDateTime.now(), source)
        return copy(preview = ring?.ringAt)
    }

    // ------------------------------------------------------------------ save / delete

    /** True when leaving now would lose changes. */
    fun hasChanges(): Boolean {
        val s = _state.value
        return s.loaded && s.draft != initialDraft
    }

    /**
     * What saving stores. A change to when it rings (rule, time, days) or switching it back on
     * starts it fresh: no skip, no leftover ring state, and an edited rule may ring again today.
     * Only cosmetic changes (name, sound, …) keep an active snooze or "skip next time".
     */
    private fun toSave(draft: PrayerAlarm, isNew: Boolean): PrayerAlarm {
        val base = if (isCosmeticEdit(draft, isNew)) draft else draft.freshStart()
        return base.copy(name = base.name.trim(), nameIsCustom = base.name.isNotBlank())
    }

    /** True when nothing that decides when it rings changed (and it was already on). */
    private fun isCosmeticEdit(draft: PrayerAlarm, isNew: Boolean): Boolean {
        val original = initialDraft ?: return false
        return !isNew && original.enabled && sameTiming(original, draft)
    }

    private fun sameTiming(a: PrayerAlarm, b: PrayerAlarm) =
        a.kind == b.kind && a.prayer == b.prayer && a.offsetMinutes == b.offsetMinutes &&
            a.hour == b.hour && a.minute == b.minute && a.repeatDays == b.repeatDays

    /** Saves, schedules, reports the next ring to the Alarms tab, then emits [Event.SAVED]. */
    fun save() {
        val s = _state.value
        if (!s.loaded || s.saving) return
        if (!s.isNew && s.draft == initialDraft) {
            _events.trySend(Event.SAVED) // nothing changed: keep snooze/skip as they are
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            var toSave = toSave(s.draft, s.isNew)
            if (isCosmeticEdit(s.draft, s.isNew)) {
                // Only the user's fields go onto the CURRENT row, so ring state that changed while
                // the screen was open (a ring, a snooze) isn't overwritten with the old copy.
                // Keeps the current on/off state too (a one-time alarm may have rung and switched
                // itself off meanwhile).
                val current = repository.get(toSave.id)
                if (current != null && sameTiming(current, toSave)) {
                    toSave = current.copy(
                        name = toSave.name, nameIsCustom = toSave.nameIsCustom, sound = toSave.sound,
                        vibrate = toSave.vibrate, gentleStart = toSave.gentleStart, maxSnoozes = toSave.maxSnoozes
                    )
                }
            }
            val turnedOn = toSave.enabled && (s.isNew || initialDraft?.enabled == false)
            val id = repository.save(toSave)
            if (toSave.snoozedUntil == null) notifications.cancelStatus(id) // a timing edit ends a snooze
            scheduler.reschedule(id)
            savedEvents.saved(repository.get(id)?.nextRingAt)
            _events.send(if (turnedOn) Event.SAVED_TURNED_ON else Event.SAVED)
        }
    }

    fun delete() {
        val id = _state.value.draft.id
        if (id == 0L) {
            _events.trySend(Event.DELETED)
            return
        }
        viewModelScope.launch {
            // Row first: a reschedule running meanwhile then finds nothing to register.
            repository.delete(id)
            scheduler.cancel(id)
            _events.send(Event.DELETED)
        }
    }
}
