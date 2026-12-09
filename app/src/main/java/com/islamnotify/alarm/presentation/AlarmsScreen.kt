package com.islamnotify.alarm.presentation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmPreset
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.main.presentation.MainFont
import kotlinx.coroutines.flow.filterNotNull
import java.time.Duration
import java.time.ZonedDateTime

/**
 * The Alarms tab: next-alarm banner, warning cards, the alarm list (or quick starts when empty),
 * and the + button with its "Prayer alarm / Fixed-time alarm" sheet.
 */
@Composable
fun AlarmsRoute(
    onAdd: (AlarmKind, AlarmPreset?) -> Unit = { _, _ -> },
    onEdit: (Long) -> Unit = {},
    onOpenHome: () -> Unit = {},
    viewModel: AlarmsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    // Re-check permissions / volume when coming back from system settings.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDeviceWarnings()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // One long-lived collector: clearing the message must not cancel the snackbar being shown.
    LaunchedEffect(viewModel) {
        viewModel.message.filterNotNull().collect { m -> when (m) {
            is AlarmsViewModel.Message.Saved -> {
                viewModel.messageShown()
                val text = m.ringAt?.let {
                    context.getString(
                        R.string.alarm_set_for,
                        AlarmText.duration(context, Duration.between(ZonedDateTime.now(), it).toMinutes().coerceAtLeast(0))
                    )
                } ?: context.getString(R.string.alarm_saved_unscheduled)
                snackbar.showSnackbar(text)
            }
            is AlarmsViewModel.Message.Deleted -> {
                viewModel.messageShown()
                val result = snackbar.showSnackbar(
                    message = context.getString(R.string.alarm_deleted),
                    actionLabel = context.getString(R.string.alarm_undo),
                    duration = SnackbarDuration.Long
                )
                if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(m.alarm)
            }
        } }
    }

    var showAddSheet by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (state.items.isNotEmpty()) {
                FloatingActionButton(
                    onClick = { showAddSheet = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.alarm_new))
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.tab_alarms),
                    fontFamily = MainFont,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                )
            }
            items(state.warnings, key = { "w-${it.name}" }) { warning ->
                WarningCard(warning) {
                    if (warning == AlarmWarning.NO_LOCATION) onOpenHome() else AlarmWarnings.fix(context, warning)
                }
            }
            if (!state.loading && state.items.isEmpty()) {
                item { EmptyState(onPreset = { onAdd(AlarmKind.PRAYER, it) }, onAdd = { showAddSheet = true }) }
            } else {
                state.next?.let { next -> item { NextAlarmBanner(next) } }
                items(state.items, key = { it.alarm.id }) { item ->
                    AlarmCard(
                        item = item,
                        onClick = { onEdit(item.alarm.id) },
                        onToggle = { viewModel.setEnabled(item.alarm, it) },
                        onSkip = { viewModel.skipNext(item) },
                        onUnskip = { viewModel.unskip(item.alarm) },
                        onDelete = { viewModel.delete(item.alarm) }
                    )
                }
            }
        }
    }

    if (showAddSheet) {
        AddAlarmSheet(
            hasLocation = state.hasLocation,
            onDismiss = { showAddSheet = false },
            onChoose = { kind, preset ->
                showAddSheet = false
                onAdd(kind, preset)
            },
            onOpenHome = {
                showAddSheet = false
                onOpenHome()
            }
        )
    }
}

// ---------------------------------------------------------------------------- banner & warnings

@Composable
private fun NextAlarmBanner(item: AlarmsViewModel.AlarmItem) {
    val context = LocalContext.current
    val ringAt = item.ringAt ?: return
    val now = ZonedDateTime.now()
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primary) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                stringResource(R.string.alarm_next_label),
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                fontSize = 12.sp,
                fontFamily = MainFont
            )
            Text(
                text = stringResource(
                    R.string.alarm_next_value,
                    AlarmText.dayLabel(context, ringAt, now),
                    AlarmText.time(context, ringAt),
                    AlarmText.until(context, now, ringAt)
                ),
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = MainFont
            )
        }
    }
}

