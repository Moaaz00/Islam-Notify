package com.islamnotify.location.presentation.access

import android.app.PendingIntent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.common.domain.PermissionAskRules
import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.intro.data.PermissionHistoryStore
import com.islamnotify.location.data.LocationSwitch
import com.islamnotify.location.data.LocationSwitchSource
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.LocationFailureCause
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/** Something only the screen can do: show a system dialog or open a settings page. */
sealed interface LocationAccessCommand {
    data object RequestPermission : LocationAccessCommand
    data object OpenAppSettings : LocationAccessCommand
    data class TurnOnLocation(val resolution: PendingIntent) : LocationAccessCommand
    data object OpenLocationSettings : LocationAccessCommand
}

/**
 * Runs "Use my location" ([LocationAccessMachine]) and survives rotation. The screen passes in
 * Android's rationale flag (it needs the activity) and the results of the dialogs and settings
 * pages it opens for [commands].
 */
@HiltViewModel
class LocationAccessViewModel @Inject constructor(
    private val locationRepository: LocationRepository,
    private val historyStore: PermissionHistoryStore,
    private val switchSource: LocationSwitchSource
) : ViewModel() {

    private val _state = MutableStateFlow(LocationAccessState.IDLE)
    val state: StateFlow<LocationAccessState> = _state.asStateFlow()

    // A command dropped (screen gone mid hand-off) leaves nothing to wait for.
    private val _commands = Channel<LocationAccessCommand>(Channel.BUFFERED) { waitingForScreen = false }
    val commands: Flow<LocationAccessCommand> = _commands.receiveAsFlow()

    /** One step at a time: a second tap while a dialog or settings page is open does nothing. */
    private val steps = Mutex()

    /** Set while a dialog or settings page opened by a command is showing. */
    @Volatile
    private var waitingForScreen = false

    /** The permission request in flight was made although access looked blocked. */
    private var askedWhileBlocked = false

    fun useMyLocation(rationale: Boolean) {
        if (_state.value == LocationAccessState.FINDING || waitingForScreen) return
        viewModelScope.launch { steps.withLock { if (!waitingForScreen) advance(rationale) } }
    }

    fun onPermissionResult(granted: Boolean, rationale: Boolean) {
        viewModelScope.launch {
            steps.withLock {
                waitingForScreen = false
                val answer = PermissionAskRules.afterRequest(granted, rationale, historyStore.location())
                historyStore.saveLocation(answer.history)
                val openSettings = LocationAccessMachine.opensSettingsAfter(answer.outcome, askedWhileBlocked)
                askedWhileBlocked = false
                when {
                    answer.outcome == PermissionOutcome.GRANTED -> advance(rationale)
                    openSettings -> {
                        _state.value = LocationAccessState.BLOCKED
                        send(LocationAccessCommand.OpenAppSettings)
                    }
                    else -> _state.value = LocationAccessMachine.afterRefusal(answer.outcome, _state.value)
                }
            }
        }
    }

    /** Back from the app's page in Android's settings: carry on by itself if access is allowed now. */
    fun onAppSettingsClosed(rationale: Boolean) {
        viewModelScope.launch {
            steps.withLock {
                waitingForScreen = false
                if (locationRepository.accessProblem() == LocationFailureCause.PERMISSION_DENIED) {
                    settle(rationale)
                } else {
                    advance(rationale)
                }
            }
        }
    }

    /** Back from Android's "Turn on location" dialog or its location settings. */
    fun onLocationSwitchClosed(rationale: Boolean) {
        viewModelScope.launch {
            steps.withLock {
                waitingForScreen = false
                when (locationRepository.accessProblem()) {
                    LocationFailureCause.GPS_DISABLED -> _state.value = LocationAccessState.OFF
                    LocationFailureCause.PERMISSION_DENIED -> settle(rationale)
                    LocationFailureCause.GENERIC_ERROR, null -> find()
                }
            }
        }
    }

    /** A command's screen couldn't be opened (no settings app for it). */
    fun onCommandFailed(command: LocationAccessCommand) {
        waitingForScreen = false
        _state.value = when (command) {
            LocationAccessCommand.RequestPermission, LocationAccessCommand.OpenAppSettings -> LocationAccessState.BLOCKED
            is LocationAccessCommand.TurnOnLocation, LocationAccessCommand.OpenLocationSettings -> LocationAccessState.OFF
        }
    }

    /** The screen left for good while a dialog or settings page was open: its result is lost. */
    fun onScreenGone() {
        waitingForScreen = false
        askedWhileBlocked = false
    }

    /** The screen was opened or shown again: reflect what changed outside the app. */
    fun refresh(rationale: Boolean) {
        viewModelScope.launch {
            steps.withLock { if (!waitingForScreen) settle(rationale) }
        }
    }

    private suspend fun advance(rationale: Boolean) {
        val problem = locationRepository.accessProblem()
        val history = historyStore.location()
        val granted = problem != LocationFailureCause.PERMISSION_DENIED
        when (LocationAccessMachine.nextStep(problem, PermissionAskRules.isBlocked(granted, rationale, history))) {
            LocationAccessStep.REQUEST_PERMISSION -> {
                askedWhileBlocked = false
                send(LocationAccessCommand.RequestPermission)
            }
            LocationAccessStep.ASK_THEN_SETTINGS -> {
                askedWhileBlocked = true
                send(LocationAccessCommand.RequestPermission)
            }
            LocationAccessStep.TURN_ON_LOCATION -> when (val switch = switchSource.check()) {
                LocationSwitch.On -> find()
                is LocationSwitch.CanTurnOn -> send(LocationAccessCommand.TurnOnLocation(switch.resolution))
                LocationSwitch.NeedsSettings -> send(LocationAccessCommand.OpenLocationSettings)
            }
            LocationAccessStep.FIND -> find()
        }
    }

    private suspend fun find() {
        _state.value = LocationAccessState.FINDING
        _state.value = LocationAccessMachine.afterFind(locationRepository.useAutomatic())
    }

    private suspend fun settle(rationale: Boolean) {
        val problem = locationRepository.accessProblem()
        val granted = problem != LocationFailureCause.PERMISSION_DENIED
        val stored = historyStore.location()
        val history = PermissionAskRules.afterCheck(granted, rationale, stored)
        if (history != stored) historyStore.saveLocation(history)
        _state.value = LocationAccessMachine.resting(
            current = _state.value,
            problem = problem,
            rationale = rationale,
            blocked = PermissionAskRules.isBlocked(granted, rationale, history)
        )
    }

    private suspend fun send(command: LocationAccessCommand) {
        waitingForScreen = true
        _commands.send(command)
    }
}
