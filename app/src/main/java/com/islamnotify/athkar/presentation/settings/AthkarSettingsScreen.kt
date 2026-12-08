package com.islamnotify.athkar.presentation.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderMode
import com.islamnotify.athkar.domain.model.ReminderSetting
import com.islamnotify.athkar.presentation.edit.StepButton
import com.islamnotify.athkar.presentation.formatMinuteOfDay
import com.islamnotify.athkar.presentation.formatTime
import com.islamnotify.athkar.presentation.localized
import com.islamnotify.athkar.presentation.mirrorInRtl
import com.islamnotify.athkar.presentation.prayerName
import com.islamnotify.athkar.presentation.uiLocale
import com.islamnotify.intro.presentation.DeniedPermissionDialog
import com.islamnotify.intro.presentation.NotificationPermissionTextProvider
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.settings.presentation.Manrope
import com.islamnotify.settings.presentation.SettingsNavigationItem
import com.islamnotify.settings.presentation.SettingsSection
import com.islamnotify.settings.presentation.SettingsToggleItem
import java.time.ZonedDateTime

/** Offset steps in the after-prayer row of the time dialog. */
private const val OFFSET_STEP = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthkarSettingsScreen(
    onBack: () -> Unit,
    viewModel: AthkarSettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val todayTimes by viewModel.todayTimes.collectAsStateWithLifecycle()
    val timesLoaded by viewModel.timesLoaded.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var timeDialogFor by remember { mutableStateOf<ReminderKind?>(null) }
    // The reminder waiting for the notification permission, and the "denied" dialog.
    var pendingEnable by remember { mutableStateOf<ReminderKind?>(null) }
    var deniedDialog by remember { mutableStateOf<Boolean?>(null) } // value = permanently declined

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val kind = pendingEnable
        pendingEnable = null
        if (granted) {
            kind?.let { viewModel.setEnabled(it, true) }
        } else {
            val rationale = (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ?: false
            deniedDialog = !rationale
        }
    }

    fun enable(kind: ReminderKind) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (!needsPermission) {
            viewModel.setEnabled(kind, true)
        } else {
            pendingEnable = kind
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Text(
                        stringResource(R.string.athkar_settings),
                        fontFamily = Manrope,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        lineHeight = 24.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back_arrow),
                            contentDescription = stringResource(R.string.athkar_back),
                            modifier = Modifier.size(24.dp).mirrorInRtl()
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        val current = settings ?: return@Scaffold
        val hasPrayerTimes = !timesLoaded || todayTimes != null
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item {
                SettingsSection(title = stringResource(R.string.athkar_settings_reminders)) {
                    ReminderKind.entries.forEachIndexed { index, kind ->
                        val setting = current.reminder(kind)
                        SettingsToggleItem(
                            title = stringResource(if (kind == ReminderKind.MORNING) R.string.athkar_settings_morning else R.string.athkar_settings_evening),
                            subtitle = stringResource(if (kind == ReminderKind.MORNING) R.string.athkar_settings_morning_sub else R.string.athkar_settings_evening_sub),
                            isChecked = setting.enabled,
                            onCheckedChange = { on -> if (on) enable(kind) else viewModel.setEnabled(kind, false) }
                        )
                        SettingsNavigationItem(
                            title = stringResource(if (kind == ReminderKind.MORNING) R.string.athkar_settings_morning_time else R.string.athkar_settings_evening_time),
                            subtitle = timeSummary(kind, setting, hasPrayerTimes),
                            clickable = setting.enabled && timesLoaded,
                            showDivider = index < ReminderKind.entries.lastIndex,
                            onClick = { timeDialogFor = kind }
                        )
                    }
                }
            }
            item {
                SettingsSection(title = stringResource(R.string.athkar_settings_reading)) {
                    SettingsToggleItem(
                        title = stringResource(R.string.athkar_settings_translation),
                        subtitle = stringResource(R.string.athkar_settings_translation_sub),
                        isChecked = current.showTranslation,
                        onCheckedChange = viewModel::setShowTranslation,
                        showDivider = true
                    )
                    SettingsToggleItem(
                        title = stringResource(R.string.athkar_settings_vibrate),
                        subtitle = stringResource(R.string.athkar_settings_vibrate_sub),
                        isChecked = current.vibrate,
                        onCheckedChange = viewModel::setVibrate,
                        showDivider = false
                    )
                }
            }
        }

        timeDialogFor?.let { kind ->
            ReminderTimeDialog(
                kind = kind,
                initial = current.reminder(kind),
                anchorToday = todayTimes?.get(kind.anchor),
                onDismiss = { timeDialogFor = null },
                onConfirm = { viewModel.setTime(kind, it); timeDialogFor = null }
            )
        }
    }

    deniedDialog?.let { permanently ->
        DeniedPermissionDialog(
            permissionTextProvider = NotificationPermissionTextProvider(),
            isPermanentlyDeclined = permanently,
            onDismiss = { deniedDialog = null },
            onOkClick = { deniedDialog = null },
            onGoToAppSettingsClick = {
                deniedDialog = null
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }
        )
    }
}