@Composable
private fun WarningCard(warning: AlarmWarning, onFix: () -> Unit) {
    val (text, action) = when (warning) {
        AlarmWarning.NOTIFICATIONS_OFF -> R.string.alarm_warn_notifications to R.string.alarm_action_allow
        AlarmWarning.EXACT_ALARMS_OFF -> R.string.alarm_warn_exact to R.string.alarm_action_allow
        AlarmWarning.FULL_SCREEN_OFF -> R.string.alarm_warn_full_screen to R.string.alarm_action_allow
        AlarmWarning.ALARM_VOLUME_OFF -> R.string.alarm_warn_volume to R.string.alarm_action_raise
        AlarmWarning.NO_LOCATION -> R.string.alarm_warn_location to R.string.alarm_action_open_home
    }
    // Warm amber card in light themes, a muted dark-amber one in the app's dark themes.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val background = if (dark) WarningColors.darkBackground else WarningColors.background
    val content = if (dark) WarningColors.darkText else WarningColors.text
    Surface(shape = RoundedCornerShape(12.dp), color = background) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(text),
                color = content,
                fontSize = 13.sp,
                fontFamily = MainFont,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onFix) {
                Text(stringResource(action), color = content, fontWeight = FontWeight.Bold, fontFamily = MainFont)
            }
        }
    }
}

private object WarningColors {
    val background = Color(0xFFF7E9DC)
    val text = Color(0xFF6B3A10)
    val darkBackground = Color(0xFF3A2A1C)
    val darkText = Color(0xFFE7A063)
}

// ---------------------------------------------------------------------------- alarm card

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlarmCard(
    item: AlarmsViewModel.AlarmItem,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkip: () -> Unit,
    onUnskip: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val alarm = item.alarm
    val now = ZonedDateTime.now()
    var menu by remember { mutableStateOf(false) }
    val contentAlpha = if (alarm.enabled) 1f else 0.5f

    Box {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { menu = true })
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = item.ringAt?.let { AlarmText.time(context, it) } ?: "--:--",
                            fontSize = 30.sp,
                            fontFamily = MainFont,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
                        )
                        val whenText = when {
                            item.snoozed -> stringResource(R.string.alarm_card_snoozed)
                            item.ringAt != null && alarm.enabled -> AlarmText.dayLabel(context, item.ringAt, now)
                            else -> null
                        }
                        whenText?.let {
                            Text(
                                text = it,
                                fontSize = 12.sp,
                                fontFamily = MainFont,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
                            )
                        }
                    }
                    if (AlarmText.showsNameLine(alarm)) {
                        Text(
                            text = alarm.name,
                            fontSize = 13.sp,
                            fontFamily = MainFont,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        val ruleColor = if (alarm.kind == AlarmKind.PRAYER) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                        Icon(
                            painterResource(AlarmText.iconFor(alarm)),
                            contentDescription = null,
                            tint = ruleColor.copy(alpha = contentAlpha),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = AlarmText.rule(context, alarm),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = MainFont,
                            color = ruleColor.copy(alpha = contentAlpha)
                        )
                    }
                    when {
                        item.skipping && item.ringAt != null -> Text(
                            text = stringResource(R.string.alarm_card_skipping),
                            fontSize = 12.sp,
                            fontFamily = MainFont,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        alarm.isRepeating -> DaysRow(alarm.repeatDays, contentAlpha)
                        else -> Text(
                            text = stringResource(R.string.alarm_once),
                            fontSize = 12.sp,
                            fontFamily = MainFont,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = alarm.enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (alarm.enabled && !item.snoozed && item.ringAt != null) {
                if (item.skipping) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.alarm_unskip), fontFamily = MainFont) },
                        onClick = { menu = false; onUnskip() }
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.alarm_skip_next), fontFamily = MainFont) },
                        onClick = { menu = false; onSkip() }
                    )
                }
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.alarm_delete), fontFamily = MainFont) },
                onClick = { menu = false; onDelete() }
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DaysRow(days: Set<java.time.DayOfWeek>, alpha: Float) {
    val context = LocalContext.current
    if (days.size == java.time.DayOfWeek.entries.size) {
        Text(
            text = stringResource(R.string.alarm_every_day),
            fontSize = 12.sp,
            fontFamily = MainFont,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
            modifier = Modifier.padding(top = 4.dp)
        )
        return
    }
    val orderedSelected = AlarmDays.ordered(context).filter { it in days }
    val description = stringResource(
        R.string.alarm_days_description,
        orderedSelected.joinToString(", ") { AlarmDays.full(context, it) }
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .padding(top = 6.dp)
            .clearAndSetSemantics { contentDescription = description }
    ) {
        orderedSelected.forEach { day ->
            Box(
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f * alpha),
                        RoundedCornerShape(6.dp)
                    )
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f * alpha),
                        RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = AlarmDays.short(context, day),
                    fontFamily = MainFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = alpha),
                    maxLines = 1
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- empty state

