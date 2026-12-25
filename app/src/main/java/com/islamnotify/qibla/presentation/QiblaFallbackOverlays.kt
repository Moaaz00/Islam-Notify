package com.islamnotify.qibla.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.ui.theme.isDark
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure, framework-free angle and confidence-cone math for Stage 6 offline fallback dials.
 */
object QiblaFallbackMath {
    const val CLEAN_CONE_HALF_ANGLE_DEG: Float = 12f
    const val CAUTION_CONE_HALF_ANGLE_DEG: Float = 32f
    const val JAMMED_CONE_HALF_ANGLE_DEG: Float = 55f
    const val MAX_CONE_HALF_ANGLE_DEG: Float = 90f

    /**
     * Signed angle in `(-180.0, 180.0]` relative to **screen TOP (`0°` = Qibla)** where the
     * drawn gray shadow guide line must be placed.
     *
     * Proof: when the flat phone faces world azimuth `φ`, the drawn line points toward
     * `φ + (shadowAzimuth - qibla)`. Spinning the phone until the drawn line overlaps the real
     * cast shadow (`shadowAzimuth`) forces `φ ≡ qibla (mod 360°)`, so the top of the phone and
     * the green Qibla arrow point straight at the Kaaba.
     */
    fun shadowGuideAngleDeg(qiblaBearingDeg: Double, shadowAzimuthDeg: Double): Double =
        AngleMath.shortestAngleDelta(fromDeg = qiblaBearingDeg, toDeg = shadowAzimuthDeg)

    /**
     * Signed angle in `(-180.0, 180.0]` relative to **screen TOP (`0°` = Qibla)** where the
     * subtle sun indicator sits (strictly opposite the cast shadow).
     */
    fun sunIconAngleDeg(qiblaBearingDeg: Double, sunAzimuthDeg: Double): Double =
        AngleMath.shortestAngleDelta(fromDeg = qiblaBearingDeg, toDeg = sunAzimuthDeg)

    /**
     * Half-angle (in degrees) of the translucent confidence fan drawn around the Qibla arrow in
     * the compass dial. Its baseline is a visual indicator, augmented by the provider's error estimate
     * when available.
     */
    fun computeConfidenceConeHalfAngleDeg(
        health: MagneticHealth,
        conservativeErrorDeg: Double?,
    ): Float {
        val baseline = when (health) {
            MagneticHealth.CLEAN -> CLEAN_CONE_HALF_ANGLE_DEG
            MagneticHealth.CAUTION -> CAUTION_CONE_HALF_ANGLE_DEG
            MagneticHealth.JAMMED -> JAMMED_CONE_HALF_ANGLE_DEG
            MagneticHealth.UNAVAILABLE -> return 0f
        }
        val estimatedError = conservativeErrorDeg
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.toFloat()
            ?: 0f
        return maxOf(baseline, estimatedError).coerceAtMost(MAX_CONE_HALF_ANGLE_DEG)
    }
}

/**
 * Clean sunlit parchment dial for **Shadow Match** (offline daytime backup).
 *
 * Keeps Qibla pointing straight UP (`0°` toward the top phone pointer) and draws:
 * - The gray shadow guide line at `shortestAngleDelta(qiblaBearing, shadowAzimuth)`.
 * - A subtle amber sun indicator opposite the shadow.
 * - An upright pen/stick center target ring.
 */
