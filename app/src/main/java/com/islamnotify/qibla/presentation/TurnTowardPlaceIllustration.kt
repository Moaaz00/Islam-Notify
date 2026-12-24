package com.islamnotify.qibla.presentation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.islamnotify.R

/**
 * Faithful native Compose port of `#illustration .turnArt` (300×290 viewBox) from
 * `design/qibla-map-guide.html`.
 *
 * The person and phone turn together around `(150, 215)` from `-64°` to `0°` over a 5.6s loop,
 * holding the aligned pose clearly (`43%..83%`). Respects reduced motion by displaying the final
 * `0°` pose statically. Disposes automatically when Screen 3 (`Face`) leaves composition.
 */
@Composable
internal fun TurnTowardPlaceIllustration(
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.qibla_mm_face_art_cd)
    val animationsEnabled = remember { areSystemAnimationsEnabled() }
    val turnDeg = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "faceTurnTransition")
        val value by transition.animateFloat(
            initialValue = -64f,
            targetValue = -64f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 5600
                    -64f at 0 using LinearEasing
                    -64f at 504 using CubicBezierEasing(0.35f, 0f, 0.22f, 1f)
                    0f at 2408 using LinearEasing
                    0f at 4648 using CubicBezierEasing(0.35f, 0f, 0.22f, 1f)
                    -64f at 5600
                },
                repeatMode = RepeatMode.Restart,
            ),
            label = "faceTurnAngle",
        )
        value
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .clipToBounds()
            .semantics { contentDescription = description },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val scale = minOf(size.width / 300f, size.height / 290f)
        val offsetX = (size.width - 300f * scale) / 2f
        val offsetY = (size.height - 290f * scale) / 2f
        // Scene-space bounds covering the full viewport at any aspect ratio (no inner card border).
        val sceneLeft = (-offsetX / scale) - 2f
        val sceneRight = ((size.width - offsetX) / scale) + 2f
        val sceneBottom = ((size.height - offsetY) / scale) + 2f
        val pathBottomY = maxOf(290f, sceneBottom)
        val pathLeftX = 119f + (pathBottomY - 107f) * (-99f / 177f)
        val pathRightX = 179f + (pathBottomY - 107f) * (100f / 177f)

        // Edge-to-edge sky/ground gradient clipped cleanly by the parent map frame.
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFFE8F1EC),
                0.08f to Color(0xFFE8F1EC),
                1f to Color(0xFFF8F3DF),
            ),
        )

        withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            // Sun
            drawCircle(
                color = Color(0xFFF4DA9E),
                radius = 20f,
                center = Offset(222f, 50f),
            )

            // Distant skyline silhouette extended edge-to-edge horizontally
            drawPath(
                Path().apply {
                    moveTo(sceneLeft, 124f); lineTo(sceneLeft, 72f); lineTo(29f, 72f); lineTo(29f, 55f)
                    lineTo(53f, 55f); lineTo(53f, 82f); lineTo(67f, 82f); lineTo(67f, 63f)
                    lineTo(94f, 63f); lineTo(94f, 99f); lineTo(205f, 99f); lineTo(205f, 79f)
                    lineTo(234f, 79f); lineTo(234f, 69f); lineTo(257f, 69f); lineTo(257f, 80f)
                    lineTo(sceneRight, 80f); lineTo(sceneRight, 124f); close()
                },
                color = Color(0xFFD5E1D2),
            )

            // Lawn extended edge-to-edge horizontally
            drawPath(
                Path().apply {
                    moveTo(sceneLeft, 115f)
                    lineTo(3f, 115f)
                    quadraticTo(130f, 103f, 297f, 113f)
                    lineTo(sceneRight, 113f)
                    lineTo(sceneRight, 230f)
                    lineTo(sceneLeft, 230f)
                    close()
                },
                color = Color(0xFFE0EACF),
            )

            // Perspective courtyard path extended smoothly to the bottom frame edge
            drawPath(
                Path().apply {
                    moveTo(119f, 107f); lineTo(179f, 107f); lineTo(pathRightX, pathBottomY); lineTo(pathLeftX, pathBottomY); close()
                },
                color = Color(0xFFFDF9ED),
            )

            // Mosque minaret
            drawRect(Color(0xFF7A996A), topLeft = Offset(103f, 41f), size = Size(11f, 55f))
            drawPath(
                Path().apply { moveTo(99f, 42f); lineTo(118f, 42f); lineTo(109f, 23f); close() },
                color = Color(0xFF7A996A),
            )
            drawRect(Color(0xFFFFEBC3), topLeft = Offset(101f, 45f), size = Size(15f, 57f))
            drawLine(Color(0xFFB69058), Offset(99f, 64f), Offset(118f, 64f), strokeWidth = 4f)
            drawLine(Color(0xFFB69058), Offset(99f, 44f), Offset(118f, 44f), strokeWidth = 4f)

            // Mosque dome & crescent
            val robeBrush = Brush.horizontalGradient(
                colors = listOf(Color(0xFF528168), Color(0xFF2F5A45)),
                startX = 106f,
                endX = 194f,
            )
            drawPath(
                Path().apply {
                    moveTo(122f, 70f)
                    quadraticTo(120f, 53f, 137f, 44f)
                    quadraticTo(147f, 39f, 150f, 31f)
                    quadraticTo(155f, 39f, 166f, 44f)
                    quadraticTo(182f, 52f, 178f, 70f)
                    close()
                },
                brush = robeBrush,
            )
            drawLine(Color(0xFFAE8742), Offset(150f, 32f), Offset(150f, 23f), strokeWidth = 2f)
            drawCircle(Color(0xFFBF984D), radius = 5.5f, center = Offset(150f, 20f))
            drawCircle(Color(0xFFE8F1EC), radius = 4.5f, center = Offset(152.5f, 19.5f))

            // Mosque facade, trim, doorway & windows
            drawRoundRect(
                color = Color(0xFFE3C891),
                topLeft = Offset(93f, 75f),
                size = Size(116f, 38f),
                cornerRadius = CornerRadius(3f, 3f),
            )
            drawLine(Color(0xFF93733E), Offset(89f, 77f), Offset(213f, 77f), strokeWidth = 4f, cap = StrokeCap.Round)
            drawLine(Color(0xFF93733E), Offset(117f, 68f), Offset(183f, 68f), strokeWidth = 4f, cap = StrokeCap.Round)
            drawRect(Color(0xFFFFEDC9), topLeft = Offset(120f, 69f), size = Size(60f, 44f))
            drawPath(
                Path().apply {
                    moveTo(139f, 113f); lineTo(139f, 96f)
                    quadraticTo(139f, 87f, 150f, 80f)
                    quadraticTo(161f, 87f, 161f, 96f)
                    lineTo(161f, 113f); close()
                },
                color = Color(0xFF46604D),
            )
            drawPath(
                Path().apply {
                    moveTo(102f, 102f); lineTo(102f, 91f)
                    quadraticTo(107f, 81f, 112f, 91f)
                    lineTo(112f, 102f); close()
                },
                color = Color(0xFF74835F),
            )
            drawPath(
                Path().apply {
                    moveTo(189f, 102f); lineTo(189f, 91f)
                    quadraticTo(194f, 81f, 199f, 91f)
                    lineTo(199f, 102f); close()
                },
                color = Color(0xFF74835F),
            )

            // Trees
            drawStylizedTree(48f, 99f)
            drawStylizedTree(73f, 109f)
            drawStylizedTree(237f, 97f)
            drawStylizedTree(258f, 112f)

            // Reference dashed line from person to mosque
            drawLine(
                color = Color(0xFF57765A),
                start = Offset(150f, 116f),
                end = Offset(150f, 199f),
                strokeWidth = 2.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )

            // Turning person + phone group around (150, 215)
            rotate(degrees = turnDeg, pivot = Offset(150f, 215f)) {
                // Shoulders / robe
                drawPath(
                    Path().apply {
                        moveTo(106f, 237f)
                        quadraticTo(82f, 204f, 116f, 181f)
                        quadraticTo(150f, 165f, 184f, 181f)
                        quadraticTo(218f, 204f, 194f, 237f)
                        quadraticTo(150f, 257f, 106f, 237f)
                        close()
                    },
                    brush = robeBrush,
                )
                // Arms
                drawPath(
                    Path().apply {
                        moveTo(113f, 206f)
                        quadraticTo(96f, 174f, 135f, 154f)
                    },
                    color = Color(0xFF477258),
                    style = Stroke(width = 25f, cap = StrokeCap.Round),
                )
                drawPath(
                    Path().apply {
                        moveTo(187f, 206f)
                        quadraticTo(204f, 174f, 165f, 154f)
                    },
                    color = Color(0xFF477258),
                    style = Stroke(width = 25f, cap = StrokeCap.Round),
                )
                // Hands
                drawLine(Color(0xFFD59B70), Offset(127f, 159f), Offset(140f, 150f), strokeWidth = 15f, cap = StrokeCap.Round)
                drawLine(Color(0xFFD59B70), Offset(173f, 159f), Offset(160f, 150f), strokeWidth = 15f, cap = StrokeCap.Round)

                // Phone held flat pointing straight ahead
                drawRoundRect(
                    color = Color(0xFF202C27),
                    topLeft = Offset(137f, 122f),
                    size = Size(26f, 45f),
                    cornerRadius = CornerRadius(5f, 5f),
                )
                drawRoundRect(
                    color = Color(0xFFDBE5C9),
                    topLeft = Offset(140f, 126f),
                    size = Size(20f, 37f),
                    cornerRadius = CornerRadius(3f, 3f),
                )
                drawLine(Color.White, Offset(140f, 131f), Offset(160f, 145f), strokeWidth = 3f)
                drawLine(Color.White, Offset(154f, 126f), Offset(144f, 163f), strokeWidth = 3f)
                drawCircle(Color(0xFF3782DD), radius = 4f, center = Offset(150f, 147f))

                // Head / kufi (top-down view)
                drawCircle(Color(0xFFF7EDD6), radius = 34f, center = Offset(150f, 208f))
                drawCircle(Color(0xFF3B3028), radius = 30f, center = Offset(150f, 211f))
                drawCircle(Color(0xFFFFFFFA), radius = 27f, center = Offset(150f, 207f))
                drawCircle(
                    color = Color(0xFFE2DBC5),
                    radius = 19f,
                    center = Offset(150f, 207f),
                    style = Stroke(
                        width = 4f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 2f)),
                    ),
                )
            }

            // Curved turn arrow cue
            drawPath(
                Path().apply {
                    moveTo(67f, 215f)
                    quadraticTo(56f, 161f, 107f, 137f)
                },
                color = Color(0xFFA56C22),
                style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                Path().apply {
                    moveTo(92f, 132f); lineTo(110f, 136f); lineTo(103f, 153f)
                },
                color = Color(0xFFA56C22),
                style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

private fun DrawScope.drawStylizedTree(x: Float, y: Float) {
    drawRoundRect(
        color = Color(0xFF85694B),
        topLeft = Offset(x - 2f, y),
        size = Size(4f, 20f),
        cornerRadius = CornerRadius(2f, 2f),
    )
    drawOval(
        color = Color(0xFF8DAB73),
        topLeft = Offset(x - 10f, y - 20f),
        size = Size(20f, 40f),
    )
    drawOval(
        color = Color(0xFFAFC88B),
        topLeft = Offset(x - 9f, y - 18f),
        size = Size(12f, 28f),
    )
}
