package com.islamnotify.athkar.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.islamnotify.athkar.di.AthkarModule
import com.islamnotify.athkar.domain.model.AthkarSettings
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderMode
import com.islamnotify.athkar.domain.model.ReminderSetting
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The athkar feature's own preferences file ("athkar_prefs"). */
@Singleton
class AthkarDataStore @Inject constructor(
    @param:AthkarModule.AthkarPrefs private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val VIBRATE = booleanPreferencesKey("vibrate")
        val SHOW_TRANSLATION = booleanPreferencesKey("show_translation")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        val HINT_SEEN = booleanPreferencesKey("hint_seen")
        fun enabled(kind: ReminderKind) = booleanPreferencesKey("${kind.name.lowercase()}_enabled")
        fun mode(kind: ReminderKind) = stringPreferencesKey("${kind.name.lowercase()}_mode")
        fun offset(kind: ReminderKind) = intPreferencesKey("${kind.name.lowercase()}_offset")
        fun fixed(kind: ReminderKind) = intPreferencesKey("${kind.name.lowercase()}_fixed")
    }

    val settings: Flow<AthkarSettings> = dataStore.data.map { prefs ->
        AthkarSettings(
            vibrate = prefs[Keys.VIBRATE] ?: true,
            showTranslation = prefs[Keys.SHOW_TRANSLATION] ?: true,
            textScale = (prefs[Keys.TEXT_SCALE] ?: 1f)
                .coerceIn(AthkarSettings.MIN_TEXT_SCALE, AthkarSettings.MAX_TEXT_SCALE),
            hintSeen = prefs[Keys.HINT_SEEN] ?: false,
            morning = prefs.reminder(ReminderKind.MORNING),
            evening = prefs.reminder(ReminderKind.EVENING)
        )
    }.distinctUntilChanged()

    private fun Preferences.reminder(kind: ReminderKind): ReminderSetting {
        val default = ReminderSetting.default(kind)
        return ReminderSetting(
            enabled = this[Keys.enabled(kind)] ?: default.enabled,
            mode = this[Keys.mode(kind)]?.let { name -> ReminderMode.entries.firstOrNull { it.name == name } }
                ?: default.mode,
            offsetMinutes = (this[Keys.offset(kind)] ?: default.offsetMinutes).coerceIn(0, ReminderSetting.MAX_OFFSET),
            fixedMinuteOfDay = (this[Keys.fixed(kind)] ?: default.fixedMinuteOfDay).coerceIn(0, 24 * 60 - 1)
        )
    }

    suspend fun setVibrate(enabled: Boolean) = dataStore.edit { it[Keys.VIBRATE] = enabled }.let { }

    suspend fun setShowTranslation(show: Boolean) = dataStore.edit { it[Keys.SHOW_TRANSLATION] = show }.let { }

    suspend fun setTextScale(scale: Float) = dataStore.edit {
        it[Keys.TEXT_SCALE] = scale.coerceIn(AthkarSettings.MIN_TEXT_SCALE, AthkarSettings.MAX_TEXT_SCALE)
    }.let { }

    suspend fun setHintSeen() = dataStore.edit { it[Keys.HINT_SEEN] = true }.let { }

    suspend fun setReminder(kind: ReminderKind, setting: ReminderSetting) = dataStore.edit { prefs ->
        prefs[Keys.enabled(kind)] = setting.enabled
        prefs[Keys.mode(kind)] = setting.mode.name
        prefs[Keys.offset(kind)] = setting.offsetMinutes.coerceIn(0, ReminderSetting.MAX_OFFSET)
        prefs[Keys.fixed(kind)] = setting.fixedMinuteOfDay.coerceIn(0, 24 * 60 - 1)
    }.let { }
}
