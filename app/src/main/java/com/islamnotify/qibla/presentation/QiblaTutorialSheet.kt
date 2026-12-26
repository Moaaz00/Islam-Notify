package com.islamnotify.qibla.presentation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.qibla.domain.model.QiblaMode

internal const val COMPASS_CALIBRATION_STEP_INDEX = 2

private data class TutorialStepCopy(
    val titleRes: Int,
    val bodyRes: Int,
)

/**
 * Friendly, animated 3-step visual tutorial bottom sheet triggered by the `?` button.
 * Tailored dynamically to [QiblaMode.AUTO_ROTATE_MAP], [QiblaMode.MANUAL_MAP],
 * [QiblaMode.SHADOW_MATCH], and [QiblaMode.HONEST_COMPASS].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiblaTutorialSheet(
    mode: QiblaMode,
    initialStepIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val palette = rememberQiblaPalette()

    val (titleRes, steps, tipRes) = remember(mode) {
        when (mode) {
            QiblaMode.MANUAL_MAP -> Triple(
                R.string.qibla_tut_manual_title,
                listOf(
                    TutorialStepCopy(R.string.qibla_tut_manual_s1_title, R.string.qibla_tut_manual_s1_body),
                    TutorialStepCopy(R.string.qibla_tut_manual_s2_title, R.string.qibla_tut_manual_s2_body),
                    TutorialStepCopy(R.string.qibla_tut_manual_s3_title, R.string.qibla_tut_manual_s3_body),
                    TutorialStepCopy(R.string.qibla_tut_manual_s4_title, R.string.qibla_tut_manual_s4_body),
                ),
                null,
            )
            QiblaMode.PAN_PIN -> Triple(
                R.string.qibla_tut_picker_title,
                listOf(
                    TutorialStepCopy(R.string.qibla_tut_picker_s1_title, R.string.qibla_tut_picker_s1_body),
                    TutorialStepCopy(R.string.qibla_tut_picker_s2_title, R.string.qibla_tut_picker_s2_body),
                ),
                null,
            )
            QiblaMode.SHADOW_MATCH -> Triple(
                R.string.qibla_tut_shadow_title,
                listOf(
                    TutorialStepCopy(R.string.qibla_tut_shadow_s1_title, R.string.qibla_tut_shadow_s1_body),
                    TutorialStepCopy(R.string.qibla_tut_shadow_s2_title, R.string.qibla_tut_shadow_s2_body),
                    TutorialStepCopy(R.string.qibla_tut_shadow_s3_title, R.string.qibla_tut_shadow_s3_body),
                ),
                R.string.qibla_shadow_clock_tip,
            )
            QiblaMode.HONEST_COMPASS -> Triple(
                R.string.qibla_tut_compass_title,
                listOf(
                    TutorialStepCopy(R.string.qibla_tut_compass_s1_title, R.string.qibla_tut_compass_s1_body),
                    TutorialStepCopy(R.string.qibla_tut_compass_s2_title, R.string.qibla_tut_compass_s2_body),
                    TutorialStepCopy(R.string.qibla_tut_compass_s3_title, R.string.qibla_tut_compass_s3_body),
                    TutorialStepCopy(R.string.qibla_tut_compass_s4_title, R.string.qibla_tut_compass_s4_body),
                ),
                R.string.qibla_tut_compass_tip,
            )
            else -> Triple(
                R.string.qibla_tut_auto_title,
                listOf(
                    TutorialStepCopy(R.string.qibla_tut_auto_s1_title, R.string.qibla_tut_auto_s1_body),
                    TutorialStepCopy(R.string.qibla_tut_auto_s2_title, R.string.qibla_tut_auto_s2_body),
                    TutorialStepCopy(R.string.qibla_tut_auto_s3_title, R.string.qibla_tut_auto_s3_body),
                ),
                R.string.qibla_tut_auto_tip,
            )
        }
    }
    var stepIndex by remember(mode, initialStepIndex) {
        mutableIntStateOf(initialStepIndex.coerceIn(0, steps.lastIndex))
    }
    val step = steps[stepIndex]

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.qibla_tut_kicker),
                        color = MaterialTheme.colorScheme.primary,
                        fontFamily = MainFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(titleRes),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MainFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.qibla_tut_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Animated illustration frame
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    TutorialIllustration(
                        mode = mode,
                        stepIndex = stepIndex,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(164.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Step copy (warm & concise: 1 title + 1 short sentence)
            Text(
                text = stringResource(step.titleRes),
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = MainFont,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(step.bodyRes),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = MainFont,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp,
                modifier = Modifier.fillMaxWidth(),
            )

            // Helpful calm tip card (Auto-Rotate street note or Shadow Match clock accuracy note)
            if (tipRes != null) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.cautionSoft,
                    border = BorderStroke(1.dp, palette.caution.copy(alpha = 0.25f)),
                ) {
                    Text(
                        text = stringResource(tipRes),
                        color = palette.caution,
                        fontFamily = MainFont,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // Step dots (>= 48dp accessible touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                steps.indices.forEach { idx ->
                    val active = idx == stepIndex
                    val dotCd = stringResource(R.string.qibla_tut_step_dot_cd, idx + 1, steps.size)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .semantics { contentDescription = dotCd }
                            .clickable(role = Role.Button) { stepIndex = idx },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = if (active) 22.dp else 8.dp, height = 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Prev / Next buttons (>= 48dp touch target)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { if (stepIndex > 0) stepIndex-- else onDismiss() },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (stepIndex > 0) R.string.qibla_tut_back else R.string.qibla_tut_close,
                        ),
                        fontFamily = MainFont,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = {
                        if (stepIndex < steps.lastIndex) stepIndex++ else onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (stepIndex < steps.lastIndex) R.string.qibla_tut_next
                            else R.string.qibla_tut_done,
                        ),
                        fontFamily = MainFont,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TutorialIllustration(
    mode: QiblaMode,
    stepIndex: Int,
    modifier: Modifier = Modifier,
) {
    val palette = rememberQiblaPalette()
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val outline = MaterialTheme.colorScheme.outlineVariant
    val animationsEnabled = remember { areSystemAnimationsEnabled() }

    val motion = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "tutAnim")
        val value by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "tutMotion",
        )
        value
    } else {
        0.5f
    }

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f

        when (mode) {
            QiblaMode.SHADOW_MATCH -> {
                val sunColor = Color(0xFFD69A2D)
                val shadowGray = Color(0xFF6B7074)
                when (stepIndex) {
                    0 -> {
                        // Step 1: Flat phone in open sunlight
                        val sunCenter = Offset(cx + 68.dp.toPx(), cy - 42.dp.toPx())
                        drawCircle(sunColor.copy(alpha = 0.16f), radius = 26.dp.toPx() + motion * 4.dp.toPx(), center = sunCenter)
                        drawCircle(sunColor, radius = 12.dp.toPx(), center = sunCenter)
                        // Subtle sun rays toward phone
                        for (i in -1..1) {
                            drawLine(
                                color = sunColor.copy(alpha = 0.42f),
                                start = Offset(sunCenter.x - 16.dp.toPx(), sunCenter.y + 14.dp.toPx() + i * 7.dp.toPx()),
                                end = Offset(cx + 12.dp.toPx() + i * 16.dp.toPx(), cy + 6.dp.toPx()),
                                strokeWidth = 1.6.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                            )
                        }
                        // Flat phone rectangle
                        drawOval(
                            color = primary.copy(alpha = 0.12f),
                            topLeft = Offset(cx - 76.dp.toPx(), cy + 28.dp.toPx()),
                            size = Size(152.dp.toPx(), 20.dp.toPx()),
                        )
                        val phoneW = 132.dp.toPx()
                        val phoneH = 22.dp.toPx()
                        drawRoundRect(
                            color = surface,
                            topLeft = Offset(cx - phoneW / 2f, cy + 8.dp.toPx()),
                            size = Size(phoneW, phoneH),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                        )
                        drawRoundRect(
                            color = primary,
                            topLeft = Offset(cx - phoneW / 2f, cy + 8.dp.toPx()),
                            size = Size(phoneW, phoneH),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                            style = Stroke(2.2.dp.toPx()),
                        )
                    }
                    1 -> {
                        // Step 2: Upright pen on dot casting a clear shadow
                        val r = 56.dp.toPx()
                        drawCircle(Color(0xFFF6EEDB), radius = r, center = Offset(cx, cy + 8.dp.toPx()))
                        drawCircle(outline, radius = r, center = Offset(cx, cy + 8.dp.toPx()), style = Stroke(1.8.dp.toPx()))
                        // Cast shadow sweeping slightly with motion
                        val shadowEnd = Offset(cx - 38.dp.toPx(), cy + 22.dp.toPx() - motion * 8.dp.toPx())
                        drawLine(
                            color = shadowGray.copy(alpha = 0.55f),
                            start = Offset(cx, cy + 8.dp.toPx()),
                            end = shadowEnd,
                            strokeWidth = 7.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        // Center target ring
                        drawCircle(surface, radius = 10.dp.toPx(), center = Offset(cx, cy + 8.dp.toPx()))
                        drawCircle(shadowGray, radius = 10.dp.toPx(), center = Offset(cx, cy + 8.dp.toPx()), style = Stroke(1.8.dp.toPx()))
                        // Upright pen shaft
                        drawLine(
                            color = primary,
                            start = Offset(cx, cy + 8.dp.toPx()),
                            end = Offset(cx, cy - 48.dp.toPx()),
                            strokeWidth = 6.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(sunColor, radius = 6.dp.toPx(), center = Offset(cx, cy - 52.dp.toPx()))
                    }
                    else -> {
                        // Step 3: Real shadow aligns onto drawn gray guide line -> Qibla arrow points straight up
                        val r = 56.dp.toPx()
                        val center = Offset(cx, cy + 6.dp.toPx())
                        drawCircle(Color(0xFFF6EEDB), radius = r, center = center)
                        drawCircle(palette.good.copy(alpha = 0.45f), radius = r, center = center, style = Stroke(2.dp.toPx()))
                        // Fixed gray guide line at +125° from top
                        withTransform({
                            rotate(degrees = 125f, pivot = center)
                        }) {
                            drawLine(
                                color = shadowGray.copy(alpha = 0.45f),
                                start = center,
                                end = Offset(cx, center.y - r * 0.85f),
                                strokeWidth = 9.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        // Animated real shadow swinging smoothly onto the gray guide line
                        val shadowAngle = 90f + 35f * motion
                        withTransform({
                            rotate(degrees = shadowAngle, pivot = center)
                        }) {
                            drawLine(
                                color = Color(0xFF3E4245),
                                start = center,
                                end = Offset(cx, center.y - r * 0.82f),
                                strokeWidth = 3.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        // Qibla arrow pointing straight UP toward top
                        drawLine(
                            color = palette.good,
                            start = center,
                            end = Offset(cx, center.y - 26.dp.toPx()),
                            strokeWidth = 4.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(Color(0xFFFDFCF9), radius = 14.dp.toPx(), center = Offset(cx, center.y - 38.dp.toPx()))
                        drawIsometricKaaba(
                            origin = Offset(cx - 10.dp.toPx(), center.y - 48.dp.toPx()),
                            canvasSize = 20.dp.toPx(),
                        )
                        drawCircle(shadowGray, radius = 4.5.dp.toPx(), center = center)
                    }
                }
            }

            QiblaMode.HONEST_COMPASS -> {
                when (stepIndex) {
                    0 -> {
                        // Step 1: Remove magnetic case/clasp pulling away from phone (geometrically centered)
                        val shift = motion * 18.dp.toPx()
                        val phoneW = 48.dp.toPx()
                        val phoneH = 78.dp.toPx()
                        val phoneCenterX = cx - 34.dp.toPx() - shift * 0.3f
                        val phoneRectTopLeft = Offset(phoneCenterX - phoneW / 2f, cy - phoneH / 2f)
                        drawRoundRect(
                            color = surface,
                            topLeft = phoneRectTopLeft,
                            size = Size(phoneW, phoneH),
                            cornerRadius = CornerRadius(10.dp.toPx()),
                        )
                        drawRoundRect(
                            color = primary,
                            topLeft = phoneRectTopLeft,
                            size = Size(phoneW, phoneH),
                            cornerRadius = CornerRadius(10.dp.toPx()),
                            style = Stroke(2.2.dp.toPx()),
                        )
                        // Unmistakable U-shaped horseshoe magnet with silver pole tips + slash, pulling away
                        val magCenter = Offset(cx + 34.dp.toPx() + shift * 0.55f, cy)
                        val magnetW = 24.dp.toPx()
                        val magnetArmH = 16.dp.toPx()
                        val magnetTop = magCenter.y - 14.dp.toPx()
                        val magnetStroke = 6.5.dp.toPx()
                        val tipColor = Color(0xFFBDC3C7)
                        drawCircle(palette.terraSoft.copy(alpha = 0.7f), radius = 24.dp.toPx(), center = magCenter)
                        // Left & right arms pointing down (classic horseshoe magnet silhouette)
                        drawLine(
                            color = palette.terra,
                            start = Offset(magCenter.x - magnetW / 2f, magCenter.y),
                            end = Offset(magCenter.x - magnetW / 2f, magnetTop + magnetW / 2f),
                            strokeWidth = magnetStroke,
                            cap = StrokeCap.Butt,
                        )
                        drawLine(
                            color = palette.terra,
                            start = Offset(magCenter.x + magnetW / 2f, magCenter.y),
                            end = Offset(magCenter.x + magnetW / 2f, magnetTop + magnetW / 2f),
                            strokeWidth = magnetStroke,
                            cap = StrokeCap.Butt,
                        )
                        // Top rounded arch
                        drawArc(
                            color = palette.terra,
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = false,
                            topLeft = Offset(magCenter.x - magnetW / 2f, magnetTop),
                            size = Size(magnetW, magnetW),
                            style = Stroke(width = magnetStroke, cap = StrokeCap.Butt),
                        )
                        // Distinct metallic silver pole tips at bottom
                        drawLine(
                            color = tipColor,
                            start = Offset(magCenter.x - magnetW / 2f, magCenter.y),
                            end = Offset(magCenter.x - magnetW / 2f, magCenter.y + magnetArmH * 0.65f),
                            strokeWidth = magnetStroke,
                            cap = StrokeCap.Butt,
                        )
                        drawLine(
                            color = tipColor,
                            start = Offset(magCenter.x + magnetW / 2f, magCenter.y),
                            end = Offset(magCenter.x + magnetW / 2f, magCenter.y + magnetArmH * 0.65f),
                            strokeWidth = magnetStroke,
                            cap = StrokeCap.Butt,
                        )
                        // Crisp "keep away" diagonal slash across the magnet badge
                        drawLine(
                            color = palette.terra.copy(alpha = 0.85f),
                            start = Offset(magCenter.x - 17.dp.toPx(), magCenter.y + 17.dp.toPx()),
                            end = Offset(magCenter.x + 17.dp.toPx(), magCenter.y - 17.dp.toPx()),
                            strokeWidth = 2.6.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    1 -> {
                        // Step 2: Step 2 paces away from metal/laptop bar (geometrically balanced around cx)
                        val wallLeft = cx - 72.dp.toPx()
                        val wallW = 18.dp.toPx()
                        drawRoundRect(
                            color = outline.copy(alpha = 0.7f),
                            topLeft = Offset(wallLeft, cy - 38.dp.toPx()),
                            size = Size(wallW, 76.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        // Spacing dashed arrow
                        val endX = cx + 22.dp.toPx() + motion * 30.dp.toPx()
                        drawLine(
                            color = palette.caution,
                            start = Offset(wallLeft + wallW + 10.dp.toPx(), cy),
                            end = Offset(endX - 24.dp.toPx(), cy),
                            strokeWidth = 2.4.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                            cap = StrokeCap.Round,
                        )
                        // Person / phone dot stepping away
                        drawCircle(palette.goodSoft, radius = 20.dp.toPx(), center = Offset(endX, cy))
                        drawCircle(palette.good, radius = 9.dp.toPx(), center = Offset(endX, cy))
                    }
                    2 -> {
                        // Step 3: Smooth figure-8 (∞) calibration motion
                        val rx = 60.dp.toPx()
                        val ry = 32.dp.toPx()
                        val path = Path().apply {
                            val steps = 64
                            for (i in 0..steps) {
                                val t = (i.toDouble() / steps) * 2.0 * Math.PI
                                val denom = 1.0 + kotlin.math.sin(t) * kotlin.math.sin(t)
                                val x = cx + (rx * kotlin.math.cos(t) / denom).toFloat()
                                val y = cy + (ry * kotlin.math.sin(t) * kotlin.math.cos(t) * 1.45 / denom).toFloat()
                                if (i == 0) moveTo(x, y) else lineTo(x, y)
                            }
                            close()
                        }
                        drawPath(
                            path = path,
                            color = primary.copy(alpha = 0.28f),
                            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawPath(
                            path = path,
                            color = primary.copy(alpha = 0.65f),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())),
                            ),
                        )
                        // Animated mini-phone gliding along the figure-8 path
                        val t = motion * 2.0 * Math.PI
                        val denom = 1.0 + kotlin.math.sin(t) * kotlin.math.sin(t)
                        val px = cx + (rx * kotlin.math.cos(t) / denom).toFloat()
                        val py = cy + (ry * kotlin.math.sin(t) * kotlin.math.cos(t) * 1.45 / denom).toFloat()
                        drawCircle(palette.goodSoft, radius = 16.dp.toPx(), center = Offset(px, py))
                        drawRoundRect(
                            color = surface,
                            topLeft = Offset(px - 8.dp.toPx(), py - 12.dp.toPx()),
                            size = Size(16.dp.toPx(), 24.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = palette.good,
                            topLeft = Offset(px - 8.dp.toPx(), py - 12.dp.toPx()),
                            size = Size(16.dp.toPx(), 24.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                    else -> {
                        // Step 4: Kaaba arrow turns smoothly to line up with the fixed top phone pointer (centered)
                        val r = 54.dp.toPx()
                        val center = Offset(cx, cy + 2.dp.toPx())
                        drawCircle(surface, radius = r, center = center)
                        drawCircle(
                            color = if (motion > 0.85f) palette.goodGlow else outline,
                            radius = r,
                            center = center,
                            style = Stroke(if (motion > 0.85f) 2.4.dp.toPx() else 1.8.dp.toPx()),
                        )
                        // Fixed unique green top pointer triangle at 12 o'clock
                        val tip = Path().apply {
                            moveTo(cx, center.y - r + 10.dp.toPx())
                            lineTo(cx - 8.dp.toPx(), center.y - r - 4.dp.toPx())
                            lineTo(cx + 8.dp.toPx(), center.y - r - 4.dp.toPx())
                            close()
                        }
                        drawPath(tip, palette.good)
                        // Rotating Kaaba arrow smoothly lining up to 0° (meeting the top pointer)
                        val angle = 36f * (1f - motion)
                        withTransform({
                            rotate(degrees = angle, pivot = center)
                        }) {
                            drawLine(
                                color = palette.good,
                                start = center,
                                end = Offset(cx, center.y - 25.dp.toPx()),
                                strokeWidth = 4.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawCircle(Color(0xFFFDFCF9), radius = 14.dp.toPx(), center = Offset(cx, center.y - 37.dp.toPx()))
                            drawCircle(outline, radius = 14.dp.toPx(), center = Offset(cx, center.y - 37.dp.toPx()), style = Stroke(1.2.dp.toPx()))
                            drawIsometricKaaba(
                                origin = Offset(cx - 10.dp.toPx(), center.y - 47.dp.toPx()),
                                canvasSize = 20.dp.toPx(),
                            )
                        }
                        drawCircle(primary, radius = 4.5.dp.toPx(), center = center)
                    }
                }
            }

            QiblaMode.AUTO_ROTATE_MAP -> {
            when (stepIndex) {
                0 -> {
                    // Step 1: Phone lying flat with drifting green level bubble + crossed magnet
                    drawOval(
                        color = primary.copy(alpha = 0.12f),
                        topLeft = Offset(cx - 82.dp.toPx(), cy + 28.dp.toPx()),
                        size = Size(164.dp.toPx(), 26.dp.toPx()),
                    )
                    val bob = (motion - 0.5f) * 8.dp.toPx()
                    val phoneW = 136.dp.toPx()
                    val phoneH = 26.dp.toPx()
                    val phoneTop = cy - 8.dp.toPx() + bob
                    drawRoundRect(
                        color = primary,
                        topLeft = Offset(cx - phoneW / 2f, phoneTop + 8.dp.toPx()),
                        size = Size(phoneW, phoneH - 4.dp.toPx()),
                        cornerRadius = CornerRadius(10.dp.toPx()),
                    )
                    drawRoundRect(
                        color = surface,
                        topLeft = Offset(cx - phoneW / 2f, phoneTop),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(10.dp.toPx()),
                    )
                    drawRoundRect(
                        color = primary,
                        topLeft = Offset(cx - phoneW / 2f, phoneTop),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(10.dp.toPx()),
                        style = Stroke(width = 2.4.dp.toPx()),
                    )
                    // Spirit level bubble
                    drawRoundRect(
                        color = palette.goodSoft,
                        topLeft = Offset(cx - 34.dp.toPx(), phoneTop + 8.dp.toPx()),
                        size = Size(68.dp.toPx(), 10.dp.toPx()),
                        cornerRadius = CornerRadius(5.dp.toPx()),
                    )
                    drawCircle(
                        color = palette.good,
                        radius = 4.dp.toPx(),
                        center = Offset(cx + (motion - 0.5f) * 28.dp.toPx(), phoneTop + 13.dp.toPx()),
                    )
                    // Small crossed-out magnet badge
                    val badgeCenter = Offset(cx + 76.dp.toPx(), cy - 42.dp.toPx())
                    drawCircle(palette.terraSoft, radius = 16.dp.toPx(), center = badgeCenter)
                    drawCircle(palette.terra, radius = 16.dp.toPx(), center = badgeCenter, style = Stroke(1.6.dp.toPx()))
                    drawArc(
                        color = palette.terra,
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(badgeCenter.x - 6.dp.toPx(), badgeCenter.y - 4.dp.toPx()),
                        size = Size(12.dp.toPx(), 11.dp.toPx()),
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawLine(
                        color = palette.terra,
                        start = Offset(badgeCenter.x - 9.dp.toPx(), badgeCenter.y + 9.dp.toPx()),
                        end = Offset(badgeCenter.x + 9.dp.toPx(), badgeCenter.y - 9.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                1 -> {
                    // Step 2: Rotating Kaaba arrow turning toward top green pointer
                    val r = 56.dp.toPx()
                    drawCircle(surface, radius = r, center = Offset(cx, cy + 6.dp.toPx()))
                    drawCircle(outline, radius = r, center = Offset(cx, cy + 6.dp.toPx()), style = Stroke(2.dp.toPx()))
                    // Top triangle pointer
                    val tip = Path().apply {
                        moveTo(cx, cy - r + 14.dp.toPx())
                        lineTo(cx - 7.dp.toPx(), cy - r + 2.dp.toPx())
                        lineTo(cx + 7.dp.toPx(), cy - r + 2.dp.toPx())
                        close()
                    }
                    drawPath(tip, palette.good)
                    val angle = 38f * (1f - motion) - 10f * motion
                    val pivotOffset = Offset(cx, cy + 6.dp.toPx())
                    withTransform({
                        rotate(degrees = angle, pivot = pivotOffset)
                    }) {
                        drawLine(
                            color = palette.good,
                            start = Offset(cx, cy + 6.dp.toPx()),
                            end = Offset(cx, cy - 26.dp.toPx()),
                            strokeWidth = 4.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(Color(0xFFFDFCF9), radius = 15.dp.toPx(), center = Offset(cx, cy - 42.dp.toPx()))
                        drawCircle(outline, radius = 15.dp.toPx(), center = Offset(cx, cy - 42.dp.toPx()), style = Stroke(1.3.dp.toPx()))
                        drawIsometricKaaba(
                            origin = Offset(cx - 11.dp.toPx(), cy - 53.dp.toPx()),
                            canvasSize = 22.dp.toPx(),
                        )
                    }
                    drawCircle(primary, radius = 5.dp.toPx(), center = Offset(cx, cy + 6.dp.toPx()))
                }
                else -> {
                    // Step 3: Calm pulsing green alignment glow around centered Kaaba
                    val baseR = 42.dp.toPx()
                    val haloR = baseR + motion * 22.dp.toPx()
                    drawCircle(
                        color = palette.goodGlow.copy(alpha = (1f - motion) * 0.45f),
                        radius = haloR,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = palette.goodSoft,
                        radius = baseR,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = palette.goodGlow,
                        radius = baseR,
                        center = Offset(cx, cy),
                        style = Stroke(2.5.dp.toPx()),
                    )
                    drawCircle(Color(0xFFFDFCF9), radius = 22.dp.toPx(), center = Offset(cx, cy))
                    drawIsometricKaaba(
                        origin = Offset(cx - 15.dp.toPx(), cy - 15.dp.toPx()),
                        canvasSize = 30.dp.toPx(),
                    )
                }
            }
            }
            QiblaMode.PAN_PIN -> {
                val mapBg = Color(0xFFEDE9DC)
                val roadColor = surface
                val gpsBlue = Color(0xFF1A73E8)
                when (stepIndex) {
                    0 -> {
                        // Step 1: Map card with streets + center teardrop pin gently hovering
                        val cardW = 168.dp.toPx()
                        val cardH = 104.dp.toPx()
                        val left = cx - cardW / 2f
                        val top = cy - cardH / 2f
                        drawRoundRect(
                            color = mapBg,
                            topLeft = Offset(left, top),
                            size = Size(cardW, cardH),
                            cornerRadius = CornerRadius(14.dp.toPx()),
                        )
                        drawRoundRect(
                            color = outline,
                            topLeft = Offset(left, top),
                            size = Size(cardW, cardH),
                            cornerRadius = CornerRadius(14.dp.toPx()),
                            style = Stroke(1.5.dp.toPx()),
                        )
                        val shift = (motion - 0.5f) * 14.dp.toPx()
                        drawLine(
                            color = roadColor,
                            start = Offset(left + 10.dp.toPx(), cy + 10.dp.toPx()),
                            end = Offset(left + cardW - 10.dp.toPx(), cy + 4.dp.toPx()),
                            strokeWidth = 8.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color(0xFFF3DE9F),
                            start = Offset(cx + shift, top + 10.dp.toPx()),
                            end = Offset(cx + shift + 8.dp.toPx(), top + cardH - 10.dp.toPx()),
                            strokeWidth = 8.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        // Center teardrop pin
                        val lift = motion * 5.dp.toPx()
                        drawOval(
                            color = Color.Black.copy(alpha = 0.16f),
                            topLeft = Offset(cx - 10.dp.toPx(), cy + 12.dp.toPx()),
                            size = Size(20.dp.toPx(), 6.dp.toPx()),
                        )
                        val pinTipY = cy + 14.dp.toPx() - lift
                        val pinHeadY = pinTipY - 22.dp.toPx()
                        val pinPath = Path().apply {
                            moveTo(cx, pinTipY)
                            cubicTo(
                                cx - 15.dp.toPx(), pinTipY - 12.dp.toPx(),
                                cx - 15.dp.toPx(), pinHeadY - 11.dp.toPx(),
                                cx, pinHeadY - 11.dp.toPx(),
                            )
                            cubicTo(
                                cx + 15.dp.toPx(), pinHeadY - 11.dp.toPx(),
                                cx + 15.dp.toPx(), pinTipY - 12.dp.toPx(),
                                cx, pinTipY,
                            )
                            close()
                        }
                        drawPath(pinPath, primary)
                        drawPath(pinPath, Color.White, style = Stroke(2.dp.toPx()))
                        drawCircle(Color.White, radius = 4.5.dp.toPx(), center = Offset(cx, pinHeadY))
                    }
                    else -> {
                        // Step 2: Symmetric GPS circle (blue) and Pin circle (primary) side by side
                        val leftCx = cx - 42.dp.toPx()
                        val rightCx = cx + 42.dp.toPx()
                        val btnR = 26.dp.toPx()
                        // GPS circle
                        drawCircle(gpsBlue.copy(alpha = 0.14f + motion * 0.08f), radius = btnR + 4.dp.toPx(), center = Offset(leftCx, cy))
                        drawCircle(surface, radius = btnR, center = Offset(leftCx, cy))
                        drawCircle(gpsBlue, radius = btnR, center = Offset(leftCx, cy), style = Stroke(2.dp.toPx()))
                        drawCircle(gpsBlue, radius = 8.dp.toPx(), center = Offset(leftCx, cy), style = Stroke(2.dp.toPx()))
                        drawCircle(gpsBlue, radius = 3.2.dp.toPx(), center = Offset(leftCx, cy))
                        for (angle in listOf(0f, 90f, 180f, 270f)) {
                            withTransform({ rotate(angle, Offset(leftCx, cy)) }) {
                                drawLine(
                                    color = gpsBlue,
                                    start = Offset(leftCx, cy - 12.dp.toPx()),
                                    end = Offset(leftCx, cy - 8.dp.toPx()),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        // Pin circle
                        drawCircle(primary.copy(alpha = 0.14f + (1f - motion) * 0.08f), radius = btnR + 4.dp.toPx(), center = Offset(rightCx, cy))
                        drawCircle(primary, radius = btnR, center = Offset(rightCx, cy))
                        // Crisp white thumbtack silhouette inside
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(rightCx - 7.dp.toPx(), cy - 11.dp.toPx()),
                            size = Size(14.dp.toPx(), 4.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(rightCx, cy - 7.dp.toPx()),
                            end = Offset(rightCx, cy + 2.dp.toPx()),
                            strokeWidth = 6.dp.toPx(),
                            cap = StrokeCap.Butt,
                        )
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(rightCx - 9.dp.toPx(), cy + 1.dp.toPx()),
                            size = Size(18.dp.toPx(), 3.5.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(rightCx, cy + 4.5.dp.toPx()),
                            end = Offset(rightCx, cy + 12.dp.toPx()),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
            QiblaMode.MANUAL_MAP -> {
                val mapBg = Color(0xFFEDE9DC)
                val gpsBlue = Color(0xFF277BE5)
                val guideInk = Color(0xFF384356)
                when (stepIndex) {
                    0 -> {
                        // Step 1: Check your location — map card with pulsing blue dot & Edit pill
                        val cardW = 172.dp.toPx()
                        val cardH = 104.dp.toPx()
                        val left = cx - cardW / 2f
                        val top = cy - cardH / 2f
                        drawRoundRect(mapBg, Offset(left, top), Size(cardW, cardH), CornerRadius(14.dp.toPx()))
                        drawRoundRect(outline, Offset(left, top), Size(cardW, cardH), CornerRadius(14.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                        drawLine(surface, Offset(left + 8.dp.toPx(), cy + 6.dp.toPx()), Offset(left + cardW - 8.dp.toPx(), cy + 12.dp.toPx()), strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(Color(0xFFF3DE9F), Offset(cx - 2.dp.toPx(), top + 8.dp.toPx()), Offset(cx + 4.dp.toPx(), top + cardH - 8.dp.toPx()), strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
                        // Pulsing GPS halo + blue dot
                        drawCircle(gpsBlue.copy(alpha = 0.18f), radius = 16.dp.toPx() + motion * 7.dp.toPx(), center = Offset(cx, cy + 8.dp.toPx()))
                        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy + 8.dp.toPx()))
                        drawCircle(gpsBlue, radius = 6.5.dp.toPx(), center = Offset(cx, cy + 8.dp.toPx()))
                        // Small top-left Edit pill indicator
                        drawRoundRect(surface, Offset(left + 10.dp.toPx(), top + 10.dp.toPx()), Size(52.dp.toPx(), 18.dp.toPx()), CornerRadius(9.dp.toPx()))
                        drawRoundRect(outline, Offset(left + 10.dp.toPx(), top + 10.dp.toPx()), Size(52.dp.toPx(), 18.dp.toPx()), CornerRadius(9.dp.toPx()), style = Stroke(1.dp.toPx()))
                        drawLine(primary, Offset(left + 20.dp.toPx(), top + 19.dp.toPx()), Offset(left + 50.dp.toPx(), top + 19.dp.toPx()), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    }
                    1 -> {
                        // Step 2: Search or tap a nearby place — search bar + map + dashed arrow pointing to tapped place
                        val cardW = 172.dp.toPx()
                        val cardH = 104.dp.toPx()
                        val left = cx - cardW / 2f
                        val top = cy - cardH / 2f
                        drawRoundRect(mapBg, Offset(left, top), Size(cardW, cardH), CornerRadius(14.dp.toPx()))
                        drawRoundRect(outline, Offset(left, top), Size(cardW, cardH), CornerRadius(14.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                        // Mini search bar at top of card
                        drawRoundRect(surface, Offset(left + 12.dp.toPx(), top + 8.dp.toPx()), Size(cardW - 24.dp.toPx(), 18.dp.toPx()), CornerRadius(8.dp.toPx()))
                        drawRoundRect(outline, Offset(left + 12.dp.toPx(), top + 8.dp.toPx()), Size(cardW - 24.dp.toPx(), 18.dp.toPx()), CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
                        drawCircle(primary, radius = 3.5.dp.toPx(), center = Offset(left + 24.dp.toPx(), top + 17.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                        // Rotating map street cross + fixed dashed arrow straight up to target dot
                        val pivot = Offset(cx, cy + 28.dp.toPx())
                        val spin = (1f - motion) * 26f
                        withTransform({ rotate(degrees = spin, pivot = pivot) }) {
                            drawLine(surface, Offset(cx - 56.dp.toPx(), pivot.y - 16.dp.toPx()), Offset(cx + 56.dp.toPx(), pivot.y - 16.dp.toPx()), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(primary.copy(alpha = 0.24f), radius = 12.dp.toPx(), center = Offset(cx, pivot.y - 40.dp.toPx()))
                            drawCircle(primary, radius = 5.dp.toPx(), center = Offset(cx, pivot.y - 40.dp.toPx()))
                        }
                        drawLine(
                            color = guideInk,
                            start = pivot,
                            end = Offset(cx, pivot.y - 34.dp.toPx()),
                            strokeWidth = 2.6.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                        )
                        val tip = Path().apply {
                            moveTo(cx, pivot.y - 42.dp.toPx())
                            lineTo(cx - 6.dp.toPx(), pivot.y - 30.dp.toPx())
                            lineTo(cx + 6.dp.toPx(), pivot.y - 30.dp.toPx())
                            close()
                        }
                        drawPath(tip, guideInk)
                        drawCircle(Color.White, radius = 7.dp.toPx(), center = pivot)
                        drawCircle(gpsBlue, radius = 5.dp.toPx(), center = pivot)
                    }
                    2 -> {
                        // Step 3: Turn body & phone together toward the chosen landmark
                        val landmarkCenter = Offset(cx, cy - 42.dp.toPx())
                        drawCircle(palette.goodSoft, radius = 18.dp.toPx(), center = landmarkCenter)
                        // Simple mosque dome landmark silhouette
                        val dome = Path().apply {
                            moveTo(cx - 10.dp.toPx(), landmarkCenter.y + 7.dp.toPx())
                            lineTo(cx - 10.dp.toPx(), landmarkCenter.y)
                            cubicTo(cx - 10.dp.toPx(), landmarkCenter.y - 8.dp.toPx(), cx, landmarkCenter.y - 11.dp.toPx(), cx, landmarkCenter.y - 11.dp.toPx())
                            cubicTo(cx, landmarkCenter.y - 11.dp.toPx(), cx + 10.dp.toPx(), landmarkCenter.y - 8.dp.toPx(), cx + 10.dp.toPx(), landmarkCenter.y)
                            lineTo(cx + 10.dp.toPx(), landmarkCenter.y + 7.dp.toPx())
                            close()
                        }
                        drawPath(dome, primary)
                        // Sightline dashed arrow
                        drawLine(
                            color = primary,
                            start = Offset(cx, cy + 12.dp.toPx()),
                            end = Offset(cx, cy - 18.dp.toPx()),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                        )
                        val arrowHead = Path().apply {
                            moveTo(cx, cy - 23.dp.toPx())
                            lineTo(cx - 6.dp.toPx(), cy - 12.dp.toPx())
                            lineTo(cx + 6.dp.toPx(), cy - 12.dp.toPx())
                            close()
                        }
                        drawPath(arrowHead, primary)
                        // Phone turning gently to align straight up toward landmark
                        val phonePivot = Offset(cx, cy + 32.dp.toPx())
                        val turnAngle = 24f * (1f - motion)
                        drawOval(primary.copy(alpha = 0.14f), Offset(cx - 32.dp.toPx(), cy + 38.dp.toPx()), Size(64.dp.toPx(), 16.dp.toPx()))
                        withTransform({ rotate(degrees = turnAngle, pivot = phonePivot) }) {
                            drawRoundRect(surface, Offset(cx - 14.dp.toPx(), cy + 12.dp.toPx()), Size(28.dp.toPx(), 40.dp.toPx()), CornerRadius(6.dp.toPx()))
                            drawRoundRect(primary, Offset(cx - 14.dp.toPx(), cy + 12.dp.toPx()), Size(28.dp.toPx(), 40.dp.toPx()), CornerRadius(6.dp.toPx()), style = Stroke(2.2.dp.toPx()))
                            drawLine(primary, Offset(cx - 5.dp.toPx(), cy + 19.dp.toPx()), Offset(cx + 5.dp.toPx(), cy + 19.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                    else -> {
                        // Step 4: Flat phone placed on the ground + bold green Qibla arrow & Kaaba
                        val phoneCenter = Offset(cx, cy + 28.dp.toPx())
                        drawOval(
                            color = primary.copy(alpha = 0.13f),
                            topLeft = Offset(cx - 72.dp.toPx(), cy + 18.dp.toPx()),
                            size = Size(144.dp.toPx(), 30.dp.toPx()),
                        )
                        drawRoundRect(
                            color = surface,
                            topLeft = Offset(cx - 30.dp.toPx(), cy + 12.dp.toPx()),
                            size = Size(60.dp.toPx(), 32.dp.toPx()),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                        )
                        drawRoundRect(
                            color = primary,
                            topLeft = Offset(cx - 30.dp.toPx(), cy + 12.dp.toPx()),
                            size = Size(60.dp.toPx(), 32.dp.toPx()),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                            style = Stroke(2.2.dp.toPx()),
                        )
                        // Bold green Qibla arrow extending cleanly up-right from the fixed phone
                        val angleDeg = 34f
                        val pulseLen = 52.dp.toPx() + motion * 6.dp.toPx()
                        withTransform({ rotate(degrees = angleDeg, pivot = phoneCenter) }) {
                            drawLine(
                                color = palette.good,
                                start = phoneCenter,
                                end = Offset(phoneCenter.x, phoneCenter.y - pulseLen),
                                strokeWidth = 5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            val head = Path().apply {
                                moveTo(phoneCenter.x - 8.dp.toPx(), phoneCenter.y - pulseLen + 10.dp.toPx())
                                lineTo(phoneCenter.x, phoneCenter.y - pulseLen)
                                lineTo(phoneCenter.x + 8.dp.toPx(), phoneCenter.y - pulseLen + 10.dp.toPx())
                            }
                            drawPath(head, palette.good, style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        val kaabaCenter = Offset(cx + 42.dp.toPx(), cy - 30.dp.toPx())
                        drawCircle(Color(0xFFFDFCF9), radius = 15.dp.toPx(), center = kaabaCenter)
                        drawCircle(palette.goodGlow, radius = 15.dp.toPx(), center = kaabaCenter, style = Stroke(1.6.dp.toPx()))
                        drawIsometricKaaba(
                            origin = Offset(kaabaCenter.x - 10.dp.toPx(), kaabaCenter.y - 10.dp.toPx()),
                            canvasSize = 20.dp.toPx(),
                        )
                    }
                }
            }
        }
    }
}
