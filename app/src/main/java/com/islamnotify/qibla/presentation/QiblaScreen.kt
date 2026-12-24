package com.islamnotify.qibla.presentation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.main.presentation.tightTextStyle
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.data.map.QiblaMapLens
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.ui.theme.ExtendedTheme
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Self-contained Hilt entry point for the unified Qibla screen shell (Stages 4–7).
 *
 * When hosted in the bottom-bar `HorizontalPager`, pass [isActiveTab] so offscreen pages suspend
 * all sensor/connectivity/GPS work, skip portrait locking, and avoid attaching a live `MapView`.
 */
@Composable
fun QiblaRoute(
    isActiveTab: Boolean = true,
    onBack: (() -> Unit)? = null,
    onChangeLocationClick: () -> Unit = {},
    onSwipeLockChanged: (Boolean) -> Unit = {},
    viewModel: QiblaViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()
    var alignmentPulseKey by remember { mutableIntStateOf(0) }
    val currentOnSwipeLockChanged by rememberUpdatedState(onSwipeLockChanged)

    // Lock parent pager swiping while an interactive map is active (including Manual Map no-location state).
    val locksTabSwipe = uiState.isPanPinOpen ||
        uiState.mode == QiblaMode.PAN_PIN ||
        uiState.mode == QiblaMode.MANUAL_MAP
    DisposableEffect(locksTabSwipe, isActiveTab) {
        currentOnSwipeLockChanged(isActiveTab && locksTabSwipe)
        onDispose { currentOnSwipeLockChanged(false) }
    }

    // Lock screen to portrait only while Qibla is active, preserving the pre-lock orientation
    // across Activity recreation so leaving Qibla never traps the whole app in portrait.
    var savedOrientation by rememberSaveable { mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }
    var ownsOrientationLock by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(context, isActiveTab) {
        if (!isActiveTab) {
            return@DisposableEffect onDispose {}
        }
        val activity = context.findActivity()
        if (activity != null) {
            if (!ownsOrientationLock) {
                savedOrientation = activity.requestedOrientation
                ownsOrientationLock = true
            }
            if (activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
        onDispose {
            if (activity != null && ownsOrientationLock && !activity.isChangingConfigurations) {
                activity.requestedOrientation = savedOrientation
                ownsOrientationLock = false
            }
        }
    }

    // A 180-degree display rotation can leave Configuration unchanged.
    DisposableEffect(context, viewModel, isActiveTab) {
        val activity = context.findActivity()
        val displayManager = context.getSystemService(DisplayManager::class.java)
        if (!isActiveTab || activity == null || displayManager == null) {
            return@DisposableEffect onDispose {}
        }
        fun updateRotation() {
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay
            }
            display?.let { viewModel.updateDisplayRotation(it.rotation) }
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) = updateRotation()
        }
        displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        updateRotation()
        onDispose { displayManager.unregisterDisplayListener(listener) }
    }

    LaunchedEffect(isActiveTab, viewModel) {
        if (!isActiveTab) {
            viewModel.revokeManualLockOnInterruption()
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.revokeManualLockOnInterruption()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Keep screen awake ONLY while on active foreground Screen 4 (Qibla / LOCKED),
    // never clearing an unrelated owner's FLAG_KEEP_SCREEN_ON flag.
    val shouldKeepAwake = isActiveTab &&
        uiState.mode == QiblaMode.MANUAL_MAP &&
        uiState.manualMapScreen == ManualMapScreen.QIBLA
    DisposableEffect(context, shouldKeepAwake) {
        val window = context.findActivity()?.window
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        var acquired = false
        if (shouldKeepAwake && window != null) {
            val alreadySet = (window.attributes.flags and flag) != 0
            if (!alreadySet) {
                window.addFlags(flag)
                acquired = true
            }
        }
        onDispose {
            if (acquired && window != null) {
                window.clearFlags(flag)
            }
        }
    }

    LaunchedEffect(lifecycleOwner, viewModel, isActiveTab) {
        if (!isActiveTab) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch { viewModel.collectSensors() }
            launch { viewModel.collectConnectivity() }
            launch { viewModel.loadAppLocationIfPermitted() }
            launch { viewModel.refreshShadowGuidancePeriodically() }
            launch {
                viewModel.hapticEvents.collect {
                    alignmentPulseKey++
                    performSubtleAlignmentTick(context) {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
            }
        }
    }

    val handleGuideBack: (() -> Unit)? = if (uiState.mode == QiblaMode.MANUAL_MAP) {
        {
            if (!viewModel.handleManualGuideBack()) {
                onBack?.invoke()
            }
        }
    } else {
        null
    }

    QiblaScreen(
        uiState = uiState,
        alignmentPulseKey = alignmentPulseKey,
        isActiveTab = isActiveTab,
        onBack = handleGuideBack,
        onChangeLocationClick = {
            viewModel.openPanPin()
            onChangeLocationClick()
        },
        onReturnToManualStep1 = viewModel::returnToManualStep1,
        onManualMapDrag = { delta -> viewModel.onManualMapDrag(delta, driveCamera = true) },
        onManualMapDragLive = { delta -> viewModel.onManualMapDrag(delta, driveCamera = false) },
        onManualMapNudge = viewModel::onManualMapNudge,
        onManualMapGestureStarted = viewModel::onManualMapGestureStarted,
        onManualMapGestureEnded = viewModel::onManualMapGestureEnded,
        onManualMapCameraMoveCancelled = viewModel::onManualMapCameraMoveCancelled,
        onManualLandmarkTapped = viewModel::onManualLandmarkTapped,
        onFlipManualMap180 = viewModel::flipManualMap180,
        onManualChooseNextClicked = viewModel::onManualChooseNextClicked,
        onDismissManualChooseDialog = viewModel::dismissManualChooseGuidanceDialog,
        onContinueManualChooseAnyway = viewModel::continueManualChooseAnyway,
        onReturnFromManualFace = viewModel::returnFromManualFaceToChoose,
        onFinishManualGuide = viewModel::finishManualGuide,
        onConfirmManualStep1 = viewModel::confirmManualStep1,
        onToggleManualGyroGuide = viewModel::toggleManualGyroGuide,
        onManualMapCameraIdle = viewModel::onManualMapCameraIdle,
        onManualMapCameraIdleWithCommand = viewModel::onManualMapCameraIdle,
        onToggleManualMapExpanded = viewModel::toggleManualMapExpanded,
        onZoomManualMapIn = { viewModel.zoomManualMapBy(1.0) },
        onZoomManualMapOut = { viewModel.zoomManualMapBy(-1.0) },
        onToggleManualMapCloseZoom = viewModel::toggleManualMapCloseZoom,
        onResetManualMapNorth = viewModel::resetManualMapNorth,
        onShowMyPositionOnManualMap = viewModel::showMyPositionOnManualMap,
        onRefreshManualMapLocation = viewModel::refreshManualMapLocation,
        onStartManualDraftEdit = viewModel::startManualDraftEdit,
        onCancelManualDraftEdit = viewModel::cancelManualDraftEdit,
        onUseManualDraftForSession = viewModel::useManualDraftForSession,
        onSaveManualDraftAsPin = viewModel::saveManualDraftAsPin,
        onRetryManualMapLoad = viewModel::retryManualMapLoad,
        onManualMapLoadSucceeded = viewModel::onManualMapLoadSucceeded,
        onManualMapLoadTimedOut = viewModel::onManualMapLoadTimedOut,
        onManualMapLoadFailed = viewModel::onManualMapLoadFailed,
        onManualRoadInspected = viewModel::onManualRoadInspected,
        onClearInspectedRoad = viewModel::clearInspectedRoad,
        onEnterManualAlignFromView = viewModel::enterManualAlignFromCurrentView,
        onExitManualAlignToExplore = viewModel::exitManualAlignToExplore,
        onOpenMethodPicker = viewModel::openMethodPicker,
        onCloseMethodPicker = viewModel::closeMethodPicker,
        onSelectMethod = viewModel::selectMethod,
        onDismissSuggestion = viewModel::dismissSuggestion,
        onOpenHelp = { viewModel.openHelp(0) },
        onOpenCalibrationHelp = { viewModel.openHelp(COMPASS_CALIBRATION_STEP_INDEX) },
        onCloseHelp = viewModel::closeHelp,
        onSearchQueryChanged = viewModel::onSearchQueryChanged,
        onSubmitSearch = viewModel::submitSearch,
        onSearchResultSelected = viewModel::onSearchResultSelected,
        onPanPinCameraTargetChanged = viewModel::onPanPinCameraTargetChanged,
        onPanPinDragStateChanged = viewModel::onPanPinDragStateChanged,
        onMovePendingPinToGps = viewModel::movePendingPinToGps,
        onConfirmPinnedLocation = { viewModel.confirmPinnedLocation() },
        onCancelPanPin = viewModel::cancelPanPin,
        onRecenterOnGps = viewModel::recenterOnGps,
    )
}

/**
 * Stateless, responsive Qibla screen matching IslamNotify2's native gradient + rounded
 * parchment sheet architecture (Model A: Suggest & Assist, Never Hijack).
 */
@Composable
fun QiblaScreen(
    uiState: QiblaUiState,
    alignmentPulseKey: Int = 0,
    isActiveTab: Boolean = true,
    onBack: (() -> Unit)? = null,
    onChangeLocationClick: () -> Unit = {},
    onReturnToManualStep1: () -> Unit = {},
    onManualMapDrag: (Double) -> Unit = {},
    onManualMapDragLive: (Double) -> Unit = onManualMapDrag,
    onManualMapNudge: (Double) -> Unit = onManualMapDrag,
    onManualMapGestureStarted: () -> Unit = {},
    onManualMapGestureEnded: (GeoPoint, Double, Double) -> Unit = { _, _, _ -> },
    onManualMapCameraMoveCancelled: (Double, Int) -> Unit = { _, _ -> },
    onManualLandmarkTapped: (GeoPoint) -> Unit = {},
    onFlipManualMap180: () -> Unit = {},
    onManualChooseNextClicked: () -> Unit = {},
    onDismissManualChooseDialog: () -> Unit = {},
    onContinueManualChooseAnyway: () -> Unit = {},
    onReturnFromManualFace: () -> Unit = {},
    onFinishManualGuide: () -> Unit = onReturnToManualStep1,
    onConfirmManualStep1: () -> Unit = {},
    onToggleManualGyroGuide: () -> Unit = {},
    onManualMapCameraIdle: (GeoPoint, Double, Double) -> Unit = { _, _, _ -> },
    onManualMapCameraIdleWithCommand: (GeoPoint, Double, Double, Int?) -> Unit = { t, z, b, _ ->
        onManualMapCameraIdle(t, z, b)
    },
    onToggleManualMapExpanded: () -> Unit = {},
    onZoomManualMapIn: () -> Unit = {},
    onZoomManualMapOut: () -> Unit = {},
    onToggleManualMapCloseZoom: () -> Unit = {},
    onResetManualMapNorth: () -> Unit = {},
    onShowMyPositionOnManualMap: () -> Unit = {},
    onRefreshManualMapLocation: () -> Unit = {},
    onStartManualDraftEdit: () -> Unit = {},
    onCancelManualDraftEdit: () -> Unit = {},
    onUseManualDraftForSession: () -> Unit = {},
    onSaveManualDraftAsPin: () -> Unit = {},
    onRetryManualMapLoad: () -> Unit = {},
    onManualMapLoadSucceeded: () -> Unit = {},
    onManualMapLoadTimedOut: () -> Unit = {},
    onManualMapLoadFailed: () -> Unit = {},
    onManualRoadInspected: (String?, Boolean) -> Unit = { _, _ -> },
    onClearInspectedRoad: () -> Unit = {},
    onEnterManualAlignFromView: () -> Unit = {},
    onExitManualAlignToExplore: () -> Unit = {},
    onOpenMethodPicker: () -> Unit = {},
    onCloseMethodPicker: () -> Unit = {},
    onSelectMethod: (QiblaMode) -> Unit = {},
    onDismissSuggestion: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenCalibrationHelp: () -> Unit = onOpenHelp,
    onCloseHelp: () -> Unit = {},
    onSearchQueryChanged: (String) -> Unit = {},
    onSubmitSearch: () -> Unit = {},
    onSearchResultSelected: (QiblaSearchResult) -> Unit = {},
    onPanPinCameraTargetChanged: (GeoPoint) -> Unit = {},
    onPanPinDragStateChanged: (Boolean) -> Unit = {},
    onMovePendingPinToGps: () -> Unit = {},
    onConfirmPinnedLocation: () -> Unit = {},
    onCancelPanPin: () -> Unit = {},
    onRecenterOnGps: () -> Unit = {},
    mapContent: @Composable (
        target: GeoPoint,
        bearingDeg: Double,
        modifier: Modifier,
    ) -> Unit = { target, bearingDeg, modifier ->
        if (isActiveTab) {
            QiblaMapLens(
                cameraTarget = target,
                bearingDegrees = bearingDeg,
                enableScroll = false,
                enableZoom = true,
                enableRotate = false,
                enableTilt = false,
                showNativeAttribution = false,
                modifier = modifier,
            )
        } else {
            Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        }
    },
    panPinMapContent: @Composable (
        target: GeoPoint,
        zoom: Double,
        cameraMoveToken: Int,
        gpsFix: LocationFix?,
        onCameraMoveStarted: () -> Unit,
        onCameraIdle: (GeoPoint) -> Unit,
        modifier: Modifier,
    ) -> Unit = { target, zoom, cameraMoveToken, gpsFix, onCameraMoveStarted, onCameraIdle, modifier ->
        if (isActiveTab) {
            QiblaMapLens(
                cameraTarget = target,
                shape = RoundedCornerShape(20.dp),
                zoom = zoom,
                bearingDegrees = 0.0,
                enableScroll = true,
                enableZoom = true,
                enableRotate = false,
                enableTilt = false,
                showNativeAttribution = false,
                driveCameraFromProps = false,
                cameraMoveToken = cameraMoveToken,
                gpsFix = gpsFix,
                showGpsDot = true,
                onCameraMoveStarted = onCameraMoveStarted,
                onCameraIdle = { cameraPosition ->
                    val latLng = cameraPosition.target ?: return@QiblaMapLens
                    onCameraIdle(GeoPoint(latLng.latitude, latLng.longitude))
                },
                modifier = modifier,
            )
        } else {
            Box(
                modifier = modifier.background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(20.dp),
                ),
            )
        }
    },
    manualMapContent: (@Composable (
        cameraTarget: GeoPoint,
        zoom: Double,
        bearingDeg: Double,
        cameraMoveToken: Int,
        enableScroll: Boolean,
        enableZoom: Boolean,
        gpsFix: LocationFix?,
        savedPinPoint: GeoPoint?,
        sessionOverridePoint: GeoPoint?,
        landmarkPoint: GeoPoint?,
        onCameraIdle: (GeoPoint, Double, Double) -> Unit,
        onLandmarkClick: ((GeoPoint) -> Unit)?,
        modifier: Modifier,
    ) -> Unit)? = null,
) {
    var originScreenPx by remember { mutableStateOf<PointF?>(null) }

    val resolvedManualMapContent: @Composable (
        cameraTarget: GeoPoint,
        zoom: Double,
        bearingDeg: Double,
        cameraMoveToken: Int,
        enableScroll: Boolean,
        enableZoom: Boolean,
        gpsFix: LocationFix?,
        savedPinPoint: GeoPoint?,
        sessionOverridePoint: GeoPoint?,
        landmarkPoint: GeoPoint?,
        onCameraIdle: (GeoPoint, Double, Double) -> Unit,
        onLandmarkClick: ((GeoPoint) -> Unit)?,
        modifier: Modifier,
    ) -> Unit = manualMapContent ?: { cameraTarget, zoom, bearingDeg, cameraMoveToken, enableScroll, enableZoom, gpsFix, savedPinPoint, sessionOverridePoint, landmarkPoint, onCameraIdle, onLandmarkClick, modifier ->
        if (isActiveTab) {
            QiblaMapLens(
                cameraTarget = cameraTarget,
                shape = RoundedCornerShape(21.dp),
                zoom = zoom,
                bearingDegrees = bearingDeg,
                tiltDegrees = 0.0,
                enableScroll = enableScroll,
                enableZoom = enableZoom,
                enableRotate = false,
                enableTilt = false,
                showNativeAttribution = false,
                driveCameraFromProps = false,
                cameraMoveToken = cameraMoveToken,
                gpsFix = gpsFix,
                showGpsDot = false,
                showManualMarkers = true,
                applyManualMapStyle = true,
                enableRoadInspectionTap = enableScroll && !uiState.isManualDraftEditing,
                retryToken = uiState.manualMapRetryToken,
                savedPinPoint = savedPinPoint,
                sessionOverridePoint = sessionOverridePoint,
                landmarkPoint = landmarkPoint,
                alignGestureMode = uiState.manualMapScreen == ManualMapScreen.CHOOSE,
                alignOriginPoint = uiState.manualMapAlignedOrigin,
                animateCameraMove = uiState.manualMapPendingAnimate,
                cameraCommandId = uiState.manualMapPendingCommandId,
                onDidFinishLoadingMap = onManualMapLoadSucceeded,
                onDidFailLoadingMap = { onManualMapLoadFailed() },
                onRenderError = { onManualMapLoadFailed() },
                onRoadInspected = onManualRoadInspected,
                onOriginScreenProjected = { pt -> originScreenPx = pt },
                onAlignGestureStarted = onManualMapGestureStarted,
                onAlignRotateDelta = onManualMapDragLive,
                onAlignGestureEnded = { cameraPosition ->
                    val latLng = cameraPosition.target ?: return@QiblaMapLens
                    onManualMapGestureEnded(
                        GeoPoint(latLng.latitude, latLng.longitude),
                        cameraPosition.zoom,
                        cameraPosition.bearing,
                    )
                },
                onCameraMoveCancelled = onManualMapCameraMoveCancelled,
                onCameraIdleWithCommand = { cameraPosition, cmdId ->
                    val latLng = cameraPosition.target ?: return@QiblaMapLens
                    onManualMapCameraIdleWithCommand(
                        GeoPoint(latLng.latitude, latLng.longitude),
                        cameraPosition.zoom,
                        cameraPosition.bearing,
                        cmdId,
                    )
                },
                onMapClick = if (onLandmarkClick != null) {
                    { point, _ ->
                        onLandmarkClick(point)
                        true
                    }
                } else {
                    null
                },
                onCameraIdle = { cameraPosition ->
                    val latLng = cameraPosition.target ?: return@QiblaMapLens
                    onCameraIdle(
                        GeoPoint(latLng.latitude, latLng.longitude),
                        cameraPosition.zoom,
                        cameraPosition.bearing,
                    )
                },
                modifier = modifier,
            )
        } else {
            Box(
                modifier = modifier.background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(21.dp),
                ),
            )
        }
    }

    BackHandler(enabled = isActiveTab && (uiState.isPanPinOpen || uiState.mode == QiblaMode.PAN_PIN)) {
        onCancelPanPin()
    }
    BackHandler(
        enabled = isActiveTab &&
            !uiState.isPanPinOpen &&
            uiState.mode == QiblaMode.MANUAL_MAP &&
            (uiState.manualMapScreen != ManualMapScreen.LOCATION ||
                uiState.isManualDraftEditing ||
                uiState.isManualMapExpanded ||
                uiState.isManualChooseGuidanceDialogOpen ||
                uiState.isManualMapOpenedFromCompass),
    ) {
        if (onBack != null) {
            onBack()
        } else {
            when {
                uiState.isManualChooseGuidanceDialogOpen -> onDismissManualChooseDialog()
                uiState.isManualMapExpanded -> onToggleManualMapExpanded()
                uiState.isManualDraftEditing -> onCancelManualDraftEdit()
                uiState.manualMapScreen == ManualMapScreen.QIBLA -> onReturnFromManualFace()
                uiState.manualMapScreen == ManualMapScreen.FACE -> onReturnFromManualFace()
                else -> onExitManualAlignToExplore()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = ExtendedTheme.colors.backgroundGradient))
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            QiblaHeader(
                onBack = onBack,
                onHelpClick = onOpenHelp,
            )

            Box(modifier = Modifier.weight(1f)) {
                // Exact layering from CalendarScreen.kt (subtle scrim underlay under rounded sheet)
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset(y = (-1).dp),
                    color = Color.White.copy(alpha = ExtendedTheme.colors.bg_alpha),
                ) {}

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val sheetWidth = maxWidth
                        val sheetMinHeight = maxHeight
                        val fontScale = LocalDensity.current.fontScale
                        val lensSize = QiblaLayoutMath.computeLensSize(
                            sheetWidth = sheetWidth,
                            sheetHeight = sheetMinHeight,
                        )
                        val panPinMapHeight = QiblaLayoutMath.computePanPinMapHeightDp(
                            sheetHeightDp = sheetMinHeight.value,
                        ).dp
                        val stackButtons = QiblaLayoutMath.shouldStackActionButtons(
                            sheetWidthDp = sheetWidth.value,
                            fontScale = fontScale,
                        )
                        val isCompactHeight = sheetMinHeight < 560.dp
                        val sectionGap = if (isCompactHeight) 8.dp else 12.dp

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .heightIn(min = sheetMinHeight)
                                .padding(
                                    horizontal = QiblaLayoutMath.SHEET_HORIZONTAL_PADDING_DP.dp,
                                    vertical = if (isCompactHeight) 10.dp else 14.dp,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            AnimatedContent(
                                targetState = when {
                                    uiState.isPanPinOpen || uiState.mode == QiblaMode.PAN_PIN -> 2
                                    uiState.mode == QiblaMode.MANUAL_MAP -> 3
                                    !uiState.hasSelectedLocation -> 0
                                    else -> 1
                                },
                                transitionSpec = {
                                    if (targetState == 2 || initialState == 2 || targetState == 3 || initialState == 3) {
                                        // Avoid keeping two live MapViews mounted simultaneously.
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(240)))
                                            .togetherWith(
                                                fadeOut(tween(160)) + scaleOut(targetScale = 0.96f, animationSpec = tween(160)),
                                            )
                                    }
                                },
                                label = "qiblaModeMorph",
                                modifier = Modifier.fillMaxWidth(),
                            ) { bodyKind ->
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    when (bodyKind) {
                                        0 -> EmptyLocationBody(
                                            onChooseLocation = onChangeLocationClick,
                                        )
                                        3 -> QiblaManualMapSection(
                                            uiState = uiState,
                                            availableHeight = sheetMinHeight,
                                            stackButtons = stackButtons,
                                            sectionGap = sectionGap,
                                            originScreenPx = originScreenPx,
                                            onCameraIdle = onManualMapCameraIdle,
                                            onToggleExpanded = onToggleManualMapExpanded,
                                            onZoomIn = onZoomManualMapIn,
                                            onZoomOut = onZoomManualMapOut,
                                            onToggleCloseZoom = onToggleManualMapCloseZoom,
                                            onResetNorth = onResetManualMapNorth,
                                            onShowMyPosition = onShowMyPositionOnManualMap,
                                            onRefreshDeviceLocation = onRefreshManualMapLocation,
                                            onStartDraftEdit = onStartManualDraftEdit,
                                            onCancelDraftEdit = onCancelManualDraftEdit,
                                            onUseDraftForSession = onUseManualDraftForSession,
                                            onSaveDraftAsPin = onSaveManualDraftAsPin,
                                            onRetryMapLoad = onRetryManualMapLoad,
                                            onMapLoadTimedOut = onManualMapLoadTimedOut,
                                            onClearInspectedRoad = onClearInspectedRoad,
                                            onEditPositionClick = onChangeLocationClick,
                                            onEnterAlign = onEnterManualAlignFromView,
                                            onExitAlign = onExitManualAlignToExplore,
                                            onManualMapDrag = onManualMapDrag,
                                            onManualMapNudge = onManualMapNudge,
                                            onLandmarkTapped = onManualLandmarkTapped,
                                            onFlip180 = onFlipManualMap180,
                                            onChooseNextClicked = onManualChooseNextClicked,
                                            onDismissChooseDialog = onDismissManualChooseDialog,
                                            onContinueChooseAnyway = onContinueManualChooseAnyway,
                                            onReturnFromFace = onReturnFromManualFace,
                                            onConfirmManualStep1 = onConfirmManualStep1,
                                            onReturnToManualStep1 = onReturnToManualStep1,
                                            onFinishGuide = onFinishManualGuide,
                                            onOpenMethodPicker = onOpenMethodPicker,
                                            manualMapContent = resolvedManualMapContent,
                                        )
                                        2 -> QiblaPanPinSection(
                                            uiState = uiState,
                                            mapHeight = panPinMapHeight,
                                            stackButtons = stackButtons,
                                            sectionGap = sectionGap,
                                            onSearchQueryChanged = onSearchQueryChanged,
                                            onSubmitSearch = onSubmitSearch,
                                            onSearchResultSelected = onSearchResultSelected,
                                            onPanPinCameraTargetChanged = onPanPinCameraTargetChanged,
                                            onPanPinDragStateChanged = onPanPinDragStateChanged,
                                            onMovePendingPinToGps = onMovePendingPinToGps,
                                            onConfirmLocation = onConfirmPinnedLocation,
                                            onCancel = onCancelPanPin,
                                            panPinMapContent = panPinMapContent,
                                        )
                                        else -> {
                                            // Calm inline turn cue / alignment status pill
                                            QiblaStatusPill(uiState = uiState)

                                            // 2-step manual progress bar
                                            if (uiState.mode == QiblaMode.MANUAL_MAP) {
                                                Spacer(Modifier.height(sectionGap))
                                                ManualStepBar(
                                                    currentStep = uiState.manualStep,
                                                    onSelectStep1 = onReturnToManualStep1,
                                                )
                                            }

                                            Spacer(Modifier.height(sectionGap))

                                            // Central circular lens stage with cardinal ring outside the clip
                                            QiblaLensStage(
                                                uiState = uiState,
                                                lensSize = lensSize,
                                                alignmentPulseKey = alignmentPulseKey,
                                                onManualMapDrag = onManualMapDrag,
                                                mapContent = mapContent,
                                            )

                                            Spacer(Modifier.height(sectionGap))

                                            // Single calm prompt + Kaaba angle line (GPS note is merged into Change location button)
                                            QiblaPromptCard(uiState = uiState)

                                            // Offline interference still offers a 1-tap jump to figure-8 calibration
                                            if (uiState.mode == QiblaMode.HONEST_COMPASS &&
                                                !uiState.hasMapTilesOrInternet &&
                                                (uiState.basicCompassHealth == MagneticHealth.CAUTION ||
                                                    uiState.basicCompassHealth == MagneticHealth.JAMMED)
                                            ) {
                                                Spacer(Modifier.height(8.dp))
                                                OutlinedButton(
                                                    onClick = onOpenCalibrationHelp,
                                                    modifier = Modifier.heightIn(min = 44.dp),
                                                    shape = RoundedCornerShape(12.dp),
                                                    border = BorderStroke(
                                                        1.dp,
                                                        MaterialTheme.colorScheme.outlineVariant,
                                                    ),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.qibla_calibrate_cta),
                                                        color = MaterialTheme.colorScheme.onBackground,
                                                        fontFamily = MainFont,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                }
                                            }

                                            // Calm, dismissible Model A 1-tap suggestion card
                                            AnimatedVisibility(
                                                visible = uiState.suggestion != null,
                                                enter = fadeIn(tween(200)) + expandVertically(),
                                                exit = fadeOut(tween(180)) + shrinkVertically(),
                                            ) {
                                                val activeSuggestion = uiState.suggestion
                                                if (activeSuggestion != null) {
                                                    Column {
                                                        Spacer(Modifier.height(10.dp))
                                                        QiblaSuggestionCard(
                                                            suggestion = activeSuggestion,
                                                            magneticHealth = if (uiState.mode == QiblaMode.HONEST_COMPASS) {
                                                                uiState.basicCompassHealth
                                                            } else {
                                                                uiState.magneticHealth
                                                            },
                                                            showCalibrateAction = uiState.mode == QiblaMode.HONEST_COMPASS &&
                                                                activeSuggestion == QiblaSuggestion.SWITCH_TO_MANUAL_MAP,
                                                            stackActions = stackButtons,
                                                            onCalibrate = onOpenCalibrationHelp,
                                                            onSelectMethod = onSelectMethod,
                                                            onDismiss = onDismissSuggestion,
                                                        )
                                                    }
                                                }
                                            }

                                            Spacer(Modifier.height(sectionGap))

                                            // Responsive action buttons (>= 48dp touch target, stacks when narrow/large font)
                                            QiblaActionButtons(
                                                uiState = uiState,
                                                stackVertically = stackButtons,
                                                onChangeLocationClick = onChangeLocationClick,
                                                onOpenMethodPicker = onOpenMethodPicker,
                                                onReturnToManualStep1 = onReturnToManualStep1,
                                                onConfirmManualStep1 = onConfirmManualStep1,
                                                onToggleManualGyroGuide = onToggleManualGyroGuide,
                                            )

                                            // Clean one-tap Recenter on GPS action when a manual pin overrides a live GPS fix
                                            if (uiState.canRecenterOnGps) {
                                                Spacer(Modifier.height(2.dp))
                                                TextButton(
                                                    onClick = onRecenterOnGps,
                                                    modifier = Modifier.heightIn(min = 42.dp),
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_my_location),
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = stringResource(R.string.qibla_recenter_gps),
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontFamily = MainFont,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                }
                                            }

                                            // In Manual Map mode, keep the single consistent "Other ways" link right underneath
                                            if (uiState.mode == QiblaMode.MANUAL_MAP) {
                                                Spacer(Modifier.height(2.dp))
                                                TextButton(
                                                    onClick = onOpenMethodPicker,
                                                    modifier = Modifier.heightIn(min = 44.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.qibla_other_ways),
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontFamily = MainFont,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Mandatory visible OpenFreeMap attribution footer when map tiles are shown
                                val showsMapTiles = uiState.isPanPinOpen ||
                                    uiState.mode == QiblaMode.PAN_PIN ||
                                    (uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualMapScreen != ManualMapScreen.FACE) ||
                                    (uiState.hasSelectedLocation && uiState.mode == QiblaMode.AUTO_ROTATE_MAP)
                                if (showsMapTiles) {
                                    Text(
                                        text = "\u2066${QiblaMapConfig.requiredAttributionFor()}\u2069",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        fontFamily = MainFont,
                                        fontSize = 10.sp,
                                        lineHeight = 13.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp),
                                    )
                                }

                                Spacer(
                                    Modifier
                                        .then(if (onBack != null) Modifier.navigationBarsPadding() else Modifier)
                                        .height(8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.isMethodPickerOpen) {
        QiblaMethodPickerSheet(
            options = uiState.methodOptions(),
            onSelectMethod = onSelectMethod,
            onDismiss = onCloseMethodPicker,
        )
    }

    if (uiState.isHelpSheetOpen) {
        QiblaTutorialSheet(
            mode = uiState.mode,
            initialStepIndex = uiState.helpInitialStepIndex,
            onDismiss = onCloseHelp,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ----------------------------------------------------------------------------------------- header

@Composable
private fun QiblaHeader(
    onBack: (() -> Unit)?,
    onHelpClick: () -> Unit,
) {
    val onHeader = ExtendedTheme.colors.onHeader
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val (haloScale, haloAlpha) = rememberHelpHaloState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_back_arrow),
                    contentDescription = stringResource(R.string.qibla_back),
                    tint = onHeader,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { scaleX = if (rtl) -1f else 1f },
                )
            }
            Spacer(Modifier.width(4.dp))
        }

        Text(
            text = stringResource(R.string.qibla_title),
            color = onHeader,
            fontFamily = MainFont,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = if (onBack == null) 8.dp else 0.dp),
        )

        // Single borderless `?` help button with subtle expanding white halo (helpPop)
        Box(
            modifier = Modifier.size(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (haloAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .graphicsLayer {
                            scaleX = haloScale
                            scaleY = haloScale
                            alpha = haloAlpha
                        }
                        .border(1.5.dp, onHeader.copy(alpha = 0.72f), CircleShape),
                )
            }
            IconButton(
                onClick = onHelpClick,
                modifier = Modifier.size(44.dp),
            ) {
                HelpCircleIcon(tint = onHeader, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun HelpCircleIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val cd = stringResource(R.string.qibla_help)
    Canvas(
        modifier = modifier.semantics { contentDescription = cd },
    ) {
        val stroke = 2.dp.toPx()
        val r = (size.minDimension - stroke) / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawCircle(
            color = tint,
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = stroke),
        )
        // Question mark hook
        val qPath = Path().apply {
            val s = size.minDimension / 24f
            moveTo(9.4f * s, 9.2f * s)
            cubicTo(9.4f * s, 6.9f * s, 14.6f * s, 6.9f * s, 14.6f * s, 9.6f * s)
            cubicTo(14.6f * s, 11.4f * s, 12f * s, 11.8f * s, 12f * s, 13.8f * s)
        }
        drawPath(
            path = qPath,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(
            color = tint,
            radius = 1.15.dp.toPx(),
            center = Offset(cx, size.height * 0.71f),
        )
    }
}

// ------------------------------------------------------------------------------------ status pill

internal enum class TurnCueKind {
    ALIGNED,
    AT_KAABA,
    ANTIPODAL,
    TURN_LEFT,
    TURN_RIGHT,
    MANUAL_STEP_1,
    MANUAL_LOCKED,
    TILTED,
    SHADOW_READY,
    SHADOW_TOO_HIGH,
    COMPASS_CAUTION,
    COMPASS_JAMMED,
    COMPASS_UNAVAILABLE,
    COMPASS_WAITING,
    COMPASS_LOCATION_NEEDED,
}

@Composable
private fun QiblaStatusPill(uiState: QiblaUiState) {
    val palette = rememberQiblaPalette()
    val cue = resolveTurnCue(uiState)

    val (bg, border, fg, text) = when (cue) {
        TurnCueKind.AT_KAABA -> Quad(
            palette.goodSoft,
            palette.good.copy(alpha = 0.28f),
            palette.good,
            stringResource(R.string.qibla_meta_at_kaaba),
        )
        TurnCueKind.ANTIPODAL -> Quad(
            palette.goodSoft,
            palette.good.copy(alpha = 0.28f),
            palette.good,
            stringResource(R.string.qibla_meta_antipodal),
        )
        TurnCueKind.TILTED -> Quad(
            palette.cautionSoft,
            palette.caution.copy(alpha = 0.28f),
            palette.caution,
            stringResource(R.string.qibla_hold_flat),
        )
        TurnCueKind.ALIGNED -> Quad(
            palette.goodSoft,
            palette.good.copy(alpha = 0.28f),
            palette.good,
            stringResource(R.string.qibla_facing),
        )
        TurnCueKind.TURN_LEFT -> Quad(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurface,
            stringResource(R.string.qibla_turn_left),
        )
        TurnCueKind.TURN_RIGHT -> Quad(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurface,
            stringResource(R.string.qibla_turn_right),
        )
        TurnCueKind.MANUAL_STEP_1 -> Quad(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            MaterialTheme.colorScheme.primary.copy(alpha = 0.26f),
            MaterialTheme.colorScheme.primary,
            stringResource(R.string.qibla_manual_step_1_pill),
        )
        TurnCueKind.MANUAL_LOCKED -> Quad(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.qibla_manual_step_2_locked_pill),
        )
        TurnCueKind.SHADOW_READY -> Quad(
            palette.cautionSoft,
            palette.caution.copy(alpha = 0.28f),
            palette.caution,
            stringResource(R.string.qibla_shadow_pill),
        )
        TurnCueKind.SHADOW_TOO_HIGH -> Quad(
            palette.cautionSoft,
            palette.caution.copy(alpha = 0.35f),
            palette.caution,
            stringResource(R.string.qibla_shadow_too_high_pill),
        )
        TurnCueKind.COMPASS_CAUTION -> Quad(
            palette.cautionSoft,
            palette.caution.copy(alpha = 0.30f),
            palette.caution,
            stringResource(R.string.qibla_compass_caution_pill),
        )
        TurnCueKind.COMPASS_JAMMED -> Quad(
            palette.terraSoft,
            palette.terra.copy(alpha = 0.32f),
            palette.terra,
            stringResource(R.string.qibla_compass_jammed_pill),
        )
        TurnCueKind.COMPASS_UNAVAILABLE -> Quad(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.qibla_compass_unavailable_pill),
        )
        TurnCueKind.COMPASS_WAITING, TurnCueKind.COMPASS_LOCATION_NEEDED -> Quad(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(
                if (cue == TurnCueKind.COMPASS_WAITING) R.string.qibla_compass_waiting
                else R.string.qibla_compass_location_needed,
            ),
        )
    }

    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val showLeftArrow = cue == TurnCueKind.TURN_LEFT
    val showRightArrow = cue == TurnCueKind.TURN_RIGHT
    // Keep turn arrows strictly on their matching physical screen edge even in RTL locales
    val startArrowPointsRight: Boolean? = when {
        showLeftArrow && !isRtl -> false
        showRightArrow && isRtl -> true
        else -> null
    }
    val endArrowPointsRight: Boolean? = when {
        showRightArrow && !isRtl -> true
        showLeftArrow && isRtl -> false
        else -> null
    }

    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (startArrowPointsRight != null) {
                SmallDirectionArrow(pointRight = startArrowPointsRight, tint = palette.good)
            } else if (cue == TurnCueKind.ALIGNED || cue == TurnCueKind.AT_KAABA || cue == TurnCueKind.ANTIPODAL) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(palette.good, CircleShape),
                )
            }
            Text(
                text = text,
                color = fg,
                fontFamily = MainFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = tightTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (endArrowPointsRight != null) {
                SmallDirectionArrow(pointRight = endArrowPointsRight, tint = palette.good)
            }
        }
    }
}

