package com.islamnotify.qibla.presentation

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.ui.theme.isDark
import kotlin.math.cos
import kotlin.math.sin

/**
 * Calm semantic colors matched directly to IslamNotify2's design plan (light & dark).
 */
@Immutable
internal data class QiblaPalette(
    val good: Color,
    val goodGlow: Color,
    val goodSoft: Color,
    val terra: Color,
    val terraSoft: Color,
    val caution: Color,
    val cautionSoft: Color,
    val gold: Color,
)

@Composable
internal fun rememberQiblaPalette(): QiblaPalette {
    val isDark = MaterialTheme.colorScheme.isDark
    return remember(isDark) {
        if (isDark) {
            QiblaPalette(
                good = Color(0xFF94CB97),
                goodGlow = Color(0xFF7FBE82),
                goodSoft = Color(0xFF1E3121),
                terra = Color(0xFFE68F85),
                terraSoft = Color(0xFF3B2220),
                caution = Color(0xFFEBC074),
                cautionSoft = Color(0xFF352A18),
                gold = Color(0xFFDFBE6A),
            )
        } else {
            QiblaPalette(
                good = Color(0xFF3E7347),
                goodGlow = Color(0xFF5C9A63),
                goodSoft = Color(0xFFE3F0E3),
                terra = Color(0xFFB24338),
                terraSoft = Color(0xFFF8E5E3),
                caution = Color(0xFFB57414),
                cautionSoft = Color(0xFFFAF0DC),
                gold = Color(0xFFC8A24A),
            )
        }
    }
}

internal fun areSystemAnimationsEnabled(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

/**
 * Crisp 3D isometric Kaaba medallion drawn on [Canvas] inside a high-contrast ivory badge.
 * Pops clearly over light street maps and dark themes.
 */
@Composable
fun KaabaMedallion(
    size: Dp,
    isAligned: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val kaabaCd = stringResource(R.string.qibla_kaaba_cd)
    val rimColor = if (isAligned) palette.goodGlow else Color(0x331C1C1A)
    val rimWidth = if (isAligned) 2.2.dp else 1.2.dp

    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (isAligned) 10.dp else 6.dp,
                shape = CircleShape,
                ambientColor = if (isAligned) palette.goodGlow else Color.Black,
                spotColor = if (isAligned) palette.goodGlow else Color.Black,
            )
            .background(Color(0xFFFDFCF9), CircleShape)
            .border(rimWidth, rimColor, CircleShape)
            .semantics { contentDescription = kaabaCd },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.78f)) {
            drawIsometricKaaba(
                origin = Offset.Zero,
                canvasSize = this.size.minDimension,
            )
        }
    }
}

