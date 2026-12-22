package com.islamnotify.alarm.presentation

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * "Slide and hold to stop": the thumb must be dragged almost to the end and held there for
 * [holdDurationMs] while the progress ring fills, so a half-asleep flick can't stop the alarm.
 * Mirrored in right-to-left layouts. Screen-reader users get a plain "Stop" action.
 *
 * Drag steps update the position synchronously, and [onStop] is called as soon as the hold
 * completes — never after an animation.
 */
@Composable
fun SlideToStop(
    label: String,
    fontFamily: FontFamily,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    holdingLabel: (@Composable (remainingSeconds: String) -> String)? = null,
    releasedEarlyLabel: String? = null,
    holdDurationMs: Long = HOLD_DURATION_MS
) {
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val locale: Locale = LocalConfiguration.current.locales[0]

    var dragOffset by remember { mutableFloatStateOf(0f) }
    var isHolding by remember { mutableStateOf(false) }
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var completed by remember { mutableStateOf(false) }
    var showReleasedHint by remember { mutableStateOf(false) }

    val settleJob = remember { arrayOfNulls<Job>(1) }
    val holdJob = remember { arrayOfNulls<Job>(1) }
    val hintJob = remember { arrayOfNulls<Job>(1) }

    val thumbSize = 48.dp
    val padding = 5.dp
    val trackHeight = thumbSize + padding * 2
    val ringColor = Color(0xFFD7EEAD)

    fun cancelHold(releasedEarly: Boolean) {
        val wasHolding = isHolding
        holdJob[0]?.cancel()
        holdJob[0] = null
        isHolding = false
        holdProgress = 0f
        if (releasedEarly && wasHolding && !completed) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (releasedEarlyLabel != null) {
                hintJob[0]?.cancel()
                showReleasedHint = true
                hintJob[0] = scope.launch {
                    delay(HINT_DURATION_MS)
                    showReleasedHint = false
                }
            }
        }
    }

    fun startHold() {
        if (isHolding || completed) return
        hintJob[0]?.cancel()
        showReleasedHint = false
        isHolding = true
        holdProgress = 0f
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        holdJob[0]?.cancel()
        holdJob[0] = scope.launch {
            val startNanos = withFrameNanos { it }
            while (isHolding && !completed) {
                val nowNanos = withFrameNanos { it }
                val elapsedMs = (nowNanos - startNanos) / 1_000_000L
                val progress = if (holdDurationMs > 0L) {
                    (elapsedMs.toFloat() / holdDurationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    1f
                }
                holdProgress = progress
                if (elapsedMs >= holdDurationMs) {
                    completed = true
                    isHolding = false
                    holdProgress = 1f
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onStop()
                    break
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeight)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f), CircleShape)
            .border(
                width = 1.dp,
                color = if (isHolding) ringColor.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.18f),
                shape = CircleShape
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                onClick(label = label) {
                    if (!completed) {
                        completed = true
                        onStop()
                    }
                    true
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val maxOffset = with(density) { (maxWidth - thumbSize - padding * 2).toPx() }.coerceAtLeast(0f)
        val thumbOffset = if (isHolding || completed) maxOffset else dragOffset
        val dragProgress = if (maxOffset > 0f) (thumbOffset / maxOffset).coerceIn(0f, 1f) else 0f
        val fillWidth = with(density) { (trackHeight.toPx() + thumbOffset).toDp() }

        // Capsule fill that hugs the thumb's trailing edge evenly in both LTR and RTL.
        if (thumbOffset > 0f || isHolding || completed) {
            Box(
                modifier = Modifier
                    .width(fillWidth)
                    .fillMaxHeight()
                    .background(
                        color = ringColor.copy(
                            alpha = when {
                                completed -> 0.30f
                                isHolding -> 0.16f + 0.14f * holdProgress
                                else -> 0.12f * dragProgress
                            }
                        ),
                        shape = CircleShape
                    )
            )
        }

        val remainingSeconds = String.format(
            locale,
            "%.1f",
            max(0f, (holdDurationMs * (1f - holdProgress)) / 1000f)
        )
        val displayLabel = when {
            isHolding && holdingLabel != null -> holdingLabel(remainingSeconds)
            showReleasedHint && releasedEarlyLabel != null -> releasedEarlyLabel
            else -> "$label  ›››"
        }
        val labelAlpha = when {
            isHolding -> 1f
            showReleasedHint -> (0.95f * (1f - dragProgress * 1.4f)).coerceIn(0f, 1f)
            else -> (0.80f * (1f - dragProgress * 1.4f)).coerceIn(0f, 1f)
        }
        val labelColor = if (showReleasedHint && !isHolding) {
            RingColors.urgent.copy(alpha = 0.98f)
        } else {
            Color.White
        }

        Text(
            text = displayLabel,
            color = labelColor,
            fontSize = 14.sp,
            fontFamily = fontFamily,
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(labelAlpha)
        )

        Box(
            modifier = Modifier
                .padding(padding)
                // offset {} follows the layout direction, so positive values move toward the end.
                .offset { IntOffset(thumbOffset.roundToInt(), 0) }
                .size(thumbSize)
                .background(
                    Color.White.copy(alpha = if (isHolding || completed) 1f else 0.92f),
                    CircleShape
                )
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = !completed,
                    state = rememberDraggableState { delta ->
                        // Drag deltas are in screen direction; flip them in RTL.
                        val towardEnd = if (rtl) -delta else delta
                        dragOffset = (dragOffset + towardEnd).coerceIn(0f, maxOffset)
                        if (maxOffset > 0f) {
                            if (dragOffset >= maxOffset * COMPLETE_FRACTION) {
                                startHold()
                            } else if (isHolding && dragOffset < maxOffset * HOLD_CANCEL_FRACTION) {
                                cancelHold(releasedEarly = false)
                            }
                        }
                    },
                    onDragStarted = {
                        settleJob[0]?.cancel()
                        hintJob[0]?.cancel()
                        showReleasedHint = false
                    },
                    onDragStopped = {
                        if (completed) return@draggable
                        cancelHold(releasedEarly = true)
                        settleJob[0] = scope.launch {
                            animate(dragOffset, 0f) { value, _ -> dragOffset = value }
                        }
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isHolding || completed) {
                Canvas(modifier = Modifier.requiredSize(thumbSize + 8.dp)) {
                    val strokeWidth = 3.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset(
                        (size.width - diameter) / 2f,
                        (size.height - diameter) / 2f
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.22f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        style = Stroke(width = strokeWidth)
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * holdProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = null,
                tint = RingColors.deep
            )
        }
    }
}

private const val COMPLETE_FRACTION = 0.85f
private const val HOLD_CANCEL_FRACTION = 0.70f
private const val HOLD_DURATION_MS = 2_000L
private const val HINT_DURATION_MS = 2_000L
