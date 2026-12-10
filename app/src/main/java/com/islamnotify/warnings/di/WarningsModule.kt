package com.islamnotify.warnings.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import com.islamnotify.common.domain.PrayerScheduleListener
import com.islamnotify.warnings.data.DeliveryClockListener
import com.islamnotify.warnings.data.DeliveryDatabase
import com.islamnotify.warnings.data.RoomDeliveryLog
import com.islamnotify.warnings.data.StatusMonitorImpl
import com.islamnotify.warnings.domain.DeliveryLog
import com.islamnotify.warnings.domain.StatusMonitor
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

    @Provides
    @Singleton
    fun provideDeliveryDatabase(@ApplicationContext context: Context): DeliveryDatabase =
        Room.databaseBuilder(context, DeliveryDatabase::class.java, DeliveryDatabase.NAME).build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WarningsBindingsModule {
    @Binds
    @Singleton
    abstract fun bindStatusMonitor(impl: StatusMonitorImpl): StatusMonitor

    @Binds
    @Singleton
    abstract fun bindDeliveryLog(impl: RoomDeliveryLog): DeliveryLog

    @Binds
    @IntoSet
    abstract fun bindDeliveryClockListener(impl: DeliveryClockListener): PrayerScheduleListener
}
