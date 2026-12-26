package com.islamnotify.qibla.data.map

import android.annotation.SuppressLint
import android.content.ComponentCallbacks
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.PointF
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.islamnotify.qibla.domain.math.AngleMath
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression

/**
 * Reusable Compose wrapper around a `TextureView`-backed MapLibre [MapView].
 *
 * Uses `textureMode(true)` so Compose clipping (`CircleShape` for the circular compass lens or
 * `RoundedCornerShape` for expanded Pan/Pin mode) masks the map cleanly without a `SurfaceView`
 * punching through overlying UI.
 *
 * **Attribution contract:** Native MapLibre corner chrome (logo, compass, attribution) defaults to
 * hidden inside a clipped circular lens so it is never cut off. Host screens **must** render
 * [QiblaMapConfig.requiredAttributionFor] visibly outside the lens.
 *
 * **Continuous sensor updates:** Camera updates use throttled `moveCamera` (never `animateCamera`)
 * so rapid sensor heading ticks never queue lagging animations.
 */
@Composable
fun QiblaMapLens(
    cameraTarget: GeoPoint,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    zoom: Double = QiblaMapConfig.DEFAULT_ZOOM,
    bearingDegrees: Double = 0.0,
    tiltDegrees: Double = 0.0,
    styleUrl: String = QiblaMapConfig.OPENFREEMAP_LIBERTY_STYLE_URL,
    preferArabicLabels: Boolean = QiblaMapStyleHelper.isArabicLocale(
        ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault(),
    ),
    enableScroll: Boolean = false,
    enableZoom: Boolean = true,
    enableRotate: Boolean = false,
    enableTilt: Boolean = false,
    showNativeAttribution: Boolean = false,
    driveCameraFromProps: Boolean = true,
    cameraMoveToken: Int = 0,
    gpsFix: LocationFix? = null,
    showGpsDot: Boolean = false,
    showManualMarkers: Boolean = false,
    applyManualMapStyle: Boolean = false,
    enableRoadInspectionTap: Boolean = false,
    retryToken: Int = 0,
    savedPinPoint: GeoPoint? = null,
    sessionOverridePoint: GeoPoint? = null,
    landmarkPoint: GeoPoint? = null,
    alignGestureMode: Boolean = false,
    alignOriginPoint: GeoPoint? = null,
    animateCameraMove: Boolean = false,
    cameraCommandId: Int = 0,
    cameraThrottleMs: Long = QiblaMapConfig.DEFAULT_CAMERA_THROTTLE_MS,
    onMapReady: ((MapLibreMap) -> Unit)? = null,
    onStyleLoaded: ((Style) -> Unit)? = null,
    onDidFinishLoadingMap: (() -> Unit)? = null,
    onDidFailLoadingMap: ((String?) -> Unit)? = null,
    onDidFinishRenderingMap: ((Boolean) -> Unit)? = null,
    onCameraMoveStarted: (() -> Unit)? = null,
    onCameraMove: ((CameraPosition) -> Unit)? = null,
    onCameraIdle: ((CameraPosition) -> Unit)? = null,
    onCameraIdleWithCommand: ((CameraPosition, Int) -> Unit)? = null,
    onCameraMoveCancelled: ((Double, Int) -> Unit)? = null,
    onAlignGestureStarted: (() -> Unit)? = null,
    onAlignRotateDelta: ((Double) -> Unit)? = null,
    onAlignGestureEnded: ((CameraPosition) -> Unit)? = null,
    onOriginScreenProjected: ((PointF?) -> Unit)? = null,
    onMapClick: ((GeoPoint, MapLibreMap) -> Boolean)? = null,
    onRoadInspected: ((name: String?, isUnnamed: Boolean) -> Unit)? = null,
    onRenderError: ((String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentOnMapReady by rememberUpdatedState(onMapReady)
    val currentOnStyleLoaded by rememberUpdatedState(onStyleLoaded)
    val currentOnDidFinishLoadingMap by rememberUpdatedState(onDidFinishLoadingMap)
    val currentOnDidFailLoadingMap by rememberUpdatedState(onDidFailLoadingMap)
    val currentOnDidFinishRenderingMap by rememberUpdatedState(onDidFinishRenderingMap)
    val currentOnCameraMoveStarted by rememberUpdatedState(onCameraMoveStarted)
    val currentOnCameraMove by rememberUpdatedState(onCameraMove)
    val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
    val currentOnCameraIdleWithCommand by rememberUpdatedState(onCameraIdleWithCommand)
    val currentOnCameraMoveCancelled by rememberUpdatedState(onCameraMoveCancelled)
    val currentOnAlignGestureStarted by rememberUpdatedState(onAlignGestureStarted)
    val currentOnAlignRotateDelta by rememberUpdatedState(onAlignRotateDelta)
    val currentOnAlignGestureEnded by rememberUpdatedState(onAlignGestureEnded)
    val currentOnOriginScreenProjected by rememberUpdatedState(onOriginScreenProjected)
    val currentAlignGestureMode by rememberUpdatedState(alignGestureMode)
    val currentAlignOriginPoint by rememberUpdatedState(alignOriginPoint)
    val currentAnimateCameraMove by rememberUpdatedState(animateCameraMove)
    val currentCameraCommandId by rememberUpdatedState(cameraCommandId)
    val currentOnMapClick by rememberUpdatedState(onMapClick)
    val currentOnRoadInspected by rememberUpdatedState(onRoadInspected)
    val currentOnRenderError by rememberUpdatedState(onRenderError)
    val currentApplyManualMapStyle by rememberUpdatedState(applyManualMapStyle)
    val currentEnableRoadInspectionTap by rememberUpdatedState(enableRoadInspectionTap)
    val currentCameraTarget by rememberUpdatedState(cameraTarget)
    val currentZoom by rememberUpdatedState(zoom)
    val currentBearingDegrees by rememberUpdatedState(bearingDegrees)
    val currentTiltDegrees by rememberUpdatedState(tiltDegrees)
    val currentPreferArabic by rememberUpdatedState(preferArabicLabels)
    val currentGpsFix by rememberUpdatedState(gpsFix)
    val currentShowGpsDot by rememberUpdatedState(showGpsDot)
    val currentShowManualMarkers by rememberUpdatedState(showManualMarkers)
    val currentSavedPinPoint by rememberUpdatedState(savedPinPoint)
    val currentSessionOverridePoint by rememberUpdatedState(sessionOverridePoint)
    val currentLandmarkPoint by rememberUpdatedState(landmarkPoint)
    val currentEnableScroll by rememberUpdatedState(enableScroll)
    val currentEnableZoom by rememberUpdatedState(enableZoom)
    val currentEnableRotate by rememberUpdatedState(enableRotate)
    val currentEnableTilt by rememberUpdatedState(enableTilt)
    val currentShowNativeAttribution by rememberUpdatedState(showNativeAttribution)

    // Guarantee MapLibre singleton, User-Agent, and ambient cache cap are initialized
    // before any MapView instance is created. Any failure degrades calmly to a fallback surface.
    val mapView: MapView? = remember(context) {
        try {
            if (!MapLibreInitializer.ensureInitialized(context)) {
                null
            } else {
                val options = MapLibreMapOptions.createFromAttributes(context)
                    .textureMode(true)
                    .compassEnabled(false)
                    .logoEnabled(showNativeAttribution)
                    .attributionEnabled(showNativeAttribution)
                    .minZoomPreference(QiblaMapConfig.MIN_ZOOM)
                    .maxZoomPreference(QiblaMapConfig.MAX_ZOOM)
                MapView(context, options).apply {
                    onCreate(null)
                }
            }
        } catch (t: Throwable) {
            Log.e("QiblaMapLens", "Failed to create MapView: ${t.javaClass.simpleName}")
            null
        }
    }

    if (mapView == null) {
        LaunchedEffect(Unit) {
            currentOnRenderError?.invoke("Map initialization failed")
        }
        Box(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        return
    }

    var mapInstance by remember(mapView) { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember(mapView) { mutableStateOf<Style?>(null) }
    var loadedStyleUrl by remember(mapView) { mutableStateOf<String?>(null) }
    var loadedRetryToken by remember(mapView) { mutableStateOf<Int?>(null) }
    val originalTextFields = remember(mapView, styleUrl) { mutableMapOf<String, Expression>() }
    val alignTouchState = remember(mapView) { AlignTouchState() }
    var lastCameraMoveMs by remember(mapView) { mutableLongStateOf(0L) }
    val isDisposed = remember(mapView) { AtomicBoolean(false) }
    var hasAppliedInitialCamera by remember(mapView) { mutableStateOf(false) }
    var lastPropZoom by remember(mapView) { mutableStateOf<Double?>(null) }
    var hasRenderedFirstFrame by remember(mapView) { mutableStateOf(false) }

    // Safety fallback so the first-frame veil never lingers if the device is offline.
    LaunchedEffect(mapView) {
        delay(650L)
        hasRenderedFirstFrame = true
    }

    // Wire full Activity/Fragment lifecycle and low-memory callbacks to MapView.
    DisposableEffect(lifecycleOwner, mapView, context) {
        var isDestroyed = false
        var isStarted = false
        var isResumed = false

        fun destroySafely() {
            if (isDestroyed) return
            if (isResumed) {
                isResumed = false
                mapView.onPause()
            }
            if (isStarted) {
                isStarted = false
                mapView.onStop()
            }
            isDestroyed = true
            isDisposed.set(true)
            mapView.onDestroy()
        }

        val renderErrorListener = object : MapView.OnRenderErrorListener {
            override fun onRenderError() {
                if (isDisposed.get()) return
                currentOnRenderError?.invoke(null)
            }

            override fun onRenderError(message: String) {
                if (isDisposed.get()) return
                currentOnRenderError?.invoke(message)
            }
        }
        val finishLoadingMapListener = MapView.OnDidFinishLoadingMapListener {
            if (isDisposed.get()) return@OnDidFinishLoadingMapListener
            hasRenderedFirstFrame = true
            val map = mapInstance
            val style = loadedStyle
            if (currentApplyManualMapStyle && map != null && style != null) {
                val isDebugBuild = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                QiblaMapStyleHelper.logDebugViewportCounts(map, style, isDebugBuild)
            }
            currentOnDidFinishLoadingMap?.invoke()
        }
        val failLoadingMapListener = MapView.OnDidFailLoadingMapListener { errorMessage ->
            if (isDisposed.get()) return@OnDidFailLoadingMapListener
            hasRenderedFirstFrame = true
            currentOnDidFailLoadingMap?.invoke(errorMessage)
        }
        val finishRenderingMapListener = MapView.OnDidFinishRenderingMapListener { fully ->
            if (isDisposed.get()) return@OnDidFinishRenderingMapListener
            hasRenderedFirstFrame = true
            currentOnDidFinishRenderingMap?.invoke(fully)
        }
        mapView.addOnRenderErrorListener(renderErrorListener)
        mapView.addOnDidFinishLoadingMapListener(finishLoadingMapListener)
        mapView.addOnDidFailLoadingMapListener(failLoadingMapListener)
        mapView.addOnDidFinishRenderingMapListener(finishRenderingMapListener)

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (isDestroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!isStarted) {
                        isStarted = true
                        mapView.onStart()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!isStarted) {
                        isStarted = true
                        mapView.onStart()
                    }
                    if (!isResumed) {
                        isResumed = true
                        mapView.onResume()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (isResumed) {
                        isResumed = false
                        mapView.onPause()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (isResumed) {
                        isResumed = false
                        mapView.onPause()
                    }
                    if (isStarted) {
                        isStarted = false
                        mapView.onStop()
                    }
                }
                Lifecycle.Event.ON_DESTROY -> destroySafely()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        val componentCallbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() {
                if (!isDestroyed) {
                    mapView.onLowMemory()
                }
            }
        }
        context.applicationContext.registerComponentCallbacks(componentCallbacks)

        mapView.getMapAsync { map ->
            if (isDestroyed || isDisposed.get()) return@getMapAsync
            applyUiSettings(
                map = map,
                enableScroll = currentEnableScroll,
                enableZoom = currentEnableZoom,
                enableRotate = currentEnableRotate,
                enableTilt = currentEnableTilt,
                showNativeAttribution = currentShowNativeAttribution,
            )
            map.addOnCameraMoveStartedListener { reason ->
                if (isDisposed.get()) return@addOnCameraMoveStartedListener
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    currentOnCameraMoveStarted?.invoke()
                }
            }
            map.addOnCameraMoveListener {
                if (isDisposed.get()) return@addOnCameraMoveListener
                val pos = map.cameraPosition
                if (currentAlignOriginPoint?.isValid() == true && mapView.width > 0 && mapView.height > 0) {
                    currentOnOriginScreenProjected?.invoke(
                        projectOriginIfLaidOut(mapView, map, currentAlignOriginPoint),
                    )
                }
                currentOnCameraMove?.invoke(pos)
            }
            map.addOnCameraIdleListener {
                if (isDisposed.get()) return@addOnCameraIdleListener
                val pos = map.cameraPosition
                if (currentAlignOriginPoint?.isValid() == true && mapView.width > 0 && mapView.height > 0) {
                    currentOnOriginScreenProjected?.invoke(
                        projectOriginIfLaidOut(mapView, map, currentAlignOriginPoint),
                    )
                }
                currentOnCameraIdle?.invoke(pos)
            }
            map.addOnMapClickListener { latLng ->
                if (isDisposed.get()) return@addOnMapClickListener false
                val handler = currentOnMapClick
                if (handler != null) {
                    val consumed = handler(GeoPoint(latLng.latitude, latLng.longitude), map)
                    if (consumed) return@addOnMapClickListener true
                }
                val style = loadedStyle
                if (currentEnableRoadInspectionTap && style != null) {
                    val screenPt = map.projection.toScreenLocation(latLng)
                    val match = QiblaMapStyleHelper.queryRoadFeatureAtScreenPoint(
                        map = map,
                        style = style,
                        screenPoint = screenPt,
                        preferArabic = currentPreferArabic,
                    )
                    if (match != null) {
                        QiblaMapStyleHelper.setSelectedRoadHighlight(style, match.first)
                        val name = match.second
                        currentOnRoadInspected?.invoke(name, name.isNullOrBlank())
                        return@addOnMapClickListener true
                    } else {
                        QiblaMapStyleHelper.setSelectedRoadHighlight(style, null)
                        currentOnRoadInspected?.invoke(null, false)
                    }
                }
                false
            }
            mapInstance = map
            currentOnMapReady?.invoke(map)
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            context.applicationContext.unregisterComponentCallbacks(componentCallbacks)
            mapView.removeOnRenderErrorListener(renderErrorListener)
            mapView.removeOnDidFinishLoadingMapListener(finishLoadingMapListener)
            mapView.removeOnDidFailLoadingMapListener(failLoadingMapListener)
            mapView.removeOnDidFinishRenderingMapListener(finishRenderingMapListener)
            destroySafely()
        }
    }

    // Load (or explicitly reload on retryToken change) the vector base style.
    LaunchedEffect(mapInstance, styleUrl, retryToken) {
        val map = mapInstance ?: return@LaunchedEffect
        if (isDisposed.get()) return@LaunchedEffect
        if (loadedStyleUrl == styleUrl && loadedRetryToken == retryToken && loadedStyle != null) {
            return@LaunchedEffect
        }
        originalTextFields.clear()
        loadedStyle = null
        loadedStyleUrl = styleUrl
        loadedRetryToken = retryToken
        map.setStyle(styleUrl) { style ->
            if (isDisposed.get()) return@setStyle
            if (currentApplyManualMapStyle) {
                QiblaMapStyleHelper.applyManualMapStyle(
                    style = style,
                    preferArabicLabels = currentPreferArabic,
                    originalTextFields = originalTextFields,
                )
                QiblaMapStyleHelper.setSelectedRoadHighlight(style, null)
            } else {
                QiblaMapStyleHelper.applyStylePreferences(
                    style = style,
                    preferArabicLabels = currentPreferArabic,
                    originalTextFields = originalTextFields,
                )
            }
            QiblaMapStyleHelper.setGpsDot(
                style = style,
                gpsFix = currentGpsFix,
                visible = currentShowGpsDot && !currentShowManualMarkers,
            )
            if (currentShowManualMarkers) {
                QiblaMapStyleHelper.setManualMapMarkers(
                    style = style,
                    gpsFix = currentGpsFix,
                    savedPin = currentSavedPinPoint,
                    sessionOverride = currentSessionOverridePoint,
                    landmarkPoint = currentLandmarkPoint,
                )
            }
            loadedStyle = style
            currentOnStyleLoaded?.invoke(style)
        }
    }

    // Dynamically update label / manual readability style preferences without reloading style JSON.
    LaunchedEffect(loadedStyle, applyManualMapStyle, preferArabicLabels) {
        val style = loadedStyle ?: return@LaunchedEffect
        if (applyManualMapStyle) {
            QiblaMapStyleHelper.applyManualMapStyle(
                style = style,
                preferArabicLabels = preferArabicLabels,
                originalTextFields = originalTextFields,
            )
        } else {
            QiblaMapStyleHelper.applyStylePreferences(
                style = style,
                preferArabicLabels = preferArabicLabels,
                originalTextFields = originalTextFields,
            )
        }
    }

    // Dynamically update GPS dot and manual markers without re-iterating style symbol/building layers.
    LaunchedEffect(
        loadedStyle,
        gpsFix,
        showGpsDot,
        showManualMarkers,
        savedPinPoint,
        sessionOverridePoint,
        landmarkPoint,
    ) {
        val style = loadedStyle ?: return@LaunchedEffect
        QiblaMapStyleHelper.setGpsDot(
            style = style,
            gpsFix = gpsFix,
            visible = showGpsDot && !showManualMarkers,
        )
        if (showManualMarkers) {
            QiblaMapStyleHelper.setManualMapMarkers(
                style = style,
                gpsFix = gpsFix,
                savedPin = savedPinPoint,
                sessionOverride = sessionOverridePoint,
                landmarkPoint = landmarkPoint,
            )
        }
    }

    // Synchronize gesture flags and native chrome visibility when mode changes.
    LaunchedEffect(
        mapInstance,
        enableScroll,
        enableZoom,
        enableRotate,
        enableTilt,
        showNativeAttribution,
    ) {
        val map = mapInstance ?: return@LaunchedEffect
        applyUiSettings(
            map = map,
            enableScroll = enableScroll,
            enableZoom = enableZoom,
            enableRotate = enableRotate,
            enableTilt = enableTilt,
            showNativeAttribution = showNativeAttribution,
        )
    }

    // Explicit camera moves when free-camera mode is active (free user panning never fights props).
    LaunchedEffect(mapInstance, cameraMoveToken, driveCameraFromProps) {
        if (driveCameraFromProps) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        val target = currentCameraTarget
        if (!target.isValid()) return@LaunchedEffect
        val cmdId = currentCameraCommandId
        val safeZoom = if (currentZoom.isFinite()) {
            currentZoom.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
        } else {
            QiblaMapConfig.DEFAULT_ZOOM
        }
        val safeBearing = if (currentBearingDegrees.isFinite()) {
            AngleMath.normalizeDegrees(currentBearingDegrees)
        } else {
            0.0
        }
        val safeTilt = if (currentTiltDegrees.isFinite()) currentTiltDegrees.coerceIn(0.0, 60.0) else 0.0
        val cameraPosition = CameraPosition.Builder()
            .target(LatLng(target.latitude, target.longitude))
            .zoom(safeZoom)
            .bearing(safeBearing)
            .tilt(safeTilt)
            .build()
        val existing = map.cameraPosition
        val existingTarget = existing.target
        val alreadyClose = existingTarget != null &&
            abs(existingTarget.latitude - target.latitude) < 1e-6 &&
            abs(existingTarget.longitude - target.longitude) < 1e-6 &&
            abs(existing.zoom - safeZoom) < 0.01 &&
            abs(AngleMath.shortestAngleDelta(existing.bearing, safeBearing)) < 0.25
        val shouldAnimate = currentAnimateCameraMove && !alreadyClose &&
            com.islamnotify.qibla.presentation.areSystemAnimationsEnabled()
        if (shouldAnimate) {
            val delta = abs(AngleMath.shortestAngleDelta(existing.bearing, safeBearing))
            val durationMs = (180 + (delta * 2.2).toInt()).coerceIn(180, 500)
            map.cancelTransitions()
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(cameraPosition),
                durationMs,
                object : MapLibreMap.CancelableCallback {
                    override fun onFinish() {
                        if (isDisposed.get()) return
                        if (currentAlignOriginPoint?.isValid() == true && mapView.width > 0 && mapView.height > 0) {
                            currentOnOriginScreenProjected?.invoke(
                                projectOriginIfLaidOut(mapView, map, currentAlignOriginPoint),
                            )
                        }
                        currentOnCameraIdleWithCommand?.invoke(map.cameraPosition, cmdId)
                    }

                    override fun onCancel() {
                        if (isDisposed.get()) return
                        currentOnCameraMoveCancelled?.invoke(map.cameraPosition.bearing, cmdId)
                    }
                },
            )
        } else {
            map.cancelTransitions()
            map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraPosition))
            if (currentAlignOriginPoint?.isValid() == true && mapView.width > 0 && mapView.height > 0) {
                currentOnOriginScreenProjected?.invoke(
                    projectOriginIfLaidOut(mapView, map, currentAlignOriginPoint),
                )
            }
            currentOnCameraIdleWithCommand?.invoke(map.cameraPosition, cmdId)
        }
    }

    // Reproject origin when origin coordinate changes without moving camera.
    LaunchedEffect(mapInstance, alignOriginPoint) {
        val map = mapInstance ?: return@LaunchedEffect
        val orig = alignOriginPoint?.takeIf { it.isValid() } ?: run {
            currentOnOriginScreenProjected?.invoke(null)
            return@LaunchedEffect
        }
        if (mapView.width > 0 && mapView.height > 0) {
            currentOnOriginScreenProjected?.invoke(
                projectOriginIfLaidOut(mapView, map, orig),
            )
        }
    }

    // Throttled camera updates using moveCamera (never animateCamera) for continuous sensor input.
    LaunchedEffect(
        mapInstance,
        cameraTarget,
        zoom,
        bearingDegrees,
        tiltDegrees,
        driveCameraFromProps,
        cameraThrottleMs,
    ) {
        if (!driveCameraFromProps) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        if (!cameraTarget.isValid()) return@LaunchedEffect

        val safeZoom = if (zoom.isFinite()) {
            zoom.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
        } else {
            QiblaMapConfig.DEFAULT_ZOOM
        }
        val effectiveZoom = if (hasAppliedInitialCamera && lastPropZoom == safeZoom) {
            map.cameraPosition.zoom
        } else {
            safeZoom
        }
        val safeBearing = if (bearingDegrees.isFinite()) bearingDegrees else 0.0
        val safeTilt = if (tiltDegrees.isFinite()) tiltDegrees.coerceIn(0.0, 60.0) else 0.0

        val minIntervalMs = cameraThrottleMs.coerceAtLeast(0L)
        if (lastCameraMoveMs != 0L && minIntervalMs > 0L) {
            val elapsedMs = SystemClock.elapsedRealtime() - lastCameraMoveMs
            val remainingMs = minIntervalMs - elapsedMs
            if (remainingMs > 0L) {
                delay(remainingMs)
            }
        }

        if (isDisposed.get()) return@LaunchedEffect
        val cameraPosition = CameraPosition.Builder()
            .target(LatLng(cameraTarget.latitude, cameraTarget.longitude))
            .zoom(effectiveZoom)
            .bearing(safeBearing)
            .tilt(safeTilt)
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraPosition))
        hasAppliedInitialCamera = true
        lastPropZoom = safeZoom
        lastCameraMoveMs = SystemClock.elapsedRealtime()
    }

    val veilAlpha by animateFloatAsState(
        targetValue = if (hasRenderedFirstFrame) 0f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "mapFirstFrameVeil",
    )

    Box(modifier = modifier.clip(shape)) {
        AndroidView(
            factory = { mapView },
            update = { view ->
                val map = mapInstance
                if (currentAlignGestureMode && map != null) {
                    configureAlignTouchDispatcher(
                        view = view,
                        map = map,
                        state = alignTouchState,
                        originProvider = { currentAlignOriginPoint },
                        onGestureStart = { currentOnAlignGestureStarted?.invoke() },
                        onRotateDelta = { delta -> currentOnAlignRotateDelta?.invoke(delta) },
                        onSingleTap = { pt ->
                            currentOnMapClick?.invoke(pt, map)
                        },
                        onGestureEnd = { pos -> currentOnAlignGestureEnded?.invoke(pos) },
                        onOriginProjected = { pt -> currentOnOriginScreenProjected?.invoke(pt) },
                    )
                } else {
                    alignTouchState.reset()
                    configureScrollInterception(view, enableScroll)
                }
            },
            modifier = Modifier.matchParentSize(),
        )
        if (veilAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .alpha(veilAlpha)
                    .background(Color(0xFFF3EFE6)),
            )
        }
    }
}

