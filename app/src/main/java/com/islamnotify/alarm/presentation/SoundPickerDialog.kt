package com.islamnotify.alarm.presentation

import androidx.compose.ui.platform.LocalConfiguration
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.common.domain.CrashReporterProvider
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.sounds.data.UserSoundLibrary
import com.islamnotify.sounds.domain.AZAN_SOUNDS
import com.islamnotify.sounds.domain.IQAMA_SOUNDS
import com.islamnotify.sounds.domain.NOTIFY_SOUNDS
import com.islamnotify.sounds.domain.PrayerSoundTypes
import com.islamnotify.sounds.domain.SoundOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The sound choices built from the app's existing recordings, and their display names. */
object AlarmSounds {

    data class Group(val titleRes: Int, val options: List<SoundOption>)

    private val azan = Group(R.string.alarm_sound_group_azan, AZAN_SOUNDS)
    private val iqama = Group(R.string.alarm_sound_group_iqama, IQAMA_SOUNDS)
    private val notify = Group(R.string.alarm_sound_group_notify, NOTIFY_SOUNDS)

    val groups = listOf(azan, iqama, notify)

    /** For the azan / iqama / notify settings: that setting's own recordings first. */
    fun groupsFor(type: PrayerSoundTypes): List<Group> {
        val own = when (type) {
            PrayerSoundTypes.AZAN -> azan
            PrayerSoundTypes.IQAMA -> iqama
            PrayerSoundTypes.OTHER -> notify
        }
        return listOf(own) + groups.filter { it != own }
    }

    fun of(context: Context, option: SoundOption): AlarmSound =
        AlarmSound.AppRecording(context.resources.getResourceEntryName(option.rawResId))

    /** A name without any disk or MediaStore access (see [resolveName] for the full one). */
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
        is AlarmSound.UserFile -> UserSoundLibrary.title(sound.fileName)
    }

    /**
     * The name to show, reading the phone tone's title and checking that an added sound still
     * exists ([missing] when it doesn't: the players use the default sound then). Call off the
     * main thread.
     */
    fun resolveName(context: Context, sound: AlarmSound, missing: String): String = when (sound) {
        is AlarmSound.DeviceTone -> toneTitle(context, sound.uri) ?: name(context, sound)
        is AlarmSound.UserFile ->
            if (UserSoundLibrary.file(context, sound.fileName) != null) name(context, sound) else missing
        else -> name(context, sound)
    }

    /** A phone tone's title from MediaStore, or null. Call off the main thread. */
    fun toneTitle(context: Context, uri: String): String? = runCatching {
        context.contentResolver.query(
            Uri.parse(uri), arrayOf(MediaStore.MediaColumns.TITLE), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /**
     * Built-in phone tones can always be read, so they are kept as a link. Anything else (tones
     * the user added to the phone) may become unreadable later, so it is copied like a file.
     */
    fun isSystemTone(uri: Uri): Boolean =
        (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() == "internal") ||
            uri.authority == Settings.AUTHORITY
}

/** The alarm sound's display name; a phone tone's title is looked up once, in the background. */
@Composable
fun rememberSoundName(sound: AlarmSound): String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val defaultName = stringResource(R.string.alarm_sound_default)
    val fallback = remember(sound, configuration) { AlarmSounds.name(context, sound) }
    if (sound !is AlarmSound.DeviceTone && sound !is AlarmSound.UserFile) return fallback
    val title by produceState(fallback, sound, configuration) {
        value = fallback
        value = withContext(Dispatchers.IO) {
            AlarmSounds.resolveName(context, sound, missing = defaultName)
        }
    }
    return title
}

/**
 * Sound picker in the style of the app's existing sound picker (radio rows with a preview
 * button), shared by alarms and the azan / iqama / notify settings. Previews play on the alarm
 * volume, like the real sounds.
 *
 * Besides the app's recordings, the user can pick any phone tone (ringtones, notifications and
 * alarms) or any audio file; those are added to [UserSoundLibrary] and offered in every picker.
 *
 * @param defaultSound what the selection falls back to when its added sound is deleted.
 * @param showDefaultRow alarms offer "Default" (the app-wide alarm default) as a choice.
 */
