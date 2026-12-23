package com.islamnotify.qibla.di

import android.content.Context
import com.islamnotify.qibla.data.sensor.HeadingSensorEngine
import com.islamnotify.qibla.presentation.HeadingSensorEngineSource
import com.islamnotify.qibla.presentation.QiblaSensorSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object QiblaModule {

    @Provides
    @Singleton
    fun provideHeadingSensorEngine(
        @ApplicationContext context: Context,
    ): HeadingSensorEngine = HeadingSensorEngine(context)

    @Provides
    @Singleton
    fun provideQiblaSensorSource(
        engine: HeadingSensorEngine,
    ): QiblaSensorSource = HeadingSensorEngineSource(engine)
}