@Composable
private fun SmallDirectionArrow(
    pointRight: Boolean,
    tint: Color,
) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(w * 0.14f, h / 2f),
            end = Offset(w * 0.86f, h / 2f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        val chevron = Path().apply {
            if (pointRight) {
                moveTo(w * 0.56f, h * 0.22f)
                lineTo(w * 0.86f, h / 2f)
                lineTo(w * 0.56f, h * 0.78f)
            } else {
                moveTo(w * 0.44f, h * 0.22f)
                lineTo(w * 0.14f, h / 2f)
                lineTo(w * 0.44f, h * 0.78f)
            }
        }
        drawPath(
            path = chevron,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

internal fun resolveTurnCue(uiState: QiblaUiState): TurnCueKind {
    val arrowDeg = uiState.relativeArrowDeg
    val isLiveMagMode = uiState.mode == QiblaMode.AUTO_ROTATE_MAP || uiState.mode == QiblaMode.HONEST_COMPASS
    val isBasic = uiState.mode == QiblaMode.HONEST_COMPASS
    val health = if (isBasic) uiState.basicCompassHealth else uiState.magneticHealth
    return when {
        isBasic && uiState.isCompassLocationRefreshing -> TurnCueKind.COMPASS_WAITING
        isBasic && !uiState.hasCompassLocation -> TurnCueKind.COMPASS_LOCATION_NEEDED
        isBasic && (uiState.bearingResult == QiblaBearingResult.AtKaaba ||
            uiState.bearingResult == QiblaBearingResult.Antipodal) &&
            uiState.compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG -> TurnCueKind.COMPASS_CAUTION
        uiState.bearingResult is QiblaBearingResult.AtKaaba -> TurnCueKind.AT_KAABA
        uiState.bearingResult is QiblaBearingResult.Antipodal -> TurnCueKind.ANTIPODAL
        uiState.mode == QiblaMode.SHADOW_MATCH && uiState.isSunTooHigh -> TurnCueKind.SHADOW_TOO_HIGH
        uiState.mode == QiblaMode.SHADOW_MATCH -> TurnCueKind.SHADOW_READY
        isLiveMagMode && !uiState.hasMagnetometer -> TurnCueKind.COMPASS_UNAVAILABLE
        isBasic && uiState.isTooTilted && uiState.hasCurrentCompassHeading -> TurnCueKind.TILTED
        isBasic && health == MagneticHealth.UNAVAILABLE -> TurnCueKind.COMPASS_WAITING
        isLiveMagMode && health == MagneticHealth.JAMMED ->
            TurnCueKind.COMPASS_JAMMED
        isLiveMagMode && health == MagneticHealth.CAUTION ->
            TurnCueKind.COMPASS_CAUTION
        uiState.isTooTilted &&
            (
                uiState.mode == QiblaMode.AUTO_ROTATE_MAP ||
                    uiState.mode == QiblaMode.HONEST_COMPASS ||
                    uiState.isManualGuideActive
                ) -> TurnCueKind.TILTED
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 1 -> TurnCueKind.MANUAL_STEP_1
        uiState.mode == QiblaMode.MANUAL_MAP && !uiState.isManualGuideActive -> TurnCueKind.MANUAL_LOCKED
        uiState.isAligned &&
            (!isLiveMagMode || uiState.isLiveHeadingTrustworthy) -> TurnCueKind.ALIGNED
        arrowDeg == null -> TurnCueKind.COMPASS_UNAVAILABLE
        arrowDeg >= 0.0 -> TurnCueKind.TURN_RIGHT
        else -> TurnCueKind.TURN_LEFT
    }
}

// ------------------------------------------------------------------------------- manual stepper

@Composable
private fun ManualStepBar(
    currentStep: Int,
    onSelectStep1: () -> Unit,
) {
    val palette = rememberQiblaPalette()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StepChip(
                stepNumber = "1",
                label = stringResource(R.string.qibla_manual_step_1),
                isActive = currentStep == 1,
                isDone = currentStep > 1,
                doneColor = palette.good,
                onClick = onSelectStep1,
                modifier = Modifier.weight(1f),
            )
            StepChip(
                stepNumber = "2",
                label = stringResource(R.string.qibla_manual_step_2),
                isActive = currentStep == 2,
                isDone = false,
                doneColor = palette.good,
                onClick = null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StepChip(
    stepNumber: String,
    label: String,
    isActive: Boolean,
    isDone: Boolean,
    doneColor: Color,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val bg = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent
    val badgeBg = when {
        isDone -> doneColor
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when {
        isDone || isActive -> Color.White
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier,
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .background(badgeBg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isDone) "✓" else stepNumber,
                color = badgeFg,
                fontFamily = MainFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = tightTextStyle,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 12.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ------------------------------------------------------------------------------------ lens stage

@Composable
private fun QiblaLensStage(
    uiState: QiblaUiState,
    lensSize: Dp,
    alignmentPulseKey: Int,
    onManualMapDrag: (Double) -> Unit,
    mapContent: @Composable (
        target: GeoPoint,
        bearingDeg: Double,
        modifier: Modifier,
    ) -> Unit,
) {
    val palette = rememberQiblaPalette()
    val stageSize = QiblaLayoutMath.computeStageHeightDp(lensSize.value).dp
    val isManualStep1 = uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 1
    val isFallbackMode = uiState.mode == QiblaMode.SHADOW_MATCH || uiState.mode == QiblaMode.HONEST_COMPASS
    val isLiveMagMode = uiState.mode == QiblaMode.AUTO_ROTATE_MAP || uiState.mode == QiblaMode.HONEST_COMPASS
    val isLiveTrustworthy = !isLiveMagMode || uiState.isLiveHeadingTrustworthy
    val isEffectiveAligned = uiState.isAligned &&
        !uiState.isTooTilted &&
        uiState.mode != QiblaMode.SHADOW_MATCH &&
        isLiveTrustworthy
    val targetConeColor = when (uiState.magneticHealth) {
        MagneticHealth.CAUTION -> palette.caution
        MagneticHealth.JAMMED, MagneticHealth.UNAVAILABLE -> palette.terra
        MagneticHealth.CLEAN -> palette.goodGlow
    }
    val liveConeColor by animateColorAsState(
        targetValue = targetConeColor,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "liveConeColor",
    )
    val animatedLiveConeHalfAngle by animateFloatAsState(
        targetValue = if (uiState.showLiveConfidenceCone) uiState.confidenceConeHalfAngleDeg else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "liveConeHalfAngle",
    )
    val animatedLiveConeAlpha by animateFloatAsState(
        targetValue = if (uiState.showLiveConfidenceCone) 1f else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "liveConeAlpha",
    )
    val targetLiveArrowAccent = when {
        uiState.mode == QiblaMode.AUTO_ROTATE_MAP && !uiState.isLiveHeadingTrustworthy -> targetConeColor
        isEffectiveAligned -> palette.goodGlow
        else -> palette.good
    }
    val liveArrowAccent by animateColorAsState(
        targetValue = targetLiveArrowAccent,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "liveArrowAccent",
    )
    val compassHealth = if (uiState.mode == QiblaMode.HONEST_COMPASS) {
        uiState.basicCompassHealth
    } else {
        uiState.magneticHealth
    }
    val targetBorderColor = when {
        isEffectiveAligned -> palette.goodGlow
        isLiveMagMode && uiState.hasMagnetometer &&
            compassHealth == MagneticHealth.JAMMED -> palette.terra.copy(alpha = 0.55f)
        isLiveMagMode && uiState.hasMagnetometer &&
            compassHealth == MagneticHealth.CAUTION -> palette.caution.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "lensBorderColor",
    )
    val borderWidth = if (isEffectiveAligned) 3.dp else 1.5.dp
    val target = uiState.locationState.selectedLocation
    if (!isFallbackMode && target == null) return
    val compassCd = stringResource(
        when (uiState.mode) {
            QiblaMode.SHADOW_MATCH -> R.string.qibla_shadow_cd
            QiblaMode.HONEST_COMPASS -> R.string.qibla_compass_offline_cd
            else -> R.string.qibla_compass_cd
        },
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Outer stage Box so the cardinal ring lives OUTSIDE the circular clip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stageSize),
            contentAlignment = Alignment.Center,
        ) {
            // Subtle rotating True North cardinal ring outside bezel (smoothly fades instead of popping when tilted)
            val ringAlpha by animateFloatAsState(
                targetValue = if (uiState.mode != QiblaMode.HONEST_COMPASS || uiState.canShowBasicCompassDirection) 1f else 0f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                label = "cardinalRingAlpha",
            )
            if (ringAlpha > 0.01f) {
                Box(modifier = Modifier.graphicsLayer { alpha = ringAlpha }) {
                    TrueNorthCardinalRing(
                        activeHeadingDeg = uiState.activeHeadingDeg.toFloat(),
                        lensSize = lensSize,
                    )
                }
            }

            // Calm expanding pulse ring on alignment transition (only when genuinely aligned)
            AlignmentRippleRing(
                triggerKey = if (isEffectiveAligned) alignmentPulseKey else 0,
                lensSize = lensSize,
            )

            // Circular clipped lens with rim glow
            Box(
                modifier = Modifier
                    .size(lensSize)
                    .shadow(
                        elevation = if (isEffectiveAligned) 16.dp else 8.dp,
                        shape = CircleShape,
                        ambientColor = if (isEffectiveAligned) palette.goodGlow else Color.Black,
                        spotColor = if (isEffectiveAligned) palette.goodGlow else Color.Black,
                    )
                    .clip(CircleShape)
                    .border(borderWidth, borderColor, CircleShape)
                    .semantics { contentDescription = compassCd },
                contentAlignment = Alignment.Center,
            ) {
                when (uiState.mode) {
                    QiblaMode.SHADOW_MATCH -> {
                        ShadowMatchDialContent(
                            uiState = uiState,
                            lensSize = lensSize,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    QiblaMode.HONEST_COMPASS -> {
                        HonestCompassDialContent(
                            uiState = uiState,
                            lensSize = lensSize,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    else -> {
                        // MapLibre TextureView-backed map lens
                        mapContent(
                            target!!,
                            uiState.activeHeadingDeg,
                            Modifier.fillMaxSize(),
                        )

                        // Step 1 drag-to-rotate touch overlay (strictly disabled in Step 2!)
                        if (isManualStep1) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(lensSize) {
                                        var prevAngleDeg: Double? = null
                                        detectDragGestures(
                                            onDragStart = { start ->
                                                val cx = size.width / 2f
                                                val cy = size.height / 2f
                                                prevAngleDeg = Math.toDegrees(
                                                    atan2((start.y - cy).toDouble(), (start.x - cx).toDouble()),
                                                )
                                            },
                                            onDragEnd = { prevAngleDeg = null },
                                            onDragCancel = { prevAngleDeg = null },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val cx = size.width / 2f
                                                val cy = size.height / 2f
                                                val currAngleDeg = Math.toDegrees(
                                                    atan2(
                                                        (change.position.y - cy).toDouble(),
                                                        (change.position.x - cx).toDouble(),
                                                    ),
                                                )
                                                val prev = prevAngleDeg
                                                if (prev != null) {
                                                    var delta = currAngleDeg - prev
                                                    if (delta > 180.0) delta -= 360.0
                                                    if (delta < -180.0) delta += 360.0
                                                    // Negate so the map visually sticks under the finger
                                                    onManualMapDrag(-delta)
                                                }
                                                prevAngleDeg = currAngleDeg
                                            },
                                        )
                                    },
                            )
                        }

                        // Rotating Qibla arrow + honest confidence cone when interference is present in Live Compass
                        val arrowRotation = uiState.relativeArrowDeg
                        if (arrowRotation != null) {
                            if (uiState.mode == QiblaMode.AUTO_ROTATE_MAP &&
                                animatedLiveConeHalfAngle > 0.5f &&
                                animatedLiveConeAlpha > 0.01f
                            ) {
                                LiveConfidenceConeOverlay(
                                    arrowRotationDeg = arrowRotation.toFloat(),
                                    coneHalfAngleDeg = animatedLiveConeHalfAngle,
                                    coneColor = liveConeColor,
                                    alphaMultiplier = animatedLiveConeAlpha,
                                )
                            }
                            QiblaArrowOverlay(
                                arrowRotationDeg = arrowRotation.toFloat(),
                                lensSize = lensSize,
                                isAligned = isEffectiveAligned,
                                accentColor = if (uiState.mode == QiblaMode.AUTO_ROTATE_MAP) liveArrowAccent else null,
                            )
                        }

                        // User dot at the center
                        UserCenterDot(isAligned = isEffectiveAligned)

                        // Drag hint pill inside bottom of circle during Manual Step 1
                        if (isManualStep1) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text(
                                    text = stringResource(R.string.qibla_manual_drag_hint),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = MainFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                // Gentle "Hold phone flat" TiltGuard overlay (fades smoothly so content never pops)
                val showTiltOverlay = uiState.isTooTilted &&
                    (
                        uiState.mode == QiblaMode.AUTO_ROTATE_MAP ||
                            (
                                uiState.mode == QiblaMode.HONEST_COMPASS &&
                                    uiState.hasMagnetometer &&
                                    uiState.hasCurrentCompassHeading &&
                                    uiState.hasCompassLocation
                                ) ||
                            uiState.isManualGuideActive
                        )
                androidx.compose.animation.AnimatedVisibility(
                    visible = showTiltOverlay,
                    enter = fadeIn(tween(240, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(200, easing = FastOutSlowInEasing)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            LevelPhoneIllustration()
                            Text(
                                text = stringResource(R.string.qibla_hold_flat),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = MainFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }

            // Fixed top pointer triangle outside the lens clip
            TopPhonePointer(
                lensSize = lensSize,
                isAligned = isEffectiveAligned,
            )
        }
    }
}

// ------------------------------------------------------------------------------- prompt & buttons

@Composable
private fun QiblaSuggestionCard(
    suggestion: QiblaSuggestion,
    magneticHealth: MagneticHealth,
    showCalibrateAction: Boolean,
    stackActions: Boolean,
    onCalibrate: () -> Unit,
    onSelectMethod: (QiblaMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = rememberQiblaPalette()
    val isJammed = suggestion == QiblaSuggestion.SWITCH_TO_MANUAL_MAP &&
        magneticHealth == MagneticHealth.JAMMED
    val isCautionMetal = suggestion == QiblaSuggestion.SWITCH_TO_MANUAL_MAP &&
        magneticHealth == MagneticHealth.CAUTION
    val bgColor = if (isJammed) palette.terraSoft else palette.cautionSoft
    val accentColor = if (isJammed) palette.terra else palette.caution

    val messageRes = when (suggestion) {
        QiblaSuggestion.SWITCH_TO_MANUAL_MAP -> if (isCautionMetal) {
            R.string.qibla_suggest_caution_title
        } else {
            R.string.qibla_suggest_metal_title
        }
        QiblaSuggestion.OFFLINE_USE_SHADOW,
        QiblaSuggestion.OFFLINE_USE_COMPASS,
        QiblaSuggestion.OFFLINE_LIMITED_MAP,
        -> R.string.qibla_suggest_offline_title
    }
    val ctaConfig: Pair<Int, QiblaMode>? = when (suggestion) {
        QiblaSuggestion.SWITCH_TO_MANUAL_MAP -> R.string.qibla_suggest_align_map_cta to QiblaMode.MANUAL_MAP
        QiblaSuggestion.OFFLINE_USE_COMPASS -> R.string.qibla_suggest_use_compass_cta to QiblaMode.HONEST_COMPASS
        QiblaSuggestion.OFFLINE_USE_SHADOW,
        QiblaSuggestion.OFFLINE_LIMITED_MAP,
        -> null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = if (ctaConfig != null) 12.dp else 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(messageRes),
                    color = accentColor,
                    fontFamily = MainFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.qibla_suggest_dismiss_cd),
                        tint = accentColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (ctaConfig != null) {
                Spacer(Modifier.height(4.dp))
                val renderPrimaryCta: @Composable (Modifier) -> Unit = { modifier ->
                    Button(
                        onClick = { onSelectMethod(ctaConfig.second) },
                        modifier = modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(ctaConfig.first),
                            fontFamily = MainFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val renderCalibrateCta: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedButton(
                        onClick = onCalibrate,
                        modifier = modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.qibla_calibrate_cta),
                            color = accentColor,
                            fontFamily = MainFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (showCalibrateAction) {
                    if (stackActions) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            renderPrimaryCta(Modifier.fillMaxWidth())
                            renderCalibrateCta(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            renderCalibrateCta(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            renderPrimaryCta(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                } else {
                    renderPrimaryCta(
                        Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QiblaPromptCard(uiState: QiblaUiState) {
    val city = uiState.locationLabel?.takeIf { it.isNotBlank() }
    val bearingDegInt = uiState.qiblaBearingDeg?.roundToInt()?.rem(360)
    val arrowDeg = uiState.relativeArrowDeg
    val isBasic = uiState.mode == QiblaMode.HONEST_COMPASS
    val cue = resolveTurnCue(uiState)

    val hasSuggestionBanner = uiState.suggestion == QiblaSuggestion.SWITCH_TO_MANUAL_MAP &&
        isBasic &&
        (uiState.basicCompassHealth == MagneticHealth.CAUTION ||
            uiState.basicCompassHealth == MagneticHealth.JAMMED)

    val title = when {
        cue == TurnCueKind.AT_KAABA -> stringResource(R.string.qibla_meta_at_kaaba)
        cue == TurnCueKind.ANTIPODAL -> stringResource(R.string.qibla_meta_antipodal)
        uiState.mode == QiblaMode.SHADOW_MATCH && uiState.isSunTooHigh ->
            stringResource(R.string.qibla_shadow_too_high_note)
        uiState.mode == QiblaMode.SHADOW_MATCH ->
            stringResource(R.string.qibla_shadow_title)
        isBasic && cue == TurnCueKind.COMPASS_LOCATION_NEEDED ->
            stringResource(R.string.qibla_compass_location_guidance)
        isBasic && cue == TurnCueKind.COMPASS_WAITING ->
            stringResource(R.string.qibla_compass_checking_guidance)
        isBasic && cue == TurnCueKind.COMPASS_UNAVAILABLE ->
            stringResource(R.string.qibla_compass_unavailable_notice)
        hasSuggestionBanner ->
            if (city != null && bearingDegInt != null) {
                stringResource(R.string.qibla_meta_city_bearing, city, bearingDegInt)
            } else if (bearingDegInt != null) {
                stringResource(R.string.qibla_meta_bearing_only, bearingDegInt)
            } else {
                stringResource(R.string.qibla_compass_caution_guidance)
            }
        isBasic && cue == TurnCueKind.TILTED -> stringResource(R.string.qibla_hold_flat)
        isBasic && cue == TurnCueKind.COMPASS_CAUTION && uiState.compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG ->
            stringResource(R.string.qibla_compass_location_accuracy)
        isBasic && cue == TurnCueKind.COMPASS_CAUTION ->
            stringResource(R.string.qibla_compass_caution_guidance)
        isBasic && cue == TurnCueKind.COMPASS_JAMMED ->
            stringResource(R.string.qibla_compass_interference_guidance)
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 1 ->
            stringResource(R.string.qibla_manual_step_1_title)
        uiState.mode == QiblaMode.MANUAL_MAP && !uiState.isManualGuideActive ->
            if (uiState.hasRealGyroscope) stringResource(R.string.qibla_manual_step_2_locked_title)
            else stringResource(R.string.qibla_manual_step_2_no_gyro_title)
        uiState.isAligned -> stringResource(R.string.qibla_auto_aligned_title)
        arrowDeg == null -> stringResource(R.string.qibla_compass_unavailable_notice)
        arrowDeg >= 0.0 -> stringResource(R.string.qibla_auto_turn_right_title)
        else -> stringResource(R.string.qibla_auto_turn_left_title)
    }

    val meta = when {
        cue == TurnCueKind.COMPASS_LOCATION_NEEDED ||
            cue == TurnCueKind.COMPASS_WAITING ||
            cue == TurnCueKind.COMPASS_UNAVAILABLE -> ""
        hasSuggestionBanner -> ""
        isBasic && cue == TurnCueKind.TILTED -> when {
            city != null && bearingDegInt != null ->
                stringResource(R.string.qibla_meta_city_bearing, city, bearingDegInt)
            bearingDegInt != null ->
                stringResource(R.string.qibla_meta_bearing_only, bearingDegInt)
            else -> ""
        }
        uiState.mode == QiblaMode.HONEST_COMPASS &&
            uiState.hasMagnetometer &&
            uiState.basicCompassHealth == MagneticHealth.CLEAN -> {
            if (city != null && bearingDegInt != null) {
                stringResource(R.string.qibla_compass_clean_meta_city, city, bearingDegInt)
            } else {
                stringResource(R.string.qibla_compass_clean_meta)
            }
        }
        uiState.mode == QiblaMode.HONEST_COMPASS &&
            uiState.hasMagnetometer &&
            (uiState.basicCompassHealth == MagneticHealth.CAUTION ||
                uiState.basicCompassHealth == MagneticHealth.JAMMED) -> {
            when {
                city != null && bearingDegInt != null ->
                    stringResource(R.string.qibla_meta_city_bearing, city, bearingDegInt)
                bearingDegInt != null ->
                    stringResource(R.string.qibla_meta_bearing_only, bearingDegInt)
                else -> ""
            }
        }
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 1 -> {
            when {
                city != null && bearingDegInt != null ->
                    stringResource(R.string.qibla_manual_step_1_meta_city, city, bearingDegInt)
                bearingDegInt != null ->
                    stringResource(R.string.qibla_manual_step_1_meta, bearingDegInt)
                else -> ""
            }
        }
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 2 && uiState.isManualGuideActive -> {
            if (city != null) stringResource(R.string.qibla_manual_step_2_guide_meta_city, city)
            else stringResource(R.string.qibla_manual_step_2_guide_meta)
        }
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 2 && !uiState.hasRealGyroscope -> {
            if (city != null) stringResource(R.string.qibla_manual_step_2_no_gyro_meta_city, city)
            else stringResource(R.string.qibla_manual_step_2_no_gyro_meta)
        }
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 2 -> {
            if (city != null) stringResource(R.string.qibla_manual_step_2_locked_meta_city, city)
            else stringResource(R.string.qibla_manual_step_2_locked_meta)
        }
        bearingDegInt != null -> {
            if (city != null) stringResource(R.string.qibla_meta_city_bearing, city, bearingDegInt)
            else stringResource(R.string.qibla_meta_bearing_only, bearingDegInt)
        }
        else -> city.orEmpty()
    }

    // Reserve steady 2-line height during live compass modes so tilting never jumps the layout
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isBasic) Modifier.heightIn(min = 44.dp) else Modifier)
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = MainFont,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            lineHeight = 21.sp,
            minLines = if (isBasic && !hasSuggestionBanner) 2 else 1,
        )
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = MainFont,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center,
                lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun QiblaActionButtons(
    uiState: QiblaUiState,
    stackVertically: Boolean,
    onChangeLocationClick: () -> Unit,
    onOpenMethodPicker: () -> Unit,
    onReturnToManualStep1: () -> Unit,
    onConfirmManualStep1: () -> Unit,
    onToggleManualGyroGuide: () -> Unit,
) {
    val isManualStep2 = uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 2
    val needsLocation = resolveTurnCue(uiState) == TurnCueKind.COMPASS_LOCATION_NEEDED
    val secondaryLabel = stringResource(
        when {
            isManualStep2 -> R.string.qibla_adjust_map
            needsLocation -> R.string.qibla_other_ways
            else -> R.string.qibla_change_location
        },
    )
    val secondaryAction = when {
        isManualStep2 -> onReturnToManualStep1
        needsLocation -> onOpenMethodPicker
        else -> onChangeLocationClick
    }

    val isOtherWaysPrimarySlot = !needsLocation && uiState.mode != QiblaMode.MANUAL_MAP
    val primaryConfig: Pair<String, () -> Unit>? = when {
        needsLocation -> stringResource(R.string.qibla_set_location) to onChangeLocationClick
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 1 ->
            stringResource(R.string.qibla_done_aligning) to onConfirmManualStep1
        isManualStep2 && uiState.hasRealGyroscope -> {
            val label = stringResource(
                if (uiState.isManualGuideActive) R.string.qibla_stop_guide
                else R.string.qibla_guide_me_to_turn,
            )
            label to onToggleManualGyroGuide
        }
        isManualStep2 -> null
        else -> stringResource(R.string.qibla_other_ways) to onOpenMethodPicker
    }

    val palette = rememberQiblaPalette()
    val hasGpsNote = !isManualStep2 && !needsLocation &&
        (uiState.showWeakGpsChip || uiState.showApproximateLocationChip)
    val gpsNoteText = when {
        uiState.showWeakGpsChip -> {
            val meters = uiState.locationState.gpsFix?.accuracyMeters?.roundToInt() ?: 0
            stringResource(R.string.qibla_gps_btn_note_weak, meters)
        }
        uiState.showApproximateLocationChip ->
            stringResource(R.string.qibla_gps_btn_note_approx)
        else -> null
    }

    val renderSecondary: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedButton(
            onClick = secondaryAction,
            modifier = modifier.heightIn(min = if (hasGpsNote) 56.dp else 48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                width = 1.dp,
                color = if (hasGpsNote) palette.caution.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outlineVariant,
            ),
            contentPadding = PaddingValues(
                horizontal = 12.dp,
                vertical = if (hasGpsNote) 7.dp else 10.dp,
            ),
        ) {
            if (!isManualStep2 && !needsLocation) {
                Icon(
                    painter = painterResource(
                        if (hasGpsNote) R.drawable.ic_my_location else R.drawable.ic_location_pin,
                    ),
                    contentDescription = null,
                    tint = if (hasGpsNote) palette.caution else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = secondaryLabel,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontFamily = MainFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hasGpsNote && gpsNoteText != null) {
                    Text(
                        text = gpsNoteText,
                        color = palette.caution,
                        fontFamily = MainFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = tightTextStyle,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    val renderPrimary: @Composable (Pair<String, () -> Unit>, Modifier) -> Unit = { config, modifier ->
        if (isOtherWaysPrimarySlot) {
            // Keep "Other ways" visually calm/neutral so it never competes with primary actions like "Use Map"
            OutlinedButton(
                onClick = config.second,
                modifier = modifier.heightIn(min = if (hasGpsNote) 56.dp else 48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = config.first,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontFamily = MainFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Button(
                onClick = config.second,
                modifier = modifier.heightIn(min = if (hasGpsNote) 56.dp else 48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = config.first,
                    fontFamily = MainFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (stackVertically && primaryConfig != null) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            renderPrimary(primaryConfig, Modifier.fillMaxWidth())
            renderSecondary(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            renderSecondary(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            if (primaryConfig != null) {
                renderPrimary(
                    primaryConfig,
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------------ empty state

@Composable
private fun EmptyLocationBody(
    onChooseLocation: () -> Unit,
) {
    val palette = rememberQiblaPalette()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        ) {
            Text(
                text = stringResource(R.string.qibla_empty_pill),
                color = MaterialTheme.colorScheme.primary,
                fontFamily = MainFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        Spacer(Modifier.height(22.dp))

        Box(
            modifier = Modifier
                .size(104.dp)
                .background(palette.goodSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            KaabaMedallion(size = 54.dp, isAligned = true)
        }

        Spacer(Modifier.height(22.dp))

        Text(
            text = stringResource(R.string.qibla_empty_title),
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = MainFont,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.qibla_empty_subtitle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onChooseLocation,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .heightIn(min = 50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text(
                text = stringResource(R.string.qibla_choose_location),
                fontFamily = MainFont,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// --------------------------------------------------------------------------------------- helpers

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private fun performSubtleAlignmentTick(
    context: Context,
    fallback: () -> Unit,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                    ?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                val effect = if (vibrator.hasAmplitudeControl()) {
                    // Modern linear actuators render EFFECT_CLICK cleanly and distinctly.
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                } else {
                    // Budget ERM motors (e.g., Galaxy A13) drop 12 ms EFFECT_TICK pulses below perception.
                    VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
                return
            }
        } catch (_: Throwable) {
            // Fall through to Compose HapticFeedback
        }
    }
    fallback()
}
