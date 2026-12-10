package com.islamnotify.sounds.data

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.sounds.domain.AZAN_SOUNDS
import com.islamnotify.sounds.domain.IQAMA_SOUNDS
import com.islamnotify.sounds.domain.NOTIFY_SOUNDS
import com.islamnotify.sounds.domain.PrayerSoundTypes
import com.islamnotify.sounds.domain.SoundOption

/**
 * The azan / iqama / notify sound settings.
 *
 * They are stored like alarm sounds ([AlarmSound.encode]: an app recording by entry name, a phone
 * tone, or a file from [UserSoundLibrary]). Older versions stored "android.resource://<pkg>/<id>";
 * that is still read. Nothing saved means the type's first recording, as before.
 */
object PrayerSounds {

    fun options(type: PrayerSoundTypes): List<SoundOption> = when (type) {
        PrayerSoundTypes.AZAN -> AZAN_SOUNDS
        PrayerSoundTypes.IQAMA -> IQAMA_SOUNDS
        PrayerSoundTypes.OTHER -> NOTIFY_SOUNDS
    }

    fun defaultSound(context: Context, type: PrayerSoundTypes): AlarmSound =
        AlarmSound.AppRecording(context.resources.getResourceEntryName(options(type).first().rawResId))

    /** The saved choice; the type's default when nothing (valid) is saved. Never [AlarmSound.Default]. */
    fun decode(context: Context, stored: String?, type: PrayerSoundTypes): AlarmSound {
        if (stored.isNullOrBlank()) return defaultSound(context, type)
        if (stored.startsWith("android.resource://")) {
            return legacyRecording(context, stored) ?: defaultSound(context, type)
        }
        return when (val sound = AlarmSound.decode(stored)) {
            AlarmSound.Default -> defaultSound(context, type)
            // A recording this build doesn't have: show and play the default, not a wrong name.
            is AlarmSound.AppRecording ->
                if (rawUri(context, sound.entryName) != null) sound else defaultSound(context, type)
            else -> sound
        }
    }

    /**
     * What to play, in order: the saved choice, then the type's default recording, so a sound that
     * can't be played (deleted file, lost permission) never leaves the prayer silent.
     */
    fun playableUris(context: Context, stored: String?, type: PrayerSoundTypes): List<Uri> {
        val fallback = uriOf(context, defaultSound(context, type))
        return listOfNotNull(uriOf(context, decode(context, stored, type)), fallback).distinct()
    }

    /** A playable URI for [sound], or null when it no longer exists. Never for [AlarmSound.Default]. */
    fun uriOf(context: Context, sound: AlarmSound): Uri? = when (sound) {
        is AlarmSound.AppRecording -> rawUri(context, sound.entryName)
        is AlarmSound.DeviceTone -> sound.uri.toUri()
        is AlarmSound.UserFile -> UserSoundLibrary.file(context, sound.fileName)?.let(Uri::fromFile)
        AlarmSound.Default -> null
    }

    @Suppress("DiscouragedApi") // recordings are stored by entry name because ids change between builds
    fun rawUri(context: Context, entryName: String): Uri? {
        val id = context.resources.getIdentifier(entryName, "raw", context.packageName)
        return if (id == 0) null else "android.resource://${context.packageName}/$id".toUri()
    }

    /** "android.resource://<pkg>/<id>" (or ".../raw/<name>") as saved by older versions. */
    private fun legacyRecording(context: Context, stored: String): AlarmSound? {
        val uri = stored.toUri()
        val last = uri.lastPathSegment ?: return null
        val id = last.toIntOrNull()
        val entryName = if (id != null) {
            runCatching {
                if (context.resources.getResourceTypeName(id) == "raw") context.resources.getResourceEntryName(id) else null
            }.getOrNull()
        } else {
            last
        } ?: return null
        return if (rawUri(context, entryName) != null) AlarmSound.AppRecording(entryName) else null
    }
}
