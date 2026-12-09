package com.islamnotify.settings.presentation

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.R
import com.islamnotify.alarm.data.AlarmSettingsStore
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmSettings
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.presentation.AlarmSounds
import com.islamnotify.alarm.presentation.SoundPickerDialog
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.settings.presentation.SettingsDialogs.SingleSelectDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

@HiltViewModel
class AlarmSettingsViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val store: AlarmSettingsStore
) : ViewModel() {

    /** Empty names until they are resolved (a phone tone's title is read in the background). */
    data class State(
        val settings: AlarmSettings,
        val prayerSoundName: String = "",
        val fixedSoundName: String = ""
    )

    /** Bumped to read the names again (an added sound may have been deleted in a picker). */
    private val namesRefresh = MutableStateFlow(0)

    val state: StateFlow<State> = combine(store.settings, namesRefresh) { settings, _ ->
        val context = appContext.getLocalizedContext()
        // A deleted added sound: new alarms then get the phone's alarm tone (see AlarmEditViewModel).
        val missing = context.getString(R.string.alarm_sound_default)
        State(
            settings = settings,
            prayerSoundName = AlarmSounds.resolveName(context, settings.prayerSound, missing),
            fixedSoundName = AlarmSounds.resolveName(context, settings.fixedSound, missing)
        )
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State(store.current()))

    fun refreshNames() = namesRefresh.update { it + 1 }

    fun setPrayerSound(sound: AlarmSound) = store.update { it.copy(prayerSound = sound) }
    fun setFixedSound(sound: AlarmSound) = store.update { it.copy(fixedSound = sound) }
    fun setMaxSnoozes(count: Int) = store.update { it.copy(maxSnoozes = count) }
    fun setSnoozeMinutes(minutes: Int) = store.update { it.copy(snoozeMinutes = minutes) }
}

private enum class AlarmSettingDialog { PRAYER_SOUND, FIXED_SOUND, SNOOZES, SNOOZE_LENGTH }

/**
 * Settings → Alarm settings: global settings for all alarms. The sounds and the snooze limit
 * pre-fill new alarms (each alarm can still change them); the snooze length applies to every alarm.
 */
@Composable
fun AlarmSettingsSection(viewModel: AlarmSettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val settings = state.settings
    var dialog by rememberSaveable { mutableStateOf<AlarmSettingDialog?>(null) }

    LaunchedEffect(Unit) { viewModel.refreshNames() }

    SettingsSection(title = stringResource(R.string.settings_alarms_header_title)) {
        Text(
            text = stringResource(R.string.settings_alarms_note),
            fontFamily = Manrope,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)
        )
        SettingsNavigationItem(
            title = stringResource(R.string.settings_alarm_prayer_sound_title),
            subtitle = state.prayerSoundName.ifEmpty { AlarmSounds.name(context, settings.prayerSound) },
            onClick = { dialog = AlarmSettingDialog.PRAYER_SOUND }
        )
        SettingsNavigationItem(
            title = stringResource(R.string.settings_alarm_fixed_sound_title),
            subtitle = state.fixedSoundName.ifEmpty { AlarmSounds.name(context, settings.fixedSound) },
            onClick = { dialog = AlarmSettingDialog.FIXED_SOUND }
        )
        SettingsNavigationItem(
            title = stringResource(R.string.alarm_snoozes_allowed),
            subtitle = snoozesLabel(context, settings.maxSnoozes),
            onClick = { dialog = AlarmSettingDialog.SNOOZES }
        )
        SettingsNavigationItem(
            title = stringResource(R.string.settings_alarm_snooze_length_title),
            subtitle = stringResource(
                R.string.settings_alarm_snooze_length_subtitle,
                pluralStringResource(R.plurals.alarm_minutes, settings.snoozeMinutes, settings.snoozeMinutes)
            ),
            onClick = { dialog = AlarmSettingDialog.SNOOZE_LENGTH },
            showDivider = false
        )
    }

    when (val open = dialog) {
        AlarmSettingDialog.PRAYER_SOUND, AlarmSettingDialog.FIXED_SOUND -> {
            val isPrayer = open == AlarmSettingDialog.PRAYER_SOUND
            val close = {
                dialog = null
                viewModel.refreshNames()
            }
            SoundPickerDialog(
                current = if (isPrayer) settings.prayerSound else settings.fixedSound,
                title = stringResource(
                    if (isPrayer) R.string.settings_alarm_prayer_sound_title else R.string.settings_alarm_fixed_sound_title
                ),
                onDismiss = close,
                onConfirm = { sound ->
                    if (isPrayer) viewModel.setPrayerSound(sound) else viewModel.setFixedSound(sound)
                    close()
                }
            )
        }

        AlarmSettingDialog.SNOOZES -> SingleSelectDialog(
            title = stringResource(R.string.alarm_snoozes_allowed),
            items = AlarmDefaults.MAX_SNOOZE_OPTIONS,
            selectedItem = settings.maxSnoozes,
            itemLabel = { snoozesLabel(context, it) },
            onDismiss = { dialog = null },
            onConfirm = {
                viewModel.setMaxSnoozes(it)
                dialog = null
            }
        )

        AlarmSettingDialog.SNOOZE_LENGTH -> SingleSelectDialog(
            title = stringResource(R.string.settings_alarm_snooze_length_title),
            items = AlarmDefaults.SNOOZE_LENGTH_OPTIONS,
            selectedItem = settings.snoozeMinutes,
            itemLabel = { context.resources.getQuantityString(R.plurals.alarm_minutes, it, it) },
            onDismiss = { dialog = null },
            onConfirm = {
                viewModel.setSnoozeMinutes(it)
                dialog = null
            }
        )

        null -> Unit
    }
}

private fun snoozesLabel(context: Context, count: Int): String =
    if (count == 0) context.getString(R.string.alarm_snoozes_off) else count.toString()
