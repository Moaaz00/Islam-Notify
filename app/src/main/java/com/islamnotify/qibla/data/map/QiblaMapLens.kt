package com.islamnotify.qibla.data.map

import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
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
 * [QiblaMapConfig.requiredAttributionFor] visibly outside the lens (especially
 * [QiblaMapConfig.ESRI_ATTRIBUTION] whenever [layerStyle] is
 * [MapLayerStyle.SATELLITE_ONLINE_ONLY]).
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
    layerStyle: MapLayerStyle = MapLayerStyle.STREET_VECTOR,
    preferArabicLabels: Boolean = QiblaMapStyleHelper.isArabicLocale(),
    enableScroll: Boolean = false,
    enableZoom: Boolean = true,
    enableRotate: Boolean = false,
    enableTilt: Boolean = false,
    showNativeAttribution: Boolean = false,
    driveCameraFromProps: Boolean = true,
    cameraMoveToken: Int = 0,
    gpsFix: LocationFix? = null,
    showGpsDot: Boolean = false,
    cameraThrottleMs: Long = QiblaMapConfig.DEFAULT_CAMERA_THROTTLE_MS,
    onMapReady: ((MapLibreMap) -> Unit)? = null,
    onStyleLoaded: ((Style) -> Unit)? = null,
    onCameraMoveStarted: (() -> Unit)? = null,
    onCameraIdle: ((CameraPosition) -> Unit)? = null,
    onRenderError: ((String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentOnMapReady by rememberUpdatedState(onMapReady)
    val currentOnStyleLoaded by rememberUpdatedState(onStyleLoaded)
    val currentOnCameraMoveStarted by rememberUpdatedState(onCameraMoveStarted)
    val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
    val currentOnRenderError by rememberUpdatedState(onRenderError)
    val currentLayerStyle by rememberUpdatedState(layerStyle)
    val currentPreferArabic by rememberUpdatedState(preferArabicLabels)
    val currentGpsFix by rememberUpdatedState(gpsFix)
    val currentShowGpsDot by rememberUpdatedState(showGpsDot)
    val currentEnableScroll by rememberUpdatedState(enableScroll)
    val currentEnableZoom by rememberUpdatedState(enableZoom)
    val currentEnableRotate by rememberUpdatedState(enableRotate)
    val currentEnableTilt by rememberUpdatedState(enableTilt)
    val currentShowNativeAttribution by rememberUpdatedState(showNativeAttribution)

    // Guarantee MapLibre singleton, User-Agent, and ambient cache cap are initialized
    // before any MapView instance is created.
    val mapView = remember(context) {
        MapLibreInitializer.ensureInitialized(context)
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

    var mapInstance by remember(mapView) { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember(mapView) { mutableStateOf<Style?>(null) }
    var loadedStyleUrl by remember(mapView) { mutableStateOf<String?>(null) }
    val originalTextFields = remember(mapView, styleUrl) { mutableMapOf<String, Expression>() }
    var lastCameraMoveMs by remember(mapView) { mutableLongStateOf(0L) }
    val isDisposed = remember(mapView) { AtomicBoolean(false) }
    var hasAppliedInitialCamera by remember(mapView) { mutableStateOf(false) }
    var lastPropZoom by remember(mapView) { mutableStateOf<Double?>(null) }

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
                currentOnRenderError?.invoke(null)
            }

            override fun onRenderError(message: String) {
                currentOnRenderError?.invoke(message)
            }
        }
        mapView.addOnRenderErrorListener(renderErrorListener)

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
            map.addOnCameraIdleListener {
                if (isDisposed.get()) return@addOnCameraIdleListener
                currentOnCameraIdle?.invoke(map.cameraPosition)
            }
            mapInstance = map
            currentOnMapReady?.invoke(map)
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            context.applicationContext.unregisterComponentCallbacks(componentCallbacks)
            mapView.removeOnRenderErrorListener(renderErrorListener)
            destroySafely()
        }
    }

    // Load (or reload) the vector base style when ready or when styleUrl changes.
    LaunchedEffect(mapInstance, styleUrl) {
        val map = mapInstance ?: return@LaunchedEffect
        if (isDisposed.get()) return@LaunchedEffect
        if (loadedStyleUrl == styleUrl && loadedStyle != null) return@LaunchedEffect
        originalTextFields.clear()
        loadedStyle = null
        loadedStyleUrl = styleUrl
        map.setStyle(styleUrl) { style ->
            if (isDisposed.get()) return@setStyle
            QiblaMapStyleHelper.applyStylePreferences(
                style = style,
                layerStyle = currentLayerStyle,
                preferArabicLabels = currentPreferArabic,
                originalTextFields = originalTextFields,
            )
            QiblaMapStyleHelper.setGpsDot(
                style = style,
                gpsFix = currentGpsFix,
                visible = currentShowGpsDot,
            )
            loadedStyle = style
            currentOnStyleLoaded?.invoke(style)
        }
    }

    // Dynamically toggle online-only satellite overlay and Arabic label preference without
    // reloading the base vector style.
    LaunchedEffect(loadedStyle, layerStyle, preferArabicLabels, gpsFix, showGpsDot) {
        val style = loadedStyle ?: return@LaunchedEffect
        QiblaMapStyleHelper.applyStylePreferences(
            style = style,
            layerStyle = layerStyle,
            preferArabicLabels = preferArabicLabels,
            originalTextFields = originalTextFields,
        )
        QiblaMapStyleHelper.setGpsDot(
            style = style,
            gpsFix = gpsFix,
            visible = showGpsDot,
        )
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

    // Explicit camera jumps when Pan/Pin mode is active (free user panning never fights props).
    LaunchedEffect(mapInstance, cameraMoveToken, driveCameraFromProps) {
        if (driveCameraFromProps) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        if (!cameraTarget.isValid()) return@LaunchedEffect
        val safeZoom = if (zoom.isFinite()) {
            zoom.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
        } else {
            QiblaMapConfig.DEFAULT_ZOOM
        }
        val safeBearing = if (bearingDegrees.isFinite()) bearingDegrees else 0.0
        val safeTilt = if (tiltDegrees.isFinite()) tiltDegrees.coerceIn(0.0, 60.0) else 0.0
        val cameraPosition = CameraPosition.Builder()
            .target(LatLng(cameraTarget.latitude, cameraTarget.longitude))
            .zoom(safeZoom)
            .bearing(safeBearing)
            .tilt(safeTilt)
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraPosition))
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

    Box(modifier = modifier.clip(shape)) {
        AndroidView(
            factory = { mapView },
            update = { view ->
                if (enableScroll) {
                    view.setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                } else {
                    view.setOnTouchListener(null)
                }
            },
            modifier = Modifier.matchParentSize(),
        )
    }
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