@Composable
private fun EmptyState(onPreset: (AlarmPreset) -> Unit, onAdd: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Icon(
            painterResource(R.drawable.ic_drawer_clock),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(top = 24.dp).size(48.dp)
        )
        Text(
            stringResource(R.string.alarm_empty_title),
            fontFamily = MainFont,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            stringResource(R.string.alarm_empty_text),
            fontFamily = MainFont,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        SectionLabel(stringResource(R.string.alarm_quick_start), Modifier.align(Alignment.Start).padding(top = 16.dp))
        AlarmPreset.entries.forEach { preset ->
            PresetRow(preset, onClick = { onPreset(preset) })
            Spacer(Modifier.height(8.dp))
        }
        TextButton(onClick = onAdd) {
            Text(stringResource(R.string.alarm_new_other), fontFamily = MainFont)
        }
    }
}

@Composable
private fun PresetRow(preset: AlarmPreset, onClick: () -> Unit) {
    val context = LocalContext.current
    val sample = PrayerAlarm(kind = AlarmKind.PRAYER, prayer = preset.prayer, offsetMinutes = preset.offsetMinutes)
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(AlarmText.iconFor(preset)),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(AlarmText.presetName(context, preset), fontFamily = MainFont, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(R.string.alarm_preset_desc, AlarmText.rule(context, sample)),
                    fontFamily = MainFont,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        fontFamily = MainFont,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

// ---------------------------------------------------------------------------- + sheet

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AddAlarmSheet(
    hasLocation: Boolean,
    onDismiss: () -> Unit,
    onChoose: (AlarmKind, AlarmPreset?) -> Unit,
    onOpenHome: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Text(stringResource(R.string.alarm_new), fontFamily = MainFont, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(
                stringResource(R.string.alarm_new_question),
                fontFamily = MainFont,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            ChoiceRow(
                icon = R.drawable.ic_isha2,
                title = stringResource(R.string.alarm_kind_prayer),
                description = stringResource(
                    if (hasLocation) R.string.alarm_kind_prayer_desc else R.string.alarm_kind_prayer_needs_location
                ),
                onClick = { onChoose(AlarmKind.PRAYER, null) }
            )
            if (!hasLocation) {
                TextButton(onClick = onOpenHome, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.alarm_action_open_home), fontFamily = MainFont)
                }
            }
            Spacer(Modifier.height(8.dp))
            ChoiceRow(
                icon = R.drawable.ic_drawer_clock,
                title = stringResource(R.string.alarm_kind_fixed),
                description = stringResource(R.string.alarm_kind_fixed_desc),
                onClick = { onChoose(AlarmKind.FIXED, null) }
            )
            SectionLabel(stringResource(R.string.alarm_quick_start), Modifier.padding(top = 18.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AlarmPreset.entries.forEach { preset ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                            .clickable { onChoose(AlarmKind.PRAYER, preset) }
                    ) {
                        Text(
                            AlarmText.presetName(context, preset),
                            fontFamily = MainFont,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(icon: Int, title: String, description: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontFamily = MainFont, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(description, fontFamily = MainFont, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
