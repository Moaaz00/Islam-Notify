package com.islamnotify.location.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.islamnotify.location.data.AndroidPlaceInfoSource
import com.islamnotify.location.data.AndroidPlaceSearchSource
import com.islamnotify.location.data.DeviceLocationSource
import com.islamnotify.location.data.FusedDeviceLocationSource
import com.islamnotify.location.data.LocationDataStore
import com.islamnotify.location.data.PlaceInfoSource
import com.islamnotify.location.data.PlaceSearchSource
import com.islamnotify.location.data.LocationRepositoryImpl
import com.islamnotify.location.domain.LocationRepository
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
object LocationDataModules {

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class LocationPrefs

    @Provides
    @Singleton
    fun provideFusedLocationProviderClient(
        @ApplicationContext context: Context
    ): FusedLocationProviderClient {
        return LocationServices.getFusedLocationProviderClient(context)
    }


    @Provides
    @Singleton
    @LocationPrefs
    fun provideLocationPreferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            // A corrupted file would otherwise throw on every read: start over instead (the next
            // fix saves a location again).
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { context.dataStoreFile("location_cache.preferences_pb") }
        )

    @Provides
    @Singleton
    fun provideLocationDataStore(@LocationPrefs dataStore: DataStore<Preferences>): LocationDataStore {
        return LocationDataStore(dataStore)
    }

}

@Module
@InstallIn(SingletonComponent::class)
abstract class LocationGateWayModules {

    @Binds
    @Singleton
    abstract fun provideLocationClient(locationClient: LocationRepositoryImpl): LocationRepository

    @Binds
    @Singleton
    abstract fun bindDeviceLocationSource(source: FusedDeviceLocationSource): DeviceLocationSource

    @Binds
    @Singleton
    abstract fun bindPlaceInfoSource(source: AndroidPlaceInfoSource): PlaceInfoSource

    @Binds
    @Singleton
    abstract fun bindPlaceSearchSource(source: AndroidPlaceSearchSource): PlaceSearchSource

}