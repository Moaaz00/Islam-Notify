package com.islamnotify.calendar.presentation

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.calendar.domain.CalendarRepository
import com.islamnotify.calendar.domain.DateConfig
import com.islamnotify.calendar.domain.model.CalendarMode
import com.islamnotify.common.data.PrayerInputsReader
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.DatePrayerResult
import com.islamnotify.prayer_times.domain.PrayerDataUseCase
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.prayer_times.util.PrayerUtils.toPrayersEntities
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

/** The prayer-times part of the day panel. */
sealed interface DayPrayerState {
    data object Loading : DayPrayerState
    data object NoLocation : DayPrayerState
    data object Error : DayPrayerState

    /**
     * @param date the day these times belong to.
     * @param nextPrayerType the upcoming event, only for today (other days have no highlight).
     */
    data class Ready(
        val date: LocalDate,
        val prayerTimes: PrayerTimes,
        val locationName: String?,
        val nextPrayerType: PrayerTypes?
    ) : DayPrayerState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val calendarRepository: CalendarRepository,
    private val prayerDataUseCase: PrayerDataUseCase,
    private val prayerInputsReader: PrayerInputsReader,
    private val crashReporter: CrashReporter,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    /** Kept in [SavedStateHandle] so the selection survives process death. Read synchronously. */
    private val selectedEpochDay: StateFlow<Long> =
        savedStateHandle.getStateFlow(KEY_SELECTED_DAY, LocalDate.now().toEpochDay())

    val selectedDate: StateFlow<LocalDate> = selectedEpochDay
        .map { LocalDate.ofEpochDay(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocalDate.ofEpochDay(selectedEpochDay.value))

    private val selected: LocalDate get() = LocalDate.ofEpochDay(selectedEpochDay.value)

    /**
     * Hijri adjustment + calendar mode; null until the first read. A read error shows the defaults
     * and then re-subscribes (with back-off) so later changes are still observed.
     */
    val config: StateFlow<DateConfig?> = calendarRepository.observeConfig()
        .retryWhen { e, attempt ->
            Log.e(TAG, "observeConfig failed (attempt $attempt); using defaults", e)
            if (attempt == 0L) {
                crashReporter.recordNonFatal(e)
                emit(DateConfig())
            }
            delay(minOf(30_000L, 1_000L shl attempt.coerceAtMost(5L).toInt()))
            true
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Bumped on resume so a clock/day change is picked up even without a settings write. */
    private val refreshTick = MutableStateFlow(0)

    /** Reacts live to saved location, calculation method, offsets, or DST changes. */
    private val prayerInputsFingerprint: Flow<String?> = prayerInputsReader.changes()
        .map { it?.fingerprint }
        .distinctUntilChanged()

    val prayerState: StateFlow<DayPrayerState> =
        combine(
            selectedEpochDay,
            _today,
            refreshTick,
            prayerInputsFingerprint
        ) { day, today, _, _ -> LocalDate.ofEpochDay(day) to today }
            .flatMapLatest { (date, today) -> prayerStateFor(date, today) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DayPrayerState.Loading)

    init {
        // After process death the restored selection may be an old "today": follow the day change
        // the same way updateToday() does while alive.
        val savedToday: Long? = savedStateHandle[KEY_TODAY]
        if (savedToday != null && savedToday != _today.value.toEpochDay() && selectedEpochDay.value == savedToday) {
            selectDate(_today.value)
        }
        savedStateHandle[KEY_TODAY] = _today.value.toEpochDay()

        // Move "today" at midnight even if the screen stays open.
        viewModelScope.launch {
            while (true) {
                val now = LocalDateTime.now()
                val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
                delay(Duration.between(now, nextMidnight).toMillis() + 1_000)
                updateToday()
            }
        }
    }

    private fun prayerStateFor(date: LocalDate, today: LocalDate): Flow<DayPrayerState> = flow {
        when (val result = prayerDataUseCase.getPrayerTimesForDate(date)) {
            DatePrayerResult.NoLocation -> emit(DayPrayerState.NoLocation)
            DatePrayerResult.Error -> emit(DayPrayerState.Error)
            is DatePrayerResult.Success -> {
                val ready = DayPrayerState.Ready(
                    date = date,
                    prayerTimes = result.prayerTimes,
                    locationName = result.locationData.locationName,
                    nextPrayerType = null
                )
                if (date != today) {
                    emit(ready)
                } else {
                    // Same "next prayer" rule as the main screen; re-evaluated when it passes.
                    // toPrayersEntities builds millis for *today*, which is right only here.
                    val entities = result.prayerTimes.toPrayersEntities("CalendarViewModel")
                    while (true) {
                        val next = prayerDataUseCase.getNextPrayer(entities)
                        emit(ready.copy(nextPrayerType = next.type))
                        if (next.type == PrayerTypes.EMPTY || next.millis == Long.MAX_VALUE) break
                        delay((next.millis - System.currentTimeMillis()).coerceAtLeast(0) + 1_000)
                    }
                }
            }
        }
    }.catch { e ->
        Log.e(TAG, "prayer times for $date failed", e)
        crashReporter.recordNonFatal(e)
        emit(DayPrayerState.Error)
    }

    fun onResume() {
        updateToday()
        refreshTick.value++
    }

    fun selectDate(date: LocalDate) {
        savedStateHandle[KEY_SELECTED_DAY] = date.toEpochDay()
    }

    fun goToToday() {
        updateToday()
        selectDate(_today.value)
    }

    /**
     * A month page finished settling. Keep the selection if it is on that page; otherwise select
     * today if the page holds it, else the page's first day — so the day panel always belongs to
     * the visible month.
     */
    fun onMonthShown(first: LocalDate, last: LocalDate) {
        if (selected in first..last) return
        val today = _today.value
        selectDate(if (today in first..last) today else first)
    }

    fun setMode(mode: CalendarMode) {
        viewModelScope.launch {
            try {
                calendarRepository.saveCalendarMode(mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "saving calendar mode failed", e)
                crashReporter.recordNonFatal(e)
            }
        }
    }

    private fun updateToday() {
        val now = LocalDate.now()
        val old = _today.value
        if (now == old) return
        // If the user was looking at "today", follow the day change.
        if (selected == old) selectDate(now)
        _today.value = now
        savedStateHandle[KEY_TODAY] = now.toEpochDay()
    }

    private companion object {
        const val TAG = "CalendarViewModel"
        const val KEY_SELECTED_DAY = "selected_epoch_day"
        const val KEY_TODAY = "today_epoch_day"
    }
}
