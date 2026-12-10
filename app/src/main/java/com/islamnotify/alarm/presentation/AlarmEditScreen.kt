package com.islamnotify.alarm.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.common.presentation.TimeKeyboardInput
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.settings.presentation.SettingsDialogs.SingleSelectDialog
import com.islamnotify.warnings.presentation.FullScreenIntentSheet
import com.islamnotify.warnings.presentation.StatusFixes
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.temporal.ChronoUnit

/** Add / edit one alarm (prayer or fixed-time). [onClose] pops the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditRoute(onClose: () -> Unit, viewModel: AlarmEditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun clearInputFocus() {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var showPrayerPicker by rememberSaveable { mutableStateOf(false) }
    var showSoundPicker by rememberSaveable { mutableStateOf(false) }
    var showSnoozePicker by rememberSaveable { mutableStateOf(false) }

    // After an alarm is switched on and saved, the lock-screen sheet when Android 14+ reports
    // full-screen alarms off; otherwise the screen just closes.
    var showFullScreenSheet by rememberSaveable { mutableStateOf(false) }
    var askFullScreen by rememberSaveable { mutableStateOf(false) }
    fun afterSave() {
        if (askFullScreen && !StatusFixes.fullScreenAllowed(context)) showFullScreenSheet = true else onClose()
    }

    // Saving the first alarm is the moment to ask for notifications (Android 13+).
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { afterSave() }

    // Results come back as one-shot events, handled only while this screen is shown.
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                AlarmEditViewModel.Event.SAVED, AlarmEditViewModel.Event.SAVED_TURNED_ON -> {
                    askFullScreen = event == AlarmEditViewModel.Event.SAVED_TURNED_ON
                    val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    if (needsPermission) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else afterSave()
                }
                AlarmEditViewModel.Event.DELETED -> onClose()
            }
        }
    }

    if (showFullScreenSheet) {
        FullScreenIntentSheet(
            onAllow = {
                showFullScreenSheet = false
                StatusFixes.openFullScreenSettings(context)
                onClose()
            },
            onNotNow = {
                showFullScreenSheet = false
                onClose()
            }
        )
    }

    fun close() {
        if (state.saving) return // finishing the save; it closes the screen itself
        if (viewModel.hasChanges()) showDiscard = true else onClose()
    }

    BackHandler(enabled = !showPrayerPicker) { close() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { detectTapGestures(onTap = { clearInputFocus() }) }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top bar: ✕ · title · Save
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { clearInputFocus(); close() }) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.alarm_close))
            }
            Text(
                stringResource(
                    if (state.draft.kind == AlarmKind.FIXED) R.string.alarm_edit_fixed_title else R.string.alarm_edit_prayer_title
                ),
                fontFamily = MainFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                enabled = state.loaded && !state.saving,
                onClick = { clearInputFocus(); viewModel.save() }
            ) {
                Text(stringResource(R.string.alarm_save), fontFamily = MainFont, fontWeight = FontWeight.Bold)
            }
        }

        if (!state.loaded) return@Column

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            if (state.draft.kind == AlarmKind.PRAYER) {
                Preview(state.preview)
                SectionLabel(stringResource(R.string.alarm_section_rings), Modifier.padding(top = 12.dp))
                RingsCard(
                    state = state,
                    onMinutes = { clearInputFocus(); viewModel.changeMinutes(it) },
                    onDirection = { clearInputFocus(); viewModel.setDirection(it) },
                    onPickPrayer = { clearInputFocus(); showPrayerPicker = true }
                )
            } else {
                FixedTimeCard(
                    hour = state.draft.hour,
                    minute = state.draft.minute,
                    preview = state.preview,
                    onTime = viewModel::setTime,
                    onClearFocus = ::clearInputFocus
                )
            }

            SectionLabel(stringResource(R.string.alarm_section_repeat), Modifier.padding(top = 16.dp))
            Card {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AlarmDays.ordered(context).forEach { day ->
                        val on = day in state.draft.repeatDays
                        val chipShape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(chipShape)
                                .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, chipShape)
                                .border(1.dp, if (on) Color.Transparent else MaterialTheme.colorScheme.outline, chipShape)
                                .toggleable(value = on, role = Role.Checkbox) {
                                    clearInputFocus()
                                    viewModel.toggleDay(day)
                                }
                                .semantics { contentDescription = AlarmDays.full(context, day) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                AlarmDays.short(context, day),
                                modifier = Modifier
                                    .clearAndSetSemantics {} // the chip says the full name
                                    .padding(horizontal = 2.dp),
                                fontFamily = MainFont,
                                fontSize = 11.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (state.draft.repeatDays.isEmpty()) {
                    Text(
                        stringResource(R.string.alarm_repeat_once_hint),
                        fontFamily = MainFont,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                    )
                }
            }

            SectionLabel(stringResource(R.string.alarm_section_more), Modifier.padding(top = 16.dp))
            Card {
                OptionRow(
                    icon = R.drawable.ic_sounds_loud,
                    title = stringResource(R.string.alarm_sound),
                    value = rememberSoundName(state.draft.sound),
                    onClick = { clearInputFocus(); showSoundPicker = true }
                )
                Divider()
                SwitchRow(R.drawable.ic_alarm_vibrate, stringResource(R.string.alarm_vibrate), null, state.draft.vibrate) {
                    clearInputFocus()
                    viewModel.setVibrate(it)
                }
                Divider()
                SwitchRow(
                    R.drawable.ic_volume_full,
                    stringResource(R.string.alarm_gentle_start),
                    stringResource(R.string.alarm_gentle_start_desc),
                    state.draft.gentleStart
                ) {
                    clearInputFocus()
                    viewModel.setGentleStart(it)
                }
                Divider()
                OptionRow(
                    icon = R.drawable.ic_hourglass,
                    title = stringResource(R.string.alarm_snoozes_allowed),
                    value = snoozesLabel(state.draft.maxSnoozes),
                    onClick = { clearInputFocus(); showSnoozePicker = true }
                )
                Divider()
                var nameText by rememberSaveable(state.loaded) { mutableStateOf(state.draft.name) }
                OutlinedTextField(
                    value = nameText,
                    onValueChange = {
                        nameText = it
                        viewModel.setName(it)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { clearInputFocus() }),
                    label = { Text(stringResource(R.string.alarm_name), fontFamily = MainFont) },
                    placeholder = {
                        Text(
                            AlarmText.name(context, state.draft.copy(name = "")) ?: stringResource(R.string.alarm_name_hint),
                            fontFamily = MainFont
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                )
            }

            if (!state.isNew) {
                TextButton(
                    onClick = viewModel::delete,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp)
                ) {
                    Text(
                        stringResource(R.string.alarm_delete_alarm),
                        color = MaterialTheme.colorScheme.error,
                        fontFamily = MainFont
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPrayerPicker) {
        PrayerPickerSheet(
            selected = state.draft.prayer,
            todayTimes = state.todayTimes,
            onPick = {
                viewModel.setPrayer(it)
                showPrayerPicker = false
            },
            onDismiss = { showPrayerPicker = false }
        )
    }
    if (showSoundPicker) {
        SoundPickerDialog(
            current = state.draft.sound,
            onDismiss = { showSoundPicker = false },
            onConfirm = {
                viewModel.setSound(it)
                showSoundPicker = false
            }
        )
    }
    if (showSnoozePicker) {
        // The app's existing single-choice dialog.
        SingleSelectDialog(
            title = stringResource(R.string.alarm_snoozes_allowed),
            items = AlarmDefaults.MAX_SNOOZE_OPTIONS,
            selectedItem = state.draft.maxSnoozes,
            itemLabel = { count ->
                if (count == 0) context.getString(R.string.alarm_snoozes_off) else count.toString()
            },
            onDismiss = { showSnoozePicker = false },
            onConfirm = {
                viewModel.setMaxSnoozes(it)
                showSnoozePicker = false
            }
        )
    }
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.alarm_discard_title), fontFamily = MainFont) },
            confirmButton = {
                TextButton(onClick = { showDiscard = false; onClose() }) {
                    Text(stringResource(R.string.alarm_discard), fontFamily = MainFont)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) {
                    Text(stringResource(R.string.alarm_keep_editing), fontFamily = MainFont)
                }
            }
        )
    }
}

@Composable
private fun snoozesLabel(count: Int): String =
    if (count == 0) stringResource(R.string.alarm_snoozes_off) else count.toString()

// ------------------------------------------------------------------------------- preview

@Composable
private fun Preview(preview: ZonedDateTime?) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            preview?.let { AlarmText.time(context, it) } ?: "--:--",
            fontFamily = MainFont,
            fontSize = 40.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            ringsLabel(preview),
            fontFamily = MainFont,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ringsLabel(preview: ZonedDateTime?): String {
    val context = LocalContext.current
    if (preview == null) return stringResource(R.string.alarm_rings_unknown)
    val days = ChronoUnit.DAYS.between(ZonedDateTime.now().toLocalDate(), preview.toLocalDate())
    return when (days) {
        0L -> stringResource(R.string.alarm_rings_today)
        1L -> stringResource(R.string.alarm_rings_tomorrow)
        else -> {
            val locale = context.resources.configuration.locales[0]
            val date = DateTimeFormatter.ofPattern("EEE d MMM", locale)
                .withDecimalStyle(DecimalStyle.of(locale))
                .format(preview)
            stringResource(R.string.alarm_rings_on, date)
        }
    }
}

// ------------------------------------------------------------------------------- prayer rule

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun RingsCard(
    state: AlarmEditViewModel.State,
    onMinutes: (Int) -> Unit,
    onDirection: (OffsetDirection) -> Unit,
    onPickPrayer: () -> Unit
) {
    val context = LocalContext.current
    Card {
        Column(Modifier.padding(12.dp)) {
            // Reads top to bottom: "10 min · Before · Fajr".
            if (state.direction != OffsetDirection.AT) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StepperButton(
                        R.drawable.ic_remove,
                        label = stringResource(R.string.alarm_minutes_less),
                        enabled = state.minutes > 1,
                        onStep = { onMinutes(-it) }
                    )
                    Text(
                        AlarmText.duration(context, state.minutes.toLong()),
                        fontFamily = MainFont,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    StepperButton(
                        R.drawable.ic_add,
                        label = stringResource(R.string.alarm_minutes_more),
                        enabled = state.minutes < AlarmDefaults.MAX_OFFSET_MINUTES,
                        onStep = { onMinutes(it) }
                    )
                }
            }
            val options = listOf(
                OffsetDirection.BEFORE to R.string.alarm_before,
                OffsetDirection.AT to R.string.alarm_at,
                OffsetDirection.AFTER to R.string.alarm_after
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (direction, label) ->
                    SegmentedButton(
                        selected = state.direction == direction,
                        onClick = { onDirection(direction) },
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        icon = {}
                    ) { Text(stringResource(label), fontFamily = MainFont) }
                }
            }
            HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onPickPrayer)
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painterResource(AlarmText.iconFor(state.draft.prayer)),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(AlarmText.prayerName(context, state.draft.prayer), fontFamily = MainFont, fontSize = 15.sp)
                    state.todayTimes[state.draft.prayer]?.let {
                        Text(
                            stringResource(R.string.alarm_today_at, AlarmText.time(context, it)),
                            fontFamily = MainFont,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    stringResource(R.string.alarm_change),
                    fontFamily = MainFont,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/** Tap = 5 minutes, long-press = 1 minute. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StepperButton(iconRes: Int, label: String, enabled: Boolean, onStep: (Int) -> Unit) {
    val oneMinute = stringResource(R.string.alarm_one_minute_step)
    Box(
        modifier = Modifier
            .size(36.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onLongClickLabel = oneMinute,
                onClick = { onStep(AlarmDefaults.OFFSET_STEP_MINUTES) },
                onLongClick = { onStep(1) }
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.3f),
            modifier = Modifier.size(18.dp)
        )
    }
}

// ------------------------------------------------------------------------------- fixed time

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FixedTimeCard(
    hour: Int,
    minute: Int,
    preview: ZonedDateTime?,
    onTime: (Int, Int) -> Unit,
    onClearFocus: () -> Unit
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    var dial by remember { mutableStateOf(false) }

    Card(Modifier.padding(top = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (dial) {
                // Match the active app theme instead of Material's default purple/pink.
                val primary = MaterialTheme.colorScheme.primary
                val colors = TimePickerDefaults.colors(
                    clockDialColor = MaterialTheme.colorScheme.background,
                    selectorColor = primary,
                    clockDialSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
                    periodSelectorBorderColor = MaterialTheme.colorScheme.outline,
                    periodSelectorSelectedContainerColor = primary.copy(alpha = 0.18f),
                    periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onSurface,
                    timeSelectorSelectedContainerColor = primary.copy(alpha = 0.18f),
                    timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onSurface,
                    timeSelectorUnselectedContainerColor = MaterialTheme.colorScheme.background,
                    timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface
                )
                val pickerState = rememberTimePickerState(
                    initialHour = hour,
                    initialMinute = minute,
                    is24Hour = is24Hour
                )
                LaunchedEffect(pickerState.hour, pickerState.minute) {
                    onTime(pickerState.hour, pickerState.minute)
                }
                TimePicker(state = pickerState, colors = colors)
            } else {
                TimeKeyboardInput(
                    hour24 = hour,
                    minute = minute,
                    is24Hour = is24Hour,
                    onTime = onTime,
                    onDone = onClearFocus
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(ringsLabel(preview), fontFamily = MainFont, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onClearFocus(); dial = !dial }) {
                Text(
                    stringResource(if (dial) R.string.alarm_time_keyboard else R.string.alarm_time_dial),
                    fontFamily = MainFont
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------- building blocks

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) { Column { content() } }
}

@Composable
private fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

@Composable
private fun OptionRow(icon: Int, title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, fontFamily = MainFont, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, fontFamily = MainFont, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(icon: Int, title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = MainFont, fontSize = 14.sp)
            description?.let {
                Text(it, fontFamily = MainFont, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
        )
    }
}
