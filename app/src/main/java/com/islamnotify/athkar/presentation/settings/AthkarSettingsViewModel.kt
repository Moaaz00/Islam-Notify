package com.islamnotify.athkar.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.athkar.data.AthkarDataStore
import com.islamnotify.athkar.data.AthkarNotifications
import com.islamnotify.athkar.data.AthkarPrayerTimes
import com.islamnotify.athkar.data.AthkarReminderScheduler
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.AthkarSettings
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderSetting
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject

@HiltViewModel
class AthkarSettingsViewModel @Inject constructor(
    private val dataStore: AthkarDataStore,
    private val scheduler: AthkarReminderScheduler,
    private val notifications: AthkarNotifications,
    prayerTimes: AthkarPrayerTimes
) : ViewModel() {

    val settings: StateFlow<AthkarSettings?> =
        dataStore.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Today's prayer times for the dialog's preview; null without a saved location. */
    private val _todayTimes = MutableStateFlow<Map<AthkarPrayer, ZonedDateTime>?>(null)
    val todayTimes: StateFlow<Map<AthkarPrayer, ZonedDateTime>?> = _todayTimes.asStateFlow()

    /** False until [todayTimes] is known; the time dialog waits for it (null also means "no location"). */
    private val _timesLoaded = MutableStateFlow(false)
    val timesLoaded: StateFlow<Boolean> = _timesLoaded.asStateFlow()

    init {
        viewModelScope.launch {
            _todayTimes.value = prayerTimes.timesFor(LocalDate.now(), ZoneId.systemDefault())
            _timesLoaded.value = true
        }
    }

    fun setEnabled(kind: ReminderKind, enabled: Boolean) = update(kind) { it.copy(enabled = enabled) }

    fun setTime(kind: ReminderKind, setting: ReminderSetting) = update(kind) {
        setting.copy(enabled = it.enabled)
    }

    fun setShowTranslation(show: Boolean) {
        viewModelScope.launch { dataStore.setShowTranslation(show) }
    }

    fun setVibrate(enabled: Boolean) {
        viewModelScope.launch { dataStore.setVibrate(enabled) }
    }

    private fun update(kind: ReminderKind, change: (ReminderSetting) -> ReminderSetting) {
        viewModelScope.launch {
            val updated = change(dataStore.settings.first().reminder(kind))
            dataStore.setReminder(kind, updated)
            if (updated.enabled) notifications.ensureChannel() else notifications.cancel(kind)
            scheduler.reschedule(kind)
        }
    }
}