@Composable
private fun timeSummary(kind: ReminderKind, setting: ReminderSetting, hasPrayerTimes: Boolean): String =
    when (if (hasPrayerTimes) setting.mode else ReminderMode.FIXED) {
        ReminderMode.AFTER_PRAYER -> stringResource(
            R.string.athkar_settings_after_prayer, setting.offsetMinutes, stringResource(prayerName(kind.anchor))
        )
        ReminderMode.FIXED -> formatMinuteOfDay(setting.fixedMinuteOfDay, uiLocale())
    }

/**
 * After the anchor prayer (0–120 min, with today's resulting time) or at a fixed time.
 * Without prayer times (no saved location) only the fixed time is offered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimeDialog(
    kind: ReminderKind,
    initial: ReminderSetting,
    anchorToday: ZonedDateTime?,
    onDismiss: () -> Unit,
    onConfirm: (ReminderSetting) -> Unit
) {
    val context = LocalContext.current
    val locale = uiLocale()
    val canUsePrayer = anchorToday != null
    var mode by remember(canUsePrayer) { mutableStateOf(if (canUsePrayer) initial.mode else ReminderMode.FIXED) }
    var offset by remember { mutableIntStateOf(initial.offsetMinutes) }
    val timeState = rememberTimePickerState(
        initialHour = initial.fixedMinuteOfDay / 60,
        initialMinute = initial.fixedMinuteOfDay % 60,
        is24Hour = DateFormat.is24HourFormat(context)
    )
    val prayer = stringResource(prayerName(kind.anchor))

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                stringResource(if (kind == ReminderKind.MORNING) R.string.athkar_settings_morning_time else R.string.athkar_settings_evening_time),
                fontFamily = MainFont,
                fontSize = 20.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canUsePrayer) {
                    ModeRow(
                        selected = mode == ReminderMode.AFTER_PRAYER,
                        label = stringResource(R.string.athkar_time_after_prayer, prayer),
                        onSelect = { mode = ReminderMode.AFTER_PRAYER }
                    )
                    if (mode == ReminderMode.AFTER_PRAYER) {
                        Column(modifier = Modifier.fillMaxWidth().padding(start = 48.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StepButton(R.drawable.ic_remove, stringResource(R.string.athkar_decrease), enabled = offset > 0) {
                                    offset = (offset - OFFSET_STEP).coerceAtLeast(0)
                                }
                                Text(
                                    offset.localized(locale),
                                    fontFamily = MainFont,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                StepButton(
                                    R.drawable.ic_add,
                                    stringResource(R.string.athkar_increase),
                                    enabled = offset < ReminderSetting.MAX_OFFSET
                                ) { offset = (offset + OFFSET_STEP).coerceAtMost(ReminderSetting.MAX_OFFSET) }
                            }
                            Text(
                                stringResource(R.string.athkar_time_minutes, formatTime(anchorToday!!.plusMinutes(offset.toLong()), locale)),
                                fontFamily = MainFont,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.athkar_time_no_location),
                        fontFamily = MainFont,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ModeRow(
                    selected = mode == ReminderMode.FIXED,
                    label = stringResource(R.string.athkar_time_fixed),
                    onSelect = { mode = ReminderMode.FIXED }
                )
                if (mode == ReminderMode.FIXED) {
                    TimeInput(
                        state = timeState,
                        // The app's theme instead of Material's default purple.
                        colors = TimePickerDefaults.colors(
                            timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onSurface,
                            timeSelectorUnselectedContainerColor = MaterialTheme.colorScheme.background,
                            timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                            periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onSurface,
                            periodSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            periodSelectorBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    initial.copy(
                        mode = mode,
                        offsetMinutes = offset,
                        fixedMinuteOfDay = if (mode == ReminderMode.FIXED) timeState.hour * 60 + timeState.minute
                        else initial.fixedMinuteOfDay
                    )
                )
            }) { Text(stringResource(R.string.athkar_save), fontFamily = MainFont) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.athkar_cancel), fontFamily = MainFont) }
        }
    )
}

@Composable
private fun ModeRow(selected: Boolean, label: String, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        Text(label, fontFamily = MainFont, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
