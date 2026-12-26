package com.islamnotify.qibla.presentation

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var alignmentPulseKey by remember { mutableIntStateOf(0) }
    val currentOnSwipeLockChanged by rememberUpdatedState(onSwipeLockChanged)

    // Explicit tap-only recovery launchers for the Location Picker hint banner (zero startup nag).
    var pendingPermAskStartedAt by remember { mutableStateOf(0L) }
    var pendingPermHadRationale by remember { mutableStateOf(false) }
    val appSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.selectPanPinGpsMode()
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.selectPanPinGpsMode()
        } else {
            val activity = context.findActivity()
            val rationaleAfter = activity != null && (
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION) ||
                    ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            val elapsedMs = SystemClock.elapsedRealtime() - pendingPermAskStartedAt
            if (!pendingPermHadRationale && !rationaleAfter && elapsedMs < 350L) {
                try {
                    appSettingsLauncher.launch(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.fromParts("package", context.packageName, null)),
                    )
                } catch (_: ActivityNotFoundException) {
                    // No settings app available; keep inline NO_PERMISSION banner visible.
                }
            }
        }
    }
    val locationSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.selectPanPinGpsMode()
    }
    val locationHintActionLabel = when (uiState.panPinGpsFeedback) {
        ManualLocationRefreshStatus.NO_PERMISSION -> stringResource(R.string.qibla_loc_action_allow)
        ManualLocationRefreshStatus.LOCATION_OFF -> stringResource(R.string.qibla_loc_action_turn_on)
        else -> null
    }
    val onLocationHintAction: (() -> Unit)? = when (uiState.panPinGpsFeedback) {
        ManualLocationRefreshStatus.NO_PERMISSION -> {
            {
                val activity = context.findActivity()
                pendingPermHadRationale = activity != null && (
                    ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION) ||
                        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
                    )
                pendingPermAskStartedAt = SystemClock.elapsedRealtime()
                try {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                } catch (_: ActivityNotFoundException) {
                    // Keep inline NO_PERMISSION banner visible.
                }
            }
        }
        ManualLocationRefreshStatus.LOCATION_OFF -> {
            {
                try {
                    locationSettingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    // Keep inline LOCATION_OFF banner visible.
                }
            }
        }
        else -> null
    }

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
        val currentDisplayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display?.displayId ?: Display.DEFAULT_DISPLAY
        } else {
            Display.DEFAULT_DISPLAY
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == currentDisplayId) {
                    syncDisplayRotation(context, viewModel)
                }
            }
        }
        displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        syncDisplayRotation(context, viewModel)
        onDispose { displayManager.unregisterDisplayListener(listener) }
    }

    LaunchedEffect(isActiveTab, viewModel) {
        if (!isActiveTab) {
            viewModel.onSessionPaused()
        }
    }

    var isLifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isLifecycleResumed = false
                    viewModel.onSessionPaused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Keep screen awake ONLY while on active foreground Screen 4 (Qibla / LOCKED),
    // never clearing an unrelated owner's FLAG_KEEP_SCREEN_ON flag.
    val shouldKeepAwake = isActiveTab &&
        isLifecycleResumed &&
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

    val shouldCollectSensors = isActiveTab &&
        (uiState.mode == QiblaMode.HONEST_COMPASS || uiState.isMethodPickerOpen)
    LaunchedEffect(lifecycleOwner, viewModel, shouldCollectSensors) {
        if (!shouldCollectSensors) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.collectSensors()
        }
    }

    LaunchedEffect(lifecycleOwner, viewModel, isActiveTab) {
        if (!isActiveTab) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            syncDisplayRotation(context, viewModel)
            viewModel.prepareSessionResume()
            launch { viewModel.collectConnectivity() }
            launch { viewModel.refreshLocationOnResume() }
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
        onManualLandmarkSearchQueryChanged = viewModel::onManualLandmarkSearchQueryChanged,
        onSubmitManualLandmarkSearch = viewModel::submitManualLandmarkSearch,
        onManualLandmarkSearchResultSelected = viewModel::onManualLandmarkSearchResultSelected,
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
        onManualMapFatalRenderError = viewModel::onManualMapFatalRenderError,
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
        onMovePendingPinToGps = viewModel::selectPanPinGpsMode,
        onTogglePanPinPinned = viewModel::togglePanPinPinned,
        onConfirmPinnedLocation = { viewModel.confirmPanPinSelection() },
        onCancelPanPin = viewModel::cancelPanPin,
        onRecenterOnGps = viewModel::recenterOnGps,
        onLocationHintAction = onLocationHintAction,
        locationHintActionLabel = locationHintActionLabel,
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
    onManualLandmarkSearchQueryChanged: (String) -> Unit = {},
    onSubmitManualLandmarkSearch: () -> Unit = {},
    onManualLandmarkSearchResultSelected: (QiblaSearchResult) -> Unit = {},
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
    onManualMapFatalRenderError: () -> Unit = onManualMapLoadFailed,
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
    onTogglePanPinPinned: () -> Unit = {},
    onConfirmPinnedLocation: () -> Unit = {},
    onCancelPanPin: () -> Unit = {},
    onRecenterOnGps: () -> Unit = {},
    onLocationHintAction: (() -> Unit)? = null,
    locationHintActionLabel: String? = null,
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
            // Only forward MapLibre camera-idle events that came from an actual user pan/zoom
            // gesture (`REASON_API_GESTURE`), never initial `(0,0)` setup or programmatic snaps
            // (opening while Pinned/GPS, tapping GPS, or selecting a search result).
            var hasPendingUserGesture by remember { mutableStateOf(false) }
            LaunchedEffect(cameraMoveToken) {
                hasPendingUserGesture = false
            }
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
                onCameraMoveStarted = {
                    hasPendingUserGesture = true
                    onCameraMoveStarted()
                },
                onCameraIdle = { cameraPosition ->
                    if (!hasPendingUserGesture) return@QiblaMapLens
                    hasPendingUserGesture = false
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
    LaunchedEffect(uiState.manualMapScreen) {
        if (uiState.manualMapScreen != ManualMapScreen.CHOOSE) {
            originScreenPx = null
        }
    }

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
                onRenderError = { onManualMapFatalRenderError() },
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
                        val lensSize = if (uiState.mode == QiblaMode.HONEST_COMPASS) {
                            QiblaLayoutMath.computeCompassLensSize(
                                sheetWidth = sheetWidth,
                                sheetHeight = sheetMinHeight,
                                fontScale = fontScale,
                            )
                        } else {
                            QiblaLayoutMath.computeLensSize(
                                sheetWidth = sheetWidth,
                                sheetHeight = sheetMinHeight,
                            )
                        }
                        val panPinMapHeight = QiblaLayoutMath.computePanPinMapHeightDp(
                            sheetHeightDp = sheetMinHeight.value,
                        ).dp
                        val stackButtons = QiblaLayoutMath.shouldStackActionButtons(
                            sheetWidthDp = sheetWidth.value,
                            fontScale = fontScale,
                        )
                        val isCompactHeight = sheetMinHeight < QiblaLayoutMath.COMPACT_HEIGHT_THRESHOLD_DP.dp
                        val sectionGap = if (isCompactHeight) 8.dp else 12.dp

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .imePadding()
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
                                    !uiState.hasSelectedLocation && !uiState.isInitialLocationLoading -> 0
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
                                            isCompactHeight = isCompactHeight,
                                            fullWidthCta = stackButtons,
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
                                            onLandmarkSearchQueryChanged = onManualLandmarkSearchQueryChanged,
                                            onSubmitLandmarkSearch = onSubmitManualLandmarkSearch,
                                            onLandmarkSearchResultSelected = onManualLandmarkSearchResultSelected,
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
                                            onTogglePinned = onTogglePanPinPinned,
                                            onConfirmLocation = onConfirmPinnedLocation,
                                            onCancel = onCancelPanPin,
                                            onOpenMethodPicker = {
                                                onCancelPanPin()
                                                onOpenMethodPicker()
                                            },
                                            onLocationHintAction = onLocationHintAction,
                                            locationHintActionLabel = locationHintActionLabel,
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

                                            if (uiState.mode == QiblaMode.HONEST_COMPASS) {
                                                // Persistent fixed-height zero-jump guidance card across all Compass states
                                                QiblaCompassGuidanceCard(
                                                    uiState = uiState,
                                                    isCompactHeight = isCompactHeight,
                                                    stackActions = stackButtons,
                                                    fontScale = fontScale,
                                                    onCalibrate = onOpenCalibrationHelp,
                                                    onSelectMethod = onSelectMethod,
                                                    onChangeLocationClick = onChangeLocationClick,
                                                )

                                                Spacer(Modifier.height(sectionGap))

                                                // Clean single-row unified Location Capsule + Other ways dock
                                                QiblaCompassBottomDock(
                                                    uiState = uiState,
                                                    stackVertically = stackButtons,
                                                    onChangeLocationClick = onChangeLocationClick,
                                                    onOpenMethodPicker = onOpenMethodPicker,
                                                )
                                            } else {
                                                // Single calm prompt + Kaaba angle line (GPS note is merged into Change location button)
                                                QiblaPromptCard(uiState = uiState)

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
                                                                magneticHealth = uiState.magneticHealth,
                                                                showCalibrateAction = false,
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
                            }

                            // Mandatory visible OpenFreeMap attribution footer when map tiles are shown
                            val showsMapTiles = uiState.isPanPinOpen ||
                                uiState.mode == QiblaMode.PAN_PIN ||
                                (uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualMapScreen != ManualMapScreen.FACE)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = if (showsMapTiles) 12.dp else 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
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
            mode = if (uiState.isPanPinOpen) QiblaMode.PAN_PIN else uiState.mode,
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
    val (rippleScale, rippleAlpha, buttonScale) = rememberHelpHaloState()
    val helpCd = stringResource(R.string.qibla_help)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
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

        // Dead-center 48dp accessible tap target with filled frosted 38dp circle + concentric ripple
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (rippleAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer {
                            scaleX = rippleScale
                            scaleY = rippleScale
                            alpha = rippleAlpha
                        }
                        .background(onHeader, CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer {
                        scaleX = buttonScale
                        scaleY = buttonScale
                    }
                    .clip(CircleShape)
                    .background(onHeader.copy(alpha = 0.22f))
                    .border(1.2.dp, onHeader.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                HelpGlyphIcon(tint = onHeader, modifier = Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .testTag("qibla_help_button")
                    .semantics { contentDescription = helpCd }
                    .clickable(role = Role.Button, onClick = onHelpClick),
            )
        }
    }
}

@Composable
private fun HelpGlyphIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val stroke = 2.3.dp.toPx()
        val s = size.minDimension / 24f
        val cx = size.width / 2f
        val qPath = Path().apply {
            moveTo(8.9f * s, 9.0f * s)
            cubicTo(8.9f * s, 6.2f * s, 15.1f * s, 6.2f * s, 15.1f * s, 9.4f * s)
            cubicTo(15.1f * s, 11.4f * s, 12.0f * s, 11.9f * s, 12.0f * s, 14.1f * s)
        }
        drawPath(
            path = qPath,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(
            color = tint,
            radius = 1.35.dp.toPx(),
            center = Offset(cx, size.height * 0.76f),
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
    COMPASS_CAUTION,
    COMPASS_JAMMED,
    COMPASS_TIMEOUT,
    COMPASS_UNAVAILABLE,
    BEARING_UNAVAILABLE,
    COMPASS_WAITING,
    COMPASS_LOCATION_NEEDED,
}

@Composable
private fun resolveTurnCuePillText(cue: TurnCueKind): String = when (cue) {
    TurnCueKind.AT_KAABA -> stringResource(R.string.qibla_meta_at_kaaba)
    TurnCueKind.ANTIPODAL -> stringResource(R.string.qibla_meta_antipodal)
    TurnCueKind.TILTED -> stringResource(R.string.qibla_hold_flat)
    TurnCueKind.ALIGNED -> stringResource(R.string.qibla_facing)
    TurnCueKind.TURN_LEFT -> stringResource(R.string.qibla_turn_left)
    TurnCueKind.TURN_RIGHT -> stringResource(R.string.qibla_turn_right)
    TurnCueKind.MANUAL_STEP_1 -> stringResource(R.string.qibla_manual_step_1_pill)
    TurnCueKind.MANUAL_LOCKED -> stringResource(R.string.qibla_manual_step_2_locked_pill)
    TurnCueKind.COMPASS_CAUTION -> stringResource(R.string.qibla_compass_caution_pill)
    TurnCueKind.COMPASS_JAMMED -> stringResource(R.string.qibla_compass_jammed_pill)
    TurnCueKind.COMPASS_TIMEOUT -> stringResource(R.string.qibla_compass_timeout_pill)
    TurnCueKind.COMPASS_UNAVAILABLE -> stringResource(R.string.qibla_compass_unavailable_pill)
    TurnCueKind.BEARING_UNAVAILABLE -> stringResource(R.string.qibla_compass_bearing_unavailable_pill)
    TurnCueKind.COMPASS_WAITING -> stringResource(R.string.qibla_compass_waiting)
    TurnCueKind.COMPASS_LOCATION_NEEDED -> stringResource(R.string.qibla_compass_location_needed)
}

@Composable
private fun QiblaStatusPill(uiState: QiblaUiState) {
    val palette = rememberQiblaPalette()
    val cue = resolveTurnCue(uiState)
    val text = resolveTurnCuePillText(cue)

    val (bg, border, fg) = when (cue) {
        TurnCueKind.AT_KAABA, TurnCueKind.ANTIPODAL, TurnCueKind.ALIGNED -> Triple(
            palette.goodSoft,
            palette.good.copy(alpha = 0.28f),
            palette.good,
        )
        TurnCueKind.TILTED -> Triple(
            palette.cautionSoft,
            palette.caution.copy(alpha = 0.28f),
            palette.caution,
        )
        TurnCueKind.TURN_LEFT, TurnCueKind.TURN_RIGHT -> Triple(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurface,
        )
        TurnCueKind.MANUAL_STEP_1 -> Triple(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            MaterialTheme.colorScheme.primary.copy(alpha = 0.26f),
            MaterialTheme.colorScheme.primary,
        )
        TurnCueKind.MANUAL_LOCKED -> Triple(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TurnCueKind.COMPASS_CAUTION, TurnCueKind.COMPASS_TIMEOUT -> Triple(
            palette.cautionSoft,
            palette.caution.copy(alpha = 0.30f),
            palette.caution,
        )
        TurnCueKind.COMPASS_JAMMED -> Triple(
            palette.terraSoft,
            palette.terra.copy(alpha = 0.32f),
            palette.terra,
        )
        TurnCueKind.COMPASS_UNAVAILABLE,
        TurnCueKind.BEARING_UNAVAILABLE,
        TurnCueKind.COMPASS_WAITING,
        TurnCueKind.COMPASS_LOCATION_NEEDED,
        -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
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
        modifier = Modifier
            .testTag("qibla_compass_status_pill")
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(20.dp),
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
            } else if (cue == TurnCueKind.COMPASS_WAITING) {
                PillSpinnerIcon(tint = fg)
            } else if (
                cue == TurnCueKind.ALIGNED ||
                cue == TurnCueKind.AT_KAABA ||
                cue == TurnCueKind.ANTIPODAL ||
                cue == TurnCueKind.TILTED ||
                cue == TurnCueKind.COMPASS_CAUTION ||
                cue == TurnCueKind.COMPASS_TIMEOUT ||
                cue == TurnCueKind.COMPASS_JAMMED
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(fg, CircleShape),
                )
            }
            Text(
                text = text,
                color = fg,
                fontFamily = MainFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = tightTextStyle,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (endArrowPointsRight != null) {
                SmallDirectionArrow(pointRight = endArrowPointsRight, tint = palette.good)
            }
        }
    }
}

@Composable
private fun PillSpinnerIcon(tint: Color) {
    val animationsEnabled = remember { areSystemAnimationsEnabled() }
    val angle = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "pillSpinner")
        val value by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "pillSpinnerAngle",
        )
        value
    } else {
        0f
    }

    Canvas(
        modifier = Modifier
            .size(12.dp)
            .graphicsLayer { rotationZ = angle },
    ) {
        val stroke = 1.8.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = tint.copy(alpha = 0.28f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke),
        )
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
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
    val isBasic = uiState.mode == QiblaMode.HONEST_COMPASS
    val health = if (isBasic) uiState.basicCompassHealth else uiState.magneticHealth
    return when {
        isBasic && (uiState.isInitialLocationLoading || uiState.isCompassLocationRefreshing) ->
            TurnCueKind.COMPASS_WAITING
        isBasic && uiState.hasMagnetometer && uiState.hasSelectedLocation && uiState.bearingResult == null ->
            TurnCueKind.BEARING_UNAVAILABLE
        isBasic && !uiState.hasCompassLocation -> TurnCueKind.COMPASS_LOCATION_NEEDED
        isBasic && (uiState.bearingResult == QiblaBearingResult.AtKaaba ||
            uiState.bearingResult == QiblaBearingResult.Antipodal) &&
            uiState.compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG -> TurnCueKind.COMPASS_CAUTION
        uiState.bearingResult is QiblaBearingResult.AtKaaba -> TurnCueKind.AT_KAABA
        uiState.bearingResult is QiblaBearingResult.Antipodal -> TurnCueKind.ANTIPODAL
        isBasic && !uiState.hasMagnetometer -> TurnCueKind.COMPASS_UNAVAILABLE
        isBasic && uiState.hasMagnetometer && uiState.hasCompassSensorTimedOut && !uiState.hasLiveBasicCompassDial ->
            TurnCueKind.COMPASS_TIMEOUT
        isBasic && uiState.isTooTilted && uiState.hasCurrentCompassHeading -> TurnCueKind.TILTED
        isBasic && health == MagneticHealth.UNAVAILABLE -> TurnCueKind.COMPASS_WAITING
        isBasic && health == MagneticHealth.JAMMED ->
            TurnCueKind.COMPASS_JAMMED
        isBasic && health == MagneticHealth.CAUTION ->
            TurnCueKind.COMPASS_CAUTION
        uiState.isTooTilted && (isBasic || uiState.isManualGuideActive) -> TurnCueKind.TILTED
        uiState.mode == QiblaMode.MANUAL_MAP && uiState.manualStep == 1 -> TurnCueKind.MANUAL_STEP_1
        uiState.mode == QiblaMode.MANUAL_MAP && !uiState.isManualGuideActive -> TurnCueKind.MANUAL_LOCKED
        uiState.isAligned && (!isBasic || uiState.isLiveHeadingTrustworthy) -> TurnCueKind.ALIGNED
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
    val isFallbackMode = uiState.mode == QiblaMode.HONEST_COMPASS
    val isLiveMagMode = uiState.mode == QiblaMode.HONEST_COMPASS
    val isLiveTrustworthy = !isLiveMagMode || uiState.isLiveHeadingTrustworthy
    val isEffectiveAligned = uiState.isAligned &&
        !uiState.isTooTilted &&
        isLiveTrustworthy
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
    val target = uiState.activeLocationPoint
    if (!isFallbackMode && target == null) return
    val compassCd = stringResource(
        when (uiState.mode) {
            QiblaMode.HONEST_COMPASS -> R.string.qibla_compass_offline_cd
            else -> R.string.qibla_compass_cd
        },
    )
    val discreteCueStateDescription = resolveTurnCuePillText(resolveTurnCue(uiState))

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Outer stage Box so the cardinal ring lives OUTSIDE the circular clip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stageSize)
                .testTag("qibla_compass_dial_stage"),
            contentAlignment = Alignment.Center,
        ) {
            // Subtle ambient radial halo behind the circular lens (0px layout impact)
            val targetAmbientColor = when {
                isEffectiveAligned -> palette.goodGlow
                isLiveMagMode && uiState.hasMagnetometer && !uiState.isTooTilted &&
                    compassHealth == MagneticHealth.JAMMED -> palette.terra
                isLiveMagMode && uiState.hasMagnetometer && !uiState.isTooTilted &&
                    compassHealth == MagneticHealth.CAUTION -> palette.caution
                else -> Color.Transparent
            }
            val ambientColor by animateColorAsState(
                targetValue = targetAmbientColor,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                label = "dialAmbientColor",
            )
            val targetAmbientAlpha = when {
                isEffectiveAligned -> 0.24f
                isLiveMagMode && uiState.hasMagnetometer && !uiState.isTooTilted &&
                    compassHealth == MagneticHealth.JAMMED -> 0.17f
                isLiveMagMode && uiState.hasMagnetometer && !uiState.isTooTilted &&
                    compassHealth == MagneticHealth.CAUTION -> 0.15f
                else -> 0f
            }
            val ambientAlpha by animateFloatAsState(
                targetValue = targetAmbientAlpha,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                label = "dialAmbientAlpha",
            )
            if (ambientAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .size(lensSize + 24.dp)
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ambientColor.copy(alpha = ambientAlpha),
                                    Color.Transparent,
                                ),
                            ),
                            shape = CircleShape,
                        ),
                )
            }

            // Subtle rotating True North cardinal ring outside bezel (dims calmly when tilted instead of snapping to 0°)
            val ringTargetAlpha = when {
                uiState.mode != QiblaMode.HONEST_COMPASS -> 1f
                !uiState.hasLiveBasicCompassDial -> 0f
                uiState.isTooTilted -> 0.38f
                else -> 1f
            }
            val ringAlpha by animateFloatAsState(
                targetValue = ringTargetAlpha,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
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
                    .semantics {
                        contentDescription = compassCd
                        stateDescription = discreteCueStateDescription
                    },
                contentAlignment = Alignment.Center,
            ) {
                when (uiState.mode) {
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

                        // Rotating Qibla arrow
                        val arrowRotation = uiState.relativeArrowDeg
                        if (arrowRotation != null) {
                            QiblaArrowOverlay(
                                arrowRotationDeg = arrowRotation.toFloat(),
                                lensSize = lensSize,
                                isAligned = isEffectiveAligned,
                                accentColor = null,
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

                // Translucent frosted "Hold phone flat" TiltGuard overlay over the calmly frozen dial
                val showTiltOverlay = uiState.isTooTilted &&
                    (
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
                    val baseDensity = LocalDensity.current
                    val cappedDensity = remember(baseDensity.density, baseDensity.fontScale) {
                        Density(
                            density = baseDensity.density,
                            fontScale = baseDensity.fontScale.coerceAtMost(1.25f),
                        )
                    }
                    val compactOverlay = lensSize < 192.dp || baseDensity.fontScale >= 1.35f
                    CompositionLocalProvider(LocalDensity provides cappedDensity) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(if (compactOverlay) 4.dp else 6.dp),
                                modifier = Modifier.padding(
                                    horizontal = (lensSize * 0.14f).coerceAtLeast(16.dp),
                                    vertical = 12.dp,
                                ),
                            ) {
                                if (lensSize >= 170.dp || baseDensity.fontScale < 1.5f) {
                                    LevelPhoneIllustration(
                                        modifier = if (compactOverlay) {
                                            Modifier.size(width = 60.dp, height = 42.dp)
                                        } else {
                                            Modifier
                                        },
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.qibla_hold_flat),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = MainFont,
                                    fontSize = if (compactOverlay) 12.5.sp else 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!compactOverlay) {
                                    Text(
                                        text = stringResource(R.string.qibla_tilt_overlay_subtitle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontFamily = MainFont,
                                        fontSize = 11.5.sp,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 15.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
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

// ------------------------------------------------------------------------------- compass redesign

/**
 * Persistent fixed-height guidance card for Compass (`HONEST_COMPASS`).
 *
 * Uses the exact same outer card container and locked vertical geometry across Loading, Normal,
 * Facing Qibla, Tilted, Amber Caution, Red Jammed, and Offline states so rapid magnetic-zone
 * transitions never cause vertical layout jumps.
 */
@Composable
private fun QiblaCompassGuidanceCard(
    uiState: QiblaUiState,
    isCompactHeight: Boolean,
    stackActions: Boolean,
    fontScale: Float,
    onCalibrate: () -> Unit,
    onSelectMethod: (QiblaMode) -> Unit,
    onChangeLocationClick: () -> Unit,
) {
    val palette = rememberQiblaPalette()
    val cue = resolveTurnCue(uiState)
    val city = uiState.activeLocationLabel
    val bearingDegInt = uiState.qiblaBearingDeg?.roundToInt()?.let { ((it % 360) + 360) % 360 }

    val isCaution = cue == TurnCueKind.COMPASS_CAUTION
    val isTimeout = cue == TurnCueKind.COMPASS_TIMEOUT
    val isLocationOnlyCaution = isCaution &&
        uiState.compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG
    val isJammed = cue == TurnCueKind.COMPASS_JAMMED
    val isAligned = cue == TurnCueKind.ALIGNED ||
        cue == TurnCueKind.AT_KAABA ||
        cue == TurnCueKind.ANTIPODAL
    val isLoading = cue == TurnCueKind.COMPASS_WAITING
    val isTilted = cue == TurnCueKind.TILTED
    val isLocationNeeded = cue == TurnCueKind.COMPASS_LOCATION_NEEDED
    val isBearingUnavailable = cue == TurnCueKind.BEARING_UNAVAILABLE
    val isUnavailable = cue == TurnCueKind.COMPASS_UNAVAILABLE
    val isOnline = uiState.hasMapTilesOrInternet

    val targetCardBg = when {
        isJammed -> palette.terraSoft
        isCaution || isTimeout -> palette.cautionSoft
        isAligned -> palette.goodSoft
        else -> MaterialTheme.colorScheme.surface
    }
    val targetCardBorder = when {
        isJammed -> palette.terra.copy(alpha = 0.36f)
        isCaution || isTimeout -> palette.caution.copy(alpha = 0.36f)
        isAligned -> palette.good.copy(alpha = 0.30f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val targetTitleColor = when {
        isJammed -> palette.terra
        isCaution || isTimeout -> palette.caution
        isAligned -> palette.good
        else -> MaterialTheme.colorScheme.onSurface
    }
    val cardBg by animateColorAsState(
        targetValue = targetCardBg,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "compassGuidanceBg",
    )
    val cardBorder by animateColorAsState(
        targetValue = targetCardBorder,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "compassGuidanceBorder",
    )
    val titleColor by animateColorAsState(
        targetValue = targetTitleColor,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "compassGuidanceTitle",
    )

    val title = when {
        cue == TurnCueKind.AT_KAABA -> stringResource(R.string.qibla_meta_at_kaaba)
        cue == TurnCueKind.ANTIPODAL -> stringResource(R.string.qibla_meta_antipodal)
        isLoading -> stringResource(R.string.qibla_compass_loading_card_title)
        isBearingUnavailable -> stringResource(R.string.qibla_compass_bearing_unavailable_pill)
        isLocationNeeded -> stringResource(R.string.qibla_compass_location_guidance)
        isUnavailable -> stringResource(R.string.qibla_compass_unavailable_pill)
        isTimeout -> stringResource(R.string.qibla_compass_timeout_title)
        isTilted -> stringResource(R.string.qibla_tilt_card_title)
        isLocationOnlyCaution -> stringResource(R.string.qibla_compass_location_needed)
        isCaution -> stringResource(R.string.qibla_compass_caution_card_title)
        isJammed -> stringResource(R.string.qibla_compass_jammed_card_title)
        cue == TurnCueKind.ALIGNED -> stringResource(R.string.qibla_auto_aligned_title)
        cue == TurnCueKind.TURN_RIGHT -> stringResource(R.string.qibla_auto_turn_right_title)
        else -> stringResource(R.string.qibla_auto_turn_left_title)
    }

    val subtitle = when {
        cue == TurnCueKind.AT_KAABA || cue == TurnCueKind.ANTIPODAL ->
            stringResource(R.string.qibla_auto_aligned_subtitle)
        isLoading -> stringResource(R.string.qibla_compass_loading_card_subtitle)
        isBearingUnavailable -> stringResource(R.string.qibla_compass_bearing_unavailable_notice)
        isLocationNeeded -> stringResource(R.string.qibla_compass_location_subtitle)
        isUnavailable -> stringResource(R.string.qibla_compass_unavailable_notice)
        isTimeout -> if (isOnline) {
            stringResource(R.string.qibla_compass_timeout_subtitle)
        } else {
            stringResource(R.string.qibla_compass_timeout_offline_subtitle)
        }
        isTilted -> stringResource(R.string.qibla_tilt_card_subtitle)
        isLocationOnlyCaution -> stringResource(R.string.qibla_compass_location_accuracy)
        isCaution -> if (isOnline) {
            stringResource(R.string.qibla_compass_caution_card_subtitle)
        } else {
            stringResource(R.string.qibla_compass_caution_offline_subtitle)
        }
        isJammed -> if (isOnline) {
            stringResource(R.string.qibla_compass_jammed_card_subtitle)
        } else {
            stringResource(R.string.qibla_compass_jammed_offline_subtitle)
        }
        cue == TurnCueKind.ALIGNED -> stringResource(R.string.qibla_auto_aligned_subtitle)
        else -> stringResource(R.string.qibla_compass_turn_subtitle)
    }

    // Lock a single consistent card height across every Compass state (scales cleanly up to 2.0x font scale).
    val safeFontScale = fontScale.coerceIn(1f, 2.0f)
    val cardHeight = QiblaLayoutMath.computeCompassGuidanceCardHeightDp(
        isCompactHeight = isCompactHeight,
        stackActions = stackActions,
        fontScale = safeFontScale,
    ).dp
    val footerButtonHeight = QiblaLayoutMath.computeCompassFooterButtonHeightDp(safeFontScale).dp
    val footerHeight = QiblaLayoutMath.computeCompassFooterHeightDp(stackActions, safeFontScale).dp
    val cardVerticalPadding = if (isCompactHeight && !stackActions && safeFontScale <= 1.1f) 9.dp else 12.dp
    val footerGap = if (isCompactHeight && !stackActions && safeFontScale <= 1.1f) 6.dp else 8.dp
    val titleMaxLines = if (stackActions || safeFontScale >= 1.15f) 2 else 1

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .testTag("qibla_compass_guidance_card"),
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = cardVerticalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Fixed top copy slot
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = title,
                    color = titleColor,
                    fontFamily = MainFont,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = MainFont,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(footerGap))

            // Fixed bottom footer slot (same height in Loading, Normal, Aligned, Tilted, Amber, Red)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(footerHeight),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isLoading -> {
                        CompassFooterShimmer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp),
                        )
                    }

                    isLocationNeeded || isLocationOnlyCaution || isBearingUnavailable -> {
                        Button(
                            onClick = onChangeLocationClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = footerButtonHeight),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (isBearingUnavailable) R.string.qibla_change_location
                                    else R.string.qibla_set_location,
                                ),
                                fontFamily = MainFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    isCaution || isJammed || isTimeout -> {
                        val accent = if (isJammed) palette.terra else palette.caution
                        val mapCtaRes = if (isJammed || isTimeout) {
                            R.string.qibla_suggest_align_map_cta
                        } else {
                            R.string.qibla_verify_map_cta
                        }
                        val renderCalibrate: @Composable (Modifier) -> Unit = { mod ->
                            OutlinedButton(
                                onClick = onCalibrate,
                                modifier = mod.heightIn(min = footerButtonHeight),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.qibla_calibrate_cta),
                                    color = accent,
                                    fontFamily = MainFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        val renderUseMap: @Composable (Modifier) -> Unit = { mod ->
                            Button(
                                onClick = { onSelectMethod(QiblaMode.MANUAL_MAP) },
                                modifier = mod.heightIn(min = footerButtonHeight),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(mapCtaRes),
                                    fontFamily = MainFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (!isOnline) {
                            renderCalibrate(Modifier.fillMaxWidth())
                        } else if (stackActions) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                renderUseMap(Modifier.fillMaxWidth())
                                renderCalibrate(Modifier.fillMaxWidth())
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                renderCalibrate(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                                renderUseMap(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        }
                    }

                    else -> {
                        val stripText = when {
                            isTilted -> stringResource(R.string.qibla_tilt_strip)
                            isUnavailable -> stringResource(R.string.qibla_compass_strip_unavailable)
                            isAligned -> when {
                                city != null && bearingDegInt != null ->
                                    stringResource(R.string.qibla_compass_strip_aligned_city, city, bearingDegInt)
                                bearingDegInt != null ->
                                    stringResource(R.string.qibla_compass_strip_aligned_bearing, bearingDegInt)
                                else -> stringResource(R.string.qibla_compass_strip_aligned)
                            }
                            else -> when {
                                city != null && bearingDegInt != null ->
                                    stringResource(R.string.qibla_compass_strip_steady_city, city, bearingDegInt)
                                bearingDegInt != null ->
                                    stringResource(R.string.qibla_compass_strip_steady_bearing, bearingDegInt)
                                else -> stringResource(R.string.qibla_compass_strip_steady)
                            }
                        }
                        val dotColor = if (isTilted || isUnavailable) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        } else {
                            palette.good
                        }
                        val stripBg = if (isAligned) {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        }
                        val stripBorder = if (isAligned) {
                            palette.good.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp, max = footerHeight),
                            shape = RoundedCornerShape(12.dp),
                            color = stripBg,
                            border = BorderStroke(1.dp, stripBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .background(dotColor, CircleShape),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stripText,
                                    color = if (isAligned) palette.good else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = MainFont,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = if (stackActions) 2 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompassFooterShimmer(modifier: Modifier = Modifier) {
    val animationsEnabled = remember { areSystemAnimationsEnabled() }
    val baseColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f)
    val highlightColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)

    val shimmerOffset = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "footerShimmer")
        val value by infinite.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "footerShimmerOffset",
        )
        value
    } else {
        0.5f
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        (shimmerOffset - 0.35f).coerceIn(0f, 1f) to baseColor,
                        shimmerOffset.coerceIn(0f, 1f) to highlightColor,
                        (shimmerOffset + 0.35f).coerceIn(0f, 1f) to baseColor,
                    ),
                ),
            ),
    )
}

/**
 * Shared single-icon badge that adapts cleanly to the unified location mode:
 * - GPS: standard teardrop location pin (`ic_location_pin`)
 * - One-time (map drag/search): target crosshair (`ic_my_location`)
 * - Pinned: thumbtack pin (`ThumbtackPinIcon`)
 * - Near-Kaaba weak GPS: calm amber warning icon
 */
@Composable
internal fun QiblaLocationModeBadge(
    mode: ActiveLocationMode,
    isCaution: Boolean,
    badgeSize: Dp = 34.dp,
    iconSize: Dp = 17.dp,
) {
    val palette = rememberQiblaPalette()
    val oneTimeBlue = Color(0xFF1A73E8)
    val bgColor = when {
        isCaution -> palette.caution.copy(alpha = 0.16f)
        mode == ActiveLocationMode.ONE_TIME -> oneTimeBlue.copy(alpha = 0.14f)
        mode == ActiveLocationMode.NONE -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    }
    val tintColor = when {
        isCaution -> palette.caution
        mode == ActiveLocationMode.ONE_TIME -> oneTimeBlue
        mode == ActiveLocationMode.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
    Box(
        modifier = Modifier
            .size(badgeSize)
            .background(bgColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isCaution -> LocationAlertTriangleIcon(tint = tintColor, modifier = Modifier.size(iconSize))
            mode == ActiveLocationMode.PINNED -> ThumbtackPinIcon(tint = tintColor, modifier = Modifier.size(iconSize))
            mode == ActiveLocationMode.ONE_TIME -> Icon(
                painter = painterResource(R.drawable.ic_my_location),
                contentDescription = null,
                tint = tintColor,
                modifier = Modifier.size(iconSize),
            )
            else -> Icon(
                painter = painterResource(R.drawable.ic_location_pin),
                contentDescription = null,
                tint = tintColor,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun LocationAlertTriangleIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension / 24f
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val tri = Path().apply {
            moveTo(12f * s, 3.2f * s)
            lineTo(21.4f * s, 19.5f * s)
            lineTo(2.6f * s, 19.5f * s)
            close()
        }
        drawPath(tri, color = tint, style = stroke)
        drawLine(
            color = tint,
            start = Offset(12f * s, 9.2f * s),
            end = Offset(12f * s, 13.8f * s),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = tint,
            radius = 1.15f * s,
            center = Offset(12f * s, 16.8f * s),
        )
    }
}

@Composable
internal fun resolveUnifiedLocationTitle(
    uiState: QiblaUiState,
    isLoading: Boolean = false,
): String {
    if (isLoading) return "…"
    val city = uiState.activeLocationLabel
    if (city != null) return city
    return when (uiState.activeLocationMode) {
        ActiveLocationMode.GPS -> stringResource(R.string.qibla_loc_gps_fallback)
        ActiveLocationMode.PINNED, ActiveLocationMode.ONE_TIME ->
            stringResource(R.string.qibla_loc_generic_fallback)
        ActiveLocationMode.NONE -> stringResource(R.string.qibla_set_location)
    }
}

/**
 * Clean single-row bottom dock for Compass:
 * - Left: tappable single-icon Location Capsule (real city name + Tap to change, NO angle,
 *   NO "Pinned" subtitle, NO second recenter icon, full Arabic descender clearance).
 * - Right: calm `Other ways` button (softly highlighted during magnetic interference).
 */
@Composable
private fun QiblaCompassBottomDock(
    uiState: QiblaUiState,
    stackVertically: Boolean,
    onChangeLocationClick: () -> Unit,
    onOpenMethodPicker: () -> Unit,
) {
    val palette = rememberQiblaPalette()
    val cue = resolveTurnCue(uiState)
    val isLoading = cue == TurnCueKind.COMPASS_WAITING && !uiState.hasSelectedLocation
    val isNearKaabaWarning = !isLoading && uiState.locationAccuracyTier == LocationAccuracyTier.BEARING_UNRELIABLE
    val emphasizeOtherWays = (uiState.basicCompassHealth == MagneticHealth.CAUTION ||
        uiState.basicCompassHealth == MagneticHealth.JAMMED) &&
        !uiState.isCompassLocationOnlyCaution

    val locTitle = resolveUnifiedLocationTitle(uiState = uiState, isLoading = isLoading)
    val locSubtitle = when {
        isLoading -> stringResource(R.string.qibla_compass_waiting)
        isNearKaabaWarning -> stringResource(R.string.qibla_loc_pin_exact_sub)
        else -> stringResource(R.string.qibla_loc_tap_to_change)
    }

    val renderLocationCapsule: @Composable (Modifier) -> Unit = { mod ->
        Surface(
            modifier = mod
                .heightIn(min = 58.dp)
                .testTag("qibla_compass_location_capsule")
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onChangeLocationClick),
            shape = RoundedCornerShape(16.dp),
            color = if (isNearKaabaWarning) palette.cautionSoft else MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.dp,
                color = if (isNearKaabaWarning) palette.caution.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QiblaLocationModeBadge(
                    mode = if (isLoading) ActiveLocationMode.NONE else uiState.activeLocationMode,
                    isCaution = isNearKaabaWarning,
                    badgeSize = 34.dp,
                    iconSize = 17.dp,
                )
                Spacer(Modifier.width(9.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = locTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MainFont,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (stackVertically) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = locSubtitle,
                        color = if (isNearKaabaWarning) palette.caution
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = MainFont,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (isNearKaabaWarning) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = if (stackVertically) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    val renderOtherWays: @Composable (Modifier) -> Unit = { mod ->
        val containerColor = if (emphasizeOtherWays) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surface
        }
        val borderColor = if (emphasizeOtherWays) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.36f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }
        val contentColor = if (emphasizeOtherWays) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        Surface(
            modifier = mod
                .heightIn(min = 56.dp)
                .testTag("qibla_compass_other_ways_btn")
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onOpenMethodPicker),
            shape = RoundedCornerShape(16.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                MapSwitchIcon(tint = contentColor, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text(
                    text = stringResource(R.string.qibla_other_ways),
                    color = contentColor,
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

    if (stackVertically) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            renderLocationCapsule(Modifier.fillMaxWidth())
            renderOtherWays(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            renderLocationCapsule(
                Modifier
                    .weight(1.15f)
                    .fillMaxHeight(),
            )
            renderOtherWays(
                Modifier
                    .weight(0.95f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun MapSwitchIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.6.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.24f)
            lineTo(w * 0.36f, h * 0.12f)
            lineTo(w * 0.64f, h * 0.24f)
            lineTo(w * 0.92f, h * 0.12f)
            lineTo(w * 0.92f, h * 0.76f)
            lineTo(w * 0.64f, h * 0.88f)
            lineTo(w * 0.36f, h * 0.76f)
            lineTo(w * 0.08f, h * 0.88f)
            close()
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = stroke, join = StrokeJoin.Round, cap = StrokeCap.Round),
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.36f, h * 0.12f),
            end = Offset(w * 0.36f, h * 0.76f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.64f, h * 0.24f),
            end = Offset(w * 0.64f, h * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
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
        QiblaSuggestion.OFFLINE_USE_COMPASS,
        QiblaSuggestion.OFFLINE_LIMITED_MAP,
        -> R.string.qibla_suggest_offline_title
    }
    val ctaConfig: Pair<Int, QiblaMode>? = when (suggestion) {
        QiblaSuggestion.SWITCH_TO_MANUAL_MAP -> R.string.qibla_suggest_align_map_cta to QiblaMode.MANUAL_MAP
        QiblaSuggestion.OFFLINE_USE_COMPASS -> R.string.qibla_suggest_use_compass_cta to QiblaMode.HONEST_COMPASS
        QiblaSuggestion.OFFLINE_LIMITED_MAP -> null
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
                    modifier = Modifier.size(48.dp),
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
    val city = uiState.activeLocationLabel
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
        isBasic && cue == TurnCueKind.BEARING_UNAVAILABLE ->
            stringResource(R.string.qibla_compass_bearing_unavailable_notice)
        isBasic && cue == TurnCueKind.COMPASS_LOCATION_NEEDED ->
            stringResource(R.string.qibla_compass_location_guidance)
        isBasic && cue == TurnCueKind.COMPASS_WAITING ->
            stringResource(R.string.qibla_compass_checking_guidance)
        isBasic && cue == TurnCueKind.COMPASS_UNAVAILABLE ->
            stringResource(R.string.qibla_compass_unavailable_notice)
        isBasic && cue == TurnCueKind.COMPASS_TIMEOUT ->
            stringResource(R.string.qibla_compass_timeout_title)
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
            cue == TurnCueKind.COMPASS_TIMEOUT ||
            cue == TurnCueKind.BEARING_UNAVAILABLE ||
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
    val isNearKaabaWarning = !isManualStep2 && !needsLocation &&
        uiState.locationAccuracyTier == LocationAccuracyTier.BEARING_UNRELIABLE

    val renderSecondary: @Composable (Modifier) -> Unit = { modifier ->
        val locTitle = if (!isManualStep2 && !needsLocation) {
            resolveUnifiedLocationTitle(uiState)
        } else {
            secondaryLabel
        }
        OutlinedButton(
            onClick = secondaryAction,
            modifier = modifier.heightIn(min = 52.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                width = 1.dp,
                color = if (isNearKaabaWarning) palette.caution.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outlineVariant,
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (!isManualStep2 && !needsLocation) {
                QiblaLocationModeBadge(
                    mode = uiState.activeLocationMode,
                    isCaution = isNearKaabaWarning,
                    badgeSize = 26.dp,
                    iconSize = 14.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = locTitle,
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = MainFont,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    val renderPrimary: @Composable (Pair<String, () -> Unit>, Modifier) -> Unit = { config, modifier ->
        if (isOtherWaysPrimarySlot) {
            // Keep "Other ways" visually calm/neutral so it never competes with primary actions like "Use Map"
            OutlinedButton(
                onClick = config.second,
                modifier = modifier.heightIn(min = 52.dp),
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
                modifier = modifier.heightIn(min = 52.dp),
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
    isCompactHeight: Boolean = false,
    fullWidthCta: Boolean = false,
    onChooseLocation: () -> Unit,
) {
    val palette = rememberQiblaPalette()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (isCompactHeight) 14.dp else 28.dp, horizontal = 12.dp),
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

        Spacer(Modifier.height(if (isCompactHeight) 14.dp else 22.dp))

        Box(
            modifier = Modifier
                .size(if (isCompactHeight) 84.dp else 104.dp)
                .background(palette.goodSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            KaabaMedallion(size = if (isCompactHeight) 46.dp else 54.dp, isAligned = true)
        }

        Spacer(Modifier.height(if (isCompactHeight) 14.dp else 22.dp))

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
        Spacer(Modifier.height(if (isCompactHeight) 16.dp else 24.dp))
        Button(
            onClick = onChooseLocation,
            modifier = Modifier
                .fillMaxWidth(if (fullWidthCta) 1f else 0.78f)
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
                textAlign = TextAlign.Center,
            )
        }
    }
}

// --------------------------------------------------------------------------------------- helpers

private fun syncDisplayRotation(
    context: Context,
    viewModel: QiblaViewModel,
) {
    val activity = context.findActivity() ?: return
    val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.display
    } else {
        @Suppress("DEPRECATION")
        activity.windowManager.defaultDisplay
    }
    display?.let { viewModel.updateDisplayRotation(it.rotation) }
}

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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_TOUCH)
                        .build()
                    vibrator.vibrate(effect, attrs)
                } else {
                    vibrator.vibrate(effect)
                }
                return
            }
        } catch (_: Throwable) {
            // Fall through to Compose HapticFeedback
        }
    }
    fallback()
}