/**
 * Draws the 3D isometric Kaaba in a virtual `36x36` coordinate box scaled to [canvasSize].
 * Shared between the map lens medallion and the animated tutorial illustrations.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawIsometricKaaba(
    origin: Offset,
    canvasSize: Float,
) {
    val scale = canvasSize / 36f
    fun pt(x: Float, y: Float) = Offset(origin.x + x * scale, origin.y + y * scale)

    // Subtle ground shadow
    drawOval(
        color = Color.Black.copy(alpha = 0.22f),
        topLeft = pt(6.8f, 29.0f),
        size = Size(22.4f * scale, 5.0f * scale),
    )

    // Obsidian roof (top face)
    val roof = Path().apply {
        moveTo(pt(18f, 3.5f).x, pt(18f, 3.5f).y)
        lineTo(pt(30.5f, 9.8f).x, pt(30.5f, 9.8f).y)
        lineTo(pt(18f, 16.1f).x, pt(18f, 16.1f).y)
        lineTo(pt(5.5f, 9.8f).x, pt(5.5f, 9.8f).y)
        close()
    }
    drawPath(roof, Color(0xFF3B3A35))

    // Subtle roof rim highlight
    val roofHighlight = Path().apply {
        moveTo(pt(5.5f, 9.8f).x, pt(5.5f, 9.8f).y)
        lineTo(pt(18f, 3.5f).x, pt(18f, 3.5f).y)
        lineTo(pt(30.5f, 9.8f).x, pt(30.5f, 9.8f).y)
    }
    drawPath(roofHighlight, Color(0xFF615F57), style = Stroke(width = 0.7f * scale))

    // Left shaded wall
    val leftWall = Path().apply {
        moveTo(pt(5.5f, 9.8f).x, pt(5.5f, 9.8f).y)
        lineTo(pt(18f, 16.1f).x, pt(18f, 16.1f).y)
        lineTo(pt(18f, 30.8f).x, pt(18f, 30.8f).y)
        lineTo(pt(5.5f, 24.5f).x, pt(5.5f, 24.5f).y)
        close()
    }
    drawPath(leftWall, Color(0xFF141412))

    // Right lit wall
    val rightWall = Path().apply {
        moveTo(pt(18f, 16.1f).x, pt(18f, 16.1f).y)
        lineTo(pt(30.5f, 9.8f).x, pt(30.5f, 9.8f).y)
        lineTo(pt(30.5f, 24.5f).x, pt(30.5f, 24.5f).y)
        lineTo(pt(18f, 30.8f).x, pt(18f, 30.8f).y)
        close()
    }
    drawPath(rightWall, Color(0xFF262521))

    // Marble base rim
    val baseRim = Path().apply {
        moveTo(pt(5.5f, 24.5f).x, pt(5.5f, 24.5f).y)
        lineTo(pt(18f, 30.8f).x, pt(18f, 30.8f).y)
        lineTo(pt(30.5f, 24.5f).x, pt(30.5f, 24.5f).y)
    }
    drawPath(baseRim, Color(0xFFDDD8CA), style = Stroke(width = 0.9f * scale))

    // Gold Kiswah belt (left face)
    val leftBelt = Path().apply {
        moveTo(pt(5.5f, 14.3f).x, pt(5.5f, 14.3f).y)
        lineTo(pt(18f, 20.6f).x, pt(18f, 20.6f).y)
        lineTo(pt(18f, 23.5f).x, pt(18f, 23.5f).y)
        lineTo(pt(5.5f, 17.2f).x, pt(5.5f, 17.2f).y)
        close()
    }
    drawPath(leftBelt, Color(0xFFCFA442))

    // Gold Kiswah belt (right face)
    val rightBelt = Path().apply {
        moveTo(pt(18f, 20.6f).x, pt(18f, 20.6f).y)
        lineTo(pt(30.5f, 14.3f).x, pt(30.5f, 14.3f).y)
        lineTo(pt(30.5f, 17.2f).x, pt(30.5f, 17.2f).y)
        lineTo(pt(18f, 23.5f).x, pt(18f, 23.5f).y)
        close()
    }
    drawPath(rightBelt, Color(0xFFF2CD6B))

    // Subtle calligraphic dashes along the Kiswah belt
    val dash = PathEffect.dashPathEffect(floatArrayOf(1.7f * scale, 1.1f * scale), 0f)
    drawLine(
        color = Color(0xFF8C6D24),
        start = pt(6.4f, 16.2f),
        end = pt(17.2f, 21.6f),
        strokeWidth = 0.55f * scale,
        pathEffect = dash,
    )
    drawLine(
        color = Color(0xFFA6822A),
        start = pt(18.8f, 21.6f),
        end = pt(29.6f, 16.2f),
        strokeWidth = 0.55f * scale,
        pathEffect = dash,
    )

    // Gold door frame and door panel on the right wall
    val doorFrame = Path().apply {
        moveTo(pt(21.2f, 22.5f).x, pt(21.2f, 22.5f).y)
        lineTo(pt(25.6f, 20.3f).x, pt(25.6f, 20.3f).y)
        lineTo(pt(25.6f, 26.8f).x, pt(25.6f, 26.8f).y)
        lineTo(pt(21.2f, 29.0f).x, pt(21.2f, 29.0f).y)
        close()
    }
    drawPath(doorFrame, Color(0xFF151412))

    val doorLeaf = Path().apply {
        moveTo(pt(21.6f, 22.8f).x, pt(21.6f, 22.8f).y)
        lineTo(pt(25.2f, 21.0f).x, pt(25.2f, 21.0f).y)
        lineTo(pt(25.2f, 26.5f).x, pt(25.2f, 26.5f).y)
        lineTo(pt(21.6f, 28.3f).x, pt(21.6f, 28.3f).y)
        close()
    }
    drawPath(doorLeaf, Color(0xFFE8C058))

    // Vertical center corner seam
    drawLine(
        color = Color(0xFF0C0C0B).copy(alpha = 0.65f),
        start = pt(18f, 16.1f),
        end = pt(18f, 30.8f),
        strokeWidth = 0.55f * scale,
    )
}

/**
 * Rotating Qibla green shaft, sharp arrowhead, and floating [KaabaMedallion].
 * Uses `graphicsLayer { rotationZ = ... }` so sensor ticks only invalidate the draw phase.
 */
