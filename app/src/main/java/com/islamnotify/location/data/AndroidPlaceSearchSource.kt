package com.islamnotify.location.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * [PlaceSearchSource] backed by the platform [Geocoder] (needs the network on most phones).
 *
 * Nothing here is sent to Crashlytics or written to the log beyond exception class names: the
 * query and the geocoder's errors can name where the user lives.
 */
@Singleton
class AndroidPlaceSearchSource @Inject constructor(
    @param:ApplicationContext private val context: Context
) : PlaceSearchSource {

    /**
     * Runs the blocking pre-Android-13 geocoder calls one at a time, so a hung call can't hold the
     * caller and fast typing can't pile up threads. Calls wait their turn within their timeout.
     */
    private val blockingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    override fun isSupported(): Boolean = Geocoder.isPresent()

    override suspend fun search(query: String, languageTag: String): CitySearchResult {
        if (!Geocoder.isPresent()) return CitySearchResult.NotSupported
        if (networkState() == NetworkState.NONE) return CitySearchResult.Offline

        val addresses = try {
            val geocoder = Geocoder(context, Locale.forLanguageTag(languageTag))
            val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                searchAsync(geocoder, query)
            } else {
                searchBlocking(geocoder, query)
            }
            found?.map { it.toFields() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "search failed: ${e.javaClass.simpleName}")
            null
        } ?: return failure()

        val cities = CitySearchPolicy.toCities(addresses, languageTag)
        return if (cities.isEmpty()) CitySearchResult.NoResults else CitySearchResult.Found(cities)
    }

    /** The addresses found, or null on an error or a timeout. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun searchAsync(geocoder: Geocoder, query: String): List<Address>? =
        withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            suspendCancellableCoroutine<List<Address>?> { continuation ->
                // Exactly one of the callbacks is expected, but never resume twice.
                val answered = AtomicBoolean(false)
                geocoder.getFromLocationName(query, CitySearchPolicy.MAX_RESULTS, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (answered.compareAndSet(false, true)) continuation.resume(addresses)
                    }

                    // Without this override an error (e.g. no network) is silently dropped and the
                    // caller waits for the full timeout.
                    override fun onError(errorMessage: String?) {
                        if (answered.compareAndSet(false, true)) {
                            Log.w(TAG, "geocoder error")
                            continuation.resume(null)
                        }
                    }
                })
            }
        }

    /** The addresses found, or null on an error or a timeout. */
    private suspend fun searchBlocking(geocoder: Geocoder, query: String): List<Address>? {
        // Cleared when the caller stops waiting (timeout, or a newer query cancelled it), so a
        // call still queued behind a slow one is skipped instead of run for nobody.
        val wanted = AtomicBoolean(true)
        val result: Result<List<Address>> = try {
            awaitBlockingCall(blockingScope, SEARCH_TIMEOUT_MS) {
                if (!wanted.get()) {
                    emptyList<Address>()
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocationName(query, CitySearchPolicy.MAX_RESULTS).orEmpty()
                }
            }
        } finally {
            wanted.set(false)
        } ?: return null

        return result.getOrElse {
            // IOException ("grpc failed", "Service not Available") when offline or flaky.
            Log.w(TAG, "geocoder error: ${it.javaClass.simpleName}")
            null
        }
    }

    /**
     * A failed search is shown as offline only when the connection is gone. A network Android
     * hasn't validated still counts as online: some networks never get validated (filtered or
     * corporate ones) although the internet works, and there a retry may succeed.
     */
    private fun failure(): CitySearchResult = when (networkState()) {
        NetworkState.NONE -> CitySearchResult.Offline
        NetworkState.NOT_VALIDATED, NetworkState.VALIDATED, NetworkState.UNKNOWN -> CitySearchResult.Failed
    }

    private fun networkState(): NetworkState = try {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity == null) {
            NetworkState.UNKNOWN
        } else {
            val capabilities = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
            when {
                capabilities == null ||
                    !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkState.NONE
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> NetworkState.VALIDATED
                else -> NetworkState.NOT_VALIDATED
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "network state unavailable: ${e.javaClass.simpleName}")
        NetworkState.UNKNOWN
    }

    private fun Address.toFields() = AddressFields(
        locality = locality,
        adminArea = adminArea,
        countryCode = countryCode,
        countryName = countryName,
        // getLatitude()/getLongitude() throw when the address has no position.
        latitude = if (hasLatitude()) latitude else null,
        longitude = if (hasLongitude()) longitude else null
    )

    private enum class NetworkState { NONE, NOT_VALIDATED, VALIDATED, UNKNOWN }

    private companion object {
        const val TAG = "PlaceSearchSource"
        const val SEARCH_TIMEOUT_MS = 6_000L
    }
}
