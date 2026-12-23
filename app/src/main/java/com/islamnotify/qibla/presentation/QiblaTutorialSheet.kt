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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.qibla.domain.model.QiblaMode

private data class TutorialStepCopy(
    val titleRes: Int,
    val bodyRes: Int,
)

/**
 * Friendly, animated 3-step visual tutorial bottom sheet triggered by the `?` button.
 * Tailored dynamically to [QiblaMode.AUTO_ROTATE_MAP] or [QiblaMode.MANUAL_MAP].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiblaTutorialSheet(
    mode: QiblaMode,
    onDismiss: () -> Unit,
) {
    val isManual = mode == QiblaMode.MANUAL_MAP
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var stepIndex by remember(mode) { mutableIntStateOf(0) }
    val palette = rememberQiblaPalette()

    val steps = remember(isManual) {
        if (isManual) {
            listOf(
                TutorialStepCopy(R.string.qibla_tut_manual_s1_title, R.string.qibla_tut_manual_s1_body),
                TutorialStepCopy(R.string.qibla_tut_manual_s2_title, R.string.qibla_tut_manual_s2_body),
                TutorialStepCopy(R.string.qibla_tut_manual_s3_title, R.string.qibla_tut_manual_s3_body),
            )
        } else {
            listOf(
                TutorialStepCopy(R.string.qibla_tut_auto_s1_title, R.string.qibla_tut_auto_s1_body),
                TutorialStepCopy(R.string.qibla_tut_auto_s2_title, R.string.qibla_tut_auto_s2_body),
                TutorialStepCopy(R.string.qibla_tut_auto_s3_title, R.string.qibla_tut_auto_s3_body),
            )
        }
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
                        text = stringResource(
                            if (isManual) R.string.qibla_tut_manual_title
                            else R.string.qibla_tut_auto_title,
                        ),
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
                        isManual = isManual,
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

            // Helpful tip exclusively in Auto-Rotate tutorial
            if (!isManual) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.cautionSoft,
                    border = BorderStroke(1.dp, palette.caution.copy(alpha = 0.25f)),
                ) {
                    Text(
                        text = stringResource(R.string.qibla_tut_auto_tip),
                        color = palette.caution,
                        fontFamily = MainFont,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // Step dots
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                steps.indices.forEach { idx ->
                    val active = idx == stepIndex
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(width = if (active) 22.dp else 8.dp, height = 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            )
                            .clickable { stepIndex = idx },
                    )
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
    isManual: Boolean,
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

        if (!isManual) {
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
        } else {
            when (stepIndex) {
                0 -> {
                    // Step 1: Straight street corridor + sightline arrow
                    val roadW = 54.dp.toPx()
                    drawRect(
                        color = outline.copy(alpha = 0.55f),
                        topLeft = Offset(cx - roadW / 2f, 12.dp.toPx()),
                        size = Size(roadW, size.height - 24.dp.toPx()),
                    )
                    drawLine(
                        color = surface,
                        start = Offset(cx, 18.dp.toPx()),
                        end = Offset(cx, size.height - 18.dp.toPx()),
                        strokeWidth = 3.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 10.dp.toPx())),
                    )
                    val eyeY = cy + 28.dp.toPx() - motion * 8.dp.toPx()
                    drawCircle(primary, radius = 9.dp.toPx(), center = Offset(cx, eyeY))
                    drawCircle(Color.White, radius = 3.5.dp.toPx(), center = Offset(cx, eyeY))
                    // Forward arrow
                    val arrowHead = Path().apply {
                        moveTo(cx, eyeY - 38.dp.toPx())
                        lineTo(cx - 9.dp.toPx(), eyeY - 22.dp.toPx())
                        lineTo(cx + 9.dp.toPx(), eyeY - 22.dp.toPx())
                        close()
                    }
                    drawLine(
                        color = palette.good,
                        start = Offset(cx, eyeY - 12.dp.toPx()),
                        end = Offset(cx, eyeY - 26.dp.toPx()),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawPath(arrowHead, palette.good)
                }
                1 -> {
                    // Step 2: Finger spinning circular street map
                    val r = 56.dp.toPx()
                    drawCircle(surface, radius = r, center = Offset(cx, cy))
                    drawCircle(primary.copy(alpha = 0.4f), radius = r, center = Offset(cx, cy), style = Stroke(2.2.dp.toPx()))
                    val spin = (motion - 0.5f) * 34f
                    withTransform({
                        rotate(degrees = spin, pivot = Offset(cx, cy))
                    }) {
                        // Cross streets
                        drawLine(outline, Offset(cx - r * 0.72f, cy), Offset(cx + r * 0.72f, cy), strokeWidth = 10.dp.toPx())
                        drawLine(outline, Offset(cx, cy - r * 0.72f), Offset(cx, cy + r * 0.72f), strokeWidth = 10.dp.toPx())
                        drawLine(
                            palette.good.copy(alpha = 0.65f),
                            Offset(cx, cy - r * 0.68f),
                            Offset(cx, cy + r * 0.68f),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
                        )
                    }
                    // Animated touch dot sliding in an arc
                    val fingerX = cx + 28.dp.toPx() + (motion - 0.5f) * 26.dp.toPx()
                    val fingerY = cy + 28.dp.toPx() - (motion - 0.5f) * 14.dp.toPx()
                    drawCircle(primary.copy(alpha = 0.25f), radius = 14.dp.toPx(), center = Offset(fingerX, fingerY))
                    drawCircle(primary, radius = 7.dp.toPx(), center = Offset(fingerX, fingerY))
                }
                else -> {
                    // Step 3: Locked green badge + static green Qibla arrow
                    val r = 54.dp.toPx()
                    drawCircle(palette.goodSoft, radius = r, center = Offset(cx, cy))
                    drawCircle(palette.goodGlow, radius = r, center = Offset(cx, cy), style = Stroke(2.4.dp.toPx()))
                    drawLine(
                        color = palette.good,
                        start = Offset(cx, cy + 16.dp.toPx()),
                        end = Offset(cx, cy - 22.dp.toPx()),
                        strokeWidth = 4.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawCircle(Color(0xFFFDFCF9), radius = 15.dp.toPx(), center = Offset(cx, cy - 30.dp.toPx()))
                    drawIsometricKaaba(
                        origin = Offset(cx - 11.dp.toPx(), cy - 41.dp.toPx()),
                        canvasSize = 22.dp.toPx(),
                    )
                    // Crisp green lock icon at bottom-right of circle
                    val lockCx = cx + 38.dp.toPx()
                    val lockCy = cy + 34.dp.toPx()
                    drawCircle(palette.good, radius = 16.dp.toPx(), center = Offset(lockCx, lockCy))
                    drawArc(
                        color = Color.White,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(lockCx - 5.dp.toPx(), lockCy - 8.dp.toPx()),
                        size = Size(10.dp.toPx(), 10.dp.toPx()),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(lockCx - 7.dp.toPx(), lockCy - 2.dp.toPx()),
                        size = Size(14.dp.toPx(), 10.dp.toPx()),
                        cornerRadius = CornerRadius(2.5.dp.toPx()),
                    )
                }
            }
        }
    }
}
