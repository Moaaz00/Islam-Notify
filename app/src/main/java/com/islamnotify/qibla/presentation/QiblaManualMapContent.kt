package com.islamnotify.qibla.presentation

import android.graphics.PointF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.main.presentation.tightTextStyle
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.domain.math.ManualMapReference
import com.islamnotify.qibla.domain.math.ManualRelativeDirection
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Pure scale-bar computation returning a nice round meter distance and its bar width in `dp`.
 */
internal fun computeMapScaleBar(
    latitudeDeg: Double,
    zoom: Double,
    maxWidthDp: Float = 84f,
): Pair<Int, Float> {
    val safeLat = latitudeDeg.takeIf { it.isFinite() }?.coerceIn(-85.0, 85.0) ?: 0.0
    val safeZoom = zoom.takeIf { it.isFinite() }?.coerceIn(QiblaMapConfig.MIN_ZOOM, QiblaMapConfig.MAX_ZOOM)
        ?: QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM
    val metersPerDp = (156543.03392 * cos(Math.toRadians(safeLat)) / 2.0.pow(safeZoom))
        .coerceAtLeast(1e-4)
    val rawMeters = metersPerDp * maxWidthDp
    val niceSteps = intArrayOf(5, 10, 20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 25_000, 50_000, 100_000)
    val chosenMeters = niceSteps.lastOrNull { it <= rawMeters } ?: niceSteps.first()
    val widthDp = (chosenMeters / metersPerDp).toFloat().coerceIn(24f, maxWidthDp)
    return chosenMeters to widthDp
}

/**
 * Four-screen continuous single-map Manual Map guide matching `design/qibla-map-guide.html`:
 * 1. [ManualMapScreen.LOCATION] (`EXPLORE`): Confirm or edit origin at Area zoom (15.8).
 * 2. [ManualMapScreen.CHOOSE] (`ALIGN`, map visible): Tap an exact point or adjust with ±5°/180°.
 * 3. [ManualMapScreen.FACE] (`ALIGN`, illustration visible): Hidden inert map + turning illustration.
 * 4. [ManualMapScreen.QIBLA] (`LOCKED`): Dimmed locked map, thin gray dashed reference underneath
 *    the emerald Qibla arrow and upright Kaaba, Realign + Done side by side.
 */
