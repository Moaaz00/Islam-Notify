package com.islamnotify.alarm.presentation

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.alarm.data.AlarmRingingSession
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.RingInfo
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.Duration
import java.time.ZonedDateTime

internal object RingColors {
    val top = Color(0xFF5A7A45)
    val upper = Color(0xFF3D5A36)
    val lower = Color(0xFF253D27)
    val bottom = Color(0xFF1B2E1D)
    val glow = Color(0x61C4DE96)
    val deep = Color(0xFF2C4430)
    val urgent = Color(0xFFE7A063)
}

/** The full-screen ringing UI (plan mockups ⑧ and ⑨). Stateless: all state comes from [state]. */
@Composable
fun RingingScreen(
    state: AlarmRingingSession.State,
    now: ZonedDateTime,
    onShorterSnooze: () -> Unit,
    onLongerSnooze: () -> Unit,
    onSnooze: () -> Unit,
    onStop: () -> Unit
) {
    val context = LocalContext.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val base = Brush.verticalGradient(
                    0f to RingColors.top, 0.42f to RingColors.upper,
                    0.78f to RingColors.lower, 1f to RingColors.bottom
                )
                val glow = Brush.radialGradient(
                    colors = listOf(RingColors.glow, Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 0.18f),
                    radius = size.width * 0.95f
                )
                val shade = Brush.radialGradient(
                    colors = listOf(Color(0xA60A1E0F), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 1.05f),
                    radius = size.width * 0.9f
                )
                onDrawBehind {
                    drawRect(base)
                    drawRect(glow)
                    drawRect(shade)
                }
            }
            .systemBarsPadding()
            .padding(horizontal = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(48.dp))
            Text(
                text = AlarmText.ringTitle(context, state.alarms),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = MainFont,
                textAlign = TextAlign.Center
            )
            Text(
                text = AlarmText.time(context, now),
                color = Color.White,
                fontSize = 60.sp,
                fontWeight = FontWeight.Light,
                fontFamily = MainFont,
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
            )
            state.alarms.firstOrNull()?.let {
                Text(
                    text = AlarmText.rule(context, it),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 14.sp,
                    fontFamily = MainFont
                )
            }
            state.info?.let { info ->
                Spacer(Modifier.height(18.dp))
                InfoPill(text = AlarmText.infoLine(context, info, now), urgent = info.urgent)
            }

            Spacer(Modifier.weight(1f).heightIn(min = 16.dp))

            if (state.canSnooze) {
                SnoozeControls(state, onShorterSnooze, onLongerSnooze, onSnooze)
            } else {
                NoSnoozeMessage(state, now)
            }

            Spacer(Modifier.height(28.dp))
            SlideToStop(
                label = stringResource(R.string.alarm_slide_to_stop),
                holdingLabel = { remaining -> stringResource(R.string.alarm_keep_holding, remaining) },
                releasedEarlyLabel = stringResource(R.string.alarm_released_early),
                fontFamily = MainFont,
                onStop = onStop
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun InfoPill(text: String, urgent: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (urgent) RingColors.urgent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, if (urgent) RingColors.urgent.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.14f))
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontFamily = MainFont,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun SnoozeControls(
    state: AlarmRingingSession.State,
    onShorter: () -> Unit,
    onLonger: () -> Unit,
    onSnooze: () -> Unit
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StepButton(
            iconRes = R.drawable.ic_remove,
            description = stringResource(R.string.alarm_snooze_shorter),
            enabled = state.selectedSnoozeMinutes > AlarmDefaults.SNOOZE_MIN_MINUTES,
            onClick = onShorter
        )
        Button(
            onClick = onSnooze,
            shape = RoundedCornerShape(percent = 50),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = RingColors.deep),
            modifier = Modifier.widthIn(min = 170.dp).height(62.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.alarm_snooze),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = MainFont
                )
                Text(
                    text = AlarmText.duration(context, state.selectedSnoozeMinutes.toLong()),
                    fontSize = 12.sp,
                    fontFamily = MainFont
                )
            }
        }
        StepButton(
            iconRes = R.drawable.ic_add,
            description = stringResource(R.string.alarm_snooze_longer),
            enabled = state.selectedSnoozeMinutes + AlarmDefaults.SNOOZE_STEP_MINUTES <= state.maxSnoozeMinutes,
            onClick = onLonger
        )
    }
    Text(
        text = pluralStringResource(R.plurals.alarm_snoozes_left, state.snoozesLeft, state.snoozesLeft),
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 12.sp,
        fontFamily = MainFont,
        modifier = Modifier.padding(top = 10.dp)
    )
}

@Composable
private fun StepButton(iconRes: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedIconButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.5.dp, Color.White.copy(alpha = if (enabled) 0.5f else 0.2f)),
        modifier = Modifier.size(48.dp)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = description,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.3f)
        )
    }
}

@Composable
private fun NoSnoozeMessage(state: AlarmRingingSession.State, now: ZonedDateTime) {
    val context = LocalContext.current
    val info = state.info
    val blockedByPrayerEnd = state.snoozesLeft > 0 && state.alarms.any { it.maxSnoozes > it.snoozeCount }
    val text = when {
        !blockedByPrayerEnd -> stringResource(R.string.alarm_no_snoozes_left)
        // Ending soon: say how long is left.
        info != null && info.kind != RingInfo.Kind.STARTS -> {
            val prayer = if (info.kind == RingInfo.Kind.SUNRISE) PrayerTypes.FAJR else info.prayer
            stringResource(
                R.string.alarm_snooze_blocked_deadline,
                AlarmText.prayerName(context, prayer),
                AlarmText.duration(context, Duration.between(now, info.target).toMinutes().coerceAtLeast(0), genitive = true)
            )
        }
        // The prayer's time already ended during the ring.
        else -> {
            val alarm = state.alarms.firstOrNull { it.kind == com.islamnotify.alarm.domain.AlarmKind.PRAYER }
                ?: state.alarms.first()
            val prayer = com.islamnotify.alarm.domain.PrayerWindow.mainPrayerOf(alarm.prayer)
                .let { if (it == PrayerTypes.SUNRISE) PrayerTypes.FAJR else it }
            stringResource(R.string.alarm_snooze_blocked_ended, AlarmText.prayerName(context, prayer))
        }
    }
    Surface(shape = RoundedCornerShape(14.dp), color = Color.Black.copy(alpha = 0.18f), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 14.sp,
            fontFamily = MainFont,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        )
    }
}
