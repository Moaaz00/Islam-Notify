package com.islamnotify.common.di

import com.islamnotify.common.domain.PrayerScheduleListener
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/** Declares the listener set so it's valid even when no feature contributes a listener. */
@Module
@InstallIn(SingletonComponent::class)
abstract class PrayerScheduleModule {
    @Multibinds
    abstract fun prayerScheduleListeners(): Set<PrayerScheduleListener>
}
