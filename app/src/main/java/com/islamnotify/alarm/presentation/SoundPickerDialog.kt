package com.islamnotify.alarm.presentation

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.sounds.domain.AZAN_SOUNDS
import com.islamnotify.sounds.domain.IQAMA_SOUNDS
import com.islamnotify.sounds.domain.NOTIFY_SOUNDS
import com.islamnotify.sounds.domain.SoundOption

/** The alarm sound choices, built from the app's existing recordings. */
object AlarmSounds {

    data class Group(val titleRes: Int, val options: List<SoundOption>)

    val groups = listOf(
        Group(R.string.alarm_sound_group_azan, AZAN_SOUNDS),
        Group(R.string.alarm_sound_group_iqama, IQAMA_SOUNDS),
        Group(R.string.alarm_sound_group_notify, NOTIFY_SOUNDS)
    )

    fun of(context: Context, option: SoundOption): AlarmSound =
        AlarmSound.AppRecording(context.resources.getResourceEntryName(option.rawResId))

    fun name(context: Context, sound: AlarmSound): String = when (sound) {
        AlarmSound.Default -> context.getString(R.string.alarm_sound_default)
        is AlarmSound.AppRecording ->
            groups.flatMap { it.options }
                .firstOrNull { context.resources.getResourceEntryName(it.rawResId) == sound.entryName }
                ?.let { context.getString(it.nameResId) }
                ?: context.getString(R.string.alarm_sound_default)
        // The real title is read off the main thread by rememberSoundName (a Ringtone would
        // create and prepare a MediaPlayer on old Androids just to read it).
        is AlarmSound.DeviceTone -> context.getString(R.string.alarm_sound_phone)
    }

    /** A phone tone's title from MediaStore, or null. Call off the main thread. */
    fun toneTitle(context: Context, uri: String): String? = runCatching {
        context.contentResolver.query(
            Uri.parse(uri), arrayOf(android.provider.MediaStore.MediaColumns.TITLE), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
}

/** The sound's display name; a phone tone's title is looked up once, in the background. */
@Composable
fun rememberSoundName(sound: AlarmSound): String {
    val context = LocalContext.current
    val fallback = remember(sound) { AlarmSounds.name(context, sound) }
    if (sound !is AlarmSound.DeviceTone) return fallback
    val title by produceState(fallback, sound.uri) {
        value = withContext(Dispatchers.IO) { AlarmSounds.toneTitle(context, sound.uri) } ?: fallback
    }
    return title
}

/**
 * Alarm sound picker in the style of the app's existing sound picker (radio rows with a preview
 * button). Previews play on the alarm volume. Phone sounds come from the system's picker.
 */
@Composable
fun SoundPickerDialog(
    current: AlarmSound,
    onDismiss: () -> Unit,
    onConfirm: (AlarmSound) -> Unit
) {
    val context = LocalContext.current
    var selection by remember { mutableStateOf(current) }
    var previewing by remember { mutableStateOf<AlarmSound?>(null) }
    val player = remember { MediaPlayer() }

    fun stopPreview() {
        runCatching { if (player.isPlaying) player.stop() }
        player.reset()
        previewing = null
    }

    fun preview(sound: AlarmSound, uri: Uri) {
        stopPreview()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.setDataSource(context, uri)
            player.setOnCompletionListener { stopPreview() }
            player.setOnErrorListener { _, _, _ -> stopPreview(); true }
            player.setOnPreparedListener { it.start() }
            previewing = sound
            player.prepareAsync()
        } catch (e: Exception) {
            com.islamnotify.common.domain.CrashReporterProvider.instance?.recordNonFatal(e)
            stopPreview()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { if (player.isPlaying) player.stop() }
            player.release()
        }
    }

    val phonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            if (uri != null) selection = AlarmSound.DeviceTone(uri.toString())
        }
    }

    AlertDialog(
        onDismissRequest = { stopPreview(); onDismiss() },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                stringResource(R.string.alarm_sound),
                fontFamily = MainFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                item {
                    SoundRow(
                        label = stringResource(R.string.alarm_sound_default),
                        isSelected = selection == AlarmSound.Default,
                        isPreviewing = previewing == AlarmSound.Default,
                        onSelect = { selection = AlarmSound.Default },
                        onPreview = {
                            if (previewing == AlarmSound.Default) stopPreview()
                            else preview(AlarmSound.Default, Settings.System.DEFAULT_ALARM_ALERT_URI)
                        }
                    )
                }
                AlarmSounds.groups.forEach { group ->
                    item { GroupTitle(stringResource(group.titleRes)) }
                    items(group.options) { option ->
                        val sound = AlarmSounds.of(context, option)
                        SoundRow(
                            label = stringResource(option.nameResId),
                            isSelected = selection == sound,
                            isPreviewing = previewing == sound,
                            onSelect = { selection = sound },
                            onPreview = {
                                if (previewing == sound) stopPreview()
                                else preview(sound, Uri.parse("android.resource://${context.packageName}/${option.rawResId}"))
                            }
                        )
                    }
                }
                item { GroupTitle(stringResource(R.string.alarm_sound_group_phone)) }
                (selection as? AlarmSound.DeviceTone)?.let { tone ->
                    item {
                        SoundRow(
                            label = rememberSoundName(tone),
                            isSelected = true,
                            isPreviewing = previewing == tone,
                            onSelect = {},
                            onPreview = {
                                if (previewing == tone) stopPreview() else preview(tone, Uri.parse(tone.uri))
                            }
                        )
                    }
                }
                item {
                    TextButton(onClick = {
                        stopPreview()
                        phonePicker.launch(
                            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                                .putExtra(
                                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                    (selection as? AlarmSound.DeviceTone)?.uri?.let(Uri::parse)
                                )
                        )
                    }) {
                        Text(stringResource(R.string.alarm_sound_pick_phone), fontFamily = MainFont)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { stopPreview(); onConfirm(selection) }) {
                Text(stringResource(R.string.alarm_done), fontFamily = MainFont, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = { stopPreview(); onDismiss() }) {
                Text(stringResource(android.R.string.cancel), fontFamily = MainFont)
            }
        }
    )
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text.uppercase(),
        fontFamily = MainFont,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp)
    )
}

@Composable
private fun SoundRow(
    label: String,
    isSelected: Boolean,
    isPreviewing: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 2.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.primary,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            fontFamily = MainFont,
            fontSize = 15.sp,
            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onPreview) {
            Icon(
                painter = painterResource(if (isPreviewing) R.drawable.ic_stop_sounds else R.drawable.ic_sounds_loud),
                contentDescription = stringResource(R.string.alarm_preview_named, label),
                tint = if (isPreviewing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
