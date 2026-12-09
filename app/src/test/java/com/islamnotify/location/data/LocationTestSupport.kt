package com.islamnotify.location.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.location.domain.model.LocationFailureCause
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

fun testDataStore(dir: File, scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(scope = scope) { File(dir, "location_test.preferences_pb") }

class FakeDeviceLocationSource : DeviceLocationSource {
    var cause: LocationFailureCause? = null
    var last: DeviceFix? = null
    var currentFix: DeviceFix? = null
    val currentCalls = AtomicInteger()

    override fun unavailableCause() = cause
    override suspend fun lastKnown() = last
    override suspend fun current(): DeviceFix? {
        currentCalls.incrementAndGet()
        return currentFix
    }
}

class FakePlaceInfoSource : PlaceInfoSource {
    var language = "en"
    var networkCountry: String? = null

    /** Answers by language; null = the lookup fails (no network). */
    var answer: ((lat: Double, lon: Double, languageTag: String) -> PlaceLookup)? = null

    /** When set, every lookup waits for it (to hold lookups open in concurrency tests). */
    var gate: CompletableDeferred<Unit>? = null

    val lookups: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override fun currentLanguageTag() = language
    override fun networkCountryCode() = networkCountry
    override suspend fun lookup(latitude: Double, longitude: Double, languageTag: String): PlaceLookup {
        lookups += languageTag
        gate?.await()
        return answer?.invoke(latitude, longitude, languageTag)
            ?: PlaceLookup.Unavailable(PlaceLookup.Reason.ERROR)
    }
}

class FakeCrashReporter : CrashReporter {
    val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val nonFatals: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())
    override fun recordNonFatal(t: Throwable, vararg keys: Pair<String, Any?>) {
        nonFatals += t
    }
    override fun log(message: String) {
        logs += message
    }
    override fun setKey(key: String, value: Any?) = Unit
}
