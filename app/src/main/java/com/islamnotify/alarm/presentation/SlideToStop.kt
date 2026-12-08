package com.islamnotify.alarm.presentation

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * "Slide to stop": the thumb must be dragged almost to the end, so a half-asleep tap can't stop
 * the alarm. Mirrored in right-to-left layouts. Screen-reader users get a plain "Stop" action.
 *
 * Drag steps update the position synchronously, and [onStop] is called as soon as the finger is
 * released past the threshold — never after an animation, which could be cancelled (that made
 * Stop silently fail on a slow Android 7 device when per-step coroutines ran late).
 */
@Composable
fun SlideToStop(
    label: String,
    fontFamily: FontFamily,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var offset by remember { mutableFloatStateOf(0f) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    val thumbSize = 48.dp
    val padding = 5.dp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(thumbSize + padding * 2)
            .background(Color.White.copy(alpha = 0.10f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                onClick(label = label) { onStop(); true }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val maxOffset = with(LocalDensity.current) { (maxWidth - thumbSize - padding * 2).toPx() }
        val progress = if (maxOffset > 0f) offset / maxOffset else 0f

        Text(
            text = "$label  ›››",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 14.sp,
            fontFamily = fontFamily,
            modifier = Modifier
                .align(Alignment.Center)
                .alpha((1f - progress * 1.4f).coerceIn(0f, 1f))
        )

        Box(
            modifier = Modifier
                .padding(padding)
                // offset {} follows the layout direction, so positive values move toward the end.
                .offset { IntOffset(offset.roundToInt(), 0) }
                .size(thumbSize)
                .background(Color.White.copy(alpha = 0.9f), CircleShape)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        // Drag deltas are in screen direction; flip them in RTL.
                        val towardEnd = if (rtl) -delta else delta
                        offset = (offset + towardEnd).coerceIn(0f, maxOffset)
                    },
                    onDragStarted = { settleJob[0]?.cancel() },
                    onDragStopped = {
                        val complete = maxOffset > 0f && offset >= maxOffset * COMPLETE_FRACTION
                        if (complete) onStop() // first, unconditionally
                        val target = if (complete) maxOffset else 0f
                        settleJob[0] = scope.launch { animate(offset, target) { value, _ -> offset = value } }
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = null,
                tint = RingColors.deep
            )
        }
    }
}

private const val COMPLETE_FRACTION = 0.85f