@Composable
fun QiblaArrowOverlay(
    arrowRotationDeg: Float,
    lensSize: Dp,
    isAligned: Boolean,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
) {
    val palette = rememberQiblaPalette()
    val arrowColor = accentColor ?: if (isAligned) palette.goodGlow else palette.good
    val medallionSize = (lensSize * 0.165f).coerceIn(34.dp, 46.dp)
    val shaftTopOffset = (lensSize * 0.055f).coerceIn(10.dp, 16.dp)

    Box(
        modifier = modifier
            .size(lensSize)
            .graphicsLayer { rotationZ = arrowRotationDeg },
        contentAlignment = Alignment.Center,
    ) {
        // Shaft and crisp arrowhead from center upward toward the Kaaba badge
        Canvas(modifier = Modifier.size(lensSize)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val medallionPx = medallionSize.toPx()
            val topEdgePx = shaftTopOffset.toPx()
            val arrowTipY = topEdgePx + medallionPx + 2.dp.toPx()
            val shaftWidth = (lensSize * 0.017f).coerceIn(3.5.dp, 5.dp).toPx()
            val headHalfW = shaftWidth * 2.15f
            val headHeight = shaftWidth * 2.75f

            // Subtle white backing stroke so the green shaft stays crisp over map labels and roads
            drawLine(
                color = Color.White.copy(alpha = 0.85f),
                start = Offset(cx, cy),
                end = Offset(cx, arrowTipY + headHeight * 0.65f),
                strokeWidth = shaftWidth + 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = arrowColor,
                start = Offset(cx, cy),
                end = Offset(cx, arrowTipY + headHeight * 0.65f),
                strokeWidth = shaftWidth,
                cap = StrokeCap.Round,
            )

            // Crisp triangular arrowhead
            val headPath = Path().apply {
                moveTo(cx, arrowTipY)
                lineTo(cx - headHalfW, arrowTipY + headHeight)
                lineTo(cx + headHalfW, arrowTipY + headHeight)
                close()
            }
            drawPath(headPath, Color.White.copy(alpha = 0.9f), style = Stroke(width = 2.4.dp.toPx()))
            drawPath(headPath, arrowColor)
        }

        // Kaaba medallion anchored neatly near the top edge of the lens
        KaabaMedallion(
            size = medallionSize,
            isAligned = isAligned,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = shaftTopOffset),
        )
    }
}

/**
 * Center user dot sitting calmly inside the circular lens above the shaft origin.
 */
@Composable
fun UserCenterDot(
    isAligned: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val dotColor = if (isAligned) palette.goodGlow else MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .size(14.dp)
            .shadow(3.dp, CircleShape)
            .background(Color(0xFFFDFCF9), CircleShape)
            .padding(3.dp)
            .background(dotColor, CircleShape),
    )
}

