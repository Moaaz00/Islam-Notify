package com.islamnotify.intro.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object IntroModule {

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class IntroPrefs

    /**
     * The old intro's "asked" flags (LOCATION_REQUESTED, NOTIFICATION_REQUESTED). Nothing writes
     * them any more: PermissionHistoryStore reads them to treat those users' answers as unknown.
     */
    @Provides
    @Singleton
    @IntroPrefs
    fun provideIntroPreferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            context.dataStoreFile("intro_cache.preferences_pb")
        }
}