@Composable
fun SoundPickerDialog(
    current: AlarmSound,
    onDismiss: () -> Unit,
    onConfirm: (AlarmSound) -> Unit,
    title: String = stringResource(R.string.alarm_sound),
    groups: List<AlarmSounds.Group> = AlarmSounds.groups,
    defaultSound: AlarmSound = AlarmSound.Default,
    showDefaultRow: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Saved as text, so the choice survives the activity being recreated behind the system pickers.
    var selectionCode by rememberSaveable(current) { mutableStateOf(current.encode()) }
    val selection = AlarmSound.decode(selectionCode)
    fun select(sound: AlarmSound) {
        selectionCode = sound.encode()
    }
    var previewing by remember { mutableStateOf<AlarmSound?>(null) }
    var library by remember { mutableStateOf<List<UserSoundLibrary.UserSound>>(emptyList()) }
    var importing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<UserSoundLibrary.UserSound?>(null) }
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
            CrashReporterProvider.instance?.recordNonFatal(e)
            stopPreview()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { if (player.isPlaying) player.stop() }
            player.release()
        }
    }

    LaunchedEffect(Unit) {
        library = withContext(Dispatchers.IO) { UserSoundLibrary.list(context) }
        // A saved sound whose file is gone plays the default: show that instead of no choice.
        val chosen = AlarmSound.decode(selectionCode)
        if (chosen is AlarmSound.UserFile && library.none { it.fileName == chosen.fileName }) select(defaultSound)
    }

    fun addAndSelect(uri: Uri, isPhoneTone: Boolean = false) {
        importing = true
        scope.launch {
            try {
                val added = UserSoundLibrary.import(context, uri, isPhoneTone)
                library = withContext(Dispatchers.IO) { UserSoundLibrary.list(context) }
                select(AlarmSound.UserFile(added.fileName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporterProvider.instance?.recordNonFatal(e)
                Toast.makeText(context, R.string.alarm_sound_add_failed, Toast.LENGTH_LONG).show()
            } finally {
                importing = false
            }
        }
    }

    fun delete(sound: UserSoundLibrary.UserSound) {
        val asSound = AlarmSound.UserFile(sound.fileName)
        if (previewing == asSound) stopPreview()
        scope.launch {
            // NonCancellable: a confirmed delete finishes even if the picker closes right away.
            library = withContext(Dispatchers.IO + NonCancellable) {
                UserSoundLibrary.delete(context, sound.fileName)
                UserSoundLibrary.list(context)
            }
            if (AlarmSound.decode(selectionCode) == asSound) select(defaultSound)
        }
    }

    val phonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.let {
            IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } ?: return@rememberLauncherForActivityResult
        if (AlarmSounds.isSystemTone(uri)) select(AlarmSound.DeviceTone(uri.toString())) else addAndSelect(uri, isPhoneTone = true)
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addAndSelect(uri)
    }

    fun launchSafely(launch: () -> Unit) {
        stopPreview()
        try {
            launch()
        } catch (e: ActivityNotFoundException) {
            CrashReporterProvider.instance?.recordNonFatal(e)
            Toast.makeText(context, R.string.alarm_sound_no_picker, Toast.LENGTH_LONG).show()
        }
    }

    AlertDialog(
        onDismissRequest = { stopPreview(); onDismiss() },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                title,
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
                if (showDefaultRow) {
                    item {
                        SoundRow(
                            label = stringResource(R.string.alarm_sound_default),
                            isSelected = selection == AlarmSound.Default,
                            isPreviewing = previewing == AlarmSound.Default,
                            onSelect = { select(AlarmSound.Default) },
                            onPreview = {
                                if (previewing == AlarmSound.Default) stopPreview()
                                else preview(AlarmSound.Default, Settings.System.DEFAULT_ALARM_ALERT_URI)
                            }
                        )
                    }
                }
                groups.forEach { group ->
                    item { GroupTitle(stringResource(group.titleRes)) }
                    items(group.options) { option ->
                        val sound = AlarmSounds.of(context, option)
                        SoundRow(
                            label = stringResource(option.nameResId),
                            isSelected = selection == sound,
                            isPreviewing = previewing == sound,
                            onSelect = { select(sound) },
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
                items(library, key = { it.fileName }) { added ->
                    val sound = AlarmSound.UserFile(added.fileName)
                    SoundRow(
                        label = added.title,
                        isSelected = selection == sound,
                        isPreviewing = previewing == sound,
                        onSelect = { select(sound) },
                        onPreview = {
                            if (previewing == sound) {
                                stopPreview()
                            } else {
                                val file = UserSoundLibrary.file(context, added.fileName)
                                if (file != null) preview(sound, Uri.fromFile(file))
                            }
                        },
                        onDelete = { stopPreview(); confirmDelete = added }
                    )
                }
                if (importing) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(16.dp))
                            Text(
                                stringResource(R.string.alarm_sound_adding),
                                fontFamily = MainFont,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item {
                    TextButton(enabled = !importing, onClick = {
                        launchSafely {
                            phonePicker.launch(
                                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                    // Every phone tone, not only alarm tones.
                                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                                    .putExtra(
                                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                        (selection as? AlarmSound.DeviceTone)?.uri?.let(Uri::parse)
                                    )
                            )
                        }
                    }) {
                        Text(stringResource(R.string.alarm_sound_pick_phone), fontFamily = MainFont)
                    }
                }
                item {
                    TextButton(enabled = !importing, onClick = {
                        // "application/ogg": some phones label .ogg files that way instead of audio/*.
                        launchSafely { filePicker.launch(arrayOf("audio/*", "application/ogg")) }
                    }) {
                        Text(stringResource(R.string.alarm_sound_pick_file), fontFamily = MainFont)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !importing, onClick = { stopPreview(); onConfirm(selection) }) {
                Text(stringResource(R.string.alarm_done), fontFamily = MainFont, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = { stopPreview(); onDismiss() }) {
                Text(stringResource(android.R.string.cancel), fontFamily = MainFont)
            }
        }
    )

    confirmDelete?.let { sound ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    stringResource(R.string.alarm_sound_delete_title, sound.title),
                    fontFamily = MainFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    stringResource(R.string.alarm_sound_delete_message),
                    fontFamily = MainFont,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; delete(sound) }) {
                    Text(stringResource(R.string.alarm_delete), fontFamily = MainFont, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text(stringResource(android.R.string.cancel), fontFamily = MainFont)
                }
            }
        )
    }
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
    onPreview: () -> Unit,
    onDelete: (() -> Unit)? = null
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
            maxLines = 2,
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
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.alarm_sound_delete_named, label),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