private class AlignTouchState {
    var downX = 0f
    var downY = 0f
    var lastX = 0f
    var lastY = 0f
    var moved = false
    var rotating = false
    var hadMulti = false
    var prevSpan = 1f
    var prevMidX = 0f
    var prevMidY = 0f
    var prevAngleDeg = 0.0

    fun reset() {
        moved = false
        rotating = false
        hadMulti = false
        prevSpan = 1f
    }
}

/**
 * Single touch dispatcher owning the entire gesture stream on Screen 2 (Choose):
 * - Single tap (no movement beyond slop, no multi-touch, no cancel): projects exact screen
 *   pixels with `map.projection.fromScreenLocation` BEFORE any recenter or rotation.
 * - Single-finger drag outside center dead zone: rotates around **projected origin `O`**.
 * - Two-finger gesture: simultaneous pan + pinch zoom (never triggers tap or rotation).
 * - Multi-touch flag stays true until final pointer lifts so no phantom tap can fire.
 */
@SuppressLint("ClickableViewAccessibility")
private fun configureAlignTouchDispatcher(
    view: MapView,
    map: MapLibreMap,
    state: AlignTouchState,
    originProvider: () -> GeoPoint?,
    onGestureStart: () -> Unit,
    onRotateDelta: (Double) -> Unit,
    onSingleTap: (GeoPoint) -> Unit,
    onGestureEnd: (CameraPosition) -> Unit,
    onOriginProjected: (PointF?) -> Unit,
) {
    val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
    val deadZonePx = 28f * view.resources.displayMetrics.density

    fun projectOrigin(): PointF? = projectOriginIfLaidOut(view, map, originProvider())

    view.setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                map.cancelTransitions()
                state.downX = event.x
                state.downY = event.y
                state.lastX = event.x
                state.lastY = event.y
                state.moved = false
                state.rotating = false
                state.hadMulti = false
                val pivot = projectOrigin() ?: PointF(v.width / 2f, v.height / 2f)
                state.prevAngleDeg = Math.toDegrees(atan2((state.downY - pivot.y).toDouble(), (state.downX - pivot.x).toDouble()))
                onGestureStart()
                true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                state.hadMulti = true
                state.moved = true
                state.rotating = false
                if (event.pointerCount >= 2) {
                    val x0 = event.getX(0)
                    val y0 = event.getY(0)
                    val x1 = event.getX(1)
                    val y1 = event.getY(1)
                    state.prevMidX = (x0 + x1) / 2f
                    state.prevMidY = (y0 + y1) / 2f
                    state.prevSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                }
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 && state.hadMulti) {
                    val x0 = event.getX(0)
                    val y0 = event.getY(0)
                    val x1 = event.getX(1)
                    val y1 = event.getY(1)
                    val midX = (x0 + x1) / 2f
                    val midY = (y0 + y1) / 2f
                    val span = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                    val cur = map.cameraPosition
                    val newZoom = (cur.zoom + ln((span / state.prevSpan).toDouble()) / ln(2.0))
                        .coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
                    val panDx = midX - state.prevMidX
                    val panDy = midY - state.prevMidY
                    val centerLatLng = cur.target
                    val newTarget = if (centerLatLng != null) {
                        val centerPx = map.projection.toScreenLocation(centerLatLng)
                        map.projection.fromScreenLocation(PointF(centerPx.x - panDx, centerPx.y - panDy))
                    } else {
                        centerLatLng
                    }
                    if (newTarget != null) {
                        val updated = CameraPosition.Builder(cur)
                            .target(newTarget)
                            .zoom(newZoom)
                            .build()
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(updated))
                        onOriginProjected(projectOrigin())
                    }
                    state.prevMidX = midX
                    state.prevMidY = midY
                    state.prevSpan = span
                    true
                } else if (!state.hadMulti && event.pointerCount == 1) {
                    val dist = hypot(event.x - state.downX, event.y - state.downY)
                    if (!state.moved && dist < touchSlop) {
                        return@setOnTouchListener true
                    }
                    state.moved = true
                    val pivot = projectOrigin() ?: PointF(v.width / 2f, v.height / 2f)
                    val dCurr = hypot(event.x - pivot.x, event.y - pivot.y)
                    val dPrev = hypot(state.lastX - pivot.x, state.lastY - pivot.y)
                    if (minOf(dCurr, dPrev) > deadZonePx) {
                        val currAngleDeg = Math.toDegrees(
                            atan2((event.y - pivot.y).toDouble(), (event.x - pivot.x).toDouble()),
                        )
                        val delta = AngleMath.normalizeSignedDegrees(currAngleDeg - state.prevAngleDeg)
                        if (abs(delta) > 0.05) {
                            state.rotating = true
                            val cur = map.cameraPosition
                            val nextBearing = AngleMath.normalizeDegrees(cur.bearing - delta)
                            val orig = originProvider()?.takeIf { it.isValid() }
                            val updated = CameraPosition.Builder(cur)
                                .bearing(nextBearing)
                                .build()
                            map.moveCamera(CameraUpdateFactory.newCameraPosition(updated))
                            if (orig != null) {
                                val origLatLng = LatLng(orig.latitude, orig.longitude)
                                val newPivotPx = map.projection.toScreenLocation(origLatLng)
                                val curTarget = map.cameraPosition.target
                                val driftX = newPivotPx.x - pivot.x
                                val driftY = newPivotPx.y - pivot.y
                                if (curTarget != null && (abs(driftX) > 0.5f || abs(driftY) > 0.5f)) {
                                    val centerPx = map.projection.toScreenLocation(curTarget)
                                    val adjusted = map.projection.fromScreenLocation(
                                        PointF(centerPx.x + driftX, centerPx.y + driftY),
                                    )
                                    map.moveCamera(
                                        CameraUpdateFactory.newCameraPosition(
                                            CameraPosition.Builder(map.cameraPosition).target(adjusted).build(),
                                        ),
                                    )
                                }
                            }
                            onOriginProjected(projectOrigin())
                            onRotateDelta(-delta)
                            state.prevAngleDeg = currAngleDeg
                        }
                    } else {
                        state.prevAngleDeg = Math.toDegrees(
                            atan2((event.y - pivot.y).toDouble(), (event.x - pivot.x).toDouble()),
                        )
                    }
                    state.lastX = event.x
                    state.lastY = event.y
                    true
                } else {
                    true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                state.hadMulti = true
                state.moved = true
                state.rotating = false
                true
            }
            MotionEvent.ACTION_UP -> {
                v.parent?.requestDisallowInterceptTouchEvent(false)
                val upDist = hypot(event.x - state.downX, event.y - state.downY)
                val isSingleTap = !state.hadMulti && !state.moved && !state.rotating && upDist < touchSlop
                state.reset()
                if (isSingleTap) {
                    // Exact tap-time projection BEFORE any recenter or rotation!
                    val tapped = map.projection.fromScreenLocation(PointF(event.x, event.y))
                    val geo = GeoPoint(tapped.latitude, tapped.longitude)
                    if (geo.isValid()) {
                        onSingleTap(geo)
                    } else {
                        onGestureEnd(map.cameraPosition)
                    }
                } else {
                    onGestureEnd(map.cameraPosition)
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                v.parent?.requestDisallowInterceptTouchEvent(false)
                state.reset()
                onGestureEnd(map.cameraPosition)
                true
            }
            else -> true
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
private fun configureScrollInterception(view: MapView, enableScroll: Boolean) {
    if (enableScroll) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_POINTER_DOWN,
                MotionEvent.ACTION_MOVE,
                -> v.parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL,
                -> v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
    } else {
        view.setOnTouchListener(null)
    }
}

private fun projectOriginIfLaidOut(
    mapView: MapView,
    map: MapLibreMap,
    origin: GeoPoint?,
): PointF? {
    if (mapView.width <= 0 || mapView.height <= 0) return null
    val valid = origin?.takeIf { it.isValid() } ?: return null
    return map.projection.toScreenLocation(LatLng(valid.latitude, valid.longitude))
}

private fun applyUiSettings(
    map: MapLibreMap,
    enableScroll: Boolean,
    enableZoom: Boolean,
    enableRotate: Boolean,
    enableTilt: Boolean,
    showNativeAttribution: Boolean,
) {
    map.uiSettings.apply {
        isCompassEnabled = false
        isLogoEnabled = showNativeAttribution
        isAttributionEnabled = showNativeAttribution
        isScrollGesturesEnabled = enableScroll
        isHorizontalScrollGesturesEnabled = enableScroll
        isZoomGesturesEnabled = enableZoom
        isDoubleTapGesturesEnabled = enableZoom
        isQuickZoomGesturesEnabled = enableZoom
        isRotateGesturesEnabled = enableRotate
        isTiltGesturesEnabled = enableTilt
    }
}
