package com.islamnotify.warnings.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.islamnotify.warnings.data.StatusMonitorImpl
import com.islamnotify.warnings.domain.StatusMonitor
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WarningsModule {

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class StatusPrefs

    @Provides
    @Singleton
    @StatusPrefs
    fun provideStatusPreferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            // A corrupted file only loses which cards were closed: start over instead of failing.
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { context.dataStoreFile("warnings_status.preferences_pb") }
        )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WarningsBindingsModule {
    @Binds
    @Singleton
    abstract fun bindStatusMonitor(impl: StatusMonitorImpl): StatusMonitor
}