@Composable
fun ShadowMatchDialContent(
    uiState: QiblaUiState,
    lensSize: Dp,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.isDark
    val palette = rememberQiblaPalette()
    val cd = stringResource(R.string.qibla_shadow_cd)

    val centerBg = if (isDark) Color(0xFF28241C) else Color(0xFFFDF9EE)
    val edgeBg = if (isDark) Color(0xFF1A1813) else Color(0xFFEDE2C7)
    val ringColor = if (isDark) Color(0xFF5C5444) else Color(0xFFC9BC9D)
    val tickColor = if (isDark) Color(0xFF7D7462).copy(alpha = 0.45f) else Color(0xFF8C7E62).copy(alpha = 0.35f)
    val shadowBedColor = if (isDark) Color.Black.copy(alpha = 0.35f) else Color(0xFF5E6366).copy(alpha = 0.18f)
    val shadowLineColor = if (isDark) Color(0xFFC3C7CA) else Color(0xFF5E6366)
    val sunColor = if (isDark) Color(0xFFEBC066) else Color(0xFFD69A2D)
    val penTargetBg = if (isDark) Color(0xFF332E24) else Color(0xFFFBF8F1)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.radialGradient(colors = listOf(centerBg, edgeBg)))
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        val guidance = uiState.shadowGuidance
        val shadowAngle = uiState.shadowGuideAngleDeg
        val sunAngle = uiState.sunIconAngleDeg

        // Base parchment rings and subtle radial ticks
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = size.minDimension / 2f

            drawCircle(
                color = ringColor.copy(alpha = 0.4f),
                radius = radius * 0.72f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.3f),
                radius = radius * 0.42f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx()),
            )

            for (deg in 0 until 360 step 30) {
                val rad = Math.toRadians(deg - 90.0)
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val inner = radius * if (deg % 90 == 0) 0.87f else 0.91f
                val outer = radius * 0.96f
                drawLine(
                    color = tickColor,
                    start = Offset(cx + cosA * inner, cy + sinA * inner),
                    end = Offset(cx + cosA * outer, cy + sinA * outer),
                    strokeWidth = if (deg % 90 == 0) 1.8.dp.toPx() else 1.1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            if (guidance is ShadowGuidance.Usable && shadowAngle != null && sunAngle != null) {
                // Subtle amber sun indicator opposite the cast shadow
                val sunOrbit = radius * 0.78f
                val sunRad = Math.toRadians(sunAngle - 90.0)
                val sunCenter = Offset(
                    x = cx + cos(sunRad).toFloat() * sunOrbit,
                    y = cy + sin(sunRad).toFloat() * sunOrbit,
                )
                drawCircle(
                    color = sunColor.copy(alpha = if (isDark) 0.22f else 0.18f),
                    radius = 15.dp.toPx(),
                    center = sunCenter,
                )
                for (rayIdx in 0 until 8) {
                    val rayRad = Math.toRadians(rayIdx * 45.0)
                    val rStart = 7.dp.toPx()
                    val rEnd = 10.5.dp.toPx()
                    drawLine(
                        color = sunColor.copy(alpha = 0.85f),
                        start = Offset(
                            sunCenter.x + cos(rayRad).toFloat() * rStart,
                            sunCenter.y + sin(rayRad).toFloat() * rStart,
                        ),
                        end = Offset(
                            sunCenter.x + cos(rayRad).toFloat() * rEnd,
                            sunCenter.y + sin(rayRad).toFloat() * rEnd,
                        ),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(
                    color = sunColor,
                    radius = 5.2.dp.toPx(),
                    center = sunCenter,
                )

                // Drawn gray shadow guide line pointing along shadowAzimuth relative to Qibla (top = 0°)
                withTransform({
                    rotate(degrees = shadowAngle.toFloat(), pivot = Offset(cx, cy))
                }) {
                    val startY = cy - radius * 0.08f
                    val endY = cy - radius * 0.88f
                    drawLine(
                        color = shadowBedColor,
                        start = Offset(cx, startY),
                        end = Offset(cx, endY),
                        strokeWidth = 13.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = shadowLineColor,
                        start = Offset(cx, startY),
                        end = Offset(cx, endY),
                        strokeWidth = 5.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = centerBg.copy(alpha = 0.55f),
                        start = Offset(cx, cy - radius * 0.14f),
                        end = Offset(cx, cy - radius * 0.82f),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                    )
                }
            }
        }

        when {
            uiState.bearingResult is QiblaBearingResult.AtKaaba -> {
                Text(
                    text = stringResource(R.string.qibla_meta_at_kaaba),
                    color = palette.good,
                    fontFamily = MainFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }

            uiState.bearingResult is QiblaBearingResult.Antipodal -> {
                Text(
                    text = stringResource(R.string.qibla_meta_antipodal),
                    color = palette.good,
                    fontFamily = MainFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }

            guidance is ShadowGuidance.Usable && shadowAngle != null -> {
                // Qibla arrow points straight UP toward top pointer (0° on screen)
                QiblaArrowOverlay(
                    arrowRotationDeg = 0f,
                    lensSize = lensSize,
                    isAligned = false,
                )

                // Upright pen / stick center target ring
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .border(2.dp, shadowLineColor.copy(alpha = 0.85f), CircleShape)
                        .background(penTargetBg, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(shadowLineColor, CircleShape),
                    )
                }
            }

            guidance is ShadowGuidance.SunTooHighOverhead -> {
                // Guard: calm amber note inside dial — never draw a bogus shadow line
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OverheadSunBadge(color = palette.caution, bg = palette.cautionSoft)
                    Text(
                        text = stringResource(R.string.qibla_shadow_too_high_note),
                        color = palette.caution,
                        fontFamily = MainFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        lineHeight = 17.sp,
                    )
                }
            }

            else -> {
                // Guard: SunBelowHorizon or missing coordinates — never show a bogus shadow line
                Text(
                    text = stringResource(R.string.qibla_shadow_no_sun_note),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = MainFont,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
    }
}

/**
 * Clean calm circular dial for **Honest Compass** (offline night / uncached backup).
 *
 * Displays a translucent confidence fan/cone around the Qibla arrow whose color and width
 * reflect magnetic reliability honestly — never showing a fake green checkmark or glow when
 * health is `CAUTION`, `JAMMED`, or `UNAVAILABLE`.
 */
@Composable
fun HonestCompassDialContent(
    uiState: QiblaUiState,
    lensSize: Dp,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.isDark
    val palette = rememberQiblaPalette()
    val cd = stringResource(R.string.qibla_compass_offline_cd)

    val centerBg = if (isDark) Color(0xFF212420) else Color(0xFFFAF9F4)
    val edgeBg = if (isDark) Color(0xFF161916) else Color(0xFFECEAE0)
    val ringColor = if (isDark) Color(0xFF474E47) else Color(0xFFCCCAB9)
    val tickColor = if (isDark) Color(0xFF7B857B).copy(alpha = 0.45f) else Color(0xFF7D7B6E).copy(alpha = 0.35f)

    val health = uiState.basicCompassHealth
    val isLoading = uiState.hasMagnetometer && (
        uiState.isInitialLocationLoading ||
            uiState.isCompassLocationRefreshing ||
            (uiState.hasCompassLocation && !uiState.hasLiveBasicCompassDial && uiState.compassLocationErrorDeg < 45.0)
        )
    val hasSensor = uiState.hasMagnetometer && health != MagneticHealth.UNAVAILABLE && !isLoading
    val effectiveAligned = uiState.isAligned && uiState.isLiveHeadingTrustworthy

    val targetConeColor = when {
        !hasSensor -> Color.Transparent
        health == MagneticHealth.CLEAN -> palette.goodGlow
        health == MagneticHealth.CAUTION -> palette.caution
        else -> palette.terra
    }
    val targetArrowAccent = when {
        !hasSensor -> palette.good
        health == MagneticHealth.CLEAN -> if (effectiveAligned) palette.goodGlow else palette.good
        health == MagneticHealth.CAUTION -> palette.caution
        else -> palette.terra
    }
    val coneColor by animateColorAsState(
        targetValue = targetConeColor,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "honestConeColor",
    )
    val arrowAccent by animateColorAsState(
        targetValue = targetArrowAccent,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "honestArrowColor",
    )
    val coneHalfAngle by animateFloatAsState(
        targetValue = if (isLoading) 0f else uiState.confidenceConeHalfAngleDeg,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "honestConeHalfAngle",
    )
    val coneAlpha by animateFloatAsState(
        targetValue = if (hasSensor && uiState.confidenceConeHalfAngleDeg > 0f) 1f else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "honestConeAlpha",
    )
    val arrowRotation = uiState.relativeArrowDeg

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.radialGradient(colors = listOf(centerBg, edgeBg)))
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        // Dial rings, ticks, and translucent confidence cone
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = size.minDimension / 2f

            // Subtle degree ticks
            for (deg in 0 until 360 step 10) {
                val isMajor = deg % 30 == 0
                val rad = Math.toRadians(deg - 90.0)
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val inner = radius * if (isMajor) 0.87f else 0.92f
                val outer = radius * 0.96f
                drawLine(
                    color = tickColor,
                    start = Offset(cx + cosA * inner, cy + sinA * inner),
                    end = Offset(cx + cosA * outer, cy + sinA * outer),
                    strokeWidth = if (isMajor) 1.6.dp.toPx() else 0.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            drawCircle(
                color = ringColor.copy(alpha = 0.4f),
                radius = radius * 0.72f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.28f),
                radius = radius * 0.42f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx()),
            )

            // Translucent confidence fan/cone centered around the Qibla arrow
            if (hasSensor && arrowRotation != null && coneHalfAngle > 0.5f && coneAlpha > 0.01f) {
                drawConfidenceCone(
                    arrowRotationDeg = arrowRotation.toFloat(),
                    coneHalfAngleDeg = coneHalfAngle,
                    coneColor = coneColor,
                    isDark = isDark,
                    alphaMultiplier = coneAlpha,
                )
            }
        }

        if (!uiState.hasMagnetometer) {
            // Honest plain-language unavailable sensor notice (never a fake arrow or green glow)
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NoCompassBadge(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    bg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                )
                Text(
                    text = stringResource(R.string.qibla_compass_unavailable_notice),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = MainFont,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                )
            }
        } else if (isLoading) {
            CompassLoadingDialContent(
                lensSize = lensSize,
                accentColor = palette.goodGlow,
            )
        } else {
            if (arrowRotation != null) {
                QiblaArrowOverlay(
                    arrowRotationDeg = arrowRotation.toFloat(),
                    lensSize = lensSize,
                    isAligned = effectiveAligned,
                    accentColor = arrowAccent,
                )
            }
            UserCenterDot(isAligned = effectiveAligned)
        }
    }
}

