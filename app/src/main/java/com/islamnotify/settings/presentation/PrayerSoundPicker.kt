package com.islamnotify.settings.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.presentation.AlarmSounds
import com.islamnotify.alarm.presentation.SoundPickerDialog
import com.islamnotify.sounds.data.PrayerSounds
import com.islamnotify.sounds.domain.PrayerSoundTypes

/**
 * The azan / iqama / notify sound picker: the alarms' picker (app recordings, phone tones, any
 * audio file), with the setting's own recordings first and no "Default" row.
 *
 * @param current the saved sound; null while the settings are still loading. Nothing is shown
 * until it is known, so a late load can't replace the choice being made (e.g. after the app was
 * restarted behind the system pickers).
 */
@Composable
fun PrayerSoundPicker(
    type: PrayerSoundTypes,
    title: String,
    current: AlarmSound?,
    onDismiss: () -> Unit,
    onConfirm: (AlarmSound) -> Unit
) {
    if (current == null) return
    val context = LocalContext.current
    val defaultSound = remember(type) { PrayerSounds.defaultSound(context, type) }
    SoundPickerDialog(
        current = current,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        title = title,
        groups = remember(type) { AlarmSounds.groupsFor(type) },
        defaultSound = defaultSound,
        showDefaultRow = false
    )
}
