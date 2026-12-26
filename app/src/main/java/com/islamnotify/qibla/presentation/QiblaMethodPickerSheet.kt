package com.islamnotify.qibla.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.main.presentation.tightTextStyle
import com.islamnotify.qibla.domain.model.QiblaMode

/**
 * Calm, grandma-readable Material 3 bottom sheet presenting the available Qibla methods with custom
 * Canvas icons and live suitability badges.
 *
 * Opened exclusively from the single **`Other ways`** (`طرق أخرى`) control.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiblaMethodPickerSheet(
    options: List<QiblaMethodOptionState>,
    onSelectMethod: (QiblaMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var isDismissing by remember { mutableStateOf(false) }

    fun dismissSmoothly(afterHide: () -> Unit) {
        if (isDismissing) return
        isDismissing = true
        scope.launch {
            try {
                sheetState.hide()
            } finally {
                afterHide()
            }
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.qibla_methods_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MainFont,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.qibla_methods_subtitle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = MainFont,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
                IconButton(onClick = { dismissSmoothly(onDismiss) }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.qibla_tut_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                options.forEach { option ->
                    MethodPickerCard(
                        option = option,
                        onClick = { dismissSmoothly { onSelectMethod(option.mode) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun MethodPickerCard(
    option: QiblaMethodOptionState,
    onClick: () -> Unit,
) {
    val palette = rememberQiblaPalette()

    val (titleRes, descRes) = when (option.mode) {
        QiblaMode.MANUAL_MAP -> R.string.qibla_method_manual_title to R.string.qibla_method_manual_desc
        QiblaMode.HONEST_COMPASS, QiblaMode.PAN_PIN ->
            R.string.qibla_method_simple_title to R.string.qibla_method_simple_desc
    }

    val (badgeTextRes, badgeBg, badgeFg) = when (option.badge) {
        QiblaMethodBadge.READY -> Triple(R.string.qibla_badge_ready, palette.goodSoft, palette.good)
        QiblaMethodBadge.RECOMMENDED_NOW -> Triple(R.string.qibla_badge_recommended, palette.goodSoft, palette.good)
        QiblaMethodBadge.WORKS_NEAR_METAL -> Triple(R.string.qibla_badge_works_near_metal, palette.goodSoft, palette.good)
        QiblaMethodBadge.WORKS_OFFLINE -> Triple(R.string.qibla_badge_works_offline, palette.goodSoft, palette.good)
        QiblaMethodBadge.METAL_NEARBY -> if (option.isCritical) {
            Triple(R.string.qibla_badge_metal_nearby, palette.terraSoft, palette.terra)
        } else {
            Triple(R.string.qibla_badge_metal_nearby, palette.cautionSoft, palette.caution)
        }
        QiblaMethodBadge.NO_COMPASS_SENSOR -> Triple(
            R.string.qibla_badge_no_sensor,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val borderColor = when {
        option.isHighlighted && option.enabled -> palette.goodGlow
        option.isCurrent && option.enabled -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = if ((option.isHighlighted || option.isCurrent) && option.enabled) 1.8.dp else 1.dp
    val containerColor = when {
        option.isHighlighted && option.enabled -> palette.goodSoft.copy(alpha = 0.42f)
        option.isCurrent && option.enabled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        else -> MaterialTheme.colorScheme.background
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .alpha(if (option.enabled) 1f else 0.56f)
            .semantics { selected = option.isCurrent }
            .then(
                if (option.enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MethodCardIcon(mode = option.mode, enabled = option.enabled)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(titleRes),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = MainFont,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(descRes),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = MainFont,
                    fontSize = 12.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = CircleShape,
                    color = badgeBg,
                ) {
                    Text(
                        text = stringResource(badgeTextRes),
                        color = badgeFg,
                        fontFamily = MainFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = tightTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
            if (option.isCurrent && option.enabled) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MethodCardIcon(
    mode: QiblaMode,
    enabled: Boolean,
) {
    val palette = rememberQiblaPalette()
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant
    val bg = if (!enabled) MaterialTheme.colorScheme.surfaceVariant else palette.goodSoft

    Box(
        modifier = Modifier
            .size(46.dp)
            .background(bg, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(28.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension * 0.44f

            when (mode) {
                QiblaMode.MANUAL_MAP -> {
                    // Rotated street lines + subtle rotate arc
                    drawLine(
                        color = primary.copy(alpha = 0.45f),
                        start = Offset(cx - r * 0.85f, cy + r * 0.15f),
                        end = Offset(cx + r * 0.85f, cy - r * 0.15f),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = palette.good,
                        start = Offset(cx - r * 0.15f, cy - r * 0.8f),
                        end = Offset(cx + r * 0.15f, cy + r * 0.8f),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawArc(
                        color = primary,
                        startAngle = -35f,
                        sweepAngle = 115f,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                QiblaMode.HONEST_COMPASS, QiblaMode.PAN_PIN -> {
                    val col = if (enabled) palette.good else outline
                    drawCircle(
                        color = col.copy(alpha = 0.75f),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                    drawArc(
                        color = col.copy(alpha = 0.28f),
                        startAngle = -118f,
                        sweepAngle = 56f,
                        useCenter = true,
                        topLeft = Offset(cx - r * 0.9f, cy - r * 0.9f),
                        size = Size(r * 1.8f, r * 1.8f),
                    )
                    drawLine(
                        color = col,
                        start = Offset(cx, cy),
                        end = Offset(cx, cy - r * 0.72f),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawCircle(color = col, radius = 2.4.dp.toPx(), center = Offset(cx, cy))
                }
            }
        }
    }
}
