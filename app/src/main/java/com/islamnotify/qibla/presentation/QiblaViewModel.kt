package com.islamnotify.qibla.presentation

import android.os.SystemClock
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.qibla.data.location.QiblaAppLocationSource
import com.islamnotify.qibla.data.location.QiblaLocationRefreshResult
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.data.network.QiblaConnectivityObserver
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.LandmarkTapEvaluation
import com.islamnotify.qibla.domain.math.ManualMapReference
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.sensor.HeadingAccuracy
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import com.islamnotify.qibla.domain.sensor.TiltGuard
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * ViewModel for the unified Qibla screen shell (**Model A: "Suggest & Assist, Never Hijack"**):
 * - Picks the smartest initial mode **ONCE** on launch (`HONEST_COMPASS` when a magnetometer exists,
 *   `MANUAL_MAP` otherwise).
 * - Once on a mode, **NEVER** forcibly swaps `mode` out from under the user mid-session.
 * - Surfaces calm, dismissible 1-tap suggestions for sustained magnetic interference, compass
 *   timeout, or offline map state — while rendering an honest confidence cone inside Compass.
 * - Provides a single `selectMethod(...)` entry point wired to the `Other ways` bottom sheet.
 */
@HiltViewModel
class QiblaViewModel internal constructor(
    private val sensorSource: QiblaSensorSource,
    private val locationRepository: QiblaLocationRepository,
    private val searchRepository: QiblaLocationSearchRepository,
    overrideScope: CoroutineScope?,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val connectivityObserver: QiblaConnectivityObserver? = null,
    private val appLocationSource: QiblaAppLocationSource? = null,
    private val elapsedMillis: () -> Long = clockMillis,
    private val currentLanguageTag: () -> String = { Locale.getDefault().language },
) : ViewModel() {

    @Inject
    constructor(
        sensorSource: QiblaSensorSource,
        locationRepository: QiblaLocationRepository,
        searchRepository: QiblaLocationSearchRepository,
        connectivityObserver: QiblaConnectivityObserver,
        appLocationSource: QiblaAppLocationSource,
    ) : this(
        sensorSource = sensorSource,
        locationRepository = locationRepository,
        searchRepository = searchRepository,
        overrideScope = null,
        clockMillis = System::currentTimeMillis,
        connectivityObserver = connectivityObserver,
        appLocationSource = appLocationSource,
        elapsedMillis = SystemClock::elapsedRealtime,
    )

    private data class AnchoredGpsLabel(
        val point: GeoPoint,
        val label: String,
        val languageTag: String,
    )

    private val workScope: CoroutineScope = overrideScope ?: viewModelScope

    // One-shot startup pick tracking: once true, NO background event may swap `mode`.
    private var hasPickedInitialMode: Boolean = false
    private var hasPersistedLoadFinished: Boolean = false
    private var hasEverObservedConnectivity: Boolean = false

    private var hasReceivedAutoHeading: Boolean = false
    private var hasReceivedGyroHeading: Boolean = false
    private var lastGameRotationAzimuthDeg: Double? = null
    private var needsGyroAnchor: Boolean = false
    private var hasUserLocationMutation: Boolean = false
    private var hasCompletedInitialLocationRefresh: Boolean = false
    private var gpsRefreshGeneration: Long = 0L
    private var lastPersistedGpsPoint: GeoPoint? = null
    private var lastPersistedGpsLabel: String? = null
    private val persistedLocationLoaded = CompletableDeferred<Unit>()
    private val appLocationRefresh = Mutex()
    private var internalSmoothedHeadingDeg: Double? = null
    private var latestRawHeadingDeg: Double? = null
    private var lastCompassHeadingMillis: Long? = null
    private var lastCompassFieldMillis: Long? = null
    private var lastBadCompassFieldMillis: Long? = null
    private var lastJammedCompassFieldMillis: Long? = null
    private var validCompassFieldSamples = 0
    private var lastDisplayRotation = Surface.ROTATION_0
    private var lastHeadingProvider: HeadingProviderType? = null
    private var sensorLocation: GeoPoint? = null
    private var tiltEnterStartMillis: Long? = null
    private var lastHeadingSampleElapsedMillis: Long? = null
    private var hasObservedAdvancingClock: Boolean = false
    private var lastAlignmentHapticMillis: Long = Long.MIN_VALUE
    private var lastAppLocationRefreshCompletedMillis: Long? = null
    private var hasPausedSession: Boolean = false

    // Anti-thrash directional severity state machine for displayed magnetic health
    private var pendingDirection: Int = 0 // +1 escalating, -1 recovering, 0 none
    private var pendingHealthStartMillis: Long? = null
    private var pendingHealthSampleCount: Int = 0
    private var pendingConservativeTarget: MagneticHealth? = null
    private var lastHealthTransitionMillis: Long? = null
    private var hasInitializedDisplayedHealth: Boolean = false
    private var initialHealthCandidate: MagneticHealth? = null
    private var initialHealthSampleCount: Int = 0
    private var dismissedSuggestion: QiblaSuggestion? = null
    private var offlineDebounceJob: Job? = null

    // Saved snapshot so Cancel / Confirm in Pan/Pin restores prior mode cleanly without hijacking.
    private var savedModeBeforePanPin: QiblaMode? = null
    private var savedManualStepBeforePanPin: Int = 1
    private var savedManualAngleBeforePanPin: Double = 0.0
    private var savedManualGuideBeforePanPin: Boolean = false
    private var pendingLabelOrigin: GeoPoint? = null
    private var anchoredGpsLabel: AnchoredGpsLabel? = null
    private var searchJob: Job? = null
    private var manualLandmarkSearchJob: Job? = null
    private var manualRefreshJob: Job? = null
    private var reverseGeocodeJob: Job? = null
    private var locationLabelGeneration: Long = 0L
    private var hasAppliedManualAreaZoom: Boolean = false
    private var lastManualBackTimeMs: Long = 0L
    private var lastManualNextTimeMs: Long = 0L

    private val _uiState = MutableStateFlow(initialUiState())
    val uiState: StateFlow<QiblaUiState> = _uiState.asStateFlow()

    private val _hapticEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits exactly once on each `false -> true` alignment transition in trustworthy live modes. */
    val hapticEvents: SharedFlow<Unit> = _hapticEvents.asSharedFlow()

    init {
        workScope.launch {
            try {
                loadPersistedLocation()
                loadAppLocationIfPermitted()
            } finally {
                finishInitialLocationLoad()
            }
        }
    }

    private fun finishInitialLocationLoad() {
        _uiState.update { current ->
            if (!current.isInitialLocationLoading) return@update current
            withUpdatedSuggestion(current.copy(isInitialLocationLoading = false))
        }
    }

    private fun initialUiState(): QiblaUiState {
        val caps = sensorSource.capabilities()
        val initialMode = if (caps.hasMagnetometer) {
            QiblaMode.HONEST_COMPASS
        } else {
            QiblaMode.MANUAL_MAP
        }
        return QiblaUiState(
            mode = initialMode,
            hasRealGyroscope = caps.hasRealGyroscope,
            hasMagnetometer = caps.hasMagnetometer,
            manualMapZoom = if (caps.hasMagnetometer) {
                QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM
            } else {
                QiblaMapConfig.MANUAL_MAP_FALLBACK_ZOOM
            },
            isInitialLocationLoading = true,
            isCompassLocationRefreshing = appLocationSource != null,
        )
    }

    private suspend fun loadPersistedLocation() {
        try {
            val persisted = locationRepository.persistedLocation.firstOrNull() ?: return
            val point = persisted.state.selectedLocation?.takeIf { it.isValid() } ?: return
            if (hasUserLocationMutation) return

            val currentState = _uiState.value
            val shouldApply = persisted.state.isLocationManuallyPinned || !currentState.hasSelectedLocation
            if (!shouldApply) return

            val bearing = QiblaCalculator.calculate(point)
            var appliedLocationState: QiblaLocationState? = null
            _uiState.update { current ->
                if (hasUserLocationMutation) return@update current
                if (!persisted.state.isLocationManuallyPinned && current.hasSelectedLocation) {
                    return@update current
                }
                val mergedLocation = current.locationState.copy(
                    selectedLocation = point,
                    isLocationManuallyPinned = persisted.state.isLocationManuallyPinned,
                )
                appliedLocationState = mergedLocation
                if (!persisted.state.isLocationManuallyPinned) {
                    lastPersistedGpsPoint = point
                    lastPersistedGpsLabel = persisted.label
                    recordGpsLabel(point, persisted.label)
                }
                val updated = current.copy(
                    locationState = mergedLocation,
                    locationLabel = persisted.label,
                    bearingResult = bearing,
                    isInitialLocationLoading = if (persisted.state.isLocationManuallyPinned) {
                        false
                    } else {
                        current.isInitialLocationLoading
                    },
                )
                val nextMode = if (current.isPanPinOpen) {
                    QiblaMode.PAN_PIN
                } else if (!hasPickedInitialMode && hasEverObservedConnectivity) {
                    hasPickedInitialMode = true
                    pickInitialMode(updated)
                } else {
                    current.mode
                }
                val withSuggestion = updated.copy(mode = nextMode).let(::withUpdatedSuggestion)
                applyAlignmentHysteresis(
                    state = withSuggestion,
                    previousAligned = false,
                    emitHaptic = false,
                )
            }
            appliedLocationState?.let { syncSensorLocation(it, _uiState.value.sessionOriginOverride) }
        } finally {
            hasPersistedLoadFinished = true
            persistedLocationLoaded.complete(Unit)
        }
    }

    /**
     * Collects heading and magnetic health streams concurrently.
     * Cancelling the caller coroutine cleanly unregisters all underlying sensor listeners.
     */
    suspend fun collectSensors() = coroutineScope {
        lastGameRotationAzimuthDeg = null
        resetCompassReadings()
        setCompassSensorTimedOut(false)
        var headingStreamEnded = false
        var fieldStreamEnded = false
        val hasMag = _uiState.value.hasMagnetometer
        val collectStartMillis = elapsedMillis()
        try {
            launch {
                try {
                    sensorSource.headingReadings().collect(::onHeadingReading)
                } finally {
                    if (currentCoroutineContext().isActive) {
                        headingStreamEnded = true
                        if (hasMag && (lastCompassHeadingMillis == null || lastCompassFieldMillis == null)) {
                            setCompassSensorTimedOut(true)
                        }
                    }
                }
            }
            launch {
                try {
                    sensorSource.magneticHealthReports().collect(::onMagneticHealthReport)
                } finally {
                    if (currentCoroutineContext().isActive) {
                        fieldStreamEnded = true
                        if (hasMag && (lastCompassHeadingMillis == null || lastCompassFieldMillis == null)) {
                            setCompassSensorTimedOut(true)
                        }
                    }
                }
            }
            while (currentCoroutineContext().isActive) {
                delay(COMPASS_FRESHNESS_CHECK_MS)
                val now = elapsedMillis()
                expireCompassReadings(now)
                if (hasMag && !_uiState.value.hasCompassSensorTimedOut) {
                    val hasLiveCompass = lastCompassHeadingMillis != null && lastCompassFieldMillis != null
                    if (!hasLiveCompass &&
                        (headingStreamEnded || fieldStreamEnded || (now - collectStartMillis) >= COMPASS_SENSOR_TIMEOUT_MS)
                    ) {
                        setCompassSensorTimedOut(true)
                    }
                }
            }
        } finally {
            setCompassSensorTimedOut(false)
            resetCompassReadings()
        }
    }

    private fun setCompassSensorTimedOut(timedOut: Boolean) {
        _uiState.update { current ->
            if (current.hasCompassSensorTimedOut == timedOut) return@update current
            withUpdatedSuggestion(current.copy(hasCompassSensorTimedOut = timedOut))
        }
    }

    private fun resetCompassReadings() {
        lastCompassHeadingMillis = null
        lastCompassFieldMillis = null
        lastBadCompassFieldMillis = null
        lastJammedCompassFieldMillis = null
        validCompassFieldSamples = 0
        latestRawHeadingDeg = null
        internalSmoothedHeadingDeg = null
        hasReceivedAutoHeading = false
        lastHeadingProvider = null
        clearTiltDwellState()
        resetHealthDwellState()
        _uiState.update { current ->
            val next = current.copy(
                isTooTilted = false,
                conservativeErrorDeg = null,
                compassHeadingLocation = null,
                compassFieldLocation = null,
                compassHeadingHealth = MagneticHealth.UNAVAILABLE,
                compassFieldHealth = MagneticHealth.UNAVAILABLE,
            )
            if (next.mode == QiblaMode.HONEST_COMPASS) {
                withUpdatedSuggestion(next.copy(isAligned = false))
            } else {
                next
            }
        }
    }

    private fun clearTiltDwellState() {
        tiltEnterStartMillis = null
        lastHeadingSampleElapsedMillis = null
    }

    /**
     * Called when the Qibla screen leaves active foreground (`ON_PAUSE` / `ON_STOP` / tab switch).
     * Revokes any locked Manual Map orientation and clears transient tilt dwell state.
     */
    fun onSessionPaused() {
        hasPausedSession = true
        clearTiltDwellState()
        revokeManualLockOnInterruption()
    }

    /**
     * Synchronous resume preparation invoked before starting sensor collectors on `ON_RESUME`.
     * Clears stale transient tilt/error state and re-arms dismissed suggestions after a real pause.
     */
    fun prepareSessionResume() {
        clearTiltDwellState()
        hasReceivedAutoHeading = false
        lastHeadingProvider = null
        if (hasPausedSession) {
            dismissedSuggestion = null
            hasPausedSession = false
        }
        _uiState.update { current ->
            val cleared = current.copy(
                isTooTilted = false,
                conservativeErrorDeg = null,
            )
            withUpdatedSuggestion(cleared)
        }
    }

    /**
     * Refreshes device location on resume without blanking an already-valid compass and without
     * firing a duplicate cold-start GPS fetch when `init` just finished within [RESUME_LOCATION_DEBOUNCE_MS].
     */
    suspend fun refreshLocationOnResume() {
        val now = elapsedMillis()
        val state = _uiState.value
        val recentlyRefreshed = hasCompletedInitialLocationRefresh &&
            state.hasSelectedLocation &&
            (state.locationState.gpsFix != null || state.locationState.isLocationManuallyPinned) &&
            lastAppLocationRefreshCompletedMillis?.let { last ->
                val delta = now - last
                delta in 0L until RESUME_LOCATION_DEBOUNCE_MS
            } == true
        if (!recentlyRefreshed) {
            loadAppLocationIfPermitted()
        }
    }

    /** Convenience lifecycle entry point combining [prepareSessionResume] and [refreshLocationOnResume]. */
    suspend fun onSessionResumed() {
        prepareSessionResume()
        refreshLocationOnResume()
    }

    private fun expireCompassReadings(now: Long) {
        val headingExpired = lastCompassHeadingMillis?.let { now - it >= COMPASS_SAMPLE_TIMEOUT_MS } == true
        val fieldExpired = lastCompassFieldMillis?.let { now - it >= COMPASS_SAMPLE_TIMEOUT_MS } == true
        if (!headingExpired && !fieldExpired) return
        if (headingExpired) {
            lastCompassHeadingMillis = null
            latestRawHeadingDeg = null
            internalSmoothedHeadingDeg = null
        }
        if (fieldExpired) {
            lastCompassFieldMillis = null
            lastBadCompassFieldMillis = null
            lastJammedCompassFieldMillis = null
            validCompassFieldSamples = 0
            if (_uiState.value.mode == QiblaMode.HONEST_COMPASS) resetHealthDwellState()
        }
        _uiState.update { current ->
            val next = current.copy(
                compassHeadingLocation = current.compassHeadingLocation.takeUnless { headingExpired },
                compassFieldLocation = current.compassFieldLocation.takeUnless { fieldExpired },
                compassHeadingHealth = if (headingExpired) MagneticHealth.UNAVAILABLE else current.compassHeadingHealth,
                compassFieldHealth = if (fieldExpired) MagneticHealth.UNAVAILABLE else current.compassFieldHealth,
            )
            if (next.mode == QiblaMode.HONEST_COMPASS) {
                withUpdatedSuggestion(next.copy(isAligned = false))
            } else {
                next
            }
        }
    }

    /**
     * Collects validated network availability and updates [setHasMapTilesOrInternet].
     * First emission participates in the one-shot initial mode pick; subsequent mid-session
     * drops are debounced and surface a calm dismissible suggestion instead of hijacking `mode`.
     */
    suspend fun collectConnectivity() = coroutineScope {
        val observer = connectivityObserver ?: return@coroutineScope
        var isFirstEmission = true
        try {
            observer.observeIsOnline().collect { isOnline ->
                if (isFirstEmission) {
                    isFirstEmission = false
                    hasEverObservedConnectivity = true
                    setHasMapTilesOrInternet(isOnline)
                    return@collect
                }
                if (isOnline) {
                    offlineDebounceJob?.cancel()
                    offlineDebounceJob = null
                    setHasMapTilesOrInternet(true)
                } else {
                    if (offlineDebounceJob?.isActive == true) return@collect
                    offlineDebounceJob = launch {
                        delay(CONNECTIVITY_OFFLINE_DEBOUNCE_MS)
                        setHasMapTilesOrInternet(false)
                    }
                }
            }
        } finally {
            offlineDebounceJob?.cancel()
            offlineDebounceJob = null
        }
    }

    /**
     * Pulls the latest/last-known GPS fix from the app's existing location stack when permission
     * is already granted. Never prompts for permission and never overwrites a manual pin.
     */
    suspend fun loadAppLocationIfPermitted() {
        persistedLocationLoaded.await()
        val source = appLocationSource ?: return
        if (!appLocationRefresh.tryLock()) return
        val shouldBlockCompass = !hasCompletedInitialLocationRefresh ||
            _uiState.value.compassReferenceLocation == null
        if (shouldBlockCompass) {
            _uiState.update { current ->
                withUpdatedSuggestion(
                    current.copy(
                        isCompassLocationRefreshing = true,
                        isAligned = current.isAligned && current.mode != QiblaMode.HONEST_COMPASS,
                    ),
                )
            }
        }
        val requestGeneration = gpsRefreshGeneration
        try {
            val appFix = source.getLastKnownFixIfPermitted()
            if (requestGeneration != gpsRefreshGeneration) return
            if (appFix != null) {
                onGpsFix(appFix.fix, appFix.label, appFix.hasFineLocationPermission)
            } else {
                val permissionRevoked = !source.hasAnyLocationPermission()
                _uiState.update { current ->
                    val shouldClearUnpinnedGps = permissionRevoked &&
                        !current.locationState.isLocationManuallyPinned &&
                        current.sessionOriginOverride?.isValid() != true
                    val nextLocationState = if (shouldClearUnpinnedGps) {
                        current.locationState.copy(gpsFix = null, selectedLocation = null)
                    } else {
                        current.locationState.copy(gpsFix = null)
                    }
                    withUpdatedSuggestion(
                        current.copy(
                            locationState = nextLocationState,
                            locationLabel = if (shouldClearUnpinnedGps) null else current.locationLabel,
                            bearingResult = if (shouldClearUnpinnedGps) null else current.bearingResult,
                            hasFineLocationPermission = false,
                            isAligned = current.isAligned && current.mode != QiblaMode.HONEST_COMPASS,
                        ),
                    )
                }
                if (permissionRevoked) {
                    anchoredGpsLabel = null
                }
                syncSensorLocation(_uiState.value.locationState, _uiState.value.sessionOriginOverride)
            }
            hasCompletedInitialLocationRefresh = true
            lastAppLocationRefreshCompletedMillis = elapsedMillis()
        } finally {
            if (shouldBlockCompass || _uiState.value.isCompassLocationRefreshing) {
                _uiState.update { withUpdatedSuggestion(it.copy(isCompassLocationRefreshing = false)) }
            }
            appLocationRefresh.unlock()
        }
    }

    /** Updates the current display rotation (`Surface.ROTATION_*`) on the sensor engine. */
    fun updateDisplayRotation(surfaceRotation: Int) {
        if (lastDisplayRotation == surfaceRotation) return
        resetCompassReadings()
        lastDisplayRotation = surfaceRotation
        sensorSource.updateDisplayRotation(surfaceRotation)
    }

    /**
     * Sets the active location (e.g., from a saved location or fixture) and updates
     * the Qibla bearing and geomagnetic model expectation.
     */
    fun setLocation(point: GeoPoint, label: String? = null, isManuallyPinned: Boolean = false) {
        if (!point.isValid()) return
        if (!isManuallyPinned) {
            recordGpsLabel(point, label)
        }
        hasUserLocationMutation = true
        resetHealthDwellState()
        val newBearing = QiblaCalculator.calculate(point)
        var finalLocationState: QiblaLocationState? = null
        _uiState.update { current ->
            val updatedLocation = if (isManuallyPinned) {
                current.locationState.withManualPin(point)
            } else {
                current.locationState.withGpsUpdate(LocationFix(point))
            }
            finalLocationState = updatedLocation
            if (!isManuallyPinned && current.locationState.isLocationManuallyPinned) {
                return@update current.copy(locationState = updatedLocation)
            }
            val candidate = current.copy(
                locationState = updatedLocation,
                locationLabel = label ?: current.locationLabel,
                bearingResult = newBearing,
                isInitialLocationLoading = false,
            )
            val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else current.mode
            val shouldInitArea = nextMode == QiblaMode.MANUAL_MAP &&
                !hasAppliedManualAreaZoom &&
                current.manualMapStage == ManualMapStage.EXPLORE
            if (shouldInitArea) hasAppliedManualAreaZoom = true
            val withSuggestion = candidate.copy(
                mode = nextMode,
                manualMapCameraTarget = if (shouldInitArea) point else candidate.manualMapCameraTarget,
                manualMapExploreCameraTarget = if (shouldInitArea) point else candidate.manualMapExploreCameraTarget,
                manualMapZoom = if (shouldInitArea) QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM else candidate.manualMapZoom,
                manualMapPendingCommandId = if (shouldInitArea) candidate.manualMapPendingCommandId + 1 else candidate.manualMapPendingCommandId,
                manualMapCameraMoveToken = if (shouldInitArea) candidate.manualMapCameraMoveToken + 1 else candidate.manualMapCameraMoveToken,
            ).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(withSuggestion, previousAligned = false, emitHaptic = false)
        }
        finalLocationState?.let { syncSensorLocation(it, _uiState.value.sessionOriginOverride) }
    }

    /**
     * Applies an incoming GPS reading. Always records [LocationFix] (so Pan/Pin and the quiet
     * weak-GPS chip stay accurate) and never overwrites a manually pinned location.
     */
    fun onGpsFix(
        fix: LocationFix,
        label: String? = null,
        hasFineLocationPermission: Boolean? = null,
    ) {
        if (!fix.point.isValid()) return
        gpsRefreshGeneration++
        recordGpsLabel(fix.point, label)
        val wasLockedByUserSpot = _uiState.value.locationState.isLocationManuallyPinned ||
            _uiState.value.sessionOriginOverride?.isValid() == true
        val newBearing = if (!wasLockedByUserSpot) QiblaCalculator.calculate(fix.point) else null
        var finalLocationState: QiblaLocationState? = null
        var finalSessionOverride: GeoPoint? = null
        var shouldResolveGpsLabel = false
        var labelToPersist: String? = null

        _uiState.update { current ->
            val resolvedHasFine = hasFineLocationPermission ?: current.hasFineLocationPermission
            val updatedLocation = current.locationState.withGpsUpdate(fix)
            finalLocationState = updatedLocation
            finalSessionOverride = current.sessionOriginOverride
            if (current.locationState.isLocationManuallyPinned || current.sessionOriginOverride?.isValid() == true) {
                return@update current.copy(
                    locationState = updatedLocation,
                    hasFineLocationPermission = resolvedHasFine,
                    isInitialLocationLoading = false,
                )
            }
            val nextBearing = newBearing ?: QiblaCalculator.calculate(fix.point)
            val currentLang = currentLanguageTag()
            val resolvedLabel = label?.trim()?.takeIf { it.isNotEmpty() }
                ?: validGpsLabelFor(fix.point)
                ?: current.locationLabel?.takeIf {
                    (anchoredGpsLabel == null || anchoredGpsLabel?.languageTag == currentLang) &&
                        current.locationState.selectedLocation?.let { previous ->
                            AngleMath.haversineDistanceKm(previous, fix.point) < GPS_LABEL_REUSE_RADIUS_KM
                        } == true
                }
            labelToPersist = resolvedLabel
            shouldResolveGpsLabel = resolvedLabel == null
            val candidate = current.copy(
                locationState = updatedLocation,
                locationLabel = resolvedLabel,
                bearingResult = nextBearing,
                hasFineLocationPermission = resolvedHasFine,
                isInitialLocationLoading = false,
            )
            val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else current.mode
            val shouldInitArea = nextMode == QiblaMode.MANUAL_MAP &&
                !hasAppliedManualAreaZoom &&
                current.manualMapStage == ManualMapStage.EXPLORE
            if (shouldInitArea) hasAppliedManualAreaZoom = true
            val withSuggestion = candidate.copy(
                mode = nextMode,
                manualMapCameraTarget = if (shouldInitArea) fix.point else candidate.manualMapCameraTarget,
                manualMapExploreCameraTarget = if (shouldInitArea) fix.point else candidate.manualMapExploreCameraTarget,
                manualMapZoom = if (shouldInitArea) QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM else candidate.manualMapZoom,
                manualMapPendingCommandId = if (shouldInitArea) candidate.manualMapPendingCommandId + 1 else candidate.manualMapPendingCommandId,
                manualMapCameraMoveToken = if (shouldInitArea) candidate.manualMapCameraMoveToken + 1 else candidate.manualMapCameraMoveToken,
            ).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(withSuggestion, previousAligned = false, emitHaptic = false)
        }
        finalLocationState?.let { syncSensorLocation(it, finalSessionOverride) }
        val isUnpinnedActiveGps = finalLocationState?.isLocationManuallyPinned == false &&
            finalSessionOverride?.isValid() != true
        if (isUnpinnedActiveGps) {
            val prevPersisted = lastPersistedGpsPoint
            val shouldPersist = prevPersisted == null ||
                AngleMath.haversineDistanceKm(prevPersisted, fix.point) >= GPS_PERSIST_DISTANCE_THRESHOLD_KM ||
                (labelToPersist != null && labelToPersist != lastPersistedGpsLabel)
            if (shouldPersist) {
                lastPersistedGpsPoint = fix.point
                lastPersistedGpsLabel = labelToPersist
                val persistLabel = labelToPersist
                workScope.launch {
                    locationRepository.saveGpsSelection(fix.point, persistLabel)
                }
            }
        }
        if (shouldResolveGpsLabel) {
            resolveLocationLabelAsync(fix.point, ActiveLocationMode.GPS)
        }
    }

    private fun recordGpsLabel(point: GeoPoint, label: String?) {
        val trimmed = label?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!point.isValid()) return
        anchoredGpsLabel = AnchoredGpsLabel(
            point = point,
            label = trimmed,
            languageTag = currentLanguageTag(),
        )
    }

    private fun validGpsLabelFor(point: GeoPoint): String? {
        val anchored = anchoredGpsLabel ?: return null
        if (anchored.languageTag != currentLanguageTag()) return null
        return anchored.label.takeIf {
            AngleMath.haversineDistanceKm(anchored.point, point) <= GPS_LABEL_REUSE_RADIUS_KM
        }
    }

    // ------------------------------------------------------------------ Method Picker (`Other ways`)

    /** Opens the calm `Other ways` method picker bottom sheet. */
    fun openMethodPicker() {
        _uiState.update { it.copy(isMethodPickerOpen = true) }
    }

    /** Closes the `Other ways` method picker bottom sheet. */
    fun closeMethodPicker() {
        _uiState.update { it.copy(isMethodPickerOpen = false) }
    }

    /**
     * Switches cleanly to [targetMode] when allowed by hardware rules.
     * - `HONEST_COMPASS`: default Compass mode; blocked ONLY when `!hasMagnetometer`.
     * - `MANUAL_MAP`: Use Map mode; always selectable (enters Step 1).
     * - `PAN_PIN`: delegates to [openPanPin].
     */
    fun selectMethod(targetMode: QiblaMode) {
        if (targetMode == QiblaMode.PAN_PIN) {
            _uiState.update { it.copy(isMethodPickerOpen = false) }
            openPanPin()
            return
        }

        val current = _uiState.value
        val allowed = when (targetMode) {
            QiblaMode.HONEST_COMPASS -> current.hasMagnetometer
            QiblaMode.MANUAL_MAP -> true
            QiblaMode.PAN_PIN -> true
        }
        if (!allowed) return

        hasPickedInitialMode = true
        dismissedSuggestion = null
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null

        _uiState.update { state ->
            val needsBasicHeading = targetMode == QiblaMode.HONEST_COMPASS &&
                state.mode != QiblaMode.HONEST_COMPASS
            val enteringManual = targetMode == QiblaMode.MANUAL_MAP && state.mode != QiblaMode.MANUAL_MAP
            val nextManualAngle = if (enteringManual) {
                0.0
            } else {
                state.manualMapAngleDeg
            }
            val initialManualTarget = state.activeLocationPoint
                ?: state.locationState.gpsFix?.point?.takeIf { it.isValid() }
                ?: DEFAULT_PAN_PIN_CENTER
            val hasManualAnchor = state.activeLocationPoint != null ||
                state.locationState.gpsFix?.point?.isValid() == true
            val initialManualZoom = if (hasManualAnchor) {
                QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM
            } else {
                QiblaMapConfig.MANUAL_MAP_FALLBACK_ZOOM
            }
            val updated = state.copy(
                mode = targetMode,
                compassHeadingLocation = state.compassHeadingLocation.takeUnless { needsBasicHeading },
                isMethodPickerOpen = false,
                manualStep = 1,
                manualMapAngleDeg = nextManualAngle,
                isManualGuideActive = false,
                isManualMapAligning = if (enteringManual) false else state.isManualMapAligning,
                manualMapStage = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) {
                    ManualMapStage.EXPLORE
                } else {
                    state.manualMapStage
                },
                isManualFaceActive = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.isManualFaceActive,
                hasManualAlignmentInteraction = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.hasManualAlignmentInteraction,
                manualAlignmentMode = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) ManualAlignmentMode.INITIAL else state.manualAlignmentMode,
                isManualChooseGuidanceDialogOpen = false,
                manualMapAlignedOrigin = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualMapAlignedOrigin,
                manualMapFrozenOriginProvenance = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualMapFrozenOriginProvenance,
                manualMapFrozenOriginGpsAccuracyMeters = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualMapFrozenOriginGpsAccuracyMeters,
                manualMapExploreCameraTarget = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) initialManualTarget else state.manualMapExploreCameraTarget,
                manualMapAlignCameraTarget = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualMapAlignCameraTarget,
                manualMapCameraTarget = if (enteringManual) initialManualTarget else state.manualMapCameraTarget,
                manualMapZoom = if (enteringManual) initialManualZoom else state.manualMapZoom,
                manualMapCameraBearingDeg = if (enteringManual) 0.0 else state.manualMapCameraBearingDeg,
                manualMapDesiredBearingDeg = if (enteringManual) 0.0 else state.manualMapDesiredBearingDeg,
                manualMapSettledBearingDeg = if (enteringManual) 0.0 else state.manualMapSettledBearingDeg,
                manualMapPendingBearingTargetDeg = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualMapPendingBearingTargetDeg,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = if (enteringManual) state.manualMapPendingCommandId + 1 else state.manualMapPendingCommandId,
                isManualCameraSettled = true,
                manualLandmarkPoint = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualLandmarkPoint,
                isManualLandmarkAlignedToTop = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.isManualLandmarkAlignedToTop,
                manualLandmarkWarning = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.manualLandmarkWarning,
                manualMapRejectedKeptPrevious = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.manualMapRejectedKeptPrevious,
                manualDidFlip180 = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.manualDidFlip180,
                manualLandmarkSearchQuery = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) "" else state.manualLandmarkSearchQuery,
                manualLandmarkSearchResults = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) emptyList() else state.manualLandmarkSearchResults,
                isManualLandmarkSearching = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.isManualLandmarkSearching,
                hasManualLandmarkSearched = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.hasManualLandmarkSearched,
                isManualLandmarkSearchOfflineFallback = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.isManualLandmarkSearchOfflineFallback,
                isManualMapOpenedFromCompass = if (enteringManual) state.mode == QiblaMode.HONEST_COMPASS else state.isManualMapOpenedFromCompass,
                manualMapCameraMoveToken = if (enteringManual) state.manualMapCameraMoveToken + 1 else state.manualMapCameraMoveToken,
                isManualMapExpanded = if (targetMode != QiblaMode.MANUAL_MAP) false else state.isManualMapExpanded,
                // Unified Location Model: one-time session location stays shared across Compass & Manual Map!
                isManualDraftEditing = false,
                manualDraftLocation = null,
                manualDraftLabel = null,
                manualDraftProvenance = null,
                manualLocationRefreshStatus = ManualLocationRefreshStatus.IDLE,
                manualMapLoadState = if (enteringManual) ManualMapLoadState.LOADING else state.manualMapLoadState,
                inspectedRoadName = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) null else state.inspectedRoadName,
                hasInspectedUnnamedRoad = if (targetMode != QiblaMode.MANUAL_MAP || enteringManual) false else state.hasInspectedUnnamedRoad,
                isAligned = false,
            ).let(::withUpdatedSuggestion)
            if (enteringManual) hasAppliedManualAreaZoom = hasManualAnchor
            applyAlignmentHysteresis(updated, previousAligned = false, emitHaptic = false)
        }
    }

    /** Dismisses the currently visible suggestion until a new distinct issue triggers. */
    fun dismissSuggestion() {
        _uiState.update { current ->
            val active = current.suggestion ?: return@update current
            dismissedSuggestion = active
            current.copy(suggestion = null)
        }
    }

    // ------------------------------------------------------------------ Stage 5: Unified Location Picker

    /** Enters the unified North-up Location Picker without discarding the current location. */
    fun openPanPin() {
        val current = _uiState.value
        if (current.isPanPinOpen) return
        hasPickedInitialMode = true
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null

        savedModeBeforePanPin = current.mode
        savedManualStepBeforePanPin = current.manualStep
        savedManualAngleBeforePanPin = current.manualMapAngleDeg
        savedManualGuideBeforePanPin = current.isManualGuideActive

        val startingPoint = current.activeLocationPoint
            ?: current.locationState.gpsFix?.point?.takeIf { it.isValid() }
            ?: DEFAULT_PAN_PIN_CENTER
        val hasKnownAnchor = current.activeLocationPoint != null ||
            current.locationState.gpsFix?.point?.isValid() == true
        val startingZoom = if (hasKnownAnchor) QiblaMapConfig.DEFAULT_ZOOM else FALLBACK_PAN_PIN_ZOOM
        val startingDraftMode = when (current.activeLocationMode) {
            ActiveLocationMode.PINNED -> LocationPickerDraftMode.PINNED
            ActiveLocationMode.ONE_TIME -> LocationPickerDraftMode.ONE_TIME
            ActiveLocationMode.GPS -> LocationPickerDraftMode.GPS
            ActiveLocationMode.NONE -> LocationPickerDraftMode.ONE_TIME
        }
        val startingLabel = current.activeLocationLabel

        pendingLabelOrigin = startingLabel?.let { startingPoint }

        _uiState.update { state ->
            state.copy(
                mode = QiblaMode.PAN_PIN,
                isPanPinOpen = true,
                isInitialLocationLoading = false,
                isMethodPickerOpen = false,
                isManualDraftEditing = false,
                suggestion = null,
                pendingPinLocation = startingPoint,
                pendingPinLabel = startingLabel,
                panPinDraftMode = startingDraftMode,
                panPinDraftWillClearPin = false,
                panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                panPinZoom = startingZoom,
                panPinCameraMoveToken = state.panPinCameraMoveToken + 1,
                isPinDragging = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                hasSearched = false,
                isSearchOfflineFallback = false,
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                isAligned = false,
            )
        }
    }

    /** Exits the unified Location Picker and restores the exact prior mode and location without persisting. */
    fun cancelPanPin() {
        searchJob?.cancel()
        searchJob = null
        manualRefreshJob?.cancel()
        manualRefreshJob = null
        pendingLabelOrigin = null
        val prevMode = savedModeBeforePanPin
        val prevStep = savedManualStepBeforePanPin
        val prevAngle = savedManualAngleBeforePanPin
        val prevGuide = savedManualGuideBeforePanPin
        savedModeBeforePanPin = null

        _uiState.update { current ->
            if (!current.isPanPinOpen) return@update current
            val base = current.copy(
                isPanPinOpen = false,
                pendingPinLocation = null,
                pendingPinLabel = null,
                panPinDraftWillClearPin = false,
                panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                isPinDragging = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                hasSearched = false,
                isSearchOfflineFallback = false,
                manualStep = prevStep,
                manualMapAngleDeg = prevAngle,
                isManualGuideActive = prevGuide,
            )
            val restoredMode = restoreValidMode(prevMode, base)
            val withSuggestion = base.copy(mode = restoredMode).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(
                state = withSuggestion,
                previousAligned = false,
                emitHaptic = false,
            )
        }
    }

    /**
     * Records the latest camera center when panning stops inside the unified Location Picker.
     * Dragging the map manually switches the draft to [LocationPickerDraftMode.ONE_TIME]
     * (preserving any saved pin on disk unless the user explicitly pins or switches to GPS).
     */
    fun onPanPinCameraTargetChanged(point: GeoPoint) {
        if (!point.isValid()) return
        _uiState.update { current ->
            if (!current.isPanPinOpen) return@update current
            // Programmatic camera snaps to GPS / search / initial center fire camera-idle at the exact
            // target point; ignore tiny sub-20m jitter so we don't accidentally flip a GPS or Pinned
            // draft into ONE_TIME without real user dragging.
            val prevTarget = current.pendingPinLocation
            val isUnmovedFromCurrentTarget = prevTarget != null &&
                abs(point.latitude - prevTarget.latitude) <= CAMERA_SNAP_EPSILON_DEG &&
                abs(point.longitude - prevTarget.longitude) <= CAMERA_SNAP_EPSILON_DEG
            val gpsPoint = current.locationState.gpsFix?.point
            val isSnappedAtGps = current.panPinDraftMode == LocationPickerDraftMode.GPS &&
                gpsPoint != null &&
                abs(point.latitude - gpsPoint.latitude) <= CAMERA_SNAP_EPSILON_DEG &&
                abs(point.longitude - gpsPoint.longitude) <= CAMERA_SNAP_EPSILON_DEG

            val nextDraftMode = when {
                isSnappedAtGps -> LocationPickerDraftMode.GPS
                isUnmovedFromCurrentTarget -> current.panPinDraftMode
                else -> LocationPickerDraftMode.ONE_TIME
            }
            val nextWillClearPin = if (nextDraftMode == LocationPickerDraftMode.ONE_TIME && !isUnmovedFromCurrentTarget) {
                false
            } else {
                current.panPinDraftWillClearPin
            }

            val origin = pendingLabelOrigin
            val keepLabel = if (origin == null) {
                true
            } else {
                abs(point.latitude - origin.latitude) <= LABEL_CLEAR_DISTANCE_DEG &&
                    abs(point.longitude - origin.longitude) <= LABEL_CLEAR_DISTANCE_DEG
            }
            if (!keepLabel) {
                pendingLabelOrigin = null
            }
            current.copy(
                pendingPinLocation = point,
                pendingPinLabel = if (keepLabel) current.pendingPinLabel else null,
                panPinDraftMode = nextDraftMode,
                panPinDraftWillClearPin = nextWillClearPin,
                panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                isPinDragging = false,
            )
        }
    }

    /** Lifts/drops the fixed center teardrop pin smoothly while the user drags the map. */
    fun onPanPinDragStateChanged(isDragging: Boolean) {
        _uiState.update { current ->
            if (!current.isPanPinOpen || current.isPinDragging == isDragging) return@update current
            current.copy(isPinDragging = isDragging)
        }
    }

    /**
     * Switches the Location Picker draft to [LocationPickerDraftMode.GPS] and snaps the camera
     * onto the blue GPS dot. When no GPS fix is currently cached, performs one bounded foreground
     * refresh and surfaces a calm inline notice if permission is off or GPS is unavailable.
     */
    fun selectPanPinGpsMode() {
        val current = _uiState.value
        if (!current.isPanPinOpen) return
        val gpsPoint = current.locationState.gpsFix?.point?.takeIf { it.isValid() }
        if (gpsPoint != null) {
            val gpsLabel = validGpsLabelFor(gpsPoint)
            pendingLabelOrigin = gpsLabel?.let { gpsPoint }
            _uiState.update { state ->
                state.copy(
                    pendingPinLocation = gpsPoint,
                    pendingPinLabel = gpsLabel,
                    panPinDraftMode = LocationPickerDraftMode.GPS,
                    panPinDraftWillClearPin = state.locationState.isLocationManuallyPinned,
                    panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                    panPinZoom = QiblaMapConfig.DEFAULT_ZOOM,
                    panPinCameraMoveToken = state.panPinCameraMoveToken + 1,
                    isPinDragging = false,
                )
            }
            return
        }

        val source = appLocationSource
        if (source == null) {
            _uiState.update { it.copy(panPinGpsFeedback = ManualLocationRefreshStatus.UNAVAILABLE) }
            return
        }
        manualRefreshJob?.cancel()
        _uiState.update { it.copy(panPinGpsFeedback = ManualLocationRefreshStatus.REFRESHING) }
        manualRefreshJob = workScope.launch {
            when (val result = source.refreshCurrentFixIfPermitted()) {
                is QiblaLocationRefreshResult.Success -> {
                    val appFix = result.appFix
                    onGpsFix(appFix.fix, appFix.label, appFix.hasFineLocationPermission)
                    val freshPoint = appFix.fix.point
                    val freshLabel = appFix.label?.trim()?.takeIf { it.isNotEmpty() } ?: validGpsLabelFor(freshPoint)
                    pendingLabelOrigin = freshLabel?.let { freshPoint }
                    _uiState.update { state ->
                        if (!state.isPanPinOpen) return@update state
                        state.copy(
                            pendingPinLocation = freshPoint,
                            pendingPinLabel = freshLabel,
                            panPinDraftMode = LocationPickerDraftMode.GPS,
                            panPinDraftWillClearPin = state.locationState.isLocationManuallyPinned,
                            panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                            panPinZoom = QiblaMapConfig.DEFAULT_ZOOM,
                            panPinCameraMoveToken = state.panPinCameraMoveToken + 1,
                            isPinDragging = false,
                        )
                    }
                }
                QiblaLocationRefreshResult.NoPermission -> {
                    _uiState.update { it.copy(panPinGpsFeedback = ManualLocationRefreshStatus.NO_PERMISSION) }
                }
                QiblaLocationRefreshResult.LocationOff -> {
                    _uiState.update { it.copy(panPinGpsFeedback = ManualLocationRefreshStatus.LOCATION_OFF) }
                }
                QiblaLocationRefreshResult.Timeout -> {
                    _uiState.update { it.copy(panPinGpsFeedback = ManualLocationRefreshStatus.TIMEOUT) }
                }
                QiblaLocationRefreshResult.Unavailable -> {
                    _uiState.update { it.copy(panPinGpsFeedback = ManualLocationRefreshStatus.UNAVAILABLE) }
                }
            }
        }
    }

    /** Alias kept for compatibility with existing callers/tests. */
    fun movePendingPinToGps() = selectPanPinGpsMode()

    /**
     * Toggles the Pin/Unpin button inside the unified Location Picker:
     * - When not pinned (`GPS` or `ONE_TIME`): sets draft to [LocationPickerDraftMode.PINNED] at the
     *   current map center.
     * - When pinned (`PINNED`): unpins! Marks saved pin for deletion on Confirm and falls back to
     *   `GPS` (snapping to the blue dot) when available, or stays at current coordinates as
     *   `ONE_TIME` when GPS is unavailable so Qibla never goes blank.
     */
    fun togglePanPinPinned() {
        _uiState.update { current ->
            if (!current.isPanPinOpen) return@update current
            if (current.panPinDraftMode == LocationPickerDraftMode.PINNED) {
                val gpsPoint = current.locationState.gpsFix?.point?.takeIf { it.isValid() }
                if (gpsPoint != null) {
                    val gpsLabel = validGpsLabelFor(gpsPoint)
                    pendingLabelOrigin = gpsLabel?.let { gpsPoint }
                    current.copy(
                        pendingPinLocation = gpsPoint,
                        pendingPinLabel = gpsLabel,
                        panPinDraftMode = LocationPickerDraftMode.GPS,
                        panPinDraftWillClearPin = true,
                        panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                        panPinZoom = QiblaMapConfig.DEFAULT_ZOOM,
                        panPinCameraMoveToken = current.panPinCameraMoveToken + 1,
                        isPinDragging = false,
                    )
                } else {
                    current.copy(
                        panPinDraftMode = LocationPickerDraftMode.ONE_TIME,
                        panPinDraftWillClearPin = true,
                        panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                    )
                }
            } else {
                current.copy(
                    panPinDraftMode = LocationPickerDraftMode.PINNED,
                    panPinDraftWillClearPin = false,
                    panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                )
            }
        }
    }

    /**
     * Updates the search text field strictly locally — **never** triggers geocoding per keystroke.
     * Call [submitSearch] when the user submits the query.
     */
    fun onSearchQueryChanged(query: String) {
        if (query.isBlank()) {
            searchJob?.cancel()
            searchJob = null
        }
        _uiState.update { current ->
            if (query.isBlank()) {
                current.copy(
                    searchQuery = query,
                    searchResults = emptyList(),
                    isSearching = false,
                    hasSearched = false,
                    isSearchOfflineFallback = false,
                )
            } else {
                current.copy(
                    searchQuery = query,
                    hasSearched = if (current.searchResults.isEmpty()) false else current.hasSearched,
                )
            }
        }
    }

    /** Executes a single search-on-submit request (Android Geocoder with offline city fallback). */
    fun submitSearch() {
        val current = _uiState.value
        val query = current.searchQuery.trim()
        if (!current.isPanPinOpen || query.isEmpty()) return

        val isDefaultPlaceholderCenter = current.activeLocationMode == ActiveLocationMode.NONE &&
            !current.isPinDragging &&
            current.pendingPinLocation == DEFAULT_PAN_PIN_CENTER
        val biasPoint = if (isDefaultPlaceholderCenter) {
            null
        } else {
            (current.pendingPinLocation ?: current.activeLocationPoint ?: current.locationState.gpsFix?.point)
                ?.takeIf { it.isValid() }
        }
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                isSearching = true,
                hasSearched = false,
                isSearchOfflineFallback = false,
            )
        }
        searchJob = workScope.launch {
            val results = searchRepository.search(query, biasPoint)
            if (!isActive) return@launch
            _uiState.update { state ->
                if (!state.isPanPinOpen) return@update state
                state.copy(
                    searchResults = results,
                    isSearching = false,
                    hasSearched = true,
                    isSearchOfflineFallback = results.isNotEmpty() && results.all { it.isOfflineFallback },
                )
            }
        }
    }

    /**
     * Centers the Location Picker map on the selected [result] as a one-time draft so the user
     * can fine-tune the pin, optionally tap Pin to save permanently, or tap Confirm directly.
     */
    fun onSearchResultSelected(result: QiblaSearchResult) {
        if (!result.point.isValid()) return
        pendingLabelOrigin = result.point
        _uiState.update { current ->
            if (!current.isPanPinOpen) return@update current
            current.copy(
                pendingPinLocation = result.point,
                pendingPinLabel = result.name,
                panPinDraftMode = LocationPickerDraftMode.ONE_TIME,
                panPinDraftWillClearPin = false,
                panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                searchQuery = current.searchQuery.ifBlank { result.name },
                searchResults = emptyList(),
                isSearching = false,
                hasSearched = false,
                isSearchOfflineFallback = false,
                panPinZoom = SEARCH_RESULT_ZOOM,
                panPinCameraMoveToken = current.panPinCameraMoveToken + 1,
                isPinDragging = false,
            )
        }
    }

    /**
     * Commits the current unified Location Picker draft (`GPS`, `PINNED`, or `ONE_TIME`), updates
     * bearing, shadow guidance, Manual Map camera/alignment, and triggers async city-name
     * resolution whenever no label is known yet.
     */
    fun confirmPanPinSelection(cameraTarget: GeoPoint? = null) {
        val current = _uiState.value
        if (!current.isPanPinOpen) return

        val gpsFix = current.locationState.gpsFix
        val effectiveDraftMode = if (current.panPinDraftMode == LocationPickerDraftMode.GPS && gpsFix == null) {
            LocationPickerDraftMode.ONE_TIME
        } else {
            current.panPinDraftMode
        }

        val target = when (effectiveDraftMode) {
            LocationPickerDraftMode.GPS -> gpsFix!!.point
            LocationPickerDraftMode.PINNED, LocationPickerDraftMode.ONE_TIME ->
                (cameraTarget ?: current.pendingPinLocation)?.takeIf { it.isValid() } ?: return
        }

        searchJob?.cancel()
        searchJob = null
        manualRefreshJob?.cancel()
        manualRefreshJob = null
        hasUserLocationMutation = true

        val resolvedLabel = when (effectiveDraftMode) {
            LocationPickerDraftMode.GPS -> current.pendingPinLabel?.trim()?.takeIf { it.isNotEmpty() } ?: validGpsLabelFor(target)
            LocationPickerDraftMode.PINNED, LocationPickerDraftMode.ONE_TIME ->
                current.pendingPinLabel?.trim()?.takeIf { it.isNotEmpty() }
        }
        val prevStep = savedManualStepBeforePanPin
        val prevAngle = savedManualAngleBeforePanPin
        val prevGuide = savedManualGuideBeforePanPin
        val prevMode = savedModeBeforePanPin
        val shouldClearDiskPin = current.panPinDraftWillClearPin
        savedModeBeforePanPin = null
        pendingLabelOrigin = null

        val bearing = QiblaCalculator.calculate(target)
        var finalLocationState: QiblaLocationState? = null
        var finalSessionOverride: GeoPoint? = null
        var expectedMode: ActiveLocationMode = ActiveLocationMode.GPS

        _uiState.update { state ->
            val originChanged = state.activeLocationPoint != target
            val nextLocationState: QiblaLocationState
            val nextLocationLabel: String?
            val nextSessionOverride: GeoPoint?
            val nextSessionLabel: String?

            when (effectiveDraftMode) {
                LocationPickerDraftMode.GPS -> {
                    expectedMode = ActiveLocationMode.GPS
                    nextLocationState = state.locationState.copy(
                        selectedLocation = target,
                        isLocationManuallyPinned = false,
                    )
                    nextLocationLabel = resolvedLabel
                    nextSessionOverride = null
                    nextSessionLabel = null
                }
                LocationPickerDraftMode.PINNED -> {
                    expectedMode = ActiveLocationMode.PINNED
                    nextLocationState = state.locationState.withManualPin(target)
                    nextLocationLabel = resolvedLabel
                    nextSessionOverride = null
                    nextSessionLabel = null
                }
                LocationPickerDraftMode.ONE_TIME -> {
                    expectedMode = ActiveLocationMode.ONE_TIME
                    nextLocationState = if (shouldClearDiskPin) {
                        val fallbackSelected = state.locationState.gpsFix?.point ?: state.locationState.selectedLocation
                        state.locationState.copy(
                            selectedLocation = fallbackSelected,
                            isLocationManuallyPinned = false,
                        )
                    } else {
                        state.locationState
                    }
                    nextLocationLabel = if (shouldClearDiskPin) {
                        state.locationState.gpsFix?.point?.let(::validGpsLabelFor)
                    } else {
                        state.locationLabel
                    }
                    nextSessionOverride = target
                    nextSessionLabel = resolvedLabel
                }
            }

            finalLocationState = nextLocationState
            finalSessionOverride = nextSessionOverride

            val base = state.copy(
                locationState = nextLocationState,
                locationLabel = nextLocationLabel,
                sessionOriginOverride = nextSessionOverride,
                sessionOriginLabel = nextSessionLabel,
                bearingResult = bearing,
                isPanPinOpen = false,
                pendingPinLocation = null,
                pendingPinLabel = null,
                panPinDraftWillClearPin = false,
                panPinGpsFeedback = ManualLocationRefreshStatus.IDLE,
                isPinDragging = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                hasSearched = false,
                isSearchOfflineFallback = false,
                manualStep = prevStep,
                manualMapAngleDeg = prevAngle,
                isManualGuideActive = prevGuide,
            )
            val nextMode = restoreValidMode(prevMode, base)
            val afterAlignReset = if (originChanged && nextMode == QiblaMode.MANUAL_MAP) {
                clearAlignmentState(base).copy(
                    manualMapExploreCameraTarget = target,
                    manualMapCameraTarget = target,
                    manualMapZoom = maxOf(base.manualMapZoom, QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM),
                    manualMapCameraMoveToken = base.manualMapCameraMoveToken + 1,
                )
            } else if (nextMode == QiblaMode.MANUAL_MAP) {
                base.copy(
                    manualMapExploreCameraTarget = target,
                    manualMapCameraTarget = target,
                    manualMapCameraMoveToken = base.manualMapCameraMoveToken + 1,
                )
            } else {
                base
            }
            if (nextMode == QiblaMode.MANUAL_MAP) hasAppliedManualAreaZoom = true
            val withSuggestion = afterAlignReset.copy(mode = nextMode).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(
                state = withSuggestion,
                previousAligned = false,
                emitHaptic = false,
            )
        }
        finalLocationState?.let { syncSensorLocation(it, finalSessionOverride) }

        when (effectiveDraftMode) {
            LocationPickerDraftMode.GPS -> {
                lastPersistedGpsPoint = target
                lastPersistedGpsLabel = resolvedLabel
                workScope.launch {
                    locationRepository.saveGpsSelection(target, resolvedLabel)
                }
            }
            LocationPickerDraftMode.PINNED -> {
                workScope.launch {
                    locationRepository.savePinnedLocation(target, resolvedLabel)
                }
            }
            LocationPickerDraftMode.ONE_TIME -> {
                if (shouldClearDiskPin) {
                    workScope.launch {
                        locationRepository.clearManualPin()
                    }
                }
            }
        }

        if (resolvedLabel == null) {
            resolveLocationLabelAsync(target, expectedMode)
        } else {
            // Cancel any in-flight older reverse-geocode job so it cannot overwrite the confirmed label.
            reverseGeocodeJob?.cancel()
            locationLabelGeneration++
        }
    }

    /** Alias kept for callers invoking confirm on the Location Picker. */
    fun confirmPinnedLocation(cameraTarget: GeoPoint? = null) = confirmPanPinSelection(cameraTarget)

    /**
     * Resolves a human-readable city name for [point] asynchronously (online Geocoder with offline
     * nearest-city fallback). Uses a monotonic generation guard so stale callbacks never overwrite
     * a newer user selection, and tolerates complete failure silently.
     */
    private fun resolveLocationLabelAsync(point: GeoPoint, expectedMode: ActiveLocationMode) {
        reverseGeocodeJob?.cancel()
        val generation = ++locationLabelGeneration
        reverseGeocodeJob = workScope.launch {
            val resolved = try {
                searchRepository.reverseGeocode(point)?.trim()?.takeIf { it.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch

            if (generation != locationLabelGeneration) return@launch
            var shouldPersistPinLabel = false
            var shouldPersistGpsLabel = false
            _uiState.update { state ->
                if (state.activeLocationPoint != point || state.activeLocationMode != expectedMode) {
                    return@update state
                }
                when (expectedMode) {
                    ActiveLocationMode.ONE_TIME -> state.copy(sessionOriginLabel = resolved)
                    ActiveLocationMode.PINNED -> {
                        shouldPersistPinLabel = true
                        state.copy(locationLabel = resolved)
                    }
                    ActiveLocationMode.GPS -> {
                        recordGpsLabel(point, resolved)
                        shouldPersistGpsLabel = true
                        state.copy(locationLabel = resolved)
                    }
                    ActiveLocationMode.NONE -> state
                }
            }
            if (shouldPersistPinLabel) {
                locationRepository.savePinnedLocation(point, resolved)
            } else if (shouldPersistGpsLabel) {
                lastPersistedGpsPoint = point
                lastPersistedGpsLabel = resolved
                locationRepository.saveGpsSelection(point, resolved)
            }
        }
    }

    /**
     * Clears any manual pin and one-time override and snaps back to the latest
     * [QiblaLocationState.gpsFix], persisting the GPS selection and recomputing bearing &
     * geomagnetic field without changing mode.
     */
    fun recenterOnGps() {
        val current = _uiState.value
        val gpsFix = current.locationState.gpsFix ?: return
        if (!gpsFix.point.isValid()) return

        hasUserLocationMutation = true
        val recentered = current.locationState.recenterOnGps()
        val gpsLabel = validGpsLabelFor(gpsFix.point)
        syncSensorLocation(recentered, sessionOverride = null)
        val bearing = QiblaCalculator.calculate(gpsFix.point)

        _uiState.update { state ->
            val updated = state.copy(
                locationState = recentered,
                locationLabel = gpsLabel,
                sessionOriginOverride = null,
                sessionOriginLabel = null,
                bearingResult = bearing,
                pendingPinLocation = if (state.isPanPinOpen) gpsFix.point else state.pendingPinLocation,
                pendingPinLabel = if (state.isPanPinOpen) gpsLabel else state.pendingPinLabel,
                panPinDraftMode = if (state.isPanPinOpen) LocationPickerDraftMode.GPS else state.panPinDraftMode,
                panPinZoom = if (state.isPanPinOpen) QiblaMapConfig.DEFAULT_ZOOM else state.panPinZoom,
                panPinCameraMoveToken = if (state.isPanPinOpen) state.panPinCameraMoveToken + 1 else state.panPinCameraMoveToken,
            )
            val nextMode = if (state.isPanPinOpen) QiblaMode.PAN_PIN else state.mode
            val withSuggestion = updated.copy(mode = nextMode).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(
                state = withSuggestion,
                previousAligned = false,
                emitHaptic = false,
            )
        }

        lastPersistedGpsPoint = gpsFix.point
        lastPersistedGpsLabel = gpsLabel
        workScope.launch {
            locationRepository.saveGpsSelection(gpsFix.point, gpsLabel)
        }
        if (gpsLabel == null) {
            resolveLocationLabelAsync(gpsFix.point, ActiveLocationMode.GPS)
        }
    }

    // ------------------------------------------------------------------ Stage 6: Connectivity

    /**
     * Updates whether map tiles or internet connectivity are available.
     * - During the one-shot initial pick on startup, picks the best starting mode cleanly.
     * - Once the user is on a mode mid-session, **NEVER** hijacks `mode`: simply updates
     *   [QiblaUiState.suggestion] (offering Simple Compass when offline in a map mode,
     *   and clearing the offline suggestion silently when connectivity returns).
     */
    fun setHasMapTilesOrInternet(available: Boolean) {
        _uiState.update { current ->
            if (available && dismissedSuggestion.isOfflineSuggestion()) {
                dismissedSuggestion = null
            }
            val shouldAutoRetryMap = available &&
                !current.hasMapTilesOrInternet &&
                current.mode == QiblaMode.MANUAL_MAP &&
                (current.manualMapLoadState == ManualMapLoadState.FAILED ||
                    current.manualMapLoadState == ManualMapLoadState.INCOMPLETE_TIMEOUT)
            val updated = current.copy(
                hasMapTilesOrInternet = available,
                manualMapLoadState = if (shouldAutoRetryMap) ManualMapLoadState.LOADING else current.manualMapLoadState,
                manualMapRetryToken = if (shouldAutoRetryMap) current.manualMapRetryToken + 1 else current.manualMapRetryToken,
            )
            if (updated.isPanPinOpen) return@update updated

            val nextMode = if (!hasPickedInitialMode) {
                val picked = pickInitialMode(updated)
                if (available || hasPersistedLoadFinished || updated.hasSelectedLocation) {
                    hasPickedInitialMode = true
                }
                picked
            } else {
                current.mode
            }

            if (nextMode != current.mode) {
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
            }

            val next = updated.copy(
                mode = nextMode,
                manualStep = if (nextMode == QiblaMode.MANUAL_MAP) updated.manualStep else 1,
                isManualGuideActive = if (nextMode == QiblaMode.MANUAL_MAP) updated.isManualGuideActive else false,
            ).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(next, previousAligned = current.isAligned && nextMode == current.mode, emitHaptic = false)
        }
    }

    // ------------------------------------------------------------------ Stage 4 / Trial 1A: Manual Map

    /** Enters North-up explore view of **Use Map** (no auto-rotation). */
    fun enterManualAlign() {
        selectMethod(QiblaMode.MANUAL_MAP)
    }

    /** Records the latest settled camera view from Manual Map (never drives a feedback loop). */
    fun onManualMapCameraIdle(
        target: GeoPoint,
        zoom: Double,
        bearingDeg: Double,
        commandId: Int? = null,
    ) {
        if (!target.isValid() || !zoom.isFinite() || !bearingDeg.isFinite()) return
        val safeZoom = zoom.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
        val safeBearing = AngleMath.normalizeDegrees(bearingDeg)
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            if (commandId != null && commandId != current.manualMapPendingCommandId) {
                return@update current
            }
            val pendingTarget = current.manualMapPendingBearingTargetDeg
            if (pendingTarget != null && commandId != null) {
                val err = abs(AngleMath.shortestAngleDelta(safeBearing, pendingTarget))
                if (err > CAMERA_SETTLE_TOLERANCE_DEG) {
                    return@update current.copy(
                        manualMapCameraBearingDeg = safeBearing,
                        manualMapZoom = safeZoom,
                    )
                }
            }
            val isExplore = current.manualMapStage == ManualMapStage.EXPLORE
            val isChoose = current.manualMapScreen == ManualMapScreen.CHOOSE
            val nextDraft = if (current.isManualDraftEditing) target else current.manualDraftLocation
            val nextDraftProvenance = if (current.isManualDraftEditing) {
                LocationProvenance.MANUAL_PIN
            } else {
                current.manualDraftProvenance
            }
            current.copy(
                manualMapCameraTarget = if (current.manualMapStage == ManualMapStage.LOCKED) {
                    current.manualMapCameraTarget
                } else {
                    target
                },
                manualMapExploreCameraTarget = if (isExplore) target else current.manualMapExploreCameraTarget,
                manualMapAlignCameraTarget = if (isChoose) target else current.manualMapAlignCameraTarget,
                manualMapZoom = safeZoom,
                manualMapCameraBearingDeg = safeBearing,
                manualMapSettledBearingDeg = safeBearing,
                manualMapAngleDeg = if (isChoose && pendingTarget == null) safeBearing else current.manualMapAngleDeg,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                isManualCameraSettled = true,
                manualDraftLocation = nextDraft,
                manualDraftProvenance = nextDraftProvenance,
            )
        }
    }

    /** Reconciles state when a programmatic camera animation is cancelled/interrupted. */
    fun onManualMapCameraMoveCancelled(
        displayedBearingDeg: Double,
        commandId: Int,
    ) {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            if (commandId != current.manualMapPendingCommandId) return@update current
            val safeBearing = if (displayedBearingDeg.isFinite()) {
                AngleMath.normalizeDegrees(displayedBearingDeg)
            } else {
                current.manualMapCameraBearingDeg
            }
            current.copy(
                manualMapCameraBearingDeg = safeBearing,
                manualMapSettledBearingDeg = safeBearing,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                isManualCameraSettled = displayedBearingDeg.isFinite(),
            )
        }
    }

    /** Marks that a user gesture began on Screen 2 (cancels pending auto-rotation). */
    fun onManualMapGestureStarted() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapScreen != ManualMapScreen.CHOOSE) {
                return@update current
            }
            current.copy(
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                isManualCameraSettled = false,
            )
        }
    }

    /**
     * Finalizes a user gesture on Screen 2 without recording an alignment interaction
     * (only actual rotation/nudge/flip/valid-tap sets [QiblaUiState.hasManualAlignmentInteraction]).
     */
    fun onManualMapGestureEnded(
        target: GeoPoint,
        zoom: Double,
        bearingDeg: Double,
    ) {
        if (!target.isValid() || !zoom.isFinite() || !bearingDeg.isFinite()) return
        val safeZoom = zoom.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
        val safeBearing = AngleMath.normalizeDegrees(bearingDeg)
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapScreen != ManualMapScreen.CHOOSE) {
                return@update current
            }
            current.copy(
                manualMapCameraTarget = target,
                manualMapAlignCameraTarget = target,
                manualMapZoom = safeZoom,
                manualMapCameraBearingDeg = safeBearing,
                manualMapSettledBearingDeg = safeBearing,
                manualMapAngleDeg = safeBearing,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                isManualCameraSettled = true,
            )
        }
    }

    /** Expands or collapses the Manual Map rectangle within the active tab, preserving camera & zoom. */
    fun toggleManualMapExpanded() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            current.copy(isManualMapExpanded = !current.isManualMapExpanded)
        }
    }

    /** Steps Manual Map zoom by [delta] via a single explicit camera command. */
    fun zoomManualMapBy(delta: Double) {
        if (!delta.isFinite()) return
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapStage == ManualMapStage.LOCKED) {
                return@update current
            }
            val nextZoom = (current.manualMapZoom + delta)
                .coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
            current.copy(
                manualMapZoom = nextZoom,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
            )
        }
    }

    /** Toggles between neighborhood zoom (~15.8) and building-level zoom (~17.5). */
    fun toggleManualMapCloseZoom() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapStage == ManualMapStage.LOCKED) {
                return@update current
            }
            val isClose = current.manualMapZoom >= (QiblaMapConfig.MANUAL_MAP_CLOSE_ZOOM - 0.5)
            val nextZoom = if (isClose) {
                QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM
            } else {
                QiblaMapConfig.MANUAL_MAP_CLOSE_ZOOM
            }
            current.copy(
                manualMapZoom = nextZoom,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
            )
        }
    }

    /**
     * Resets the Manual Map camera bearing to True North (`0°`) without setting
     * [QiblaUiState.hasManualAlignmentInteraction]. Clears a misleading exact-point marker
     * if resetting North moves off that alignment.
     */
    fun resetManualMapNorth() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapStage == ManualMapStage.LOCKED) {
                return@update current
            }
            val inAlign = current.manualMapScreen == ManualMapScreen.CHOOSE
            val brokeExact = inAlign && current.manualLandmarkPoint != null &&
                abs(AngleMath.shortestAngleDelta(current.manualMapAngleDeg, 0.0)) > 0.5
            if (brokeExact) {
                manualLandmarkSearchJob?.cancel()
                manualLandmarkSearchJob = null
            }
            current.copy(
                manualMapCameraBearingDeg = 0.0,
                manualMapAngleDeg = if (inAlign) 0.0 else current.manualMapAngleDeg,
                manualMapDesiredBearingDeg = if (inAlign) 0.0 else current.manualMapDesiredBearingDeg,
                manualMapPendingBearingTargetDeg = if (inAlign) 0.0 else null,
                manualMapPendingAnimate = inAlign,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                isManualCameraSettled = !inAlign || abs(AngleMath.shortestAngleDelta(current.manualMapCameraBearingDeg, 0.0)) <= CAMERA_SETTLE_TOLERANCE_DEG,
                manualLandmarkPoint = if (brokeExact) null else current.manualLandmarkPoint,
                isManualLandmarkAlignedToTop = if (brokeExact) false else current.isManualLandmarkAlignedToTop,
                manualLandmarkSearchQuery = if (brokeExact) "" else current.manualLandmarkSearchQuery,
                manualLandmarkSearchResults = if (brokeExact) emptyList() else current.manualLandmarkSearchResults,
                isManualLandmarkSearching = if (brokeExact) false else current.isManualLandmarkSearching,
                hasManualLandmarkSearched = if (brokeExact) false else current.hasManualLandmarkSearched,
                isManualLandmarkSearchOfflineFallback = if (brokeExact) false else current.isManualLandmarkSearchOfflineFallback,
                manualAlignmentMode = if (brokeExact) {
                    if (current.hasManualAlignmentInteraction) ManualAlignmentMode.MANUAL else ManualAlignmentMode.INITIAL
                } else {
                    current.manualAlignmentMode
                },
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
            )
        }
    }

    /**
     * Camera-only recenter action in Manual Map:
     * - In Location (`EXPLORE`): moves viewport to GPS fix if present (never writes storage).
     * - In Choose (`ALIGN`): recenters viewport onto frozen origin `O` (never changes `H` or interaction flag).
     */
    fun showMyPositionOnManualMap() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapStage == ManualMapStage.LOCKED) {
                return@update current
            }
            if (current.manualMapScreen == ManualMapScreen.CHOOSE) {
                val origin = current.manualMapAlignedOrigin?.takeIf { it.isValid() } ?: return@update current
                return@update current.copy(
                    manualMapCameraTarget = origin,
                    manualMapAlignCameraTarget = origin,
                    manualMapPendingAnimate = false,
                    manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                    manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                )
            }
            val gps = current.locationState.gpsFix?.point?.takeIf { it.isValid() } ?: return@update current
            current.copy(
                manualMapCameraTarget = gps,
                manualMapExploreCameraTarget = gps,
                manualMapCameraBearingDeg = 0.0,
                manualMapZoom = maxOf(current.manualMapZoom, QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM),
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
            )
        }
    }

    /**
     * Transitions from Screen 1 (`Location`) to Screen 2 (`Choose`).
     * - If the confirmed origin is unchanged from the last frozen `O`, reversibly restores
     *   bearing, exact-point marker, mode, `hasAlignmentInteraction`, zoom, and alignment viewport.
     * - Otherwise freezes `O`, its provenance, and its GPS accuracy (only for that same fix),
     *   clearing any stale alignment state while preserving deliberate zoom.
     */
    fun enterManualAlignFromCurrentView() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            if (!current.hasConfirmedManualOrigin) {
                return@update current.copy(manualLandmarkWarning = ManualLandmarkWarning.INVALID_ORIGIN)
            }
            val frozenOrigin = current.effectiveManualOrigin?.takeIf { it.isValid() }
                ?: return@update current.copy(manualLandmarkWarning = ManualLandmarkWarning.INVALID_ORIGIN)
            val frozenProv = current.effectiveManualOriginProvenance
            val frozenAccuracy = if (
                (frozenProv == LocationProvenance.LIVE ||
                    frozenProv == LocationProvenance.CACHED ||
                    frozenProv == LocationProvenance.SAVED) &&
                current.locationState.gpsFix?.point == frozenOrigin
            ) {
                current.locationState.gpsFix.accuracyMeters
            } else {
                null
            }
            val sameOrigin = current.manualMapAlignedOrigin == frozenOrigin &&
                current.manualMapFrozenOriginProvenance == frozenProv
            val savedExplore = current.manualMapCameraTarget ?: current.manualMapExploreCameraTarget
            val targetCamera = if (sameOrigin) {
                current.manualMapAlignCameraTarget ?: frozenOrigin
            } else {
                frozenOrigin
            }
            val restoreH = if (sameOrigin) current.manualMapAngleDeg else 0.0
            current.copy(
                isManualMapAligning = true,
                manualMapStage = ManualMapStage.ALIGN,
                isManualFaceActive = false,
                isManualChooseGuidanceDialogOpen = false,
                isManualDraftEditing = false,
                manualMapExploreCameraTarget = savedExplore,
                manualMapAlignedOrigin = frozenOrigin,
                manualMapFrozenOriginProvenance = frozenProv,
                manualMapFrozenOriginGpsAccuracyMeters = frozenAccuracy,
                manualMapCameraTarget = targetCamera,
                manualMapAlignCameraTarget = targetCamera,
                manualMapCameraBearingDeg = restoreH,
                manualMapDesiredBearingDeg = restoreH,
                manualMapSettledBearingDeg = restoreH,
                manualMapAngleDeg = restoreH,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                isManualCameraSettled = true,
                hasManualAlignmentInteraction = if (sameOrigin) current.hasManualAlignmentInteraction else false,
                manualAlignmentMode = if (sameOrigin) current.manualAlignmentMode else ManualAlignmentMode.INITIAL,
                manualLandmarkPoint = if (sameOrigin) current.manualLandmarkPoint else null,
                isManualLandmarkAlignedToTop = if (sameOrigin) current.isManualLandmarkAlignedToTop else false,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualDidFlip180 = if (sameOrigin) current.manualDidFlip180 else false,
                inspectedRoadName = null,
                hasInspectedUnnamedRoad = false,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /** Opens center-crosshair draft editing in Manual Map without mutating saved pins or storage. */
    fun startManualDraftEdit() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            val initial = current.manualMapCameraTarget?.takeIf { it.isValid() }
                ?: current.effectiveManualOrigin?.takeIf { it.isValid() }
                ?: current.locationState.gpsFix?.point?.takeIf { it.isValid() }
                ?: DEFAULT_PAN_PIN_CENTER
            current.copy(
                isManualDraftEditing = true,
                isManualMapAligning = false,
                manualMapExploreCameraTarget = current.manualMapCameraTarget ?: initial,
                manualDraftLocation = initial,
                manualDraftLabel = null,
                manualDraftProvenance = LocationProvenance.MANUAL_PIN,
                manualMapCameraTarget = initial,
                manualMapCameraBearingDeg = 0.0,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                manualLandmarkWarning = null,
                manualStep = 1,
                isAligned = false,
            )
        }
    }

    /** Cancels Manual Map draft editing and restores the previous viewport, zoom and origin. */
    fun cancelManualDraftEdit() {
        _uiState.update { current ->
            if (!current.isManualDraftEditing) return@update current
            val restoreTarget = current.manualMapExploreCameraTarget
                ?: current.effectiveManualOrigin
                ?: current.manualMapCameraTarget
            current.copy(
                isManualDraftEditing = false,
                manualDraftLocation = null,
                manualDraftLabel = null,
                manualDraftProvenance = null,
                manualMapCameraTarget = restoreTarget,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
            )
        }
    }

    /**
     * Applies the current draft position as a **temporary session-only override** (never written
     * to DataStore or prayer-time location). Resets stale alignment if the origin changed.
     */
    fun useManualDraftForSession() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || !current.isManualDraftEditing) return@update current
            val target = current.manualDraftLocation?.takeIf { it.isValid() } ?: return@update current
            val changedOrigin = current.effectiveManualOrigin != target
            val base = current.copy(
                sessionOriginOverride = target,
                sessionOriginLabel = current.manualDraftLabel,
                isManualDraftEditing = false,
                manualDraftLocation = null,
                manualDraftLabel = null,
                manualDraftProvenance = null,
                manualMapStage = ManualMapStage.EXPLORE,
                isManualFaceActive = false,
                isManualChooseGuidanceDialogOpen = false,
                manualMapExploreCameraTarget = target,
                manualMapCameraTarget = target,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                manualLandmarkWarning = null,
                isAligned = false,
            )
            if (changedOrigin) clearAlignmentState(base) else base
        }
    }

    /**
     * Explicitly saves the current Manual Map draft as the persistent Qibla manual pin.
     */
    fun saveManualDraftAsPin() {
        val current = _uiState.value
        if (current.mode != QiblaMode.MANUAL_MAP || !current.isManualDraftEditing) return
        val target = current.manualDraftLocation?.takeIf { it.isValid() } ?: return
        val label = current.manualDraftLabel?.trim()?.takeIf { it.isNotEmpty() }

        hasUserLocationMutation = true
        val bearing = QiblaCalculator.calculate(target)
        var updatedLocationState: QiblaLocationState? = null

        _uiState.update { state ->
            val nextLoc = state.locationState.withManualPin(target)
            updatedLocationState = nextLoc
            val changedOrigin = state.effectiveManualOrigin != target
            val base = state.copy(
                locationState = nextLoc,
                locationLabel = label,
                bearingResult = bearing,
                sessionOriginOverride = null,
                sessionOriginLabel = null,
                isManualDraftEditing = false,
                manualDraftLocation = null,
                manualDraftLabel = null,
                manualDraftProvenance = null,
                manualMapStage = ManualMapStage.EXPLORE,
                isManualFaceActive = false,
                isManualChooseGuidanceDialogOpen = false,
                manualMapExploreCameraTarget = target,
                manualMapCameraTarget = target,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = state.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = state.manualMapCameraMoveToken + 1,
                manualLandmarkWarning = null,
                isAligned = false,
            )
            if (changedOrigin) clearAlignmentState(base) else base
        }
        updatedLocationState?.let { syncSensorLocation(it, sessionOverride = null) }

        workScope.launch {
            locationRepository.savePinnedLocation(target, label)
        }
    }

    /** Clears the temporary session override and restores the saved/device origin. */
    fun clearSessionOriginOverride() {
        _uiState.update { current ->
            if (current.sessionOriginOverride == null) return@update current
            clearAlignmentState(
                current.copy(
                    sessionOriginOverride = null,
                    sessionOriginLabel = null,
                    isAligned = false,
                ),
            )
        }
    }

    private fun clearAlignmentState(state: QiblaUiState): QiblaUiState = state.copy(
        isManualMapAligning = false,
        manualMapStage = ManualMapStage.EXPLORE,
        isManualFaceActive = false,
        isManualChooseGuidanceDialogOpen = false,
        manualMapAlignedOrigin = null,
        manualMapFrozenOriginProvenance = null,
        manualMapFrozenOriginGpsAccuracyMeters = null,
        manualMapAlignCameraTarget = null,
        manualMapCameraBearingDeg = 0.0,
        manualMapDesiredBearingDeg = 0.0,
        manualMapSettledBearingDeg = 0.0,
        manualMapAngleDeg = 0.0,
        manualMapPendingBearingTargetDeg = null,
        manualMapPendingAnimate = false,
        manualMapPendingCommandId = state.manualMapPendingCommandId + 1,
        isManualCameraSettled = true,
        hasManualAlignmentInteraction = false,
        manualAlignmentMode = ManualAlignmentMode.INITIAL,
        manualLandmarkPoint = null,
        isManualLandmarkAlignedToTop = false,
        manualLandmarkWarning = null,
        manualMapRejectedKeptPrevious = false,
        manualDidFlip180 = false,
        manualLandmarkSearchQuery = "",
        manualLandmarkSearchResults = emptyList(),
        isManualLandmarkSearching = false,
        hasManualLandmarkSearched = false,
        isManualLandmarkSearchOfflineFallback = false,
        manualStep = 1,
        isManualGuideActive = false,
        isAligned = false,
    )

    /**
     * Triggers one cancellable, foreground-only device fix refresh for Manual Map.
     * Never chases the camera after a user pan and never overwrites a saved pin or session override.
     */
    fun refreshManualMapLocation() {
        val source = appLocationSource ?: run {
            _uiState.update { it.copy(manualLocationRefreshStatus = ManualLocationRefreshStatus.UNAVAILABLE) }
            return
        }
        manualRefreshJob?.cancel()
        _uiState.update { it.copy(manualLocationRefreshStatus = ManualLocationRefreshStatus.REFRESHING) }
        manualRefreshJob = workScope.launch {
            val result = source.refreshCurrentFixIfPermitted()
            when (result) {
                is QiblaLocationRefreshResult.Success -> {
                    val appFix = result.appFix
                    onGpsFix(appFix.fix, appFix.label, appFix.hasFineLocationPermission)
                    _uiState.update { state ->
                        val status = if (!appFix.hasFineLocationPermission) {
                            ManualLocationRefreshStatus.APPROXIMATE_ONLY
                        } else {
                            ManualLocationRefreshStatus.IDLE
                        }
                        state.copy(manualLocationRefreshStatus = status)
                    }
                }
                QiblaLocationRefreshResult.NoPermission -> {
                    _uiState.update { it.copy(manualLocationRefreshStatus = ManualLocationRefreshStatus.NO_PERMISSION) }
                }
                QiblaLocationRefreshResult.LocationOff -> {
                    _uiState.update { it.copy(manualLocationRefreshStatus = ManualLocationRefreshStatus.LOCATION_OFF) }
                }
                QiblaLocationRefreshResult.Timeout -> {
                    _uiState.update { it.copy(manualLocationRefreshStatus = ManualLocationRefreshStatus.TIMEOUT) }
                }
                QiblaLocationRefreshResult.Unavailable -> {
                    _uiState.update { it.copy(manualLocationRefreshStatus = ManualLocationRefreshStatus.UNAVAILABLE) }
                }
            }
        }
    }

    /** Records that Manual Map finished loading its tiles/style cleanly. */
    fun onManualMapLoadSucceeded() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            current.copy(manualMapLoadState = ManualMapLoadState.LOADED)
        }
    }

    /** Records a bounded initial-load timeout ("Map may be incomplete", non-blocking). */
    fun onManualMapLoadTimedOut() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            if (current.manualMapLoadState == ManualMapLoadState.LOADED ||
                current.manualMapLoadState == ManualMapLoadState.FAILED
            ) {
                return@update current
            }
            current.copy(manualMapLoadState = ManualMapLoadState.INCOMPLETE_TIMEOUT)
        }
    }

    /** Records a transient map load failure without downgrading an already-loaded map. */
    fun onManualMapLoadFailed() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            if (current.manualMapLoadState == ManualMapLoadState.LOADED) return@update current
            current.copy(manualMapLoadState = ManualMapLoadState.FAILED)
        }
    }

    /** Records a fatal map render/init failure without destroying camera, origin, or draft. */
    fun onManualMapFatalRenderError() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            current.copy(manualMapLoadState = ManualMapLoadState.FAILED)
        }
    }

    /** Explicitly re-requests the style/tiles at the same URL while keeping camera, origin, and draft intact. */
    fun retryManualMapLoad() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            current.copy(
                manualMapLoadState = ManualMapLoadState.LOADING,
                manualMapRetryToken = current.manualMapRetryToken + 1,
                inspectedRoadName = null,
                hasInspectedUnnamedRoad = false,
            )
        }
    }

    /** Records the verified name of a tapped road segment in Manual Map exploration (inspection only). */
    fun onManualRoadInspected(name: String?, isUnnamed: Boolean) {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.isManualMapAligning) return@update current
            current.copy(
                inspectedRoadName = name?.trim()?.takeIf { it.isNotEmpty() },
                hasInspectedUnnamedRoad = isUnnamed && name.isNullOrBlank(),
            )
        }
    }

    /** Clears the inspected road banner. */
    fun clearInspectedRoad() {
        _uiState.update { current ->
            if (current.inspectedRoadName == null && !current.hasInspectedUnnamedRoad) return@update current
            current.copy(inspectedRoadName = null, hasInspectedUnnamedRoad = false)
        }
    }

    /**
     * Reversibly returns from Screen 2 (`Choose`) to Screen 1 (`Location`), keeping the last
     * usable alignment, bearing, exact point, interaction flag, and zoom intact.
     */
    fun exitManualAlignToExplore() {
        if (_uiState.value.mode != QiblaMode.MANUAL_MAP) return
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            val savedAlignTarget = if (current.manualMapScreen == ManualMapScreen.CHOOSE) {
                current.manualMapCameraTarget ?: current.manualMapAlignCameraTarget
            } else {
                current.manualMapAlignCameraTarget
            }
            val restoreExploreTarget = current.manualMapExploreCameraTarget
                ?: current.effectiveManualOrigin
                ?: current.manualMapCameraTarget
            current.copy(
                manualMapStage = ManualMapStage.EXPLORE,
                isManualFaceActive = false,
                isManualChooseGuidanceDialogOpen = false,
                manualMapAlignCameraTarget = savedAlignTarget,
                manualMapCameraTarget = restoreExploreTarget,
                manualMapCameraBearingDeg = 0.0,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                isManualCameraSettled = true,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Handles an exact tap on geographic point [target] (`L`) during Screen 2 (`Choose`).
     * Uses the **frozen** origin `O`, provenance, and GPS accuracy captured on entry to Choose.
     * Moves the map bearing along the shortest path — never `O`, the device fix, or a saved pin.
     */
    fun onManualLandmarkTapped(target: GeoPoint) {
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.CHOOSE ||
                !current.isManualMapAligning
            ) {
                return@update current
            }
            val origin = current.manualMapAlignedOrigin?.takeIf { it.isValid() } ?: return@update current
            val gpsAccuracy = current.manualMapFrozenOriginGpsAccuracyMeters
            when (val eval = ManualMapReference.evaluateLandmarkTap(origin, target, gpsAccuracy)) {
                is LandmarkTapEvaluation.Rejected -> {
                    current.copy(
                        manualLandmarkWarning = ManualLandmarkWarning.REJECTED_INVALID,
                        manualMapRejectedKeptPrevious = current.manualLandmarkPoint != null,
                        manualLandmarkSearchResults = emptyList(),
                        isManualLandmarkSearching = false,
                        hasManualLandmarkSearched = false,
                        isManualLandmarkSearchOfflineFallback = false,
                    )
                }
                is LandmarkTapEvaluation.Accepted -> {
                    val nextH = eval.bearingDeg
                    val alreadyAligned = abs(AngleMath.shortestAngleDelta(current.manualMapCameraBearingDeg, nextH)) <= CAMERA_SETTLE_TOLERANCE_DEG
                    val nextCmd = current.manualMapPendingCommandId + 1
                    current.copy(
                        manualMapAngleDeg = nextH,
                        manualMapDesiredBearingDeg = nextH,
                        manualMapCameraBearingDeg = nextH,
                        manualMapPendingBearingTargetDeg = if (alreadyAligned) null else nextH,
                        manualMapPendingAnimate = !alreadyAligned,
                        manualMapPendingCommandId = nextCmd,
                        isManualCameraSettled = alreadyAligned,
                        manualMapSettledBearingDeg = if (alreadyAligned) nextH else current.manualMapSettledBearingDeg,
                        hasManualAlignmentInteraction = true,
                        manualAlignmentMode = ManualAlignmentMode.EXACT_POINT,
                        manualLandmarkPoint = target,
                        isManualLandmarkAlignedToTop = true,
                        manualLandmarkWarning = null,
                        manualMapRejectedKeptPrevious = false,
                        manualLandmarkSearchQuery = "",
                        manualLandmarkSearchResults = emptyList(),
                        isManualLandmarkSearching = false,
                        hasManualLandmarkSearched = false,
                        isManualLandmarkSearchOfflineFallback = false,
                        manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                        isAligned = false,
                    )
                }
            }
        }
    }

    /**
     * Updates the Step 2 (`Choose`) landmark search input locally — **never** triggers geocoding
     * per keystroke and never disturbs an already-selected landmark alignment.
     */
    fun onManualLandmarkSearchQueryChanged(query: String) {
        if (query.isBlank()) {
            manualLandmarkSearchJob?.cancel()
            manualLandmarkSearchJob = null
        }
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualMapScreen != ManualMapScreen.CHOOSE) {
                return@update current
            }
            if (query.isBlank()) {
                current.copy(
                    manualLandmarkSearchQuery = query,
                    manualLandmarkSearchResults = emptyList(),
                    isManualLandmarkSearching = false,
                    hasManualLandmarkSearched = false,
                    isManualLandmarkSearchOfflineFallback = false,
                )
            } else {
                current.copy(
                    manualLandmarkSearchQuery = query,
                    hasManualLandmarkSearched = if (current.manualLandmarkSearchResults.isEmpty()) {
                        false
                    } else {
                        current.hasManualLandmarkSearched
                    },
                )
            }
        }
    }

    /**
     * Executes a single search-on-submit request on Step 2 (`Choose`), biased toward the user's
     * frozen standing origin `O` so nearby mosques, streets, and landmarks rank first.
     */
    fun submitManualLandmarkSearch() {
        val current = _uiState.value
        val query = current.manualLandmarkSearchQuery.trim()
        if (current.mode != QiblaMode.MANUAL_MAP ||
            current.manualMapScreen != ManualMapScreen.CHOOSE ||
            query.isEmpty()
        ) {
            return
        }
        val biasPoint = (current.manualMapAlignedOrigin ?: current.effectiveManualOrigin)
            ?.takeIf { it.isValid() }

        manualLandmarkSearchJob?.cancel()
        _uiState.update {
            it.copy(
                isManualLandmarkSearching = true,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
            )
        }
        manualLandmarkSearchJob = workScope.launch {
            val rawResults = searchRepository.search(query, biasPoint)
            if (!isActive) return@launch
            val onlineResults = rawResults.filterNot { it.isOfflineFallback }
            val hadOnlyOfflineFallback = rawResults.isNotEmpty() && onlineResults.isEmpty()
            _uiState.update { state ->
                if (state.mode != QiblaMode.MANUAL_MAP || state.manualMapScreen != ManualMapScreen.CHOOSE) {
                    return@update state
                }
                state.copy(
                    manualLandmarkSearchResults = onlineResults,
                    isManualLandmarkSearching = false,
                    hasManualLandmarkSearched = true,
                    isManualLandmarkSearchOfflineFallback = hadOnlyOfflineFallback,
                )
            }
        }
    }

    /**
     * Selects a searched landmark [result] on Step 2 (`Choose`) and aligns the map from the frozen
     * origin `O` toward [result.point] using the exact same validation as [onManualLandmarkTapped].
     * Never modifies `O`, the device GPS fix, or any saved pin.
     */
    fun onManualLandmarkSearchResultSelected(result: QiblaSearchResult) {
        if (!result.point.isValid()) return
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.CHOOSE ||
                !current.isManualMapAligning
            ) {
                return@update current
            }
            val origin = current.manualMapAlignedOrigin?.takeIf { it.isValid() } ?: return@update current
            val gpsAccuracy = current.manualMapFrozenOriginGpsAccuracyMeters
            when (val eval = ManualMapReference.evaluateLandmarkTap(origin, result.point, gpsAccuracy)) {
                is LandmarkTapEvaluation.Rejected -> {
                    current.copy(
                        manualLandmarkWarning = ManualLandmarkWarning.REJECTED_INVALID,
                        manualMapRejectedKeptPrevious = current.manualLandmarkPoint != null,
                        manualLandmarkSearchResults = emptyList(),
                        isManualLandmarkSearching = false,
                        hasManualLandmarkSearched = false,
                        isManualLandmarkSearchOfflineFallback = false,
                    )
                }
                is LandmarkTapEvaluation.Accepted -> {
                    val nextH = eval.bearingDeg
                    val nextZoom = computeLandmarkFitZoom(
                        origin = origin,
                        target = result.point,
                        currentZoom = current.manualMapZoom,
                    )
                    val currentTarget = current.manualMapAlignCameraTarget ?: current.manualMapCameraTarget
                    val bearingAligned = abs(AngleMath.shortestAngleDelta(current.manualMapCameraBearingDeg, nextH)) <= CAMERA_SETTLE_TOLERANCE_DEG
                    val zoomAligned = abs(current.manualMapZoom - nextZoom) < 0.02
                    val targetAligned = currentTarget != null &&
                        abs(currentTarget.latitude - origin.latitude) < 1e-6 &&
                        abs(currentTarget.longitude - origin.longitude) < 1e-6
                    val alreadyAligned = bearingAligned && zoomAligned && targetAligned
                    val nextCmd = current.manualMapPendingCommandId + 1
                    current.copy(
                        manualMapCameraTarget = origin,
                        manualMapAlignCameraTarget = origin,
                        manualMapZoom = nextZoom,
                        manualMapAngleDeg = nextH,
                        manualMapDesiredBearingDeg = nextH,
                        manualMapCameraBearingDeg = nextH,
                        manualMapPendingBearingTargetDeg = if (alreadyAligned) null else nextH,
                        manualMapPendingAnimate = !alreadyAligned,
                        manualMapPendingCommandId = nextCmd,
                        isManualCameraSettled = alreadyAligned,
                        manualMapSettledBearingDeg = if (alreadyAligned) nextH else current.manualMapSettledBearingDeg,
                        hasManualAlignmentInteraction = true,
                        manualAlignmentMode = ManualAlignmentMode.EXACT_POINT,
                        manualLandmarkPoint = result.point,
                        isManualLandmarkAlignedToTop = true,
                        manualLandmarkWarning = null,
                        manualMapRejectedKeptPrevious = false,
                        manualLandmarkSearchQuery = current.manualLandmarkSearchQuery.ifBlank { result.name },
                        manualLandmarkSearchResults = emptyList(),
                        isManualLandmarkSearching = false,
                        hasManualLandmarkSearched = false,
                        isManualLandmarkSearchOfflineFallback = false,
                        manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                        isAligned = false,
                    )
                }
            }
        }
    }

    /**
     * Handles a deliberate `±5°` directional nudge button or keyboard arrow on Screen 2 (`Choose`).
     * Accumulates rapid taps against the pending target across `0°/360°`, clears any exact-point
     * marker, records manual interaction, and triggers a brief visual lean-and-return cue.
     */
    fun onManualMapNudge(deltaDeg: Double) {
        if (!deltaDeg.isFinite()) return
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.CHOOSE
            ) {
                return@update current
            }
            hasPickedInitialMode = true
            val baseTarget = current.manualMapPendingBearingTargetDeg ?: current.manualMapAngleDeg
            val nextH = AngleMath.normalizeDegrees(baseTarget + deltaDeg)
            val tilt = deltaDeg.coerceIn(-8.0, 8.0).toFloat()
            current.copy(
                manualMapAngleDeg = nextH,
                manualMapDesiredBearingDeg = nextH,
                manualMapCameraBearingDeg = nextH,
                manualMapPendingBearingTargetDeg = nextH,
                manualMapPendingAnimate = true,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapNudgeTiltDeg = tilt,
                manualMapNudgePulseToken = current.manualMapNudgePulseToken + 1,
                isManualCameraSettled = false,
                hasManualAlignmentInteraction = true,
                manualAlignmentMode = ManualAlignmentMode.MANUAL,
                manualLandmarkPoint = null,
                isManualLandmarkAlignedToTop = false,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualLandmarkSearchQuery = "",
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                isAligned = false,
            )
        }
    }

    /** Flips the Manual Map bearing by `180°` during Screen 2 (`Choose`). */
    fun flipManualMap180() {
        manualLandmarkSearchJob?.cancel()
        manualLandmarkSearchJob = null
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.CHOOSE
            ) {
                return@update current
            }
            hasPickedInitialMode = true
            val baseTarget = current.manualMapPendingBearingTargetDeg ?: current.manualMapAngleDeg
            val nextH = ManualMapReference.flip180(baseTarget)
            current.copy(
                manualMapAngleDeg = nextH,
                manualMapDesiredBearingDeg = nextH,
                manualMapCameraBearingDeg = nextH,
                manualMapPendingBearingTargetDeg = nextH,
                manualMapPendingAnimate = true,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                isManualCameraSettled = false,
                hasManualAlignmentInteraction = true,
                manualAlignmentMode = ManualAlignmentMode.MANUAL,
                manualLandmarkPoint = null,
                isManualLandmarkAlignedToTop = false,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualDidFlip180 = true,
                manualLandmarkSearchQuery = "",
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                isAligned = false,
            )
        }
    }

    /**
     * Handles the primary Next tap on Screen 2 (`Choose`) with strict priority rules:
     * 1. Invalid origin / nonfinite H / non-directional Qibla -> block with recovery message.
     * 2. Unsettled camera / dialog open -> ignore duplicate tap.
     * 3. No intentional interaction yet -> open guidance dialog (pale Next).
     * 4. Valid, settled, interaction recorded -> enter Screen 3 (`Face`).
     */
    fun onManualChooseNextClicked() {
        val now = elapsedMillis()
        if (lastManualNextTimeMs > 0L && (now - lastManualNextTimeMs) in 1L until NAV_DEBOUNCE_MS) return
        lastManualNextTimeMs = now

        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.CHOOSE
            ) {
                return@update current
            }
            if (!current.hasConfirmedManualOrigin || current.manualMapAlignedOrigin?.isValid() != true) {
                return@update current.copy(manualLandmarkWarning = ManualLandmarkWarning.INVALID_ORIGIN)
            }
            if (!current.manualMapAngleDeg.isFinite() ||
                current.effectiveManualBearingResult !is QiblaBearingResult.Bearing
            ) {
                return@update current.copy(manualLandmarkWarning = ManualLandmarkWarning.INVALID_DIRECTION)
            }
            if (!current.isManualCameraSettled || current.isManualChooseGuidanceDialogOpen) {
                return@update current
            }
            if (!current.hasManualAlignmentInteraction) {
                return@update current.copy(isManualChooseGuidanceDialogOpen = true)
            }
            manualLandmarkSearchJob?.cancel()
            manualLandmarkSearchJob = null
            current.copy(
                manualMapAlignCameraTarget = current.manualMapCameraTarget ?: current.manualMapAlignCameraTarget,
                isManualFaceActive = true,
                isManualChooseGuidanceDialogOpen = false,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                isAligned = false,
            )
        }
    }

    /** Dismisses the Choose guidance dialog without changing alignment state. */
    fun dismissManualChooseGuidanceDialog() {
        _uiState.update { current ->
            if (!current.isManualChooseGuidanceDialogOpen) return@update current
            current.copy(isManualChooseGuidanceDialogOpen = false)
        }
    }

    /**
     * Secondary action in the Choose guidance dialog ("Continue anyway"):
     * revalidates origin/bearing/stability, opens Screen 3 (`Face`) using the current settled `H`,
     * and leaves `hasManualAlignmentInteraction` false and `manualLandmarkPoint` null.
     */
    fun continueManualChooseAnyway() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.CHOOSE
            ) {
                return@update current
            }
            if (!current.isManualCameraSettled) return@update current
            if (!current.hasConfirmedManualOrigin || current.manualMapAlignedOrigin?.isValid() != true) {
                return@update current.copy(
                    isManualChooseGuidanceDialogOpen = false,
                    manualLandmarkWarning = ManualLandmarkWarning.INVALID_ORIGIN,
                )
            }
            if (!current.manualMapAngleDeg.isFinite() ||
                current.effectiveManualBearingResult !is QiblaBearingResult.Bearing
            ) {
                return@update current.copy(
                    isManualChooseGuidanceDialogOpen = false,
                    manualLandmarkWarning = ManualLandmarkWarning.INVALID_DIRECTION,
                )
            }
            manualLandmarkSearchJob?.cancel()
            manualLandmarkSearchJob = null
            current.copy(
                manualMapAlignCameraTarget = current.manualMapCameraTarget ?: current.manualMapAlignCameraTarget,
                isManualChooseGuidanceDialogOpen = false,
                isManualFaceActive = true,
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                isAligned = false,
            )
        }
    }

    /** Returns from Screen 3 (`Face`) to Screen 2 (`Choose`) restoring exact camera & selection. */
    fun returnFromManualFaceToChoose() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapScreen != ManualMapScreen.FACE
            ) {
                return@update current
            }
            current.copy(
                isManualFaceActive = false,
                manualMapCameraTarget = current.manualMapAlignCameraTarget ?: current.manualMapAlignedOrigin,
                manualMapCameraBearingDeg = current.manualMapAngleDeg,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                isAligned = false,
            )
        }
    }

    /**
     * Revokes a locked Manual Map result on interruption (tab departure, backgrounding, recreation).
     * Idempotent: returns to Screen 3 (`Face`) if the reference is still usable, else correction.
     */
    fun revokeManualLockOnInterruption() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualMapStage != ManualMapStage.LOCKED
            ) {
                return@update current
            }
            val usable = current.hasConfirmedManualOrigin &&
                current.manualMapAlignedOrigin?.isValid() == true &&
                current.manualMapAngleDeg.isFinite() &&
                current.effectiveManualBearingResult is QiblaBearingResult.Bearing
            if (usable) {
                current.copy(
                    manualMapStage = ManualMapStage.ALIGN,
                    isManualFaceActive = true,
                    manualStep = 1,
                    isManualGuideActive = false,
                    isAligned = false,
                )
            } else {
                clearAlignmentState(current)
            }
        }
    }

    /** Realigns from Screen 4 (`Qibla`) directly to Screen 2 (`Choose`), preserving `O`, `zoom`, `H` and state. */
    fun returnToManualStep1() {
        if (_uiState.value.mode != QiblaMode.MANUAL_MAP) return
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            val restoreTarget = current.manualMapAlignCameraTarget ?: current.manualMapAlignedOrigin
            current.copy(
                manualMapStage = if (current.isManualMapAligning) ManualMapStage.ALIGN else ManualMapStage.EXPLORE,
                isManualFaceActive = false,
                isManualChooseGuidanceDialogOpen = false,
                manualMapCameraTarget = restoreTarget ?: current.manualMapCameraTarget,
                manualMapCameraBearingDeg = if (current.isManualMapAligning) current.manualMapAngleDeg else 0.0,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Completes and exits the Manual Map guide (Done on Screen 4).
     * Clears transient overrides/alignment without touching saved locations.
     */
    fun finishManualGuide() {
        val current = _uiState.value
        if (current.mode != QiblaMode.MANUAL_MAP) return
        if (current.hasMagnetometer && current.isManualMapOpenedFromCompass) {
            selectMethod(QiblaMode.HONEST_COMPASS)
        } else {
            val anchor = current.activeLocationPoint
                ?: current.locationState.gpsFix?.point?.takeIf { it.isValid() }
                ?: DEFAULT_PAN_PIN_CENTER
            val hasAnchor = current.activeLocationPoint != null ||
                current.locationState.gpsFix?.point?.isValid() == true
            hasAppliedManualAreaZoom = hasAnchor
            _uiState.update { state ->
                clearAlignmentState(
                    state.copy(
                        isManualDraftEditing = false,
                        manualDraftLocation = null,
                        manualDraftLabel = null,
                        manualDraftProvenance = null,
                        isManualMapExpanded = false,
                        manualMapExploreCameraTarget = anchor,
                        manualMapCameraTarget = anchor,
                        manualMapZoom = if (hasAnchor) QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM else QiblaMapConfig.MANUAL_MAP_FALLBACK_ZOOM,
                        manualMapCameraMoveToken = state.manualMapCameraMoveToken + 1,
                    ),
                )
            }
        }
    }

    /**
     * Unified Back handler for both header Back and Android system Back inside Manual Map.
     * Returns `true` when consumed internally, `false` when at Screen 1 tab root (delegate to parent).
     */
    fun handleManualGuideBack(): Boolean {
        val now = elapsedMillis()
        if (lastManualBackTimeMs > 0L && (now - lastManualBackTimeMs) in 1L until NAV_DEBOUNCE_MS) return true
        lastManualBackTimeMs = now

        val current = _uiState.value
        if (current.mode != QiblaMode.MANUAL_MAP) return false
        when {
            current.isHelpSheetOpen -> {
                closeHelp()
                return true
            }
            current.isManualChooseGuidanceDialogOpen -> {
                dismissManualChooseGuidanceDialog()
                return true
            }
            current.isManualMapExpanded -> {
                toggleManualMapExpanded()
                return true
            }
            current.isManualDraftEditing -> {
                cancelManualDraftEdit()
                return true
            }
            current.manualMapScreen == ManualMapScreen.QIBLA -> {
                revokeManualLockOnInterruption()
                return true
            }
            current.manualMapScreen == ManualMapScreen.FACE -> {
                returnFromManualFaceToChoose()
                return true
            }
            current.manualMapScreen == ManualMapScreen.CHOOSE -> {
                exitManualAlignToExplore()
                return true
            }
            current.hasMagnetometer && current.isManualMapOpenedFromCompass -> {
                selectMethod(QiblaMode.HONEST_COMPASS)
                return true
            }
            else -> return false
        }
    }

    /**
     * Rotates the manual street map during Screen 2 (`Choose`) from direct finger drag.
     * Manual bearing always wins: cancels pending auto-rotation, clears the exact-point marker,
     * records manual interaction, and never snaps back.
     */
    fun onManualMapDrag(deltaDeg: Double, driveCamera: Boolean = true) {
        if (!deltaDeg.isFinite()) return
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualStep != 1) {
                return@update current
            }
            if (current.isManualMapAligning && current.manualMapScreen != ManualMapScreen.CHOOSE) {
                return@update current
            }
            manualLandmarkSearchJob?.cancel()
            manualLandmarkSearchJob = null
            hasPickedInitialMode = true
            val nextH = AngleMath.normalizeDegrees(current.manualMapAngleDeg + deltaDeg)
            current.copy(
                manualMapAngleDeg = nextH,
                manualMapDesiredBearingDeg = nextH,
                manualMapCameraBearingDeg = nextH,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                hasManualAlignmentInteraction = true,
                manualAlignmentMode = ManualAlignmentMode.MANUAL,
                manualLandmarkPoint = null,
                isManualLandmarkAlignedToTop = false,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualLandmarkSearchQuery = "",
                manualLandmarkSearchResults = emptyList(),
                isManualLandmarkSearching = false,
                hasManualLandmarkSearched = false,
                isManualLandmarkSearchOfflineFallback = false,
                isManualCameraSettled = driveCamera,
                manualMapCameraMoveToken = if (driveCamera && current.isManualMapAligning) {
                    current.manualMapCameraMoveToken + 1
                } else {
                    current.manualMapCameraMoveToken
                },
                isAligned = false,
            )
        }
    }

    /**
     * Locks the aligned map (Screen 3 -> Screen 4) only after valid frozen origin, finite
     * settled bearing, and a directional [QiblaBearingResult.Bearing].
     * Never triggers haptics or automatic success pulses in Manual Map.
     */
    fun confirmManualStep1() {
        val now = elapsedMillis()
        if (lastManualNextTimeMs > 0L && (now - lastManualNextTimeMs) in 1L until NAV_DEBOUNCE_MS) return
        lastManualNextTimeMs = now

        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP) return@update current
            if (current.manualMapStage != ManualMapStage.ALIGN) return@update current
            if (!current.hasConfirmedManualOrigin || current.manualMapAlignedOrigin?.isValid() != true) {
                return@update clearAlignmentState(current).copy(
                    manualLandmarkWarning = ManualLandmarkWarning.INVALID_ORIGIN,
                )
            }
            if (!current.isManualCameraSettled) return@update current
            if (!current.manualMapAngleDeg.isFinite() ||
                current.effectiveManualBearingResult !is QiblaBearingResult.Bearing
            ) {
                return@update current.copy(
                    isManualFaceActive = false,
                    manualLandmarkWarning = ManualLandmarkWarning.INVALID_DIRECTION,
                )
            }
            needsGyroAnchor = false
            hasReceivedGyroHeading = false
            val origin = current.manualMapAlignedOrigin
            val settledH = AngleMath.normalizeDegrees(current.manualMapAngleDeg)
            current.copy(
                manualMapStage = ManualMapStage.LOCKED,
                isManualFaceActive = false,
                isManualChooseGuidanceDialogOpen = false,
                manualMapCameraTarget = origin,
                manualMapCameraBearingDeg = settledH,
                manualMapSettledBearingDeg = settledH,
                manualMapAngleDeg = settledH,
                manualMapPendingBearingTargetDeg = null,
                manualMapPendingAnimate = false,
                manualMapPendingCommandId = current.manualMapPendingCommandId + 1,
                manualMapCameraMoveToken = current.manualMapCameraMoveToken + 1,
                manualLandmarkWarning = null,
                manualMapRejectedKeptPrevious = false,
                manualStep = 2,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Obsolete pure-gyro guide removed from Manual Map in Trial 2B (kept as a safe no-op for API stability).
     */
    fun toggleManualGyroGuide() {
        // Intentionally disabled in Trial 2B: Manual Map uses physical orientation only.
    }

    /** Opens the animated `?` visual tutorial bottom sheet at [initialStepIndex]. */
    fun openHelp(initialStepIndex: Int = 0) {
        _uiState.update {
            it.copy(
                isHelpSheetOpen = true,
                helpInitialStepIndex = initialStepIndex.coerceAtLeast(0),
            )
        }
    }

    /** Closes the animated `?` visual tutorial bottom sheet. */
    fun closeHelp() {
        _uiState.update { it.copy(isHelpSheetOpen = false, helpInitialStepIndex = 0) }
    }

    /**
     * Ingests a fused/AOSP heading reading.
     * Internal so unit tests can drive exact sensor sequences deterministically.
     */
    internal fun onHeadingReading(reading: HeadingReading) {
        if (reading.displayRotation != null && reading.displayRotation != lastDisplayRotation) return
        if (reading.geomagneticLocation != null && reading.geomagneticLocation != sensorLocation) return
        if (!reading.trueNorthHeadingDeg.isFinite()) return
        val now = elapsedMillis()
        expireCompassReadings(now)
        lastCompassHeadingMillis = now
        val normalized = AngleMath.normalizeDegrees(reading.trueNorthHeadingDeg)
        val error = reading.conservativeErrorDeg?.takeIf { it.isFinite() && it in 0.0..180.0 }

        _uiState.update { current ->
            val isBasic = current.mode == QiblaMode.HONEST_COMPASS
            val rawTilted = reading.isTooTilted || (!isBasic &&
                (reading.pitchDeg != 0.0 || reading.rollDeg != 0.0) &&
                TiltGuard.isTooTilted(reading.pitchDeg, reading.rollDeg, current.isTooTilted))
            val effectiveTilted = evaluateTiltWithDwell(
                rawTilted = rawTilted,
                currentlyTilted = current.isTooTilted,
                nowMillis = now,
            )
            val headingLocation = current.compassReferenceLocation.takeIf { reading.isTrueNorthCorrected }
            val headingHealth = when {
                headingLocation == null -> MagneticHealth.UNAVAILABLE
                reading.accuracy == HeadingAccuracy.UNRELIABLE ||
                    (error != null && error >= 45.0) ||
                    (current.compassHeadingHealth == MagneticHealth.JAMMED && error != null && error >= 35.0) ->
                    MagneticHealth.JAMMED
                reading.accuracy == HeadingAccuracy.LOW ||
                    (error != null && error > ALIGN_ENTER_TOLERANCE_DEG) ||
                    (current.compassHeadingHealth == MagneticHealth.CAUTION && error != null && error > 6.0) ->
                    MagneticHealth.CAUTION
                else -> MagneticHealth.CLEAN
            }
            val providerChanged = lastHeadingProvider != reading.provider
            lastHeadingProvider = reading.provider

            if (!isBasic) {
                latestRawHeadingDeg = null
                return@update current.copy(
                    compassHeadingLocation = null,
                    isTooTilted = effectiveTilted,
                    conservativeErrorDeg = error,
                    isAligned = current.isAligned && !effectiveTilted,
                )
            }

            // Hold the rendered heading steady during the brief tilt-enter dwell window so a
            // single noisy tilted frame never twitches the arrow before tilt is confirmed.
            if (isBasic && rawTilted && !effectiveTilted && current.hasCurrentCompassHeading) {
                return@update current
            }

            // While tilted in Basic Compass, freeze the last rendered heading, arrow, and cardinal
            // ring calmly underneath the frosted tilt overlay instead of snapping to 0° or feeding
            // unstable gimbal-locked azimuths.
            if (isBasic && effectiveTilted && current.hasCurrentCompassHeading) {
                latestRawHeadingDeg = null
                internalSmoothedHeadingDeg = null
                val frozen = current.copy(
                    isTooTilted = true,
                    isAligned = false,
                )
                return@update withUpdatedSuggestion(frozen)
            }

            latestRawHeadingDeg = normalized.takeIf { headingLocation != null && !effectiveTilted }
            val smoothedHeading = if (!hasReceivedAutoHeading || internalSmoothedHeadingDeg == null ||
                (isBasic && (!current.hasCurrentCompassHeading ||
                    providerChanged || current.isTooTilted))
            ) {
                hasReceivedAutoHeading = true
                normalized
            } else {
                AngleMath.circularLowPassFilter(
                    currentDeg = internalSmoothedHeadingDeg!!,
                    targetDeg = normalized,
                    alpha = HEADING_SMOOTHING_ALPHA,
                )
            }
            internalSmoothedHeadingDeg = smoothedHeading.takeUnless {
                isBasic && (effectiveTilted || !reading.isTrueNorthCorrected)
            }

            val withMeta = current.copy(
                isTooTilted = effectiveTilted,
                conservativeErrorDeg = error,
                compassHeadingLocation = headingLocation,
                compassHeadingHealth = headingHealth,
                headingDeg = smoothedHeading,
                hasCompassSensorTimedOut = if (lastCompassFieldMillis != null) false else current.hasCompassSensorTimedOut,
            )
            if (isBasic) rearmBasicCompassSuggestion(current, withMeta)
            val evaluated = applyAlignmentHysteresis(
                if (isBasic) withUpdatedSuggestion(withMeta) else withMeta,
                previousAligned = current.isAligned,
            )
            val headingDelta = abs(AngleMath.shortestAngleDelta(current.headingDeg, smoothedHeading))
            val metaChanged = current.isTooTilted != evaluated.isTooTilted ||
                current.conservativeErrorDeg != evaluated.conservativeErrorDeg ||
                current.isAligned != evaluated.isAligned ||
                current.compassHeadingLocation != evaluated.compassHeadingLocation ||
                current.compassHeadingHealth != evaluated.compassHeadingHealth ||
                current.suggestion != evaluated.suggestion
            if (!metaChanged && headingDelta < HEADING_DEADBAND_DEG) {
                return@update current
            }
            evaluated
        }
    }

    private fun evaluateTiltWithDwell(
        rawTilted: Boolean,
        currentlyTilted: Boolean,
        nowMillis: Long,
    ): Boolean {
        val prevSampleTime = lastHeadingSampleElapsedMillis
        lastHeadingSampleElapsedMillis = nowMillis
        if (prevSampleTime != null && nowMillis > prevSampleTime) {
            hasObservedAdvancingClock = true
        }
        if (!rawTilted) {
            tiltEnterStartMillis = null
            return false
        }
        if (currentlyTilted) {
            tiltEnterStartMillis = null
            return true
        }
        if (!hasObservedAdvancingClock) {
            tiltEnterStartMillis = null
            return true
        }
        val start = tiltEnterStartMillis
        if (start == null || nowMillis < start) {
            tiltEnterStartMillis = nowMillis
            return false
        }
        return if (nowMillis - start >= TILT_ENTER_DWELL_MS) {
            tiltEnterStartMillis = null
            true
        } else {
            false
        }
    }

    /**
     * Maintains displayed amber/red dwell while applying current evidence to Basic Compass
     * guidance immediately. Invalid readings cannot renew sensor freshness.
     */
    internal fun onMagneticHealthReport(report: MagneticHealthReport) {
        if (report.geomagneticLocation != null && report.geomagneticLocation != sensorLocation) return
        val now = elapsedMillis()
        expireCompassReadings(now)

        _uiState.update { current ->
            // Ignore dropouts for display dwell, but revoke Basic Compass confirmation immediately.
            if (report.health == MagneticHealth.UNAVAILABLE && current.hasMagnetometer) {
                lastBadCompassFieldMillis = now
                val next = current.copy(
                    compassFieldHealth = when (current.compassFieldHealth) {
                        MagneticHealth.CLEAN -> MagneticHealth.CAUTION
                        else -> current.compassFieldHealth
                    },
                )
                return@update if (next.mode == QiblaMode.HONEST_COMPASS) {
                    withUpdatedSuggestion(next.copy(isAligned = false))
                } else {
                    next
                }
            }

            lastCompassFieldMillis = now
            if (validCompassFieldSamples < INITIAL_HEALTH_CONFIRM_SAMPLES) validCompassFieldSamples++
            if (report.health != MagneticHealth.CLEAN) lastBadCompassFieldMillis = now
            if (report.health == MagneticHealth.JAMMED) lastJammedCompassFieldMillis = now
            val fieldHealth = when {
                report.health == MagneticHealth.UNAVAILABLE -> MagneticHealth.UNAVAILABLE
                lastJammedCompassFieldMillis?.let { now - it < COMPASS_RECHECK_MS } == true ->
                    MagneticHealth.JAMMED
                report.health == MagneticHealth.CAUTION ||
                    lastBadCompassFieldMillis?.let { now - it < COMPASS_RECHECK_MS } == true ->
                    MagneticHealth.CAUTION
                validCompassFieldSamples < INITIAL_HEALTH_CONFIRM_SAMPLES -> MagneticHealth.UNAVAILABLE
                else -> MagneticHealth.CLEAN
            }
            val displayedHealth = smoothDisplayedMagneticHealth(
                currentDisplayed = current.magneticHealth,
                incoming = report.health,
                hasMagnetometer = current.hasMagnetometer,
                nowMillis = now,
            )

            if (dismissedSuggestion == QiblaSuggestion.SWITCH_TO_MANUAL_MAP &&
                (
                    current.mode != QiblaMode.HONEST_COMPASS &&
                        (displayedHealth == MagneticHealth.CLEAN ||
                            displayedHealth == MagneticHealth.UNAVAILABLE ||
                            (current.magneticHealth == MagneticHealth.CAUTION && displayedHealth == MagneticHealth.JAMMED))
                    )
            ) {
                dismissedSuggestion = null
            }

            val updated = current.copy(
                magneticHealth = displayedHealth,
                compassFieldLocation = current.compassReferenceLocation,
                compassFieldHealth = fieldHealth,
                hasCompassSensorTimedOut = if (lastCompassHeadingMillis != null) false else current.hasCompassSensorTimedOut,
                conservativeErrorDeg = if (displayedHealth == MagneticHealth.UNAVAILABLE) {
                    null
                } else {
                    current.conservativeErrorDeg
                },
            )
            if (current.isPanPinOpen) {
                return@update updated
            }
            val recoveredToClean = current.magneticHealth != MagneticHealth.CLEAN &&
                displayedHealth == MagneticHealth.CLEAN
            if (updated.mode == QiblaMode.HONEST_COMPASS) {
                rearmBasicCompassSuggestion(current, updated)
                return@update withUpdatedSuggestion(
                    updated.copy(isAligned = current.isAligned && updated.isLiveHeadingTrustworthy),
                )
            }
            applyAlignmentHysteresis(
                state = withUpdatedSuggestion(updated),
                previousAligned = current.isAligned,
                emitHaptic = recoveredToClean,
            )
        }
    }

    private fun resetHealthDwellState() {
        clearPendingHealthState()
        lastHealthTransitionMillis = null
        hasInitializedDisplayedHealth = false
        initialHealthCandidate = null
        initialHealthSampleCount = 0
    }

    private fun clearPendingHealthState() {
        pendingDirection = 0
        pendingHealthStartMillis = null
        pendingHealthSampleCount = 0
        pendingConservativeTarget = null
    }

    private fun smoothDisplayedMagneticHealth(
        currentDisplayed: MagneticHealth,
        incoming: MagneticHealth,
        hasMagnetometer: Boolean,
        nowMillis: Long,
    ): MagneticHealth {
        if (!hasMagnetometer || incoming == MagneticHealth.UNAVAILABLE) {
            clearPendingHealthState()
            return MagneticHealth.UNAVAILABLE
        }

        // Cold-start confirmation: adopt CLEAN immediately, or confirm non-CLEAN after 3 samples.
        if (!hasInitializedDisplayedHealth) {
            if (incoming == MagneticHealth.CLEAN) {
                hasInitializedDisplayedHealth = true
                initialHealthCandidate = null
                initialHealthSampleCount = 0
                clearPendingHealthState()
                return MagneticHealth.CLEAN
            }
            if (initialHealthSampleCount == 0 || initialHealthCandidate == null) {
                initialHealthCandidate = incoming
                initialHealthSampleCount = 1
            } else {
                initialHealthSampleCount++
                initialHealthCandidate = minSeverityHealth(initialHealthCandidate!!, incoming)
            }
            return if (initialHealthSampleCount >= INITIAL_HEALTH_CONFIRM_SAMPLES) {
                val adopted = initialHealthCandidate!!
                hasInitializedDisplayedHealth = true
                initialHealthCandidate = null
                initialHealthSampleCount = 0
                clearPendingHealthState()
                lastHealthTransitionMillis = nowMillis
                adopted
            } else {
                currentDisplayed
            }
        }

        if (currentDisplayed == MagneticHealth.UNAVAILABLE) {
            clearPendingHealthState()
            lastHealthTransitionMillis = nowMillis
            return incoming
        }

        val currentSeverity = healthSeverity(currentDisplayed)
        val incomingSeverity = healthSeverity(incoming)
        if (incomingSeverity == currentSeverity) {
            clearPendingHealthState()
            return currentDisplayed
        }

        val direction = if (incomingSeverity > currentSeverity) 1 else -1
        val isEscalation = direction > 0
        if (pendingDirection != direction) {
            pendingDirection = direction
            pendingHealthStartMillis = nowMillis
            pendingHealthSampleCount = 1
            pendingConservativeTarget = incoming
        } else {
            pendingHealthSampleCount++
            val prevTarget = pendingConservativeTarget ?: incoming
            pendingConservativeTarget = if (isEscalation) {
                minSeverityHealth(prevTarget, incoming)
            } else {
                maxSeverityHealth(prevTarget, incoming)
            }
        }

        val lastTransition = lastHealthTransitionMillis
        val dwellBlocked = lastTransition != null &&
            (nowMillis - lastTransition) in 1 until HEALTH_MIN_DWELL_COOLDOWN_MS
        if (dwellBlocked) {
            // Do NOT reset pendingHealthStartMillis during dwell so transition fires promptly after dwell ends.
            return currentDisplayed
        }

        val requiredHoldMs = if (isEscalation) HEALTH_ESCALATION_HOLD_MS else HEALTH_RECOVERY_HOLD_MS
        val requiredSamples = if (isEscalation) HEALTH_ESCALATION_SAMPLE_COUNT else HEALTH_RECOVERY_SAMPLE_COUNT
        val elapsedCandidate = nowMillis - (pendingHealthStartMillis ?: nowMillis)
        val holdSatisfied = if (elapsedCandidate > 0L) {
            elapsedCandidate >= requiredHoldMs
        } else {
            pendingHealthSampleCount >= requiredSamples
        }
        return if (holdSatisfied) {
            val target = pendingConservativeTarget ?: incoming
            clearPendingHealthState()
            lastHealthTransitionMillis = nowMillis
            target
        } else {
            currentDisplayed
        }
    }

    private fun minSeverityHealth(a: MagneticHealth, b: MagneticHealth): MagneticHealth =
        if (healthSeverity(a) <= healthSeverity(b)) a else b

    private fun maxSeverityHealth(a: MagneticHealth, b: MagneticHealth): MagneticHealth =
        if (healthSeverity(a) >= healthSeverity(b)) a else b

    private fun healthSeverity(health: MagneticHealth): Int = when (health) {
        MagneticHealth.CLEAN -> 0
        MagneticHealth.CAUTION -> 1
        MagneticHealth.JAMMED -> 2
        MagneticHealth.UNAVAILABLE -> 3
    }

    private fun withUpdatedSuggestion(state: QiblaUiState): QiblaUiState {
        val raw = computeRawSuggestion(state)
        val visible = if (raw != null && raw == dismissedSuggestion) null else raw
        return if (state.suggestion == visible) state else state.copy(suggestion = visible)
    }

    private fun rearmBasicCompassSuggestion(previous: QiblaUiState, next: QiblaUiState) {
        if (dismissedSuggestion == QiblaSuggestion.SWITCH_TO_MANUAL_MAP &&
            (next.basicCompassHealth == MagneticHealth.CLEAN ||
                (previous.basicCompassHealth != MagneticHealth.JAMMED &&
                    next.basicCompassHealth == MagneticHealth.JAMMED))
        ) {
            dismissedSuggestion = null
        }
    }

    private fun computeRawSuggestion(state: QiblaUiState): QiblaSuggestion? {
        if (state.isPanPinOpen || !state.hasSelectedLocation) return null
        if (state.mode == QiblaMode.HONEST_COMPASS &&
            state.hasMapTilesOrInternet &&
            (state.hasCompassSensorTimedOut ||
                (!state.isCompassLocationOnlyCaution &&
                    (state.basicCompassHealth == MagneticHealth.CAUTION ||
                        state.basicCompassHealth == MagneticHealth.JAMMED)))
        ) {
            return QiblaSuggestion.SWITCH_TO_MANUAL_MAP
        }
        if (state.mode == QiblaMode.MANUAL_MAP && !state.hasMapTilesOrInternet) {
            return if (state.hasMagnetometer) {
                QiblaSuggestion.OFFLINE_USE_COMPASS
            } else {
                QiblaSuggestion.OFFLINE_LIMITED_MAP
            }
        }
        return null
    }

    private fun QiblaSuggestion?.isOfflineSuggestion(): Boolean =
        this == QiblaSuggestion.OFFLINE_USE_COMPASS ||
            this == QiblaSuggestion.OFFLINE_LIMITED_MAP

    /**
     * Guide-only pure-gyro azimuth handler disabled in Trial 2B (Manual Map uses physical alignment only).
     */
    internal fun onGameRotationAzimuth(@Suppress("UNUSED_PARAMETER") azimuthDeg: Double) {
        // Intentionally disabled in Trial 2B.
    }

    private fun syncSensorLocation(
        locationState: QiblaLocationState,
        sessionOverride: GeoPoint? = _uiState.value.sessionOriginOverride,
    ) {
        val gpsPoint = locationState.gpsFix?.point?.takeIf { it.isValid() }
        val wmmPoint = gpsPoint
            ?: sessionOverride?.takeIf { it.isValid() }
            ?: locationState.selectedLocation?.takeIf {
                locationState.isLocationManuallyPinned && it.isValid()
            }
        val prev = sensorLocation
        val withinSameBand = prev != null && wmmPoint != null &&
            AngleMath.haversineDistanceKm(prev, wmmPoint) < WMM_UPDATE_DISTANCE_THRESHOLD_KM
        if (wmmPoint == prev || withinSameBand) return
        sensorLocation = wmmPoint
        resetCompassReadings()
        sensorSource.updateLocation(wmmPoint)
    }

    /**
     * One-shot startup mode selection:
     * - `hasMagnetometer`: always starts on **Compass** (`HONEST_COMPASS`).
     * - `!hasMagnetometer`: starts on **Use Map** (`MANUAL_MAP`).
     */
    private fun pickInitialMode(state: QiblaUiState): QiblaMode =
        if (state.hasMagnetometer) QiblaMode.HONEST_COMPASS else QiblaMode.MANUAL_MAP

    private fun restoreValidMode(prevMode: QiblaMode?, state: QiblaUiState): QiblaMode = when (prevMode) {
        QiblaMode.MANUAL_MAP -> QiblaMode.MANUAL_MAP
        QiblaMode.HONEST_COMPASS -> if (state.hasMagnetometer) QiblaMode.HONEST_COMPASS else QiblaMode.MANUAL_MAP
        QiblaMode.PAN_PIN, null -> pickInitialMode(state)
    }

    private fun applyAlignmentHysteresis(
        state: QiblaUiState,
        previousAligned: Boolean,
        emitHaptic: Boolean = true,
    ): QiblaUiState {
        val isPendingInitialNonClean = !hasInitializedDisplayedHealth && initialHealthSampleCount > 0
        val isGuidanceActive = when (state.mode) {
            QiblaMode.MANUAL_MAP -> false // No automatic alignment ticks or haptics in Manual Map
            QiblaMode.HONEST_COMPASS -> state.isLiveHeadingTrustworthy && (previousAligned || !isPendingInitialNonClean)
            QiblaMode.PAN_PIN -> false
        }
        val bearingDeg = (state.bearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

        if (!isGuidanceActive || state.isTooTilted || bearingDeg == null) {
            return state.copy(isAligned = false)
        }

        val tolerance = if (previousAligned) ALIGN_EXIT_TOLERANCE_DEG else ALIGN_ENTER_TOLERANCE_DEG
        val absDelta = abs(AngleMath.shortestAngleDelta(state.activeHeadingDeg, bearingDeg))
        val nowAligned = if (state.mode == QiblaMode.HONEST_COMPASS) {
            val raw = latestRawHeadingDeg ?: return state.copy(isAligned = false)
            val rawDelta = abs(AngleMath.shortestAngleDelta(raw, bearingDeg))
            val uncertainty = (state.conservativeErrorDeg ?: 0.0) + state.compassLocationErrorDeg
            maxOf(absDelta, rawDelta) + uncertainty <= tolerance
        } else {
            absDelta <= tolerance
        }

        if (emitHaptic && !previousAligned && nowAligned) {
            val now = elapsedMillis()
            val cooldownElapsed = lastAlignmentHapticMillis == Long.MIN_VALUE ||
                now < lastAlignmentHapticMillis ||
                (now - lastAlignmentHapticMillis) >= ALIGNMENT_HAPTIC_COOLDOWN_MS
            if (cooldownElapsed) {
                lastAlignmentHapticMillis = now
                _hapticEvents.tryEmit(Unit)
            }
        }
        return state.copy(isAligned = nowAligned)
    }

    companion object {
        const val ALIGN_ENTER_TOLERANCE_DEG: Double = 8.0
        const val ALIGN_EXIT_TOLERANCE_DEG: Double = 12.0
        const val ALIGNMENT_HAPTIC_COOLDOWN_MS: Long = 2_500L
        const val WEAK_INDOOR_GPS_THRESHOLD_METERS: Float = 50f
        const val WMM_UPDATE_DISTANCE_THRESHOLD_KM: Double = 5.0
        const val GPS_LABEL_REUSE_RADIUS_KM: Double = 5.0
        const val GPS_PERSIST_DISTANCE_THRESHOLD_KM: Double = 1.0
        const val HEADING_SMOOTHING_ALPHA: Double = 0.22
        const val HEADING_DEADBAND_DEG: Double = 0.2
        const val TILT_ENTER_DWELL_MS: Long = 280L
        const val RESUME_LOCATION_DEBOUNCE_MS: Long = 1_500L
        const val COMPASS_SENSOR_TIMEOUT_MS: Long = 5_500L
        private const val COMPASS_SAMPLE_TIMEOUT_MS = 1_500L
        private const val COMPASS_FRESHNESS_CHECK_MS = 250L
        private const val COMPASS_RECHECK_MS = 400L
        const val INITIAL_HEALTH_CONFIRM_SAMPLES: Int = 3
        const val SUSTAINED_JAMMED_MS: Long = 1_500L
        const val SUSTAINED_JAMMED_SAMPLE_COUNT: Int = 12
        const val HEALTH_ESCALATION_HOLD_MS: Long = 1_500L
        const val HEALTH_ESCALATION_SAMPLE_COUNT: Int = 12
        const val HEALTH_RECOVERY_HOLD_MS: Long = 2_500L
        const val HEALTH_RECOVERY_SAMPLE_COUNT: Int = 20
        const val HEALTH_MIN_DWELL_COOLDOWN_MS: Long = 2_500L
        const val CONNECTIVITY_OFFLINE_DEBOUNCE_MS: Long = 1_500L
        const val SEARCH_RESULT_ZOOM: Double = 15.5
        const val MANUAL_LANDMARK_SEARCH_MIN_ZOOM: Double = 10.5
        const val FALLBACK_PAN_PIN_ZOOM: Double = 4.5
        const val CAMERA_SETTLE_TOLERANCE_DEG: Double = 1.5
        private const val NAV_DEBOUNCE_MS: Long = 220L
        private const val CAMERA_SNAP_EPSILON_DEG: Double = 0.0002
        private const val LABEL_CLEAR_DISTANCE_DEG: Double = 0.11
        val DEFAULT_PAN_PIN_CENTER: GeoPoint = GeoPoint(latitude = 21.3891, longitude = 39.8579)

        /**
         * Computes a framing zoom level for Step 2 (`Choose`) when the user selects a searched
         * landmark: keeps [currentZoom] if the landmark already fits inside the map viewport,
         * zooms out smoothly if farther, and clamps the zoom-out floor to preserve street context.
         */
        internal fun computeLandmarkFitZoom(
            origin: GeoPoint,
            target: GeoPoint,
            currentZoom: Double,
            availableHalfHeightDp: Double = 100.0,
        ): Double {
            val safeCurrent = currentZoom.takeIf { it.isFinite() }
                ?.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
                ?: QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM
            if (!origin.isValid() || !target.isValid()) return safeCurrent
            val distMeters = ManualMapReference.distanceMeters(origin, target)
            if (!distMeters.isFinite() || distMeters <= 1.0) return safeCurrent
            val cosLat = cos(Math.toRadians(origin.latitude)).coerceAtLeast(0.15)
            val requiredMetersPerDp = distMeters / availableHalfHeightDp
            val fitZoom = ln((156543.03392 * cosLat) / requiredMetersPerDp) / ln(2.0)
            if (!fitZoom.isFinite()) return safeCurrent
            val floor = minOf(safeCurrent, MANUAL_LANDMARK_SEARCH_MIN_ZOOM)
            return minOf(safeCurrent, fitZoom).coerceIn(floor, safeCurrent)
        }
    }
}