@Composable
internal fun QiblaManualMapSection(
    uiState: QiblaUiState,
    availableHeight: Dp,
    stackButtons: Boolean,
    sectionGap: Dp,
    originScreenPx: PointF? = null,
    onCameraIdle: (target: GeoPoint, zoom: Double, bearingDeg: Double) -> Unit,
    onToggleExpanded: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onToggleCloseZoom: () -> Unit,
    onResetNorth: () -> Unit,
    onShowMyPosition: () -> Unit,
    onRefreshDeviceLocation: () -> Unit = {},
    onStartDraftEdit: () -> Unit = {},
    onCancelDraftEdit: () -> Unit = {},
    onUseDraftForSession: () -> Unit = {},
    onSaveDraftAsPin: () -> Unit = {},
    onRetryMapLoad: () -> Unit = {},
    onMapLoadTimedOut: () -> Unit = {},
    onClearInspectedRoad: () -> Unit = {},
    onEditPositionClick: () -> Unit,
    onEnterAlign: () -> Unit,
    onExitAlign: () -> Unit,
    onManualMapDrag: (Double) -> Unit,
    onManualMapNudge: (Double) -> Unit = onManualMapDrag,
    onLandmarkTapped: (GeoPoint) -> Unit = {},
    onFlip180: () -> Unit = {},
    onChooseNextClicked: () -> Unit = {},
    onDismissChooseDialog: () -> Unit = {},
    onContinueChooseAnyway: () -> Unit = {},
    onReturnFromFace: () -> Unit = {},
    onConfirmManualStep1: () -> Unit,
    onReturnToManualStep1: () -> Unit,
    onFinishGuide: () -> Unit = onReturnToManualStep1,
    onOpenMethodPicker: () -> Unit,
    manualMapContent: @Composable (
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
    ) -> Unit,
) {
    val palette = rememberQiblaPalette()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val screen = uiState.manualMapScreen
    val isLocation = screen == ManualMapScreen.LOCATION
    val isChoose = screen == ManualMapScreen.CHOOSE
    val isFace = screen == ManualMapScreen.FACE
    val isQibla = screen == ManualMapScreen.QIBLA
    val isDraftEditing = isLocation && uiState.isManualDraftEditing
    val mapShape = RoundedCornerShape(21.dp)

    val cameraTarget = when {
        isQibla && uiState.manualMapAlignedOrigin != null -> uiState.manualMapAlignedOrigin
        (isChoose || isFace) -> uiState.manualMapAlignCameraTarget
            ?: uiState.manualMapAlignedOrigin
            ?: uiState.effectiveManualOrigin
            ?: QiblaViewModel.DEFAULT_PAN_PIN_CENTER
        else -> uiState.manualMapCameraTarget
            ?: uiState.manualMapExploreCameraTarget
            ?: uiState.effectiveManualOrigin
            ?: uiState.locationState.gpsFix?.point
            ?: QiblaViewModel.DEFAULT_PAN_PIN_CENTER
    }
    val mapBearing = if (isLocation) uiState.manualMapCameraBearingDeg else uiState.manualMapAngleDeg
    val mapHeight = if (uiState.isManualMapExpanded) {
        (availableHeight - 150.dp).coerceAtLeast(300.dp)
    } else {
        (availableHeight * 0.46f).coerceIn(236.dp, 430.dp)
    }
    val (scaleMeters, scaleWidthDp) = computeMapScaleBar(
        latitudeDeg = cameraTarget.latitude,
        zoom = uiState.manualMapZoom,
    )
    val savedPinPoint = uiState.locationState.selectedLocation?.takeIf {
        uiState.locationState.isLocationManuallyPinned && it.isValid()
    }
    val sessionOverridePoint = uiState.sessionOriginOverride?.takeIf { it.isValid() }
    val relDirection = if (isQibla) {
        ManualMapReference.resolveRelativeDirection(
            mapTopBearingDeg = uiState.manualMapSettledBearingDeg,
            qiblaBearing = uiState.effectiveManualBearingResult,
        )
    } else {
        ManualRelativeDirection.Unavailable
    }

    // Brief visual lean-and-return cue on the dashed reference arrow when ±5° nudges are tapped.
    val guideTiltAnim = remember { Animatable(0f) }
    val animationsEnabled = remember { areSystemAnimationsEnabled() }
    LaunchedEffect(uiState.manualMapNudgePulseToken) {
        if (uiState.manualMapNudgePulseToken == 0 || !animationsEnabled) {
            guideTiltAnim.snapTo(0f)
            return@LaunchedEffect
        }
        val targetTilt = uiState.manualMapNudgeTiltDeg.coerceIn(-8f, 8f)
        guideTiltAnim.animateTo(targetTilt, animationSpec = tween(125, easing = LinearOutSlowInEasing))
        guideTiltAnim.animateTo(0f, animationSpec = tween(220, easing = LinearOutSlowInEasing))
    }

    // Bounded initial-load timeout (cancelled when retryToken changes, load settles, or disposed).
    LaunchedEffect(uiState.manualMapRetryToken, uiState.manualMapLoadState) {
        if (uiState.manualMapLoadState == ManualMapLoadState.LOADING) {
            delay(10_000L)
            onMapLoadTimedOut()
        }
    }

    // Locale-aware 180° text for the flip button
    val flipLabel = remember(isRtl) {
        val locale = if (isRtl) Locale.forLanguageTag("ar-EG") else Locale.US
        "${NumberFormat.getIntegerInstance(locale).format(180)}°"
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Four-circle progress indicator (hidden when map is expanded, matching prototype)
        if (!uiState.isManualMapExpanded) {
            ManualGuideProgressBar(
                currentScreen = screen,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 10.dp),
            )
        }

        // Single persistent map frame; Screen 3 (`Face`) displays the inline illustration over the inert hidden map.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapHeight)
                .shadow(elevation = 3.dp, shape = mapShape)
                .clip(mapShape)
                .background(Color(0xFFEEEBDF)),
        ) {
            val frameWidthDp = maxWidth
            val frameHeightDp = maxHeight
            // Keep MapView alive and preserve camera state across all 4 screens; hide from taps/focus/TalkBack on Face.
            val hiddenMapModifier = if (isFace) {
                Modifier
                    .fillMaxSize()
                    .alpha(0f)
                    .focusProperties { canFocus = false }
                    .clearAndSetSemantics {}
            } else {
                Modifier.fillMaxSize()
            }
            manualMapContent(
                cameraTarget,
                uiState.manualMapZoom,
                mapBearing,
                uiState.manualMapCameraMoveToken,
                isLocation && !isFace,
                (isLocation || isChoose) && !isFace,
                uiState.locationState.gpsFix,
                savedPinPoint,
                sessionOverridePoint,
                if (isChoose || isFace) uiState.manualLandmarkPoint else null,
                onCameraIdle,
                if (isChoose) onLandmarkTapped else null,
                hiddenMapModifier,
            )

            // Screen 3 (`Face`): Inline turning illustration (mosque is an example only)
            if (isFace) {
                TurnTowardPlaceIllustration(
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Screen 1 Draft crosshair
            if (isDraftEditing) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val arm = 14.dp.toPx()
                    drawCircle(color = Color.White.copy(alpha = 0.8f), radius = 14.dp.toPx(), center = Offset(cx, cy))
                    drawCircle(color = Color(0xFF344637), radius = 14.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
                    drawCircle(color = Color(0xFF253E36), radius = 3.dp.toPx(), center = Offset(cx, cy))
                    drawLine(Color(0xFF344637), Offset(cx - 20.dp.toPx(), cy), Offset(cx - 9.dp.toPx(), cy), 2.4.dp.toPx(), StrokeCap.Round)
                    drawLine(Color(0xFF344637), Offset(cx + 9.dp.toPx(), cy), Offset(cx + 20.dp.toPx(), cy), 2.4.dp.toPx(), StrokeCap.Round)
                    drawLine(Color(0xFF344637), Offset(cx, cy - 20.dp.toPx()), Offset(cx, cy - 9.dp.toPx()), 2.4.dp.toPx(), StrokeCap.Round)
                    drawLine(Color(0xFF344637), Offset(cx, cy + 9.dp.toPx()), Offset(cx, cy + 20.dp.toPx()), 2.4.dp.toPx(), StrokeCap.Round)
                }
            }

            // Screen 2 (`Choose`) & Screen 4 (`Qibla`) passive geographic overlays (NEVER mirrored in RTL!)
            if (isChoose || isQibla) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pivotX = if (isChoose && originScreenPx != null && originScreenPx.x.isFinite()) {
                        originScreenPx.x
                    } else {
                        size.width / 2f
                    }
                    val pivotY = if (isChoose && originScreenPx != null && originScreenPx.y.isFinite()) {
                        originScreenPx.y
                    } else {
                        size.height / 2f
                    }
                    val originOffset = Offset(pivotX, pivotY)

                    // Subtle veil on Screen 4 (`Qibla` / `LOCKED`)
                    if (isQibla) {
                        drawRect(color = Color(0xFFFAF8ED).copy(alpha = 0.67f))
                    }

                    // Reference dashed forward arrow drawn FIRST (underneath green Qibla arrow on Screen 4!)
                    val tipY = if (isQibla) 22.dp.toPx() else minOf(pivotY - 28.dp.toPx(), 22.dp.toPx())
                    val guideInk = if (isQibla) Color(0xFF758080) else Color(0xFF384356)
                    rotate(degrees = if (isChoose) guideTiltAnim.value else 0f, pivot = originOffset) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.82f),
                            start = originOffset,
                            end = Offset(pivotX, tipY),
                            strokeWidth = if (isQibla) 4.dp.toPx() else 7.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = guideInk,
                            start = originOffset,
                            end = Offset(pivotX, tipY),
                            strokeWidth = if (isQibla) 2.dp.toPx() else 3.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(
                                if (isQibla) floatArrayOf(5.dp.toPx(), 6.dp.toPx())
                                else floatArrayOf(8.dp.toPx(), 8.dp.toPx()),
                            ),
                        )
                        val headY = tipY - 5.dp.toPx()
                        if (isQibla) {
                            val openTip = Path().apply {
                                moveTo(pivotX - 6.dp.toPx(), headY + 4.dp.toPx())
                                lineTo(pivotX, headY - 4.dp.toPx())
                                lineTo(pivotX + 6.dp.toPx(), headY + 4.dp.toPx())
                            }
                            drawPath(openTip, Color.White, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            drawPath(openTip, guideInk, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        } else {
                            val solidTip = Path().apply {
                                moveTo(pivotX, headY - 4.dp.toPx())
                                lineTo(pivotX - 11.dp.toPx(), headY + 15.dp.toPx())
                                lineTo(pivotX, headY + 11.dp.toPx())
                                lineTo(pivotX + 11.dp.toPx(), headY + 15.dp.toPx())
                                close()
                            }
                            drawPath(solidTip, color = guideInk)
                            drawPath(solidTip, color = Color.White, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                        }
                    }

                    // Prominent green Qibla arrow on Screen 4 (leaves space above Kaaba for gray arrowhead when coincident!)
                    if (isQibla && relDirection is ManualRelativeDirection.Direction) {
                        val angleRad = Math.toRadians(relDirection.signedDeltaDeg)
                        val dx = sin(angleRad).toFloat()
                        val dy = -cos(angleRad).toFloat()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val nearForward = dy < 0f && abs(dx) * (cy - 30.dp.toPx()) < 38.dp.toPx()
                        val kaabaR = 22.dp.toPx()
                        val marginY = (if (nearForward) 31.dp.toPx() else 10.dp.toPx()) + kaabaR
                        val distX = (cx - 30.dp.toPx()) / maxOf(0.001f, abs(dx))
                        val distY = (cy - marginY) / maxOf(0.001f, abs(dy))
                        val kaabaDist = minOf(distX, distY).coerceAtLeast(52.dp.toPx())
                        val shaftEndDist = (kaabaDist - 27.dp.toPx()).coerceAtLeast(16.dp.toPx())
                        val shaftEnd = Offset(cx + dx * shaftEndDist, cy + dy * shaftEndDist)

                        // White halo + bold emerald shaft and arrowhead pointing right up to the Kaaba medallion
                        drawLine(Color.White, Offset(cx, cy), shaftEnd, 15.dp.toPx(), StrokeCap.Round)
                        drawLine(Color(0xFF087144), Offset(cx, cy), shaftEnd, 9.dp.toPx(), StrokeCap.Round)
                        rotate(degrees = relDirection.signedDeltaDeg.toFloat(), pivot = shaftEnd) {
                            val arrowHead = Path().apply {
                                moveTo(shaftEnd.x - 12.dp.toPx(), shaftEnd.y + 14.dp.toPx())
                                lineTo(shaftEnd.x, shaftEnd.y)
                                lineTo(shaftEnd.x + 12.dp.toPx(), shaftEnd.y + 14.dp.toPx())
                            }
                            drawPath(arrowHead, Color.White, style = Stroke(15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            drawPath(arrowHead, Color(0xFF087144), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }

                    // Blue origin dot on Screen 2 & Screen 4
                    drawCircle(color = Color.White, radius = 12.dp.toPx(), center = originOffset)
                    drawCircle(color = Color(0xFF277BE5), radius = 9.dp.toPx(), center = originOffset)
                }

                // Upright Kaaba medallion placed at exact `kaabaDist` matching the Canvas arrow tip (NEVER mirrored in RTL!)
                if (isQibla && relDirection is ManualRelativeDirection.Direction) {
                    val angleRad = Math.toRadians(relDirection.signedDeltaDeg)
                    val dx = sin(angleRad).toFloat()
                    val dy = -cos(angleRad).toFloat()
                    val halfW = frameWidthDp.value / 2f
                    val halfH = frameHeightDp.value / 2f
                    val nearForward = dy < 0f && abs(dx) * (halfH - 30f) < 38f
                    val marginY = (if (nearForward) 31f else 10f) + 22f
                    val kaabaDistDp = minOf(
                        (halfW - 30f) / maxOf(0.001f, abs(dx)),
                        (halfH - marginY) / maxOf(0.001f, abs(dy)),
                    ).coerceAtLeast(52f)
                    KaabaMedallion(
                        size = 42.dp,
                        isAligned = false,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .absoluteOffset {
                                IntOffset(
                                    (dx * kaabaDistDp.dp.toPx()).roundToInt(),
                                    (dy * kaabaDistDp.dp.toPx()).roundToInt(),
                                )
                            },
                    )
                }
            }

            // Locked AtKaaba / Antipodal / Unavailable honest notice
            if (isQibla && relDirection !is ManualRelativeDirection.Direction) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = stringResource(
                            when (relDirection) {
                                ManualRelativeDirection.AtKaaba -> R.string.qibla_meta_at_kaaba
                                ManualRelativeDirection.Antipodal -> R.string.qibla_meta_antipodal
                                else -> R.string.qibla_mm_invalid_origin
                            },
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MainFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            // Physical LTR map chrome (never mirrored in Arabic!)
            if (!isFace) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Top-left: Edit location pill (Screen 1) OR North-up compass button (Screen 2) OR Lock badge (Screen 4)
                        when {
                            isLocation && !isDraftEditing && !uiState.isManualMapExpanded -> {
                                Surface(
                                    onClick = onStartDraftEdit,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(12.dp)
                                        .heightIn(min = 44.dp),
                                    shape = RoundedCornerShape(24.dp),
                                    color = Color(0xFFFFFEFA),
                                    shadowElevation = 3.dp,
                                    border = BorderStroke(0.5.dp, Color(0x14343921)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SimpleVectorIcon(
                                            kind = GuideIconKind.EDIT,
                                            tint = Color(0xFF2D4136),
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.qibla_mm_edit_position),
                                            color = Color(0xFF2D4136),
                                            fontFamily = MainFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                            isChoose -> {
                                MapNorthResetChip(
                                    bearingDeg = mapBearing,
                                    onClick = onResetNorth,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(12.dp),
                                )
                            }
                            isQibla -> {
                                val angleDeg = (relDirection as? ManualRelativeDirection.Direction)?.signedDeltaDeg ?: 0.0
                                val dx = sin(Math.toRadians(angleDeg))
                                val dy = -cos(Math.toRadians(angleDeg))
                                val badgeAlign = when {
                                    dx < 0 && dy < 0 -> Alignment.BottomEnd
                                    dx < 0 && dy >= 0 -> Alignment.TopEnd
                                    dx >= 0 && dy < 0 -> Alignment.BottomStart
                                    else -> Alignment.TopStart
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(badgeAlign)
                                        .padding(10.dp),
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color(0xFFFFFEFA),
                                    shadowElevation = 2.dp,
                                    border = BorderStroke(0.5.dp, Color(0x14343921)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        SimpleVectorIcon(
                                            kind = GuideIconKind.LOCK,
                                            tint = Color(0xFF2D4136),
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.qibla_mm_map_locked),
                                            color = Color(0xFF2D4136),
                                            fontFamily = MainFont,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }

                        // Scale bar reference below top-left control on Screen 1
                        if (isLocation && !uiState.isManualMapExpanded) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = 12.dp, top = if (isDraftEditing) 12.dp else 64.dp),
                            ) {
                                MapScaleBar(meters = scaleMeters, widthDp = scaleWidthDp.dp)
                            }
                        }

                        // Non-blocking load-failure / incomplete-timeout retry pill at top-right
                        if (uiState.manualMapLoadState == ManualMapLoadState.INCOMPLETE_TIMEOUT ||
                            uiState.manualMapLoadState == ManualMapLoadState.FAILED
                        ) {
                            val isFailed = uiState.manualMapLoadState == ManualMapLoadState.FAILED
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(start = 66.dp, top = 10.dp, end = if (isQibla) 10.dp else 64.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isFailed) palette.terraSoft else palette.cautionSoft,
                                border = BorderStroke(
                                    1.dp,
                                    (if (isFailed) palette.terra else palette.caution).copy(alpha = 0.4f),
                                ),
                                shadowElevation = 2.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (isFailed) R.string.qibla_mm_load_failed
                                            else R.string.qibla_mm_load_incomplete,
                                        ),
                                        color = if (isFailed) palette.terra else palette.caution,
                                        fontFamily = MainFont,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    TextButton(
                                        onClick = onRetryMapLoad,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.heightIn(min = 32.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.qibla_mm_retry),
                                            color = if (isFailed) palette.terra else palette.caution,
                                            fontFamily = MainFont,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }

                        // Right-side stacked + / − zoom group (Screens 1 & 2)
                        if (isLocation || isChoose) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp),
                                shape = RoundedCornerShape(15.dp),
                                color = Color(0xFFFFFEFA),
                                shadowElevation = 3.dp,
                                border = BorderStroke(0.5.dp, Color(0x14343921)),
                            ) {
                                Column {
                                    MapSquareButton(
                                        label = "+",
                                        contentDescription = stringResource(R.string.qibla_mm_zoom_in_cd),
                                        onClick = onZoomIn,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(44.dp)
                                            .height(1.dp)
                                            .background(Color(0xFFDADFD5)),
                                    )
                                    MapSquareButton(
                                        label = "−",
                                        contentDescription = stringResource(R.string.qibla_mm_zoom_out_cd),
                                        onClick = onZoomOut,
                                    )
                                }
                            }
                        }

                        // Bottom-left Expand/Shrink button (Screen 1 only, not while editing)
                        if (isLocation && !isDraftEditing) {
                            val expandCd = stringResource(
                                if (uiState.isManualMapExpanded) R.string.qibla_mm_collapse_cd
                                else R.string.qibla_mm_expand_cd,
                            )
                            Surface(
                                onClick = onToggleExpanded,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                                    .size(44.dp)
                                    .semantics { contentDescription = expandCd },
                                shape = RoundedCornerShape(15.dp),
                                color = Color(0xFFFFFEFA),
                                shadowElevation = 3.dp,
                                border = BorderStroke(0.5.dp, Color(0x14343921)),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    ExpandCollapseIcon(
                                        expanded = uiState.isManualMapExpanded,
                                        tint = Color(0xFF2D4136),
                                    )
                                }
                            }
                        }

                        // Bottom-right Recenter button (Screens 1 & 2, not while editing)
                        if ((isLocation || isChoose) && !isDraftEditing) {
                            Surface(
                                onClick = {
                                    if (isChoose || uiState.locationState.gpsFix != null) onShowMyPosition()
                                    else onRefreshDeviceLocation()
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp)
                                    .size(44.dp),
                                shape = RoundedCornerShape(15.dp),
                                color = Color(0xFFFFFEFA),
                                shadowElevation = 3.dp,
                                border = BorderStroke(0.5.dp, Color(0x14343921)),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_my_location),
                                        contentDescription = stringResource(
                                            if (isChoose || uiState.locationState.gpsFix != null) R.string.qibla_mm_show_my_position_cd
                                            else R.string.qibla_mm_refresh_gps_cd,
                                        ),
                                        tint = Color(0xFF315C83),
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }

                        // Screen 2 (`Choose`): Diagonal left/right arrows flanking 180° in physical LTR order
                        if (isChoose) {
                            val leftCd = stringResource(R.string.qibla_mm_aim_left_cd)
                            val rightCd = stringResource(R.string.qibla_mm_aim_right_cd)
                            val flipCd = stringResource(R.string.qibla_mm_flip_180_cd)
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 10.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFFFFFEFA),
                                shadowElevation = 3.dp,
                                border = BorderStroke(0.5.dp, Color(0x14343921)),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier.size(44.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        IconButton(
                                            onClick = { onManualMapNudge(-5.0) },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .semantics { contentDescription = leftCd },
                                        ) {
                                            DiagonalAimIcon(right = false, tint = Color(0xFF2D4136))
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(28.dp)
                                            .background(Color(0xFFDEDED7)),
                                    )
                                    TextButton(
                                        onClick = onFlip180,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .semantics { contentDescription = flipCd },
                                    ) {
                                        Text(
                                            text = flipLabel,
                                            color = Color(0xFF2D4136),
                                            fontFamily = MainFont,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(28.dp)
                                            .background(Color(0xFFDEDED7)),
                                    )
                                    Box(
                                        modifier = Modifier.size(44.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        IconButton(
                                            onClick = { onManualMapNudge(5.0) },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .semantics { contentDescription = rightCd },
                                        ) {
                                            DiagonalAimIcon(right = true, tint = Color(0xFF2D4136))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Optional inspected road name pill on Screen 1 exploration only
            val showInspectedRoad = isLocation && !isDraftEditing && !uiState.isManualMapExpanded &&
                (uiState.inspectedRoadName != null || uiState.hasInspectedUnnamedRoad)
            if (showInspectedRoad) {
                Surface(
                    onClick = onClearInspectedRoad,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, palette.good.copy(alpha = 0.45f)),
                    shadowElevation = 2.dp,
                ) {
                    Text(
                        text = uiState.inspectedRoadName ?: stringResource(R.string.qibla_mm_unnamed_road),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MainFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Inline rejection/warning overlay banner (Screen 2 / invalid recovery)
            if (!isFace && uiState.manualLandmarkWarning != null) {
                val warnText = when (uiState.manualLandmarkWarning) {
                    ManualLandmarkWarning.TOO_CLOSE -> stringResource(R.string.qibla_mm_landmark_close_warn)
                    ManualLandmarkWarning.REJECTED_UNCERTAINTY -> stringResource(R.string.qibla_mm_landmark_uncertainty_warn)
                    ManualLandmarkWarning.REJECTED_INVALID -> stringResource(
                        if (uiState.manualMapRejectedKeptPrevious) R.string.qibla_mm_aim_too_close_kept
                        else R.string.qibla_mm_aim_too_close,
                    )
                    ManualLandmarkWarning.INVALID_ORIGIN -> stringResource(R.string.qibla_mm_invalid_origin)
                    ManualLandmarkWarning.INVALID_DIRECTION -> stringResource(R.string.qibla_mm_invalid_direction)
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 18.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xF220382E),
                ) {
                    Text(
                        text = warnText,
                        color = Color.White,
                        fontFamily = MainFont,
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        // Copy block (hidden when map is expanded)
        if (!uiState.isManualMapExpanded) {
            Spacer(Modifier.height(10.dp))
            ManualGuideCopyBlock(
                uiState = uiState,
                isDraftEditing = isDraftEditing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 104.dp)
                    .padding(horizontal = 4.dp),
            )
            if (isLocation && !isDraftEditing) {
                ManualProvenanceRow(uiState = uiState, onRefreshLocation = onRefreshDeviceLocation)
                Spacer(Modifier.height(4.dp))
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }

        Spacer(Modifier.height(sectionGap.coerceAtMost(8.dp)))

        // Primary Action Row: single full-width 56dp pill on Screens 1–3, side-by-side Realign + Done on Screen 4.
        when {
            uiState.isManualMapExpanded -> {
                Button(
                    onClick = onToggleExpanded,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text(
                        text = stringResource(R.string.qibla_mm_collapse_cd),
                        fontFamily = MainFont,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            isDraftEditing -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onUseDraftForSession,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.qibla_mm_draft_apply),
                            fontFamily = MainFont,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancelDraftEdit,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = stringResource(R.string.qibla_cancel),
                                color = MaterialTheme.colorScheme.onBackground,
                                fontFamily = MainFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        OutlinedButton(
                            onClick = onSaveDraftAsPin,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                text = stringResource(R.string.qibla_mm_save_location),
                                color = MaterialTheme.colorScheme.primary,
                                fontFamily = MainFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            isQibla -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onExitAlign,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color(0xFFA9BCA4)),
                    ) {
                        Text(
                            text = stringResource(R.string.qibla_mm_retry),
                            color = Color(0xFF38583A),
                            fontFamily = MainFont,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Button(
                        onClick = onFinishGuide,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.qibla_mm_done),
                            fontFamily = MainFont,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            isChoose -> {
                val awaiting = uiState.isManualChooseNextAwaitingInteraction
                val nextHint = stringResource(R.string.qibla_mm_next_hint)
                val busy = !uiState.isManualCameraSettled
                Button(
                    onClick = onChooseNextClicked,
                    enabled = !busy,
                    shape = RoundedCornerShape(18.dp),
                    colors = if (awaiting) {
                        ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFE2ECE0),
                            contentColor = Color(0xFF23462C),
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    border = if (awaiting) BorderStroke(1.5.dp, Color(0xFF89AD84)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            if (awaiting) stateDescription = nextHint
                        },
                ) {
                    Text(
                        text = stringResource(R.string.qibla_mm_next_step),
                        fontFamily = MainFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            isFace -> {
                Button(
                    onClick = onConfirmManualStep1,
                    enabled = uiState.isManualCameraSettled,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(
                        text = stringResource(R.string.qibla_mm_next_step),
                        fontFamily = MainFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            else -> {
                val hasOrigin = uiState.hasConfirmedManualOrigin
                Button(
                    onClick = if (hasOrigin) onEnterAlign else onEditPositionClick,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (hasOrigin) R.string.qibla_mm_next_step
                            else R.string.qibla_mm_search_places,
                        ),
                        fontFamily = MainFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Centered "Other ways" text action below main row on all 4 screens.
        if (!uiState.isManualMapExpanded) {
            TextButton(
                onClick = onOpenMethodPicker,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .heightIn(min = 48.dp),
            ) {
                SimpleVectorIcon(
                    kind = GuideIconKind.METHODS,
                    tint = Color(0xFF486348),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.qibla_other_ways),
                    color = Color(0xFF486348),
                    fontFamily = MainFont,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }

    // Recovery dialog opened ONLY when the user taps the pale green Next button on Screen 2.
    if (uiState.isManualChooseGuidanceDialogOpen) {
        ManualChooseGuidanceDialog(
            onChoosePlace = onDismissChooseDialog,
            onContinueAnyway = onContinueChooseAnyway,
            onDismiss = onDismissChooseDialog,
        )
    }
}

@Composable
private fun ManualGuideProgressBar(
    currentScreen: ManualMapScreen,
    modifier: Modifier = Modifier,
) {
    val activeIdx = currentScreen.stepNumber - 1
    val stepAnnouncement = stringResource(R.string.qibla_mm_step_cd, currentScreen.stepNumber)
    val labels = listOf(
        stringResource(R.string.qibla_mm_phase_location),
        stringResource(R.string.qibla_mm_phase_choose),
        stringResource(R.string.qibla_mm_phase_face),
        stringResource(R.string.qibla_mm_phase_qibla),
    )
    val activeColor = MaterialTheme.colorScheme.primary
    val completedFill = Color(0xFFD8E7D1)
    val completedText = Color(0xFF355B36)
    val pendingFill = Color(0xFFE5E8DD)
    val pendingText = Color(0xFF586253)
    val trackBg = Color(0xFFD8DED2)
    val trackActive = Color(0xFF739365)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val locale = if (isRtl) Locale.forLanguageTag("ar-EG") else Locale.US

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = stepAnnouncement
            progressBarRangeInfo = ProgressBarRangeInfo(
                current = currentScreen.stepNumber.toFloat(),
                range = 1f..4f,
                steps = 2,
            )
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Track spanning between circle 1 center (12.5%) and circle 4 center (87.5%)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(2.dp)
                    .background(trackBg),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(activeIdx / 3f)
                        .height(2.dp)
                        .background(trackActive),
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                for (i in 0..3) {
                    val isPast = i < activeIdx
                    val isCurrent = i == activeIdx
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isCurrent -> activeColor
                                        isPast -> completedFill
                                        else -> pendingFill
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isPast) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = completedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Text(
                                    text = NumberFormat.getIntegerInstance(locale).format(i + 1),
                                    color = if (isCurrent) Color.White else pendingText,
                                    fontFamily = MainFont,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            labels.forEachIndexed { idx, label ->
                Text(
                    text = label,
                    color = if (idx == activeIdx) Color(0xFF345737) else Color(0xFF646E62),
                    fontFamily = MainFont,
                    fontSize = 12.sp,
                    fontWeight = if (idx == activeIdx) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ManualGuideCopyBlock(
    uiState: QiblaUiState,
    isDraftEditing: Boolean,
    modifier: Modifier = Modifier,
) {
    val (titleRes, bodyRes, tipRes) = when {
        isDraftEditing -> Triple(R.string.qibla_mm_draft_title, R.string.qibla_mm_draft_prompt, null)
        uiState.manualMapScreen == ManualMapScreen.LOCATION -> {
            val prov = uiState.effectiveManualOriginProvenance
            val isManual = prov == LocationProvenance.MANUAL_PIN || prov == LocationProvenance.SESSION_OVERRIDE
            Triple(
                R.string.qibla_mm_loc_title,
                when {
                    !uiState.hasConfirmedManualOrigin -> R.string.qibla_mm_no_origin_prompt
                    isManual -> R.string.qibla_mm_loc_body_manual
                    else -> R.string.qibla_mm_loc_body_estimated
                },
                null,
            )
        }
        uiState.manualMapScreen == ManualMapScreen.CHOOSE -> when (uiState.manualAlignmentMode) {
            ManualAlignmentMode.EXACT_POINT -> Triple(
                R.string.qibla_mm_choose_selected_title,
                R.string.qibla_mm_choose_selected_body,
                null,
            )
            ManualAlignmentMode.MANUAL -> Triple(
                R.string.qibla_mm_choose_manual_title,
                R.string.qibla_mm_choose_manual_body,
                null,
            )
            ManualAlignmentMode.INITIAL -> Triple(
                R.string.qibla_mm_choose_title,
                R.string.qibla_mm_choose_body,
                null,
            )
        }
        uiState.manualMapScreen == ManualMapScreen.FACE -> {
            val hasExact = uiState.manualAlignmentMode == ManualAlignmentMode.EXACT_POINT &&
                uiState.manualLandmarkPoint != null
            if (hasExact) {
                Triple(R.string.qibla_mm_face_selected_title, R.string.qibla_mm_face_selected_body, null)
            } else {
                Triple(R.string.qibla_mm_face_manual_title, R.string.qibla_mm_face_manual_body, null)
            }
        }
        else -> Triple(
            R.string.qibla_mm_qibla_title,
            R.string.qibla_mm_qibla_body,
            R.string.qibla_mm_qibla_tip,
        )
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(titleRes),
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = MainFont,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            lineHeight = 26.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(bodyRes),
            color = Color(0xFF445047),
            fontFamily = MainFont,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp,
        )
        if (tipRes != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                SimpleVectorIcon(
                    kind = GuideIconKind.BULB,
                    tint = Color(0xFF606B60),
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = stringResource(tipRes),
                    color = Color(0xFF606B60),
                    fontFamily = MainFont,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

@Composable
private fun ManualChooseGuidanceDialog(
    onChoosePlace: () -> Unit,
    onContinueAnyway: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            shape = RoundedCornerShape(27.dp),
            color = Color(0xFFFFFEF9),
            shadowElevation = 10.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.qibla_back),
                            tint = Color(0xFF2D4136),
                        )
                    }
                    Text(
                        text = stringResource(R.string.qibla_mm_choose_dialog_title),
                        color = Color(0xFF202F28),
                        fontFamily = MainFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp, vertical = 14.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.qibla_mm_choose_dialog_body_1),
                    color = Color(0xFF445047),
                    fontFamily = MainFont,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.qibla_mm_choose_dialog_body_2),
                    color = Color(0xFF445047),
                    fontFamily = MainFont,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp,
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onChoosePlace,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(
                        text = stringResource(R.string.qibla_mm_choose_dialog_primary),
                        fontFamily = MainFont,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = onContinueAnyway,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.qibla_mm_choose_dialog_secondary),
                        color = Color(0xFF3D5940),
                        fontFamily = MainFont,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualProvenanceRow(
    uiState: QiblaUiState,
    onRefreshLocation: () -> Unit,
) {
    val palette = rememberQiblaPalette()
    val statusText = when (uiState.manualLocationRefreshStatus) {
        ManualLocationRefreshStatus.REFRESHING -> stringResource(R.string.qibla_mm_loc_refreshing)
        ManualLocationRefreshStatus.NO_PERMISSION -> stringResource(R.string.qibla_mm_loc_no_permission)
        ManualLocationRefreshStatus.APPROXIMATE_ONLY -> stringResource(R.string.qibla_mm_loc_approx_only)
        ManualLocationRefreshStatus.TIMEOUT -> stringResource(R.string.qibla_mm_loc_timeout)
        ManualLocationRefreshStatus.UNAVAILABLE -> stringResource(R.string.qibla_mm_loc_unavailable)
        ManualLocationRefreshStatus.IDLE -> null
    }
    if (statusText != null) {
        Surface(
            shape = CircleShape,
            color = palette.cautionSoft,
            border = BorderStroke(0.5.dp, palette.caution.copy(alpha = 0.3f)),
        ) {
            Text(
                text = statusText,
                color = palette.caution,
                fontFamily = MainFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        return
    }
    val prov = uiState.effectiveManualOriginProvenance ?: return
    val provLabel = stringResource(
        when (prov) {
            LocationProvenance.LIVE -> R.string.qibla_mm_prov_live
            LocationProvenance.CACHED -> R.string.qibla_mm_prov_cached
            LocationProvenance.SAVED -> R.string.qibla_mm_prov_saved
            LocationProvenance.MANUAL_PIN -> R.string.qibla_mm_prov_pin
            LocationProvenance.SESSION_OVERRIDE -> R.string.qibla_mm_prov_session
            LocationProvenance.CITY_CENTER -> R.string.qibla_mm_prov_saved
            LocationProvenance.DEFAULT_FALLBACK -> R.string.qibla_mm_prov_saved
        },
    )
    val gps = uiState.locationState.gpsFix
    val accLabel = if (prov != LocationProvenance.MANUAL_PIN && prov != LocationProvenance.SESSION_OVERRIDE) {
        gps?.accuracyMeters?.takeIf { it.isFinite() && it > 0f }?.roundToInt()?.let { meters ->
            stringResource(R.string.qibla_mm_prov_accuracy, meters)
        }
    } else {
        null
    }
    val combined = listOfNotNull(provLabel, accLabel).joinToString(" · ")
    Surface(
        onClick = onRefreshLocation,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = combined,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            style = tightTextStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun MapNorthResetChip(
    bearingDeg: Double,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cd = stringResource(R.string.qibla_mm_reset_north_cd)
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(44.dp)
            .semantics { contentDescription = cd },
        shape = CircleShape,
        color = Color(0xFFFFFEFA),
        border = BorderStroke(0.5.dp, Color(0x14343921)),
        shadowElevation = 3.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(22.dp)) {
                rotate(degrees = (-bearingDeg).toFloat()) {
                    val north = Path().apply {
                        moveTo(size.width / 2f, 1f)
                        lineTo(size.width * 0.78f, size.height * 0.56f)
                        lineTo(size.width / 2f, size.height * 0.44f)
                        lineTo(size.width * 0.22f, size.height * 0.56f)
                        close()
                    }
                    val south = Path().apply {
                        moveTo(size.width / 2f, size.height - 1f)
                        lineTo(size.width * 0.22f, size.height * 0.56f)
                        lineTo(size.width / 2f, size.height * 0.44f)
                        lineTo(size.width * 0.78f, size.height * 0.56f)
                        close()
                    }
                    drawPath(north, color = Color(0xFFB75142))
                    drawPath(south, color = Color(0xFF8A9488))
                }
            }
        }
    }
}

@Composable
private fun MapSquareButton(
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Text(
            text = label,
            color = Color(0xFF2D4136),
            fontFamily = MainFont,
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            style = tightTextStyle,
        )
    }
}

@Composable
private fun ExpandCollapseIcon(expanded: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val s = size.minDimension / 24f
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path().apply {
            if (!expanded) {
                moveTo(9 * s, 4 * s); lineTo(4 * s, 4 * s); lineTo(4 * s, 9 * s)
                moveTo(15 * s, 4 * s); lineTo(20 * s, 4 * s); lineTo(20 * s, 9 * s)
                moveTo(9 * s, 20 * s); lineTo(4 * s, 20 * s); lineTo(4 * s, 15 * s)
                moveTo(15 * s, 20 * s); lineTo(20 * s, 20 * s); lineTo(20 * s, 15 * s)
            } else {
                moveTo(4 * s, 9 * s); lineTo(9 * s, 9 * s); lineTo(9 * s, 4 * s)
                moveTo(20 * s, 9 * s); lineTo(15 * s, 9 * s); lineTo(15 * s, 4 * s)
                moveTo(4 * s, 15 * s); lineTo(9 * s, 15 * s); lineTo(9 * s, 20 * s)
                moveTo(20 * s, 15 * s); lineTo(15 * s, 15 * s); lineTo(15 * s, 20 * s)
            }
        }
        drawPath(p, tint, style = stroke)
    }
}

@Composable
private fun DiagonalAimIcon(right: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(21.dp)) {
        val s = size.minDimension / 24f
        val stroke = Stroke(width = 1.95.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path()
        val dotCenter = if (right) Offset(6.4f * s, 20f * s) else Offset(17.6f * s, 20f * s)
        drawCircle(tint, radius = 1.6f * s, center = dotCenter, style = stroke)
        if (right) {
            p.moveTo(9f * s, 16f * s); p.lineTo(11f * s, 13.2f * s)
            p.moveTo(13f * s, 10.5f * s); p.lineTo(18f * s, 4f * s)
            p.moveTo(18f * s, 11f * s); p.lineTo(18f * s, 4f * s); p.lineTo(11f * s, 5f * s)
        } else {
            p.moveTo(15f * s, 16f * s); p.lineTo(13f * s, 13.2f * s)
            p.moveTo(11f * s, 10.5f * s); p.lineTo(6f * s, 4f * s)
            p.moveTo(6f * s, 11f * s); p.lineTo(6f * s, 4f * s); p.lineTo(13f * s, 5f * s)
        }
        drawPath(p, tint, style = stroke)
    }
}

@Composable
private fun MapScaleBar(
    meters: Int,
    widthDp: Dp,
) {
    val label = if (meters >= 1_000) {
        val km = meters / 1000.0
        val kmStr = if (km % 1.0 == 0.0) km.toInt().toString() else String.format(Locale.US, "%.1f", km)
        stringResource(R.string.qibla_mm_scale_km, kmStr)
    } else {
        stringResource(R.string.qibla_mm_scale_meters, meters)
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = MainFont,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 14.sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .width(widthDp)
                    .height(2.5.dp)
                    .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(2.dp)),
            )
        }
    }
}

private enum class GuideIconKind { EDIT, LOCK, METHODS, BULB }

@Composable
private fun SimpleVectorIcon(
    kind: GuideIconKind,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension / 24f
        val stroke = Stroke(width = 1.95.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            GuideIconKind.EDIT -> {
                val p = Path().apply {
                    moveTo(15 * s, 5 * s); lineTo(19 * s, 9 * s)
                    moveTo(4 * s, 20 * s); lineTo(8 * s, 19 * s); lineTo(21 * s, 6 * s)
                    lineTo(17 * s, 2 * s); lineTo(4 * s, 15 * s); close()
                }
                drawPath(p, tint, style = stroke)
            }
            GuideIconKind.LOCK -> {
                val body = Path().apply {
                    moveTo(5 * s, 10 * s); lineTo(19 * s, 10 * s)
                    lineTo(19 * s, 21 * s); lineTo(5 * s, 21 * s); close()
                }
                val shackle = Path().apply {
                    moveTo(8 * s, 10 * s); lineTo(8 * s, 7 * s)
                    cubicTo(8 * s, 3 * s, 16 * s, 3 * s, 16 * s, 7 * s)
                    lineTo(16 * s, 10 * s)
                }
                drawPath(body, tint, style = stroke)
                drawPath(shackle, tint, style = stroke)
            }
            GuideIconKind.METHODS -> {
                val cell = 6.5f * s
                val radius = androidx.compose.ui.geometry.CornerRadius(1.6f * s, 1.6f * s)
                val sizeCell = androidx.compose.ui.geometry.Size(cell, cell)
                drawRoundRect(tint, topLeft = Offset(3.5f * s, 3.5f * s), size = sizeCell, cornerRadius = radius, style = stroke)
                drawRoundRect(tint, topLeft = Offset(14f * s, 3.5f * s), size = sizeCell, cornerRadius = radius, style = stroke)
                drawRoundRect(tint, topLeft = Offset(3.5f * s, 14f * s), size = sizeCell, cornerRadius = radius, style = stroke)
                drawRoundRect(tint, topLeft = Offset(14f * s, 14f * s), size = sizeCell, cornerRadius = radius, style = stroke)
            }
            GuideIconKind.BULB -> {
                val bulb = Path().apply {
                    moveTo(9 * s, 18 * s); lineTo(15 * s, 18 * s)
                    moveTo(10 * s, 21 * s); lineTo(14 * s, 21 * s)
                    moveTo(9 * s, 15 * s)
                    cubicTo(9 * s, 12 * s, 6 * s, 12 * s, 6 * s, 8 * s)
                    cubicTo(6 * s, 4.7f * s, 8.7f * s, 2 * s, 12 * s, 2 * s)
                    cubicTo(15.3f * s, 2 * s, 18 * s, 4.7f * s, 18 * s, 8 * s)
                    cubicTo(18 * s, 12 * s, 15 * s, 12 * s, 15 * s, 15 * s)
                    close()
                }
                drawPath(bulb, tint, style = stroke)
            }
        }
    }
}

private fun Double.pow(exp: Double): Double = kotlin.math.exp(exp * kotlin.math.ln(this))
