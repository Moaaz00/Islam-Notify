package com.islamnotify.alarm.di

import android.content.Context
import androidx.room.Room
import com.islamnotify.alarm.data.AlarmDao
import com.islamnotify.alarm.data.AlarmDatabase
import com.islamnotify.alarm.data.AlarmRepositoryImpl
import com.islamnotify.alarm.data.AlarmScheduleListener
import com.islamnotify.alarm.data.AndroidAlarmScheduler
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.presentation.AlarmsDeepLinkHandler
import com.islamnotify.common.domain.PrayerScheduleListener
import com.islamnotify.common.navigation.DeepLinkHandler
import dagger.Binds
import dagger.multibindings.IntoSet
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AlarmDataModule {

    // Room opens the file lazily on the first query, so injecting this is safe even before the
    // user unlocks the phone (the before-unlock path never queries it).
    @Provides
    @Singleton
    fun provideAlarmDatabase(@ApplicationContext context: Context): AlarmDatabase =
        Room.databaseBuilder(context, AlarmDatabase::class.java, AlarmDatabase.NAME).build()

    @Provides
    fun provideAlarmDao(database: AlarmDatabase): AlarmDao = database.alarmDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AlarmBindingsModule {
    @Binds
    @Singleton
    abstract fun bindAlarmRepository(impl: AlarmRepositoryImpl): AlarmRepository

    @Binds
    @Singleton
    abstract fun bindAlarmScheduler(impl: AndroidAlarmScheduler): AlarmScheduler

    /** Alarms listen to the shared prayer-schedule hook (boot, clock, prayer inputs). */
    @Binds
    @IntoSet
    abstract fun bindAlarmScheduleListener(impl: AlarmScheduleListener): PrayerScheduleListener

    /** Notification taps / the system's "next alarm" open the Alarms tab. */
    @Binds
    @IntoSet
    abstract fun bindAlarmsDeepLinkHandler(impl: AlarmsDeepLinkHandler): DeepLinkHandler
}
