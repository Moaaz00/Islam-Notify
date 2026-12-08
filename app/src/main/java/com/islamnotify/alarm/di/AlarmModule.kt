package com.islamnotify.alarm.di

import android.content.Context
import androidx.room.Room
import com.islamnotify.alarm.data.AlarmDao
import com.islamnotify.alarm.data.AlarmDatabase
import com.islamnotify.alarm.data.AlarmRepositoryImpl
import com.islamnotify.alarm.domain.AlarmRepository
import dagger.Binds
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
}
