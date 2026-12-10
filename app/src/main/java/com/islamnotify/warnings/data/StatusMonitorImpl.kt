package com.islamnotify.warnings.data

import android.os.Build
import android.util.Log
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.athkar.data.AthkarDataStore
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.notification.domain.NotificationWork
import com.islamnotify.sounds.domain.SoundsWork
import com.islamnotify.warnings.domain.AlertFeatures
import com.islamnotify.warnings.domain.DeviceStatus
import com.islamnotify.warnings.domain.FeatureState
import com.islamnotify.warnings.domain.MeasuredDelays
import com.islamnotify.warnings.domain.StatusInputs
import com.islamnotify.warnings.domain.StatusMonitor
import com.islamnotify.warnings.domain.StatusProblem
import com.islamnotify.warnings.domain.StatusReport
import com.islamnotify.warnings.domain.StatusRules
import com.islamnotify.warnings.domain.StatusSurface
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StatusMonitorImpl @Inject constructor(
    private val deviceReader: AndroidDeviceStatusReader,
    private val hideStore: StatusHideStore,
    private val notificationWork: NotificationWork,
    private val crashReporter: CrashReporter,
    soundsWork: SoundsWork,
    eventsWork: EventsWork,
    athkarDataStore: AthkarDataStore,
    alarmRepository: AlarmRepository,
    locationRepository: LocationRepository,
    episodeReader: DeliveryEpisodeReader
) : StatusMonitor {

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "status monitor failed", t)
            crashReporter.recordNonFatal(t)
        }
    )

    private val refreshes = MutableStateFlow(0)

    /** Whether notifications were blocked at the previous read; null before the first one. */
    @Volatile
    private var wasBlocked: Boolean? = null

    private val device: Flow<DeviceStatus> = refreshes
        .map { deviceReader.read() }
        .onEach(::restartNotificationIfUnblocked)

    private val features: Flow<FeatureState> = combine(
        soundsWork.getSoundsConfig(),
        notificationWork.isEnabled(),
        flow { emitAll(eventsWork.getEventFlags()) },
        athkarDataStore.settings,
        alarmRepository.observeAll()
    ) { sounds, alwaysOn, events, athkar, alarms ->
        FeatureState(
            alwaysOnNotification = alwaysOn,
            prayerSounds = AlertFeatures.prayerSoundsOn(sounds),
            eventReminders = AlertFeatures.eventRemindersOn(events),
            athkarReminders = AlertFeatures.athkarRemindersOn(athkar),
            alarms = alarms.any { it.enabled },
            prayerAlarms = alarms.any { it.enabled && it.kind == AlarmKind.PRAYER }
        )
    }.distinctUntilChanged()

    /** Access (permission, location switch) is read again on every refresh and location change. */
    private val location: Flow<LocationState> = combine(
        locationRepository.observeSavedLocation(), refreshes
    ) { saved, _ ->
        LocationState(saved, accessProblem = locationRepository.accessProblem() != null)
    }.distinctUntilChanged()

    /** Checked again after every log write and on every refresh (a missed alert shows by time). */
    private val measured: Flow<MeasuredDelays?> = combine(episodeReader.changes, refreshes) { _, _ -> }
        .map { episodeReader.episode(Build.VERSION.SDK_INT) }
        .distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val report: Flow<StatusReport> = combine(
        device, features, location, measured, hideStore.hidden, ::Snapshot
    ).transformLatest { snapshot ->
        while (true) {
            val report = StatusRules.evaluate(snapshot.inputs(System.currentTimeMillis()))
            // Forgetting re-emits the hidden map, which restarts this block with the new one.
            forgetHides(report.staleHides)
            emit(report)
            val at = report.recheckAt ?: break
            delay((at - System.currentTimeMillis()).coerceAtLeast(0))
        }
    }
        .flowOn(Dispatchers.Default)
        .shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), replay = 1)

    override fun card(surface: StatusSurface): Flow<StatusProblem?> =
        report.map { it.card(surface) }.distinctUntilChanged()

    override val locationNotUpdating: Flow<StatusProblem.LocationNotUpdating?> =
        report.map { it.locationNotUpdating }.distinctUntilChanged()

    override fun refresh() = refreshes.update { it + 1 }

    override suspend fun dismiss(problem: StatusProblem) {
        val duration = StatusRules.hideDurationMs(problem) ?: return
        try {
            hideStore.hide(problem.key, System.currentTimeMillis() + duration)
        } catch (e: IOException) {
            // The card just stays; tapping "×" again retries.
            crashReporter.recordNonFatal(e)
        }
    }

    private suspend fun forgetHides(keys: Set<String>) {
        try {
            hideStore.forget(keys)
        } catch (e: IOException) {
            // Only means a closed card may stay closed longer; the warnings themselves still work.
            crashReporter.recordNonFatal(e)
        }
    }

    /**
     * The always-on notification can't be posted while notifications are blocked, so its work
     * stops; when they are allowed again (and its switch is on) it is started again here.
     */
    private fun restartNotificationIfUnblocked(device: DeviceStatus) {
        val blocked = StatusRules.notificationsBlocked(Build.VERSION.SDK_INT, device)
        val unblocked = wasBlocked == true && !blocked
        wasBlocked = blocked
        if (!unblocked) return
        scope.launch {
            if (notificationWork.isEnabled().first()) {
                crashReporter.log("StatusMonitor: notifications allowed again, restarting the prayer notification")
                notificationWork.startWorkInBackground()
            }
        }
    }

    private data class LocationState(val saved: SavedLocation?, val accessProblem: Boolean)

    /** The latest value of every input except the time. */
    private data class Snapshot(
        val device: DeviceStatus,
        val features: FeatureState,
        val location: LocationState,
        val measured: MeasuredDelays?,
        val hidden: Map<String, Long>
    ) {
        fun inputs(now: Long) = StatusInputs(
            now = now,
            sdkInt = Build.VERSION.SDK_INT,
            device = device,
            features = features,
            location = location.saved,
            locationAccessProblem = location.accessProblem,
            measuredDelays = measured,
            homeHidden = hidden
        )
    }

    private companion object {
        const val TAG = "StatusMonitor"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
