package com.islamnotify.qibla.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.qibla.data.location.QiblaAppLocationSource
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.MapLayerStyle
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
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.QiblaModeInputs
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.qibla.domain.sensor.GyroTurnTracker
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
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

/**
 * ViewModel for the unified Qibla screen shell (Stages 4–5):
 * - Loads persisted `selectedLocation` + `locationLabel` + `isLocationManuallyPinned` on init.
 * - Lifecycle-safe sensor collection via [collectSensors] (call inside `repeatOnLifecycle(STARTED)`).
 * - Circular low-pass smoothing preventing wrap-around snaps across `0°/360°`.
 * - Alignment hysteresis (enter `<= 8°`, exit `> 12°`) with single haptic pulse on `false -> true`.
 * - Honest 2-step **Align manually** state machine with strictly opt-in pure-gyro turn guide.
 * - **Pan the Map** (Pin Mode) with search-on-submit geocoder + offline city fallback & persistence.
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
    )

    private val workScope: CoroutineScope = overrideScope ?: viewModelScope
    private val gyroTurnTracker = GyroTurnTracker()

    private var isUserManualOverride: Boolean = false
    private var isUserCompassOverride: Boolean = false
    private var hasReceivedAutoHeading: Boolean = false
    private var hasReceivedGyroHeading: Boolean = false
    private var lastGameRotationAzimuthDeg: Double? = null
    private var needsGyroAnchor: Boolean = false
    private var hasUserLocationMutation: Boolean = false
    private val persistedLocationLoaded = CompletableDeferred<Unit>()
    private var internalSmoothedHeadingDeg: Double? = null

    // Saved snapshot so Cancel in Pan/Pin restores prior mode cleanly without side effects.
    private var savedModeBeforePanPin: QiblaMode? = null
    private var savedManualStepBeforePanPin: Int = 1
    private var savedManualAngleBeforePanPin: Double = 0.0
    private var savedManualGuideBeforePanPin: Boolean = false
    private var savedUserManualOverrideBeforePanPin: Boolean = false
    private var pendingLabelOrigin: GeoPoint? = null
    private var searchJob: Job? = null

    private val _uiState = MutableStateFlow(initialUiState())
    val uiState: StateFlow<QiblaUiState> = _uiState.asStateFlow()

    private val _hapticEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits exactly once on each `false -> true` alignment transition in live-guided modes. */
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
        )
    }

    private suspend fun loadPersistedLocation() {
        try {
            val persisted = locationRepository.persistedLocation.firstOrNull() ?: return
            val point = persisted.state.selectedLocation?.takeIf { it.isValid() } ?: return
            if (hasUserLocationMutation) return

            // If an unpinned GPS fix already arrived before DataStore finished loading, prefer the
            // fresh GPS fix; if the persisted location was manually pinned, keep the pin intact.
            val currentState = _uiState.value
            val shouldApply = persisted.state.isLocationManuallyPinned || !currentState.hasSelectedLocation
            if (!shouldApply) return

            val bearing = QiblaCalculator.calculate(point)
            val shadow = computeShadowGuidanceFor(point, clockMillis())
            var appliedLocationState: com.islamnotify.qibla.domain.model.QiblaLocationState? = null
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
                val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else resolveModeFor(updated)
                applyAlignmentHysteresis(
                    state = updated.copy(mode = nextMode),
                    previousAligned = false,
                    emitHaptic = false,
                )
            }
            appliedLocationState?.let(::syncSensorLocation)
        } finally {
            persistedLocationLoaded.complete(Unit)
        }
    }

    /**
     * Collects heading, magnetic health, and optional pure-gyro azimuth streams concurrently.
     * Cancelling the caller coroutine cleanly unregisters all underlying sensor listeners.
     */
    suspend fun collectSensors() = coroutineScope {
        lastGameRotationAzimuthDeg = null
        launch { sensorSource.headingReadings().collect(::onHeadingReading) }
        launch { sensorSource.magneticHealthReports().collect(::onMagneticHealthReport) }
        if (_uiState.value.hasRealGyroscope) {
            launch { sensorSource.gameRotationAzimuthDegrees().collect(::onGameRotationAzimuth) }
        }
    }

    /**
     * Collects validated network availability and updates [setHasMapTilesOrInternet].
     * Cancelling the caller coroutine cleanly unregisters the underlying `NetworkCallback`.
     */
    suspend fun collectConnectivity() {
        val observer = connectivityObserver ?: return
        observer.observeIsOnline().collect { isOnline ->
            setHasMapTilesOrInternet(isOnline)
        }
    }

    /**
     * Pulls the latest/last-known GPS fix from the app's existing location stack when permission
     * is already granted. Never prompts for permission and never overwrites a manual pin.
     */
    suspend fun loadAppLocationIfPermitted() {
        persistedLocationLoaded.await()
        val source = appLocationSource ?: return
        val appFix = source.getLastKnownFixIfPermitted() ?: return
        onGpsFix(fix = appFix.fix, label = appFix.label)
    }

    /** Updates the current display rotation (`Surface.ROTATION_*`) on the sensor engine. */
    fun updateDisplayRotation(surfaceRotation: Int) {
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
     * the Qibla bearing and geomagnetic model expectation.
     */
    fun setLocation(point: GeoPoint, label: String? = null, isManuallyPinned: Boolean = false) {
        if (!point.isValid()) return
        hasUserLocationMutation = true
        val newBearing = QiblaCalculator.calculate(point)
        val newShadow = computeShadowGuidanceFor(point, clockMillis())
        var finalLocationState: com.islamnotify.qibla.domain.model.QiblaLocationState? = null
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
            val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else resolveModeFor(candidate)
            val next = candidate.copy(mode = nextMode)
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
        finalLocationState?.let(::syncSensorLocation)
    }

    /**
     * Applies an incoming GPS reading. Always records [LocationFix] (so Pan/Pin can display the
     * drifted blue dot + accuracy halo) and updates the physical WMM / FOP availability flags,
     * while never overwriting a manually pinned Qibla bearing or selected location.
     */
    fun onGpsFix(fix: LocationFix, label: String? = null) {
        if (!fix.point.isValid()) return
        val wasPinned = _uiState.value.locationState.isLocationManuallyPinned
        val newBearing = if (!wasPinned) QiblaCalculator.calculate(fix.point) else null
        val newShadow = if (!wasPinned) computeShadowGuidanceFor(fix.point, clockMillis()) else null
        var finalLocationState: com.islamnotify.qibla.domain.model.QiblaLocationState? = null

        _uiState.update { current ->
            val updatedLocation = current.locationState.withGpsUpdate(fix)
            finalLocationState = updatedLocation
            if (current.locationState.isLocationManuallyPinned) {
                return@update current.copy(locationState = updatedLocation)
            }
            val nextBearing = newBearing ?: QiblaCalculator.calculate(fix.point)
            val nextShadow = newShadow ?: computeShadowGuidanceFor(fix.point, clockMillis())
            val candidate = current.copy(
                locationState = updatedLocation,
                locationLabel = label ?: current.locationLabel,
                bearingResult = nextBearing,
                shadowGuidance = nextShadow,
            )
            val nextMode = if (current.isPanPinOpen) QiblaMode.PAN_PIN else resolveModeFor(candidate)
            val next = candidate.copy(mode = nextMode)
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
        finalLocationState?.let(::syncSensorLocation)
    }

    // ------------------------------------------------------------------ Stage 5: Pan / Pin mode

    /** Enters North-up **Pan the Map** (Pin Mode) without discarding the current location. */
    fun openPanPin() {
        val current = _uiState.value
        if (current.isPanPinOpen) return

        savedModeBeforePanPin = current.mode
        savedManualStepBeforePanPin = current.manualStep
        savedManualAngleBeforePanPin = current.manualMapAngleDeg
        savedManualGuideBeforePanPin = current.isManualGuideActive
        savedUserManualOverrideBeforePanPin = isUserManualOverride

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
        isUserManualOverride = savedUserManualOverrideBeforePanPin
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
            val restoredMode = when {
                base.hasMapTilesOrInternet && prevMode == QiblaMode.MANUAL_MAP -> QiblaMode.MANUAL_MAP
                base.hasMapTilesOrInternet &&
                    prevMode == QiblaMode.AUTO_ROTATE_MAP &&
                    base.hasMagnetometer &&
                    base.magneticHealth == MagneticHealth.CLEAN -> QiblaMode.AUTO_ROTATE_MAP
                else -> resolveModeFor(base)
            }
            applyAlignmentHysteresis(
                state = base.copy(mode = restoredMode),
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
     * location, persists it to DataStore, recomputes Qibla bearing & geomagnetic field, and exits
     * Pan/Pin back to the circular Map-Compass view.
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
        isUserManualOverride = savedUserManualOverrideBeforePanPin
        savedModeBeforePanPin = null
        pendingLabelOrigin = null

        val bearing = QiblaCalculator.calculate(target)
        val shadow = computeShadowGuidanceFor(target, clockMillis())
        var finalLocationState: com.islamnotify.qibla.domain.model.QiblaLocationState? = null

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
            val nextMode = when {
                base.hasMapTilesOrInternet && prevMode == QiblaMode.MANUAL_MAP && isUserManualOverride ->
                    QiblaMode.MANUAL_MAP
                else -> resolveModeFor(base)
            }
            applyAlignmentHysteresis(
                state = base.copy(mode = nextMode),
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
     * the GPS selection (so reopening offline never restores the old pinned city) and recomputing
     * bearing & geomagnetic field.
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
            val nextMode = if (state.isPanPinOpen) QiblaMode.PAN_PIN else resolveModeFor(updated)
            applyAlignmentHysteresis(
                state = updated.copy(mode = nextMode),
                previousAligned = false,
                emitHaptic = false,
            )
        }

        workScope.launch {
            locationRepository.saveGpsSelection(gpsFix.point, null)
        }
    }

    // ------------------------------------------------------------------ Stage 6: Offline fallbacks

    /**
     * Updates whether map tiles or internet connectivity are available.
     *
     * Stage 7 wires Android `ConnectivityManager` into this entry point. When offline (`false`),
     * [QiblaModeResolver] selects [QiblaMode.SHADOW_MATCH] if sunlight is usable, otherwise
     * [QiblaMode.HONEST_COMPASS].
     */
    fun setHasMapTilesOrInternet(available: Boolean) {
        if (available) {
            isUserCompassOverride = false
        }
        val now = clockMillis()
        _uiState.update { current ->
            val shadow = computeShadowGuidanceFor(current.locationState.selectedLocation, now)
            val nextLayer = if (!available) {
                MapLayerStyle.STREET_VECTOR
            } else {
                current.mapLayerStyle
            }
            val updated = current.copy(
                hasMapTilesOrInternet = available,
                mapLayerStyle = nextLayer,
                shadowGuidance = shadow,
            )
            if (updated.isPanPinOpen) return@update updated
            val nextMode = resolveModeFor(updated)
            if (nextMode != current.mode) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
            }
            val next = updated.copy(
                mode = nextMode,
                manualStep = if (nextMode == QiblaMode.MANUAL_MAP) updated.manualStep else 1,
                isManualGuideActive = if (nextMode == QiblaMode.MANUAL_MAP) updated.isManualGuideActive else false,
            )
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
    }

    /**
     * Recomputes [QiblaUiState.shadowGuidance] for the current selected location at [utcMillis].
     * Never produces a usable shadow when coordinates are missing.
     */
    fun refreshShadowGuidance(utcMillis: Long = clockMillis()) {
        _uiState.update { current ->
            val shadow = computeShadowGuidanceFor(current.locationState.selectedLocation, utcMillis)
            val updated = current.copy(shadowGuidance = shadow)
            if (updated.isPanPinOpen) return@update updated
            val nextMode = resolveModeFor(updated)
            val next = updated.copy(mode = nextMode)
            applyAlignmentHysteresis(
                state = next,
                previousAligned = if (nextMode == current.mode) current.isAligned else false,
                emitHaptic = false,
            )
        }
    }

    /** Lets the user switch voluntarily from [QiblaMode.SHADOW_MATCH] to [QiblaMode.HONEST_COMPASS] (e.g., indoors/shade). */
    fun useHonestCompassOffline() {
        val current = _uiState.value
        if (current.hasMapTilesOrInternet || current.isPanPinOpen) return
        isUserCompassOverride = true
        _uiState.update { state ->
            val next = state.copy(mode = QiblaMode.HONEST_COMPASS)
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
    }

    /** Clears voluntary compass override and returns to [QiblaMode.SHADOW_MATCH] when sunlight is usable. */
    fun useShadowMatchOffline() {
        val current = _uiState.value
        if (current.hasMapTilesOrInternet || current.isPanPinOpen) return
        isUserCompassOverride = false
        refreshShadowGuidance(clockMillis())
    }

    // ------------------------------------------------------------------ Stage 4: Manual align

    /** Enters Step 1 of the honest **Align manually** flow (no auto-rotation). */
    fun enterManualAlign() {
        isUserManualOverride = true
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            val startingAngle = if (current.mode == QiblaMode.MANUAL_MAP) {
                current.manualMapAngleDeg
            } else {
                current.headingDeg
            }
            current.copy(
                mode = QiblaMode.MANUAL_MAP,
                manualStep = 1,
                manualMapAngleDeg = AngleMath.normalizeDegrees(startingAngle),
                isManualGuideActive = false,
                isAligned = false,
            )
        }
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
            isUserManualOverride = true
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
        isUserManualOverride = true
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
     * Toggles the optional pure-gyro turn guide in Step 2 of **Align manually**.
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
            isUserManualOverride = true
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

    /** Exits manual override and lets [QiblaModeResolver] select the best available mode. */
    fun onBackToAutoRotate() {
        isUserManualOverride = false
        isUserCompassOverride = false
        _uiState.update { current ->
            val nextMode = resolveModeFor(current)
            if (nextMode == QiblaMode.MANUAL_MAP && current.mode == QiblaMode.MANUAL_MAP) {
                // Keep the user's manual step/alignment intact when magnetic health is still degraded.
                return@update current
            }
            gyroTurnTracker.reset()
            needsGyroAnchor = false
            hasReceivedGyroHeading = false
            val next = current.copy(
                mode = nextMode,
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
            applyAlignmentHysteresis(next, previousAligned = false)
        }
    }

    /** Toggles between OpenFreeMap vector street tiles and online-only Esri satellite imagery. */
    fun toggleSatelliteLayer() {
        _uiState.update { current ->
            if (!current.hasMapTilesOrInternet &&
                current.mapLayerStyle == MapLayerStyle.STREET_VECTOR
            ) {
                return@update current
            }
            val nextLayer = when (current.mapLayerStyle) {
                MapLayerStyle.STREET_VECTOR -> MapLayerStyle.SATELLITE_ONLINE_ONLY
                MapLayerStyle.SATELLITE_ONLINE_ONLY -> MapLayerStyle.STREET_VECTOR
            }
            current.copy(mapLayerStyle = nextLayer)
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
        if (!reading.trueNorthHeadingDeg.isFinite()) return
        val normalized = AngleMath.normalizeDegrees(reading.trueNorthHeadingDeg)

        _uiState.update { current ->
            val isLiveHeadingMode = current.mode == QiblaMode.AUTO_ROTATE_MAP ||
                (current.mode == QiblaMode.HONEST_COMPASS &&
                    current.hasMagnetometer &&
                    current.magneticHealth != MagneticHealth.UNAVAILABLE)
            if (!isLiveHeadingMode) {
                val clearedAligned = if (reading.isTooTilted) false else current.isAligned
                if (current.isTooTilted == reading.isTooTilted &&
                    current.conservativeErrorDeg == reading.conservativeErrorDeg &&
                    current.isAligned == clearedAligned
                ) {
                    return@update current
                }
                return@update current.copy(
                    isTooTilted = reading.isTooTilted,
                    conservativeErrorDeg = reading.conservativeErrorDeg,
                    isAligned = clearedAligned,
                )
            }

            val smoothedHeading = if (!hasReceivedAutoHeading || internalSmoothedHeadingDeg == null) {
                hasReceivedAutoHeading = true
                normalized
            } else {
                AngleMath.circularLowPassFilter(
                    currentDeg = internalSmoothedHeadingDeg!!,
                    targetDeg = normalized,
                    alpha = HEADING_SMOOTHING_ALPHA,
                )
            }
            internalSmoothedHeadingDeg = smoothedHeading

            val withMeta = current.copy(
                isTooTilted = reading.isTooTilted,
                conservativeErrorDeg = reading.conservativeErrorDeg,
                headingDeg = smoothedHeading,
            )
            val evaluated = applyAlignmentHysteresis(withMeta, previousAligned = current.isAligned)
            val headingDelta = abs(AngleMath.shortestAngleDelta(current.headingDeg, smoothedHeading))
            val metaChanged = current.isTooTilted != evaluated.isTooTilted ||
                current.conservativeErrorDeg != evaluated.conservativeErrorDeg ||
                current.isAligned != evaluated.isAligned
            if (!metaChanged && headingDelta < HEADING_DEADBAND_DEG) {
                return@update current
            }
            evaluated
        }
    }

    /**
     * Ingests a magnetometer health report and drops gracefully to **Align manually** (online)
     * or keeps **Honest Compass** honest (offline) if the magnetic field is degraded/unavailable.
     *
     * Never overwrites hardware [QiblaUiState.hasMagnetometer] capability from a transient report.
     */
    internal fun onMagneticHealthReport(report: MagneticHealthReport) {
        _uiState.update { current ->
            val updated = current.copy(
                magneticHealth = report.health,
                conservativeErrorDeg = if (report.health == MagneticHealth.UNAVAILABLE) {
                    null
                } else {
                    current.conservativeErrorDeg
                },
            )
            if (current.isPanPinOpen) {
                return@update updated
            }
            val resolvedMode = resolveModeFor(updated)
            if (resolvedMode != current.mode && resolvedMode == QiblaMode.MANUAL_MAP) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
                updated.copy(
                    mode = resolvedMode,
                    manualStep = 1,
                    manualMapAngleDeg = AngleMath.normalizeDegrees(current.headingDeg),
                    isManualGuideActive = false,
                    isAligned = false,
                )
            } else if (resolvedMode != current.mode && resolvedMode == QiblaMode.AUTO_ROTATE_MAP) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
                val next = updated.copy(
                    mode = resolvedMode,
                    manualStep = 1,
                    isManualGuideActive = false,
                    isAligned = false,
                )
                applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
            } else {
                applyAlignmentHysteresis(
                    state = updated.copy(mode = resolvedMode),
                    previousAligned = if (resolvedMode == current.mode) current.isAligned else false,
                    emitHaptic = false,
                )
            }
        }
    }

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

    /**
     * Keeps physical WMM expectation & FOP True North flag aligned with the device's actual
     * physical location (`gpsFix` when present), never confusing a remote manual pin for GPS.
     */
    private fun syncSensorLocation(locationState: com.islamnotify.qibla.domain.model.QiblaLocationState) {
        val gpsPoint = locationState.gpsFix?.point?.takeIf { it.isValid() }
        val wmmPoint = gpsPoint ?: locationState.selectedLocation?.takeIf { it.isValid() }
        sensorSource.updateLocation(wmmPoint)
        sensorSource.setFopLocationAvailable(gpsPoint != null)
    }

    private fun computeShadowGuidanceFor(point: GeoPoint?, utcMillis: Long): ShadowGuidance? {
        val validPoint = point?.takeIf { it.isValid() } ?: return null
        return SolarCalculator.computeShadowGuidance(validPoint, utcMillis)
    }

    private fun resolveModeFor(state: QiblaUiState): QiblaMode {
        val effectiveSunUsable = state.hasSelectedLocation &&
            state.isSunUsable &&
            !isUserCompassOverride
        return QiblaModeResolver.resolveMode(
            QiblaModeInputs(
                hasMagnetometer = state.hasMagnetometer,
                magneticHealth = state.magneticHealth,
                hasMapTilesOrInternet = state.hasMapTilesOrInternet,
                hasLocationForMap = true,
                isLocationManuallyPinned = state.locationState.isLocationManuallyPinned,
                isSunUsable = effectiveSunUsable,
                isUserManualOverride = isUserManualOverride,
                isPanPinOpen = state.isPanPinOpen,
            ),
        )
    }

    private fun applyAlignmentHysteresis(
        state: QiblaUiState,
        previousAligned: Boolean,
        emitHaptic: Boolean = true,
    ): QiblaUiState {
        val isGuidanceActive = when (state.mode) {
            QiblaMode.AUTO_ROTATE_MAP -> true
            QiblaMode.MANUAL_MAP -> state.manualStep == 2 && state.isManualGuideActive
            QiblaMode.HONEST_COMPASS ->
                state.hasMagnetometer && state.magneticHealth == MagneticHealth.CLEAN
            QiblaMode.SHADOW_MATCH, QiblaMode.PAN_PIN -> false
        }
        val bearingDeg = (state.bearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

        if (!isGuidanceActive || state.isTooTilted || bearingDeg == null) {
            return state.copy(isAligned = false)
        }

        val absDelta = abs(AngleMath.shortestAngleDelta(state.activeHeadingDeg, bearingDeg))
        val nowAligned = if (previousAligned) {
            absDelta <= ALIGN_EXIT_TOLERANCE_DEG
        } else {
            absDelta <= ALIGN_ENTER_TOLERANCE_DEG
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
        const val SHADOW_REFRESH_INTERVAL_MS: Long = 60_000L
        const val SEARCH_RESULT_ZOOM: Double = 15.5
        const val FALLBACK_PAN_PIN_ZOOM: Double = 4.5
        private const val LABEL_CLEAR_DISTANCE_DEG: Double = 0.01
        val DEFAULT_PAN_PIN_CENTER: GeoPoint = GeoPoint(latitude = 21.3891, longitude = 39.8579)
    }
}