/**
 * Calm breathing halo + orbital sweep around the centered 3D Kaaba medallion while the compass
 * initializes or acquires fresh sensors after resume. Respects reduced-motion settings.
 */
@Composable
private fun CompassLoadingDialContent(
    lensSize: Dp,
    accentColor: Color,
) {
    val animationsEnabled = remember { areSystemAnimationsEnabled() }
    val ringSize = (lensSize * 0.46f).coerceIn(88.dp, 124.dp)
    val medallionSize = (lensSize * 0.23f).coerceIn(44.dp, 58.dp)

    val (breathScale, breathAlpha, orbitAngle) = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "compassLoadingDial")
        val scale by infinite.animateFloat(
            initialValue = 0.93f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "loadingBreathScale",
        )
        val alpha by infinite.animateFloat(
            initialValue = 0.42f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "loadingBreathAlpha",
        )
        val angle by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "loadingOrbitAngle",
        )
        Triple(scale, alpha, angle)
    } else {
        Triple(1f, 0.55f, 0f)
    }

    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(ringSize)
                .graphicsLayer {
                    scaleX = breathScale
                    scaleY = breathScale
                    alpha = breathAlpha
                }
                .border(1.5.dp, accentColor.copy(alpha = 0.35f), CircleShape),
        )
        Canvas(
            modifier = Modifier
                .size(ringSize)
                .graphicsLayer { rotationZ = orbitAngle },
        ) {
            val strokePx = 2.6.dp.toPx()
            val inset = strokePx / 2f
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = 82f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
        KaabaMedallion(
            size = medallionSize,
            isAligned = false,
        )
    }
}