/**
 * Fixed top pointer triangle indicating where the top edge of the phone points.
 */
@Composable
fun TopPhonePointer(
    lensSize: Dp,
    isAligned: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val pointerColor = if (isAligned) palette.goodGlow else MaterialTheme.colorScheme.primary

    Canvas(
        modifier = modifier
            .size(width = 16.dp, height = 11.dp)
            .offset(y = -(lensSize / 2f) + 3.dp),
    ) {
        val path = Path().apply {
            moveTo(size.width / 2f, size.height)
            lineTo(0f, 0f)
            lineTo(size.width, 0f)
            close()
        }
        drawPath(path, Color.White.copy(alpha = 0.9f), style = Stroke(width = 2.dp.toPx()))
        drawPath(path, pointerColor)
    }
}

/**
 * Subtle rotating True North cardinal ring just outside the circular lens:
 * - Cardinal letters `N / E / S / W` (`ش / ق / ج / غ`), softly accented for True North.
 * - 4 delicate diagonal intercardinal ticks at `45°`, `135°`, `225°`, `315°` (no text labels).
 * - Each letter counter-rotates so glyphs remain upright at all headings.
 */
private val INTERCARDINAL_ANGLES_DEG = doubleArrayOf(45.0, 135.0, 225.0, 315.0)

