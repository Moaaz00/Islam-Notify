package com.islamnotify.qibla.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.android.gms.location.FusedLocationProviderClient
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.qibla.data.location.AndroidQiblaAppLocationSource
import com.islamnotify.qibla.data.location.AndroidQiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaAppLocationSource
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaLocationStore
import com.islamnotify.qibla.data.network.AndroidQiblaConnectivityObserver
import com.islamnotify.qibla.data.network.QiblaConnectivityObserver
import com.islamnotify.qibla.data.sensor.HeadingSensorEngine
import com.islamnotify.qibla.presentation.HeadingSensorEngineSource
import com.islamnotify.qibla.presentation.QiblaSensorSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object QiblaModule {

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class QiblaLocationPrefs

    @Provides
    @Singleton
    @QiblaLocationPrefs
    fun provideQiblaLocationPreferences(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { context.dataStoreFile("qibla_location.preferences_pb") },
    )

    @Provides
    @Singleton
    fun provideQiblaLocationRepository(
        @QiblaLocationPrefs dataStore: DataStore<Preferences>,
    ): QiblaLocationRepository = QiblaLocationStore(dataStore)

    @Provides
    @Singleton
    fun provideQiblaLocationSearchRepository(
        @ApplicationContext context: Context,
    ): QiblaLocationSearchRepository = AndroidQiblaLocationSearchRepository(context)

    // Each Qibla ViewModel owns its display rotation and local magnetic model.
    @Provides
    fun provideHeadingSensorEngine(
        @ApplicationContext context: Context,
    ): HeadingSensorEngine = HeadingSensorEngine(context)

    @Provides
    fun provideQiblaSensorSource(
        engine: HeadingSensorEngine,
    ): QiblaSensorSource = HeadingSensorEngineSource(engine)

    @Provides
    @Singleton
    fun provideQiblaConnectivityObserver(
        @ApplicationContext context: Context,
    ): QiblaConnectivityObserver = AndroidQiblaConnectivityObserver(context)

    @Provides
    @Singleton
    fun provideQiblaAppLocationSource(
        @ApplicationContext context: Context,
        fusedClient: FusedLocationProviderClient,
        locationRepository: LocationRepository,
    ): QiblaAppLocationSource = AndroidQiblaAppLocationSource(
        context = context,
        fusedClient = fusedClient,
        locationRepository = locationRepository,
    )
}