/**
 * Draws a translucent confidence fan/cone centered around [arrowRotationDeg] inside a circular
 * lens or dial. Shared between [QiblaMode.HONEST_COMPASS] and interfered [QiblaMode.AUTO_ROTATE_MAP].
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawConfidenceCone(
    arrowRotationDeg: Float,
    coneHalfAngleDeg: Float,
    coneColor: Color,
    isDark: Boolean,
    fillAlphaCenter: Float = if (isDark) 0.14f else 0.12f,
    fillAlphaEdge: Float = if (isDark) 0.30f else 0.26f,
    strokeAlpha: Float = 0.52f,
    alphaMultiplier: Float = 1f,
) {
    val clampedAlpha = alphaMultiplier.coerceIn(0f, 1f)
    if (clampedAlpha <= 0.01f) return
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = size.minDimension / 2f
    val coneRadius = radius * 0.86f
    val topLeft = Offset(cx - coneRadius, cy - coneRadius)
    val coneSize = Size(coneRadius * 2f, coneRadius * 2f)
    val startAngle = arrowRotationDeg - 90f - coneHalfAngleDeg
    val sweepAngle = coneHalfAngleDeg * 2f

    drawArc(
        brush = Brush.radialGradient(
            colors = listOf(
                coneColor.copy(alpha = fillAlphaCenter * clampedAlpha),
                coneColor.copy(alpha = fillAlphaEdge * clampedAlpha),
            ),
            center = Offset(cx, cy),
            radius = coneRadius,
        ),
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = true,
        topLeft = topLeft,
        size = coneSize,
    )
    drawArc(
        color = coneColor.copy(alpha = strokeAlpha * clampedAlpha),
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = false,
        topLeft = topLeft,
        size = coneSize,
        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
    )
}

@Composable
internal fun LiveConfidenceConeOverlay(
    arrowRotationDeg: Float,
    coneHalfAngleDeg: Float,
    coneColor: Color,
    modifier: Modifier = Modifier,
    alphaMultiplier: Float = 1f,
) {
    val isDark = MaterialTheme.colorScheme.isDark
    Canvas(modifier = modifier.fillMaxSize()) {
        if (coneHalfAngleDeg > 0.5f && alphaMultiplier > 0.01f) {
            drawConfidenceCone(
                arrowRotationDeg = arrowRotationDeg,
                coneHalfAngleDeg = coneHalfAngleDeg,
                coneColor = coneColor,
                isDark = isDark,
                fillAlphaCenter = if (isDark) 0.18f else 0.16f,
                fillAlphaEdge = if (isDark) 0.36f else 0.32f,
                strokeAlpha = 0.65f,
                alphaMultiplier = alphaMultiplier,
            )
        }
    }
}

@Composable
private fun OverheadSunBadge(
    color: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(bg, CircleShape)
            .border(1.2.dp, color.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = color, radius = 5.5.dp.toPx(), center = c)
            for (i in 0 until 8) {
                val rad = Math.toRadians(i * 45.0)
                drawLine(
                    color = color,
                    start = Offset(c.x + cos(rad).toFloat() * 8.dp.toPx(), c.y + sin(rad).toFloat() * 8.dp.toPx()),
                    end = Offset(c.x + cos(rad).toFloat() * 11.dp.toPx(), c.y + sin(rad).toFloat() * 11.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun NoCompassBadge(
    color: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(bg, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension * 0.42f
            drawCircle(color = color, radius = r, center = c, style = Stroke(1.8.dp.toPx()))
            // Crossed-out slash indicating no compass sensor
            drawLine(
                color = color,
                start = Offset(c.x - r * 0.72f, c.y + r * 0.72f),
                end = Offset(c.x + r * 0.72f, c.y - r * 0.72f),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
