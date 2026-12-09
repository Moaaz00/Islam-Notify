package com.islamnotify.sounds.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Sounds the user added (any audio file, or a phone tone), shared by every sound picker: alarms,
 * azan, iqama and notify.
 *
 * Each sound is *copied* into the app's own storage when it is picked, so it keeps playing when
 * the original is moved or deleted, needs no storage permission, and doesn't depend on a URI
 * grant that Android may drop later. The copies live in device-protected storage, so an alarm
 * can still play them before the first unlock after a restart.
 *
 * Settings and alarms store only the file name (AlarmSound.UserFile); a missing file simply
 * makes the players fall back to the default sound.
 */
object UserSoundLibrary {

    data class UserSound(val fileName: String, val title: String)

    private const val DIR = "user_sounds"
    private const val TEMP_PREFIX = ".import-"
    private const val MAX_TITLE_CHARS = 80

    private fun dir(context: Context): File =
        File(context.createDeviceProtectedStorageContext().filesDir, DIR)

    /** The sound's file, or null when it doesn't exist (deleted, or not restored from a backup). */
    fun file(context: Context, fileName: String): File? {
        if (!isSafeName(fileName)) return null
        return File(dir(context), fileName).takeIf { it.isFile }
    }

    /** "1abc2_Surah Al-Mulk.mp3" -> "Surah Al-Mulk". Pure string work, safe on the main thread. */
    fun title(fileName: String): String {
        val name = fileName.substringAfter('_', fileName)
        val dot = name.lastIndexOf('.')
        return (if (dot > 0) name.substring(0, dot) else name).ifBlank { fileName }
    }

    /** Newest first. Call off the main thread. */
    fun list(context: Context): List<UserSound> {
        val files = dir(context).listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && !it.name.startsWith(TEMP_PREFIX) }
            .sortedByDescending { it.lastModified() }
            .map { UserSound(it.name, title(it.name)) }
    }

    /**
     * Copies [uri] into the library. Picking the same file again returns the existing copy.
     * [isPhoneTone]: named after the tone's title ("Copycat") rather than its file name
     * ("sound_picker_track_57.ogg"); files keep the name the user sees in the file picker.
     * @throws IOException (or SecurityException) when the source can't be read or saved.
     */
    suspend fun import(context: Context, uri: Uri, isPhoneTone: Boolean = false): UserSound = withContext(Dispatchers.IO) {
        val folder = dir(context)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
        val displayName = sanitize(
            nameFor(
                title = if (isPhoneTone) column(context, uri, MediaStore.MediaColumns.TITLE) else null,
                displayName = column(context, uri, OpenableColumns.DISPLAY_NAME),
                fallback = uri.lastPathSegment.orEmpty()
            )
        )
        val temp = File(folder, TEMP_PREFIX + System.nanoTime())
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("no stream for $uri")
            input.use { source ->
                temp.outputStream().use { target ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive() // picker closed: stop and clean up
                        val read = source.read(buffer)
                        if (read < 0) break
                        target.write(buffer, 0, read)
                    }
                }
            }
            if (temp.length() == 0L) throw IOException("empty file: $uri")

            folder.listFiles()
                ?.firstOrNull {
                    it.isFile && !it.name.startsWith(TEMP_PREFIX) &&
                        it.name.substringAfter('_', it.name) == displayName && sameContent(it, temp)
                }
                ?.let { existing ->
                    existing.setLastModified(System.currentTimeMillis()) // move it to the top
                    return@withContext UserSound(existing.name, title(existing.name))
                }

            var stamp = System.currentTimeMillis()
            while (File(folder, "${stamp.toString(36)}_$displayName").exists()) stamp++
            val target = File(folder, "${stamp.toString(36)}_$displayName")
            if (!temp.renameTo(target)) throw IOException("cannot save $target")
            UserSound(target.name, title(target.name))
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun sameContent(a: File, b: File): Boolean {
        if (a.length() != b.length()) return false
        a.inputStream().buffered().use { x ->
            b.inputStream().buffered().use { y ->
                while (true) {
                    val c = x.read()
                    if (c != y.read()) return false
                    if (c < 0) return true
                }
            }
        }
    }

    /** Call off the main thread. */
    fun delete(context: Context, fileName: String): Boolean =
        file(context, fileName)?.delete() == true

    /**
     * The library file name (before [sanitize]): the [title] when there is one, keeping the
     * extension of [displayName]; otherwise [displayName]; otherwise [fallback].
     */
    internal fun nameFor(title: String?, displayName: String?, fallback: String): String {
        val name = displayName?.takeIf { it.isNotBlank() } ?: fallback
        val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0) name.substring(dot) else ""
        return if (ext.isEmpty() || cleanTitle.endsWith(ext, ignoreCase = true)) cleanTitle else cleanTitle + ext
    }

    /** One text column of [uri], or null (unknown column, no row, no access). */
    private fun column(context: Context, uri: Uri, name: String): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(name), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** Keeps the name readable (Arabic included) but safe as a single file name. */
    private fun sanitize(name: String): String {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot + 1).filter { it.isLetterOrDigit() }.take(5) else ""
        val cleanBase = base
            .map { if (it == '/' || it == '\\' || it == ':' || it.isISOControl()) '_' else it }
            .joinToString("")
            .trim()
            .trimStart('.')
            .let { if (it.length > MAX_TITLE_CHARS) it.take(MAX_TITLE_CHARS).trimEnd(Char::isHighSurrogate) else it }
            .ifBlank { "sound" }
        return if (ext.isEmpty()) cleanBase else "$cleanBase.$ext"
    }

    /** A stored name is used only if it is a plain file name inside the library folder. */
    private fun isSafeName(fileName: String): Boolean =
        fileName.isNotBlank() && fileName != "." && fileName != ".." &&
            !fileName.contains('/') && !fileName.contains('\\') && !fileName.startsWith(TEMP_PREFIX)
}
