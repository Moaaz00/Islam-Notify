package com.islamnotify.qibla.presentation

import android.os.SystemClock
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.qibla.data.location.QiblaAppLocationSource
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.data.network.QiblaConnectivityObserver
import com.islamnotify.qibla.domain.QiblaModeResolver
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.math.SolarCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.QiblaModeInputs
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.qibla.domain.sensor.GyroTurnTracker
import com.islamnotify.qibla.domain.sensor.HeadingAccuracy
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import com.islamnotify.qibla.domain.sensor.TiltGuard
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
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
 * - Picks the smartest initial mode **ONCE** on launch (never starts on `AUTO_ROTATE_MAP` when
 *   `!hasMagnetometer`).
 * - Once on a mode, **NEVER** forcibly swaps `mode` out from under the user mid-session.
 * - Surfaces calm, dismissible 1-tap suggestions for sustained magnetic interference or offline
 *   map state — while rendering an honest confidence cone directly inside Live Compass.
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

    private val workScope: CoroutineScope = overrideScope ?: viewModelScope
    private val gyroTurnTracker = GyroTurnTracker()

    // One-shot startup pick tracking: once true, NO background event may swap `mode`.
    private var hasPickedInitialMode: Boolean = false
    private var hasPersistedLoadFinished: Boolean = false
    private var hasEverObservedConnectivity: Boolean = false

    private var hasReceivedAutoHeading: Boolean = false
    private var hasReceivedGyroHeading: Boolean = false
    private var lastGameRotationAzimuthDeg: Double? = null
    private var needsGyroAnchor: Boolean = false
    private var hasUserLocationMutation: Boolean = false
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
    private var sensorLocation: GeoPoint? = null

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
    private var lastShadowLocation: GeoPoint? = null

    // Saved snapshot so Cancel / Confirm in Pan/Pin restores prior mode cleanly without hijacking.
    private var savedModeBeforePanPin: QiblaMode? = null
    private var savedManualStepBeforePanPin: Int = 1
    private var savedManualAngleBeforePanPin: Double = 0.0
    private var savedManualGuideBeforePanPin: Boolean = false
    private var pendingLabelOrigin: GeoPoint? = null
    private var searchJob: Job? = null

    private val _uiState = MutableStateFlow(initialUiState())
    val uiState: StateFlow<QiblaUiState> = _uiState.asStateFlow()

    private val _hapticEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits exactly once on each `false -> true` alignment transition in trustworthy live modes. */
    val hapticEvents: SharedFlow<Unit> = _hapticEvents.asSharedFlow()

    init {
        workScope.launch {
            loadPersistedLocation()
            loadAppLocationIfPermitted()
        }
    }

    private fun initialUiState(): QiblaUiState {
        val caps = sensorSource.capabilities()
        val initialMode = if (caps.hasMagnetometer) {
            QiblaMode.AUTO_ROTATE_MAP
        } else {
            QiblaMode.MANUAL_MAP
        }
        return QiblaUiState(
            mode = initialMode,
            hasRealGyroscope = caps.hasRealGyroscope,
            hasMagnetometer = caps.hasMagnetometer,
            isCompassLocationRefreshing = appLocationSource != null,
            debugTelemetry = QiblaDebugTelemetry(
                hasRealGyroscope = caps.hasRealGyroscope,
            ),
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
            val shadow = computeShadowGuidanceFor(point, clockMillis())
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
                val updated = current.copy(
                    locationState = mergedLocation,
                    locationLabel = persisted.label,
                    bearingResult = bearing,
                    shadowGuidance = shadow,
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
            appliedLocationState?.let(::syncSensorLocation)
        } finally {
            hasPersistedLoadFinished = true
            persistedLocationLoaded.complete(Unit)
        }
    }

    /**
     * Collects heading, magnetic health, and optional pure-gyro azimuth streams concurrently.
     * Cancelling the caller coroutine cleanly unregisters all underlying sensor listeners.
     */
    suspend fun collectSensors() = coroutineScope {
        lastGameRotationAzimuthDeg = null
        resetCompassReadings()
        try {
            launch { sensorSource.headingReadings().collect(::onHeadingReading) }
            launch { sensorSource.magneticHealthReports().collect(::onMagneticHealthReport) }
            if (_uiState.value.hasRealGyroscope) {
                launch { sensorSource.gameRotationAzimuthDegrees().collect(::onGameRotationAzimuth) }
            }
            while (currentCoroutineContext().isActive) {
                delay(COMPASS_FRESHNESS_CHECK_MS)
                expireCompassReadings(elapsedMillis())
            }
        } finally {
            resetCompassReadings()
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
        resetHealthDwellState()
        _uiState.update { current ->
            val next = current.copy(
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
        _uiState.update { current ->
            withUpdatedSuggestion(
                current.copy(
                    isCompassLocationRefreshing = true,
                    isAligned = current.isAligned && current.mode != QiblaMode.HONEST_COMPASS,
                ),
            )
        }
        try {
            val appFix = source.getLastKnownFixIfPermitted()
            if (appFix != null) {
                onGpsFix(appFix.fix, appFix.label, appFix.hasFineLocationPermission)
            } else {
                _uiState.update { current ->
                    withUpdatedSuggestion(
                        current.copy(
                            locationState = current.locationState.copy(gpsFix = null),
                            hasFineLocationPermission = false,
                            isAligned = current.isAligned && current.mode != QiblaMode.HONEST_COMPASS,
                            debugTelemetry = current.debugTelemetry.copy(gpsAccuracyMeters = null, hasFineLocation = false),
                        ),
                    )
                }
                syncSensorLocation(_uiState.value.locationState)
            }
        } finally {
            _uiState.update { withUpdatedSuggestion(it.copy(isCompassLocationRefreshing = false)) }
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
     * Refreshes [QiblaUiState.shadowGuidance] periodically while the screen is visible.
     */
    suspend fun refreshShadowGuidancePeriodically(
        intervalMillis: Long = SHADOW_REFRESH_INTERVAL_MS,
    ) {
        val safeIntervalMs = intervalMillis.coerceAtLeast(1_000L)
        while (currentCoroutineContext().isActive) {
            delay(safeIntervalMs)
            refreshShadowGuidance(clockMillis())
        }
    }

    /**
     * Sets the active location (e.g., from a saved location or fixture) and updates
     * the Qibla bearing, shadow guidance, and geomagnetic model expectation.
     */
    fun setLocation(point: GeoPoint, label: String? = null, isManuallyPinned: Boolean = false) {
        if (!point.isValid()) return
        hasUserLocationMutation = true
        resetHealthDwellState()
        val newBearing = QiblaCalculator.calculate(point)
        val newShadow = computeShadowGuidanceFor(point, clockMillis())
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
                shadowGuidance = newShadow,
            )
            val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else current.mode
            val next = candidate.copy(mode = nextMode).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
        finalLocationState?.let(::syncSensorLocation)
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
        val wasPinned = _uiState.value.locationState.isLocationManuallyPinned
        val newBearing = if (!wasPinned) QiblaCalculator.calculate(fix.point) else null
        val newShadow = if (!wasPinned) computeShadowGuidanceFor(fix.point, clockMillis()) else null
        var finalLocationState: QiblaLocationState? = null

        _uiState.update { current ->
            val resolvedHasFine = hasFineLocationPermission ?: current.hasFineLocationPermission
            val updatedLocation = current.locationState.withGpsUpdate(fix)
            finalLocationState = updatedLocation
            val updatedTelemetry = current.debugTelemetry.copy(
                gpsAccuracyMeters = fix.accuracyMeters,
                hasFineLocation = resolvedHasFine,
            )
            if (current.locationState.isLocationManuallyPinned) {
                return@update current.copy(
                    locationState = updatedLocation,
                    hasFineLocationPermission = resolvedHasFine,
                    debugTelemetry = updatedTelemetry,
                )
            }
            val nextBearing = newBearing ?: QiblaCalculator.calculate(fix.point)
            val nextShadow = newShadow ?: computeShadowGuidanceFor(fix.point, clockMillis())
            val candidate = current.copy(
                locationState = updatedLocation,
                locationLabel = label ?: current.locationLabel?.takeIf {
                    current.locationState.selectedLocation?.let { previous ->
                        AngleMath.haversineDistanceKm(previous, fix.point) < 5.0
                    } == true
                },
                bearingResult = nextBearing,
                shadowGuidance = nextShadow,
                hasFineLocationPermission = resolvedHasFine,
                debugTelemetry = updatedTelemetry,
            )
            val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else current.mode
            val next = candidate.copy(mode = nextMode).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
        finalLocationState?.let(::syncSensorLocation)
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
     * Switches cleanly to [targetMode] when allowed by hardware/solar rules.
     * - `AUTO_ROTATE_MAP`: blocked ONLY when `!hasMagnetometer`. ALWAYS selectable while `JAMMED`
     *   (shows the honest confidence cone + calm suggestion banner — zero dead buttons!).
     * - `MANUAL_MAP`: always selectable (enters Step 1).
     * - `SHADOW_MATCH`: selectable whenever `hasSelectedLocation && isSunUsable` (even online!).
     * - `HONEST_COMPASS`: blocked ONLY when `!hasMagnetometer`.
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
            QiblaMode.AUTO_ROTATE_MAP -> current.hasMagnetometer
            QiblaMode.MANUAL_MAP -> true
            QiblaMode.SHADOW_MATCH -> current.hasSelectedLocation && current.isSunUsable
            QiblaMode.HONEST_COMPASS -> current.hasMagnetometer
            QiblaMode.PAN_PIN -> true
        }
        if (!allowed) return

        hasPickedInitialMode = true
        dismissedSuggestion = null
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false

        _uiState.update { state ->
            val needsBasicHeading = targetMode == QiblaMode.HONEST_COMPASS &&
                state.mode != QiblaMode.HONEST_COMPASS
            val nextManualAngle = if (targetMode == QiblaMode.MANUAL_MAP) {
                if (state.mode == QiblaMode.MANUAL_MAP) state.manualMapAngleDeg
                else AngleMath.normalizeDegrees(state.headingDeg)
            } else {
                state.manualMapAngleDeg
            }
            val updated = state.copy(
                mode = targetMode,
                compassHeadingLocation = state.compassHeadingLocation.takeUnless { needsBasicHeading },
                isMethodPickerOpen = false,
                manualStep = 1,
                manualMapAngleDeg = nextManualAngle,
                isManualGuideActive = false,
                isAligned = false,
            ).let(::withUpdatedSuggestion)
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

    // ------------------------------------------------------------------ Stage 5: Pan / Pin mode

    /** Enters North-up **Pan the Map** (Pin Mode) without discarding the current location. */
    fun openPanPin() {
        val current = _uiState.value
        if (current.isPanPinOpen) return
        hasPickedInitialMode = true

        savedModeBeforePanPin = current.mode
        savedManualStepBeforePanPin = current.manualStep
        savedManualAngleBeforePanPin = current.manualMapAngleDeg
        savedManualGuideBeforePanPin = current.isManualGuideActive

        val startingPoint = current.locationState.selectedLocation?.takeIf { it.isValid() }
            ?: current.locationState.gpsFix?.point?.takeIf { it.isValid() }
            ?: DEFAULT_PAN_PIN_CENTER
        val hasKnownAnchor = current.locationState.selectedLocation?.isValid() == true ||
            current.locationState.gpsFix?.point?.isValid() == true
        val startingZoom = if (hasKnownAnchor) QiblaMapConfig.DEFAULT_ZOOM else FALLBACK_PAN_PIN_ZOOM

        pendingLabelOrigin = current.locationLabel?.let { startingPoint }

        _uiState.update { state ->
            state.copy(
                mode = QiblaMode.PAN_PIN,
                isPanPinOpen = true,
                isMethodPickerOpen = false,
                suggestion = null,
                pendingPinLocation = startingPoint,
                pendingPinLabel = state.locationLabel,
                panPinZoom = startingZoom,
                panPinCameraMoveToken = state.panPinCameraMoveToken + 1,
                isPinDragging = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                hasSearched = false,
                isSearchOfflineFallback = false,
                isAligned = false,
            )
        }
    }

    /** Exits Pan/Pin mode and restores the exact prior mode and location without persisting. */
    fun cancelPanPin() {
        searchJob?.cancel()
        searchJob = null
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

    /** Records the latest camera center when panning stops inside Pan/Pin mode. */
    fun onPanPinCameraTargetChanged(point: GeoPoint) {
        if (!point.isValid()) return
        _uiState.update { current ->
            if (!current.isPanPinOpen) return@update current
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

    /** Moves the pending Pan/Pin map camera back over the blue GPS dot without leaving Pan/Pin. */
    fun movePendingPinToGps() {
        val current = _uiState.value
        val gpsPoint = current.locationState.gpsFix?.point?.takeIf { it.isValid() } ?: return
        if (!current.isPanPinOpen) return
        pendingLabelOrigin = null
        _uiState.update { state ->
            state.copy(
                pendingPinLocation = gpsPoint,
                pendingPinLabel = null,
                panPinZoom = QiblaMapConfig.DEFAULT_ZOOM,
                panPinCameraMoveToken = state.panPinCameraMoveToken + 1,
                isPinDragging = false,
            )
        }
    }

    /**
     * Updates the search text field strictly locally — **never** triggers geocoding per keystroke.
     * Call [submitSearch] when the user submits the query.
     */
    fun onSearchQueryChanged(query: String) {
        _uiState.update { current ->
            if (query.isBlank()) {
                current.copy(
                    searchQuery = query,
                    searchResults = emptyList(),
                    hasSearched = false,
                    isSearchOfflineFallback = false,
                )
            } else {
                current.copy(searchQuery = query)
            }
        }
    }

    /** Executes a single search-on-submit request (Android Geocoder with offline city fallback). */
    fun submitSearch() {
        val current = _uiState.value
        val query = current.searchQuery.trim()
        if (!current.isPanPinOpen || query.isEmpty()) return

        searchJob?.cancel()
        _uiState.update {
            it.copy(
                isSearching = true,
                hasSearched = false,
                isSearchOfflineFallback = false,
            )
        }
        searchJob = workScope.launch {
            val results = searchRepository.search(query)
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
     * Centers the Pan/Pin map on the selected [result] and populates the pending label while
     * staying in [QiblaMode.PAN_PIN] so the user can fine-tune the pin to their exact building.
     */
    fun onSearchResultSelected(result: QiblaSearchResult) {
        if (!result.point.isValid()) return
        pendingLabelOrigin = result.point
        _uiState.update { current ->
            if (!current.isPanPinOpen) return@update current
            current.copy(
                pendingPinLocation = result.point,
                pendingPinLabel = result.name,
                searchQuery = result.name,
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
     * Confirms [cameraTarget] (or the current pending pin target) as the user's manually pinned
     * location, persists it to DataStore, recomputes Qibla bearing & geomagnetic field, and returns
     * cleanly to the user's previous mode without hijacking.
     */
    fun confirmPinnedLocation(cameraTarget: GeoPoint? = null) {
        val current = _uiState.value
        if (!current.isPanPinOpen) return
        val target = (cameraTarget ?: current.pendingPinLocation)?.takeIf { it.isValid() } ?: return

        searchJob?.cancel()
        searchJob = null
        hasUserLocationMutation = true

        val resolvedLabel = current.pendingPinLabel?.trim()?.takeIf { it.isNotEmpty() }
        val prevStep = savedManualStepBeforePanPin
        val prevAngle = savedManualAngleBeforePanPin
        val prevGuide = savedManualGuideBeforePanPin
        val prevMode = savedModeBeforePanPin
        savedModeBeforePanPin = null
        pendingLabelOrigin = null

        val bearing = QiblaCalculator.calculate(target)
        val shadow = computeShadowGuidanceFor(target, clockMillis())
        var finalLocationState: QiblaLocationState? = null

        _uiState.update { state ->
            val updatedLocation = state.locationState.withManualPin(target)
            finalLocationState = updatedLocation
            val base = state.copy(
                locationState = updatedLocation,
                locationLabel = resolvedLabel,
                bearingResult = bearing,
                shadowGuidance = shadow,
                isPanPinOpen = false,
                pendingPinLocation = null,
                pendingPinLabel = null,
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
            val withSuggestion = base.copy(mode = nextMode).let(::withUpdatedSuggestion)
            applyAlignmentHysteresis(
                state = withSuggestion,
                previousAligned = false,
                emitHaptic = false,
            )
        }
        finalLocationState?.let(::syncSensorLocation)

        workScope.launch {
            locationRepository.savePinnedLocation(target, resolvedLabel)
        }
    }

    /**
     * Clears any manual pin and snaps back to the latest [QiblaLocationState.gpsFix], persisting
     * the GPS selection and recomputing bearing & geomagnetic field without changing mode.
     */
    fun recenterOnGps() {
        val current = _uiState.value
        val gpsFix = current.locationState.gpsFix ?: return
        if (!gpsFix.point.isValid()) return

        hasUserLocationMutation = true
        val recentered = current.locationState.recenterOnGps()
        syncSensorLocation(recentered)
        val bearing = QiblaCalculator.calculate(gpsFix.point)
        val shadow = computeShadowGuidanceFor(gpsFix.point, clockMillis())

        _uiState.update { state ->
            val updated = state.copy(
                locationState = recentered,
                locationLabel = null,
                bearingResult = bearing,
                shadowGuidance = shadow,
                pendingPinLocation = if (state.isPanPinOpen) gpsFix.point else state.pendingPinLocation,
                pendingPinLabel = if (state.isPanPinOpen) null else state.pendingPinLabel,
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

        workScope.launch {
            locationRepository.saveGpsSelection(gpsFix.point, null)
        }
    }

    // ------------------------------------------------------------------ Stage 6: Connectivity & Shadow

    /**
     * Updates whether map tiles or internet connectivity are available.
     * - During the one-shot initial pick on startup, picks the best starting mode cleanly.
     * - Once the user is on a mode mid-session, **NEVER** hijacks `mode`: simply updates
     *   [QiblaUiState.suggestion] (offering Sun Shadow or Simple Compass when offline in a map
     *   mode, and clearing the offline suggestion silently when connectivity returns).
     */
    fun setHasMapTilesOrInternet(available: Boolean) {
        val now = clockMillis()
        _uiState.update { current ->
            val shadow = computeShadowGuidanceFor(current.locationState.selectedLocation, now)
            if (available && dismissedSuggestion.isOfflineSuggestion()) {
                dismissedSuggestion = null
            }
            val updated = current.copy(
                hasMapTilesOrInternet = available,
                shadowGuidance = shadow,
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
                gyroTurnTracker.reset()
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

    /**
     * Recomputes [QiblaUiState.shadowGuidance] for the current selected location at [utcMillis].
     * Never hijacks the active mode mid-session; updates the offline suggestion target instead.
     */
    fun refreshShadowGuidance(utcMillis: Long = clockMillis()) {
        _uiState.update { current ->
            val shadow = computeShadowGuidanceFor(
                point = current.locationState.selectedLocation,
                utcMillis = utcMillis,
                previousGuidance = current.shadowGuidance,
            )
            val updated = current.copy(shadowGuidance = shadow)
            if (updated.isPanPinOpen) return@update updated
            val next = withUpdatedSuggestion(updated)
            applyAlignmentHysteresis(
                state = next,
                previousAligned = current.isAligned,
                emitHaptic = false,
            )
        }
    }

    // ------------------------------------------------------------------ Stage 4: Manual align

    /** Enters Step 1 of **Align with Map** (no auto-rotation). */
    fun enterManualAlign() {
        selectMethod(QiblaMode.MANUAL_MAP)
    }

    /** Returns to Step 1 from Step 2 while stopping any active pure-gyro guide. */
    fun returnToManualStep1() {
        if (_uiState.value.mode != QiblaMode.MANUAL_MAP) return
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            current.copy(
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Rotates the manual street map during Step 1 only.
     * Strictly ignored in Step 2 (whether locked or gyro-guided) and in auto-rotate mode.
     */
    fun onManualMapDrag(deltaDeg: Double) {
        if (!deltaDeg.isFinite()) return
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualStep != 1) {
                return@update current
            }
            hasPickedInitialMode = true
            current.copy(
                manualMapAngleDeg = AngleMath.normalizeDegrees(current.manualMapAngleDeg + deltaDeg),
                isAligned = false,
            )
        }
    }

    /**
     * Locks the aligned map and advances to Step 2 (**Face the arrow**).
     * Keeps [QiblaUiState.isManualGuideActive] strictly `false` until the user opts in.
     */
    fun confirmManualStep1() {
        if (_uiState.value.mode != QiblaMode.MANUAL_MAP) return
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            current.copy(
                manualStep = 2,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Toggles the optional pure-gyro turn guide in Step 2 of **Align with Map**.
     * Strictly a no-op outside Step 2 or when the device lacks a real gyroscope.
     */
    fun toggleManualGyroGuide() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualStep != 2 ||
                !current.hasRealGyroscope
            ) {
                return@update current
            }
            if (current.isManualGuideActive) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
                current.copy(
                    isManualGuideActive = false,
                    isAligned = false,
                )
            } else {
                val anchorAngle = AngleMath.normalizeDegrees(current.manualMapAngleDeg)
                val lastGyro = lastGameRotationAzimuthDeg
                if (lastGyro != null && lastGyro.isFinite()) {
                    gyroTurnTracker.anchor(lastGyro, anchorAngle)
                    needsGyroAnchor = false
                } else {
                    gyroTurnTracker.reset()
                    needsGyroAnchor = true
                }
                hasReceivedGyroHeading = false
                val next = current.copy(
                    isManualGuideActive = true,
                    headingDeg = anchorAngle,
                )
                applyAlignmentHysteresis(next, previousAligned = current.isAligned)
            }
        }
    }

    /**
     * Debug-only toggle to bypass the honest confidence cone in Live Compass (for testing the
     * green aligned glow indoors). Invisible in release builds.
     */
    fun setDebugBypassCone(enabled: Boolean) {
        _uiState.update { current ->
            val updated = current.copy(debugBypassCone = enabled)
            val withSuggestion = withUpdatedSuggestion(updated)
            applyAlignmentHysteresis(withSuggestion, previousAligned = false, emitHaptic = false)
        }
    }

    /** Opens the animated `?` visual tutorial bottom sheet. */
    fun openHelp() {
        _uiState.update { it.copy(isHelpSheetOpen = true) }
    }

    /** Closes the animated `?` visual tutorial bottom sheet. */
    fun closeHelp() {
        _uiState.update { it.copy(isHelpSheetOpen = false) }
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
            val effectiveTilted = reading.isTooTilted || (!isBasic &&
                (reading.pitchDeg != 0.0 || reading.rollDeg != 0.0) &&
                TiltGuard.isTooTilted(reading.pitchDeg, reading.rollDeg, current.isTooTilted))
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
            val updatedTelemetry = if (current.debugTelemetry.provider != reading.provider) {
                current.debugTelemetry.copy(provider = reading.provider)
            } else {
                current.debugTelemetry
            }

            val hasMagneticHeading = current.mode == QiblaMode.AUTO_ROTATE_MAP || isBasic
            if (!hasMagneticHeading) {
                latestRawHeadingDeg = null
                return@update current.copy(
                    compassHeadingLocation = null,
                    isTooTilted = effectiveTilted,
                    conservativeErrorDeg = error,
                    isAligned = current.isAligned && !effectiveTilted,
                    debugTelemetry = updatedTelemetry,
                )
            }

            latestRawHeadingDeg = normalized.takeIf { headingLocation != null && !effectiveTilted }
            val smoothedHeading = if (!hasReceivedAutoHeading || internalSmoothedHeadingDeg == null ||
                (isBasic && (!current.hasCurrentCompassHeading ||
                    current.debugTelemetry.provider != reading.provider || current.isTooTilted))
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
                debugTelemetry = updatedTelemetry,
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
                current.suggestion != evaluated.suggestion ||
                current.debugTelemetry != evaluated.debugTelemetry
            if (!metaChanged && headingDelta < HEADING_DEADBAND_DEG) {
                return@update current
            }
            evaluated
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
            val updatedTelemetry = current.debugTelemetry.copy(
                measuredMicroTesla = report.measuredMicroTesla,
                expectedMicroTesla = report.expectedMicroTesla,
                inclinationErrorDeg = report.inclinationErrorDeg,
                magneticHealth = report.health,
                healthReasons = report.reasons,
            )

            // Ignore dropouts for display dwell, but revoke Basic Compass confirmation immediately.
            if (report.health == MagneticHealth.UNAVAILABLE && current.hasMagnetometer) {
                lastBadCompassFieldMillis = now
                val next = current.copy(
                    compassFieldHealth = when (current.compassFieldHealth) {
                        MagneticHealth.CLEAN -> MagneticHealth.CAUTION
                        else -> current.compassFieldHealth
                    },
                    debugTelemetry = updatedTelemetry,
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
                conservativeErrorDeg = if (displayedHealth == MagneticHealth.UNAVAILABLE) {
                    null
                } else {
                    current.conservativeErrorDeg
                },
                debugTelemetry = updatedTelemetry,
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
        val health = if (state.mode == QiblaMode.HONEST_COMPASS) state.basicCompassHealth else state.magneticHealth
        if (((state.mode == QiblaMode.HONEST_COMPASS && state.hasMapTilesOrInternet) ||
                (state.mode == QiblaMode.AUTO_ROTATE_MAP && !state.debugBypassCone)) &&
            (health == MagneticHealth.CAUTION || health == MagneticHealth.JAMMED)
        ) {
            return QiblaSuggestion.SWITCH_TO_MANUAL_MAP
        }
        if ((state.mode == QiblaMode.AUTO_ROTATE_MAP || state.mode == QiblaMode.MANUAL_MAP) &&
            !state.hasMapTilesOrInternet
        ) {
            return when {
                state.isSunUsable -> QiblaSuggestion.OFFLINE_USE_SHADOW
                state.hasMagnetometer -> QiblaSuggestion.OFFLINE_USE_COMPASS
                else -> QiblaSuggestion.OFFLINE_LIMITED_MAP
            }
        }
        return null
    }

    private fun QiblaSuggestion?.isOfflineSuggestion(): Boolean =
        this == QiblaSuggestion.OFFLINE_USE_SHADOW ||
            this == QiblaSuggestion.OFFLINE_USE_COMPASS ||
            this == QiblaSuggestion.OFFLINE_LIMITED_MAP

    /**
     * Ingests a magnetometer-free game-rotation-vector azimuth for the opt-in pure-gyro guide.
     */
    internal fun onGameRotationAzimuth(azimuthDeg: Double) {
        if (!azimuthDeg.isFinite()) return
        val normalized = AngleMath.normalizeDegrees(azimuthDeg)
        lastGameRotationAzimuthDeg = normalized

        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualStep != 2 ||
                !current.isManualGuideActive ||
                !current.hasRealGyroscope
            ) {
                return@update current
            }

            if (needsGyroAnchor || !gyroTurnTracker.isAnchored) {
                gyroTurnTracker.anchor(normalized, current.manualMapAngleDeg)
                needsGyroAnchor = false
            }

            val tracked = gyroTurnTracker.currentHeadingDeg(normalized) ?: return@update current
            val smoothed = if (!hasReceivedGyroHeading) {
                hasReceivedGyroHeading = true
                tracked
            } else {
                AngleMath.circularLowPassFilter(
                    currentDeg = current.headingDeg,
                    targetDeg = tracked,
                    alpha = HEADING_SMOOTHING_ALPHA,
                )
            }

            val next = current.copy(headingDeg = smoothed)
            applyAlignmentHysteresis(next, previousAligned = current.isAligned)
        }
    }

    private fun syncSensorLocation(locationState: QiblaLocationState) {
        val gpsPoint = locationState.gpsFix?.point?.takeIf { it.isValid() }
        val wmmPoint = gpsPoint ?: locationState.selectedLocation?.takeIf {
            locationState.isLocationManuallyPinned && it.isValid()
        }
        if (wmmPoint == sensorLocation) return
        sensorLocation = wmmPoint
        resetCompassReadings()
        sensorSource.updateLocation(wmmPoint)
    }

    private fun computeShadowGuidanceFor(
        point: GeoPoint?,
        utcMillis: Long,
        previousGuidance: ShadowGuidance? = null,
    ): ShadowGuidance? {
        val validPoint = point?.takeIf { it.isValid() } ?: return null
        val raw = SolarCalculator.computeShadowGuidance(validPoint, utcMillis)
        val prev = previousGuidance
        val sameLocation = lastShadowLocation?.let { prevPoint ->
            abs(prevPoint.latitude - validPoint.latitude) <= SHADOW_HYSTERESIS_LOCATION_DEG &&
                abs(prevPoint.longitude - validPoint.longitude) <= SHADOW_HYSTERESIS_LOCATION_DEG
        } ?: false
        lastShadowLocation = validPoint
        if (prev == null || !sameLocation) return raw

        val elevation = SolarCalculator.computeSolarPosition(validPoint, utcMillis).elevationDegrees
        return when {
            prev is ShadowGuidance.SunBelowHorizon &&
                raw is ShadowGuidance.Usable &&
                elevation < SHADOW_HORIZON_ENTER_DEG -> prev
            prev is ShadowGuidance.Usable &&
                raw is ShadowGuidance.SunTooHighOverhead &&
                elevation <= SolarCalculator.MAX_USABLE_ELEVATION_DEGREES + SHADOW_OVERHEAD_HYSTERESIS_DEG ->
                prev.copy(sunElevationDegrees = elevation)
            prev is ShadowGuidance.SunTooHighOverhead &&
                raw is ShadowGuidance.Usable &&
                elevation > SolarCalculator.MAX_USABLE_ELEVATION_DEGREES - SHADOW_OVERHEAD_HYSTERESIS_DEG ->
                ShadowGuidance.SunTooHighOverhead(elevationDegrees = elevation)
            else -> raw
        }
    }

    /**
     * One-shot startup mode selection used ONLY before the user's session mode is locked.
     * - `!hasMagnetometer`: `SHADOW_MATCH` (offline + sunny) else `MANUAL_MAP` (never `AUTO_ROTATE_MAP`!).
     * - `hasMagnetometer`: `AUTO_ROTATE_MAP` (online, even if interference is present — with honest
     *   cone + suggestion!), `SHADOW_MATCH` (offline + sunny), or `HONEST_COMPASS` (offline + night).
     */
    private fun pickInitialMode(state: QiblaUiState): QiblaMode {
        val effectiveSunUsable = state.hasSelectedLocation && state.isSunUsable
        return QiblaModeResolver.resolveMode(
            QiblaModeInputs(
                hasMagnetometer = state.hasMagnetometer,
                magneticHealth = state.magneticHealth,
                hasMapTilesOrInternet = state.hasMapTilesOrInternet,
                hasLocationForMap = true,
                isLocationManuallyPinned = state.locationState.isLocationManuallyPinned,
                isSunUsable = effectiveSunUsable,
                isUserManualOverride = false,
                isPanPinOpen = false,
                allowAutoRotateOnCaution = true,
                forceAutoRotate = state.hasMagnetometer,
            ),
        )
    }

    private fun restoreValidMode(prevMode: QiblaMode?, state: QiblaUiState): QiblaMode = when (prevMode) {
        QiblaMode.AUTO_ROTATE_MAP -> if (state.hasMagnetometer) QiblaMode.AUTO_ROTATE_MAP else QiblaMode.MANUAL_MAP
        QiblaMode.MANUAL_MAP -> QiblaMode.MANUAL_MAP
        QiblaMode.SHADOW_MATCH -> QiblaMode.SHADOW_MATCH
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
            QiblaMode.AUTO_ROTATE_MAP -> state.isLiveHeadingTrustworthy && (previousAligned || !isPendingInitialNonClean)
            QiblaMode.MANUAL_MAP -> state.manualStep == 2 && state.isManualGuideActive
            QiblaMode.HONEST_COMPASS -> state.isLiveHeadingTrustworthy && (previousAligned || !isPendingInitialNonClean)
            QiblaMode.SHADOW_MATCH, QiblaMode.PAN_PIN -> false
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
            _hapticEvents.tryEmit(Unit)
        }
        return state.copy(isAligned = nowAligned)
    }

    companion object {
        const val ALIGN_ENTER_TOLERANCE_DEG: Double = 8.0
        const val ALIGN_EXIT_TOLERANCE_DEG: Double = 12.0
        const val HEADING_SMOOTHING_ALPHA: Double = 0.22
        const val HEADING_DEADBAND_DEG: Double = 0.2
        private const val COMPASS_SAMPLE_TIMEOUT_MS = 1_500L
        private const val COMPASS_FRESHNESS_CHECK_MS = 250L
        private const val COMPASS_RECHECK_MS = 400L
        const val SHADOW_REFRESH_INTERVAL_MS: Long = 60_000L
        const val INITIAL_HEALTH_CONFIRM_SAMPLES: Int = 3
        const val SUSTAINED_JAMMED_MS: Long = 1_500L
        const val SUSTAINED_JAMMED_SAMPLE_COUNT: Int = 12
        const val HEALTH_ESCALATION_HOLD_MS: Long = 1_500L
        const val HEALTH_ESCALATION_SAMPLE_COUNT: Int = 12
        const val HEALTH_RECOVERY_HOLD_MS: Long = 2_500L
        const val HEALTH_RECOVERY_SAMPLE_COUNT: Int = 20
        const val HEALTH_MIN_DWELL_COOLDOWN_MS: Long = 2_500L
        const val CONNECTIVITY_OFFLINE_DEBOUNCE_MS: Long = 1_500L
        const val SHADOW_HORIZON_ENTER_DEG: Double = 0.5
        const val SHADOW_OVERHEAD_HYSTERESIS_DEG: Double = 0.5
        private const val SHADOW_HYSTERESIS_LOCATION_DEG: Double = 0.1
        const val SEARCH_RESULT_ZOOM: Double = 15.5
        const val FALLBACK_PAN_PIN_ZOOM: Double = 4.5
        private const val LABEL_CLEAR_DISTANCE_DEG: Double = 0.01
        val DEFAULT_PAN_PIN_CENTER: GeoPoint = GeoPoint(latitude = 21.3891, longitude = 39.8579)
    }
}