@Composable
fun TrueNorthCardinalRing(
    activeHeadingDeg: Float,
    lensSize: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val ringSize = QiblaLayoutMath.computeCardinalRingSizeDp(lensSize.value).dp
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.36f)
    val normalTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val northTextColor = palette.terra
    val labelSizeSp = if (lensSize < 210.dp) 10.sp else 11.sp
    val labelRadius = ringSize / 2f - 4.dp

    val labelN = stringResource(R.string.qibla_cardinal_n)
    val labelE = stringResource(R.string.qibla_cardinal_e)
    val labelS = stringResource(R.string.qibla_cardinal_s)
    val labelW = stringResource(R.string.qibla_cardinal_w)
    val cardinals = remember(labelN, labelE, labelS, labelW) {
        listOf(
            Triple(labelN, 0.0, true),
            Triple(labelE, 90.0, false),
            Triple(labelS, 180.0, false),
            Triple(labelW, 270.0, false),
        )
    }

    Box(
        modifier = modifier
            .size(ringSize)
            .graphicsLayer { rotationZ = -activeHeadingDeg }
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        // 4 delicate diagonal intercardinal ticks at 45°, 135°, 225°, 315° (no NE/SE/SW/NW labels)
        Canvas(modifier = Modifier.size(ringSize)) {
            val radius = size.minDimension / 2f - 7.dp.toPx()
            val halfTick = 4.5.dp.toPx()
            val cx = size.width / 2f
            val cy = size.height / 2f
            for (deg in INTERCARDINAL_ANGLES_DEG) {
                val rad = Math.toRadians(deg - 90.0)
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                drawLine(
                    color = tickColor,
                    start = Offset(cx + cosA * (radius - halfTick), cy + sinA * (radius - halfTick)),
                    end = Offset(cx + cosA * (radius + halfTick), cy + sinA * (radius + halfTick)),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        // Upright counter-rotating cardinal letters
        cardinals.forEach { (label, angleDeg, isNorth) ->
            val rad = Math.toRadians(angleDeg - 90.0)
            val dx = labelRadius * cos(rad).toFloat()
            val dy = labelRadius * sin(rad).toFloat()
            Text(
                text = label,
                color = if (isNorth) northTextColor else normalTextColor,
                fontFamily = MainFont,
                fontSize = labelSizeSp,
                fontWeight = if (isNorth) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .absoluteOffset(x = dx, y = dy)
                    .graphicsLayer { rotationZ = activeHeadingDeg },
            )
        }
    }
}

/**
 * Expanding calm green pulse ring triggered once when alignment transitions `false -> true`.
 */
@Composable
fun AlignmentRippleRing(
    triggerKey: Int,
    lensSize: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val progress = remember { Animatable(1f) }
    val animationsEnabled = remember { areSystemAnimationsEnabled() }

    LaunchedEffect(triggerKey) {
        if (triggerKey > 0 && animationsEnabled) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            )
        } else {
            progress.snapTo(1f)
        }
    }

    if (triggerKey > 0 && progress.value < 0.99f) {
        val scale = 0.98f + progress.value * 0.17f
        val alpha = (1f - progress.value) * 0.72f
        Box(
            modifier = modifier
                .size(lensSize + 6.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .border(2.5.dp, palette.goodGlow, CircleShape),
        )
    }
}

/**
 * Gentle animated phone-leveling illustration for the `"Hold phone flat"` TiltGuard cue.
 */
@Composable
fun LevelPhoneIllustration(
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val animationsEnabled = remember { areSystemAnimationsEnabled() }

    val tiltAngle = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "tiltGuide")
        val angle by infinite.animateFloat(
            initialValue = -14f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "tiltAngle",
        )
        angle
    } else {
        0f
    }

    Canvas(modifier = modifier.size(width = 76.dp, height = 56.dp)) {
        val w = size.width
        val h = size.height
        // Soft floor shadow
        drawOval(
            color = primary.copy(alpha = 0.15f),
            topLeft = Offset(w * 0.14f, h * 0.74f),
            size = Size(w * 0.72f, h * 0.2f),
        )
        withTransform({
            rotate(degrees = tiltAngle, pivot = Offset(w / 2f, h * 0.56f))
        }) {
            val phoneW = w * 0.62f
            val phoneH = h * 0.34f
            val left = (w - phoneW) / 2f
            val top = h * 0.34f
            drawRoundRect(
                color = surface,
                topLeft = Offset(left, top),
                size = Size(phoneW, phoneH),
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
            )
            drawRoundRect(
                color = primary,
                topLeft = Offset(left, top),
                size = Size(phoneW, phoneH),
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                style = Stroke(width = 2.4.dp.toPx()),
            )
            // Level bubble track
            drawRoundRect(
                color = palette.goodSoft,
                topLeft = Offset(w * 0.34f, top + phoneH * 0.3f),
                size = Size(w * 0.32f, phoneH * 0.4f),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            drawCircle(
                color = palette.good,
                radius = phoneH * 0.14f,
                center = Offset(w / 2f + tiltAngle * 0.45f, top + phoneH * 0.5f),
            )
        }
    }
}

/**
 * Shared animated pulsing state for the header `?` help button:
 * `(rippleScale, rippleAlpha, buttonScale)`.
 * Returns a calm static state when system animations are disabled.
 */
@Composable
internal fun rememberHelpHaloState(): Triple<Float, Float, Float> {
    val animationsEnabled = remember { areSystemAnimationsEnabled() }
    if (!animationsEnabled) return Triple(1f, 0f, 1f)
    val infinite = rememberInfiniteTransition(label = "helpPop")
    val progress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "helpPopProgress",
    )
    val rippleScale = when {
        progress < 0.62f -> {
            val t = progress / 0.62f
            val eased = 1f - (1f - t) * (1f - t)
            0.96f + eased * (1.42f - 0.96f)
        }
        else -> 1.42f
    }
    val rippleAlpha = when {
        progress < 0.12f -> (progress / 0.12f) * 0.36f
        progress < 0.62f -> (1f - (progress - 0.12f) / 0.50f) * 0.36f
        else -> 0f
    }
    val buttonScale = when {
        progress < 0.20f -> 1f + (progress / 0.20f) * 0.06f
        progress < 0.45f -> 1.06f - ((progress - 0.20f) / 0.25f) * 0.06f
        else -> 1f
    }
    return Triple(rippleScale, rippleAlpha, buttonScale)
}
