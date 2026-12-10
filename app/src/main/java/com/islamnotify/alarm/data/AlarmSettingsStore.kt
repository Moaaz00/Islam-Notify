package com.islamnotify.alarm.data

import android.content.Context
import androidx.core.content.edit
import com.islamnotify.alarm.domain.AlarmSettings
import com.islamnotify.alarm.domain.AlarmSound
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The app-wide [AlarmSettings]. Kept in device-protected storage (like [LockedBootStore]): the
 * ringing service reads the snooze length even for a ring before the first unlock.
 */
@Singleton
class AlarmSettingsStore internal constructor(private val storage: Storage) {

    /** Where the settings live (device-protected prefs in the app, memory in tests). */
    interface Storage {
        fun read(): String?
        fun write(value: String)
    }

    @Inject
    constructor(@ApplicationContext context: Context) : this(DeviceProtectedStorage(context))

    private val lock = Any()
    private val _settings = MutableStateFlow(decode(storage.read()))
    val settings: StateFlow<AlarmSettings> = _settings.asStateFlow()

    fun current(): AlarmSettings = _settings.value

    /** Takes effect at once; the file is written in the background (main thread is fine). */
    fun update(transform: (AlarmSettings) -> AlarmSettings) = synchronized(lock) {
        val next = transform(_settings.value).sanitized()
        storage.write(encode(next))
        _settings.value = next
    }

    @Serializable
    private data class Stored(
        val prayerSound: String? = null,
        val fixedSound: String? = null,
        val maxSnoozes: Int? = null,
        val snoozeMinutes: Int? = null
    )

    private class DeviceProtectedStorage(context: Context) : Storage {
        private val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

        override fun read(): String? = prefs.getString(KEY_SETTINGS, null)
        override fun write(value: String) = prefs.edit { putString(KEY_SETTINGS, value) }
    }

    internal companion object {
        private const val PREFS_FILE = "alarm_settings"
        private const val KEY_SETTINGS = "settings"
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(settings: AlarmSettings): String = json.encodeToString(
            Stored.serializer(),
            Stored(
                prayerSound = settings.prayerSound.encode(),
                fixedSound = settings.fixedSound.encode(),
                maxSnoozes = settings.maxSnoozes,
                snoozeMinutes = settings.snoozeMinutes
            )
        )

        /** Missing or unreadable values fall back to the defaults (nothing saved yet = defaults). */
        fun decode(value: String?): AlarmSettings {
            if (value == null) return AlarmSettings()
            val stored = runCatching { json.decodeFromString(Stored.serializer(), value) }
                .getOrElse { return AlarmSettings() }
            val defaults = AlarmSettings()
            return AlarmSettings(
                prayerSound = stored.prayerSound?.let(AlarmSound::decode) ?: defaults.prayerSound,
                fixedSound = stored.fixedSound?.let(AlarmSound::decode) ?: defaults.fixedSound,
                maxSnoozes = stored.maxSnoozes ?: defaults.maxSnoozes,
                snoozeMinutes = stored.snoozeMinutes ?: defaults.snoozeMinutes
            ).sanitized()
        }
    }
}
