package com.islamnotify.intro.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.PermissionHistory
import com.islamnotify.intro.di.IntroModule
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers whether the user refused location access or notifications, to tell a block from a
 * dismissal (see PermissionAskRules).
 *
 * Kept out of Auto Backup (in noBackupFilesDir): Android doesn't restore permissions, so a
 * restored "refused" would show a new phone as blocked before it was ever asked.
 */
@Singleton
class PermissionHistoryStore @Inject constructor(
    @ApplicationContext context: Context,
    @param:IntroModule.IntroPrefs private val introPrefs: DataStore<Preferences>,
    private val crashReporter: CrashReporter
) {

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { File(context.noBackupFilesDir, "permission_history.preferences_pb") }
    )

    suspend fun location(): PermissionHistory = history(LOCATION_REFUSED, LEGACY_LOCATION_REQUESTED)

    suspend fun notifications(): PermissionHistory = history(NOTIFICATIONS_REFUSED, LEGACY_NOTIFICATION_REQUESTED)

    /** Saves [history]; nothing to save while it is still unknown. */
    suspend fun saveLocation(history: PermissionHistory) = save(LOCATION_REFUSED, history)

    /** Saves [history]; nothing to save while it is still unknown. */
    suspend fun saveNotifications(history: PermissionHistory) = save(NOTIFICATIONS_REFUSED, history)

    private suspend fun history(refusedKey: Preferences.Key<Boolean>, legacyKey: Preferences.Key<Boolean>): PermissionHistory {
        val refused = read(dataStore)[refusedKey]
        return when {
            refused == true -> PermissionHistory.REFUSED
            refused == false -> PermissionHistory.NEVER_REFUSED
            // Asked by an older version, which only kept "asked", not the answer.
            read(introPrefs)[legacyKey] == true -> PermissionHistory.UNKNOWN
            else -> PermissionHistory.NEVER_REFUSED
        }
    }

    private suspend fun save(refusedKey: Preferences.Key<Boolean>, history: PermissionHistory) {
        if (history == PermissionHistory.UNKNOWN) return
        try {
            dataStore.edit { it[refusedKey] = history == PermissionHistory.REFUSED }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Only costs a later "blocked" being taken for a dismissal once.
            crashReporter.recordNonFatal(e)
        }
    }

    private suspend fun read(store: DataStore<Preferences>): Preferences = store.data
        .catch { e ->
            if (e !is IOException) throw e
            crashReporter.recordNonFatal(e)
            emit(emptyPreferences())
        }
        .first()

    private companion object {
        val LOCATION_REFUSED = booleanPreferencesKey("location_permission_refused")
        val NOTIFICATIONS_REFUSED = booleanPreferencesKey("notification_permission_refused")

        /** Written by the old intro when it asked for location, in [IntroModule.IntroPrefs]. */
        val LEGACY_LOCATION_REQUESTED = booleanPreferencesKey("LOCATION_REQUESTED")

        /** Written by the old intro when it asked for notifications, in [IntroModule.IntroPrefs]. */
        val LEGACY_NOTIFICATION_REQUESTED = booleanPreferencesKey("NOTIFICATION_REQUESTED")
    }
}
