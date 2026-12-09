package com.islamnotify.warnings.presentation

import android.Manifest
import android.content.Context
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.islamnotify.R
import com.islamnotify.location.presentation.label
import com.islamnotify.warnings.domain.SinceDay
import com.islamnotify.warnings.domain.StatusMonitor
import com.islamnotify.warnings.domain.StatusProblem
import com.islamnotify.warnings.domain.StatusSurface
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.TextStyle
import javax.inject.Inject

/**
 * The one warning card of [surface] (home, Settings or the Alarms tab), or nothing. Re-checks
 * whenever the screen resumes (e.g. back from Android settings), so hosts need nothing else.
 * "×" only on the home screen. [onOpenLocation] opens the app's location settings. [spacing] is
 * added around the card only while one shows (the home card's 14 dp below it by default).
 */
@Composable
fun StatusCardHost(
    surface: StatusSurface,
    onOpenLocation: () -> Unit,
    modifier: Modifier = Modifier,
    spacing: PaddingValues = PaddingValues(bottom = 14.dp),
    viewModel: StatusCardViewModel = hiltViewModel(key = "status_card_${surface.name}")
) {
    val context = LocalContext.current
    val problemFlow = remember(viewModel, surface) { viewModel.card(surface) }
    val problem by problemFlow.collectAsStateWithLifecycle(initialValue = null)
    var showBatterySheet by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }

    problem?.let { current ->
        val texts = cardTexts(context, current)
        StatusCard(
            title = texts.title,
            text = texts.text,
            action = texts.action,
            onAction = {
                when (current) {
                    StatusProblem.NotificationsOff, StatusProblem.AlarmsCantRing ->
                        if (StatusFixes.canAskForNotifications(context)) {
                            askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            StatusFixes.openNotificationSettings(context)
                        }
                    StatusProblem.AlarmVolumeOff -> {
                        StatusFixes.raiseAlarmVolume(context)
                        viewModel.refresh()
                    }
                    is StatusProblem.BatteryDelays -> showBatterySheet = true
                    StatusProblem.ExactTimingOff -> StatusFixes.openExactAlarmSettings(context)
                    is StatusProblem.LocationNotUpdating, StatusProblem.AlarmsNeedLocation -> onOpenLocation()
                    StatusProblem.FullScreenOff -> StatusFixes.openFullScreenSettings(context)
                }
            },
            onClose = if (surface == StatusSurface.HOME) ({ viewModel.dismiss(current) }) else null,
            modifier = modifier.padding(spacing)
        )
    }

    if (showBatterySheet) {
        BatteryFixSheet(onDismiss = { showBatterySheet = false })
    }
}

@HiltViewModel
class StatusCardViewModel @Inject constructor(private val monitor: StatusMonitor) : ViewModel() {

    fun card(surface: StatusSurface): Flow<StatusProblem?> = monitor.card(surface)

    fun refresh() = monitor.refresh()

    fun dismiss(problem: StatusProblem) {
        viewModelScope.launch { monitor.dismiss(problem) }
    }
}

private class CardTexts(val title: String, val text: String, val action: String)

/** Generic on purpose: never a prayer's or an alarm's name. */
private fun cardTexts(context: Context, problem: StatusProblem): CardTexts {
    val allow = context.getString(R.string.warnings_action_allow)
    val fix = context.getString(R.string.warnings_action_fix)
    return when (problem) {
        StatusProblem.NotificationsOff -> CardTexts(
            context.getString(R.string.warnings_notifications_off_title),
            context.getString(R.string.warnings_notifications_off_text),
            allow
        )
        StatusProblem.AlarmsCantRing -> CardTexts(
            context.getString(R.string.warnings_alarms_cant_ring_title),
            context.getString(R.string.warnings_alarms_cant_ring_text),
            allow
        )
        StatusProblem.AlarmVolumeOff -> CardTexts(
            context.getString(R.string.warnings_alarm_volume_title),
            context.getString(R.string.warnings_alarm_volume_text),
            context.getString(R.string.warnings_action_raise)
        )
        is StatusProblem.BatteryDelays -> CardTexts(
            context.getString(R.string.warnings_battery_title),
            context.getString(R.string.warnings_battery_text),
            fix
        )
        StatusProblem.ExactTimingOff -> CardTexts(
            context.getString(R.string.warnings_exact_title),
            context.getString(R.string.warnings_exact_text),
            allow
        )
        is StatusProblem.LocationNotUpdating -> {
            val bidi = BidiFormatter.getInstance(context.resources.configuration.locales[0])
            CardTexts(
                context.getString(R.string.warnings_location_title, bidi.unicodeWrap(sinceDayText(context, problem.since))),
                // Already direction-isolated; the coordinates while no name is known.
                context.getString(R.string.warnings_location_text, problem.location.label(context, withCountry = false)),
                fix
            )
        }
        StatusProblem.AlarmsNeedLocation -> CardTexts(
            context.getString(R.string.warnings_alarms_location_title),
            context.getString(R.string.warnings_alarms_location_text),
            context.getString(R.string.warnings_action_set)
        )
        StatusProblem.FullScreenOff -> CardTexts(
            context.getString(R.string.warnings_full_screen_title),
            context.getString(R.string.warnings_full_screen_text),
            allow
        )
    }
}

/** "yesterday", a weekday, or a short date ("3 Dec"; with the year if not this year), in the app's language. */
internal fun sinceDayText(context: Context, since: Long): String {
    val locale = context.resources.configuration.locales[0]
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    return when (val day = SinceDay.of(since, now, zone)) {
        SinceDay.Yesterday -> context.getString(R.string.warnings_location_yesterday)
        is SinceDay.Weekday -> day.day.getDisplayName(TextStyle.FULL, locale)
        is SinceDay.Date -> {
            val thisYear = java.time.Instant.ofEpochMilli(now).atZone(zone).year == day.date.year
            val pattern = DateFormat.getBestDateTimePattern(locale, if (thisYear) "dMMM" else "dMMMy")
            DateTimeFormatter.ofPattern(pattern, locale)
                .withDecimalStyle(DecimalStyle.of(locale))
                .format(day.date)
        }
    }
}
