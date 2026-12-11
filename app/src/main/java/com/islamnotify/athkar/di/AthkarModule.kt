package com.islamnotify.athkar.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.islamnotify.athkar.data.AthkarDatabase
import com.islamnotify.athkar.data.AthkarMigration1To2
import com.islamnotify.athkar.data.AthkarPrayerTimes
import com.islamnotify.athkar.data.AthkarRepositoryImpl
import com.islamnotify.athkar.data.AthkarScheduleListener
import com.islamnotify.athkar.domain.AthkarRepository
import com.islamnotify.athkar.domain.AthkarSessionSource
import com.islamnotify.athkar.presentation.AthkarDeepLinkHandler
import com.islamnotify.common.domain.PrayerScheduleListener
import com.islamnotify.common.navigation.DeepLinkHandler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AthkarModule {

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class AthkarPrefs

    @Provides
    @Singleton
    @AthkarPrefs
    fun provideAthkarPrefs(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("athkar_prefs") }

    // Room opens the file lazily on the first query.
    @Provides
    @Singleton
    fun provideAthkarDatabase(@ApplicationContext context: Context): AthkarDatabase =
        Room.databaseBuilder(context, AthkarDatabase::class.java, AthkarDatabase.NAME)
            .addMigrations(AthkarMigration1To2)
            .build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AthkarBindingsModule {
    @Binds
    @Singleton
    abstract fun bindAthkarRepository(impl: AthkarRepositoryImpl): AthkarRepository

    @Binds
    @Singleton
    abstract fun bindAthkarSessionSource(impl: AthkarPrayerTimes): AthkarSessionSource

    /** Reminders follow the shared prayer-schedule hook (boot, clock, prayer inputs). */
    @Binds
    @IntoSet
    abstract fun bindAthkarScheduleListener(impl: AthkarScheduleListener): PrayerScheduleListener

    /** A reminder tap opens its list. */
    @Binds
    @IntoSet
    abstract fun bindAthkarDeepLinkHandler(impl: AthkarDeepLinkHandler): DeepLinkHandler
}
