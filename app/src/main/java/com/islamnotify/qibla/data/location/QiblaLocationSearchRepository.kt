package com.islamnotify.qibla.data.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.islamnotify.qibla.domain.model.GeoPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pure-Kotlin search result displayed in Pan/Pin mode.
 */
data class QiblaSearchResult(
    val name: String,
    val region: String?,
    val point: GeoPoint,
    val isOfflineFallback: Boolean,
)

/**
 * Search-on-submit repository contract used by Pan/Pin mode.
 *
 * Implementations must **only** be invoked on explicit user submit (never per keystroke).
 */
interface QiblaLocationSearchRepository {
    suspend fun search(query: String): List<QiblaSearchResult>
}

/**
 * Production search-on-submit implementation backed by Android [Geocoder] with automatic fallback
 * to the bundled offline city list (`assets/qibla_cities.json`).
 *
 * Privacy: query strings and geocoder error messages are never logged or sent to Crashlytics.
 */
@Singleton
class AndroidQiblaLocationSearchRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : QiblaLocationSearchRepository {

    @Volatile
    private var cachedCities: List<OfflineCity>? = null

    override suspend fun search(query: String): List<QiblaSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val locale = Locale.getDefault()
        val preferArabic = locale.language.equals("ar", ignoreCase = true)

        val geocoderResults = if (Geocoder.isPresent() && hasInternetConnection()) {
            queryGeocoder(trimmed, locale)
        } else {
            emptyList()
        }

        if (geocoderResults.isNotEmpty()) {
            return geocoderResults
        }

        // Clean fallback when Geocoder is absent, offline, times out, fails, or returns empty.
        val cities = loadOfflineCities()
        return OfflineCityMatcher.match(
            cities = cities,
            query = trimmed,
            limit = MAX_RESULTS,
            preferArabic = preferArabic,
        )
    }

    private suspend fun queryGeocoder(query: String, locale: Locale): List<QiblaSearchResult> {
        val addresses = try {
            val geocoder = Geocoder(context, locale)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                searchAsync(geocoder, query)
            } else {
                searchBlocking(geocoder, query)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "geocoder search failed: ${e.javaClass.simpleName}")
            null
        }

        return addresses.orEmpty()
            .mapNotNull(::toSearchResult)
            .take(MAX_RESULTS)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun searchAsync(geocoder: Geocoder, query: String): List<Address>? =
        withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val answered = AtomicBoolean(false)
                geocoder.getFromLocationName(
                    query,
                    MAX_RESULTS,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (answered.compareAndSet(false, true)) {
                                continuation.resume(addresses)
                            }
                        }

                        override fun onError(errorMessage: String?) {
                            if (answered.compareAndSet(false, true)) {
                                Log.w(TAG, "geocoder returned error")
                                continuation.resume(null)
                            }
                        }
                    },
                )
            }
        }

    private suspend fun searchBlocking(geocoder: Geocoder, query: String): List<Address>? =
        withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocationName(query, MAX_RESULTS).orEmpty()
                } catch (_: IOException) {
                    Log.w(TAG, "geocoder IOException")
                    null
                } catch (_: IllegalArgumentException) {
                    Log.w(TAG, "geocoder IllegalArgumentException")
                    null
                }
            }
        }

    private fun toSearchResult(address: Address): QiblaSearchResult? {
        if (!address.hasLatitude() || !address.hasLongitude()) return null
        val point = GeoPoint(address.latitude, address.longitude)
        if (!point.isValid()) return null

        val primaryName = listOfNotNull(
            address.featureName?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() || ch == '-' || ch == ' ' } },
            address.subLocality?.takeIf { it.isNotBlank() },
            address.locality?.takeIf { it.isNotBlank() },
            address.subAdminArea?.takeIf { it.isNotBlank() },
            address.adminArea?.takeIf { it.isNotBlank() },
            address.countryName?.takeIf { it.isNotBlank() },
            address.getAddressLine(0)?.takeIf { it.isNotBlank() },
        ).firstOrNull()?.trim() ?: return null

        val region = listOfNotNull(
            address.locality?.takeIf { it.isNotBlank() },
            address.adminArea?.takeIf { it.isNotBlank() },
            address.countryName?.takeIf { it.isNotBlank() },
        )
            .map { it.trim() }
            .distinct()
            .filterNot { it.equals(primaryName, ignoreCase = true) }
            .joinToString(", ")
            .takeIf { it.isNotBlank() }

        return QiblaSearchResult(
            name = primaryName,
            region = region,
            point = point,
            isOfflineFallback = false,
        )
    }

    private suspend fun loadOfflineCities(): List<OfflineCity> {
        cachedCities?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedCities ?: try {
                context.assets.open(OFFLINE_CITIES_ASSET).bufferedReader().use { reader ->
                    OfflineCityMatcher.parseCitiesJson(reader.readText())
                }
            } catch (e: IOException) {
                Log.w(TAG, "failed reading offline cities asset: ${e.javaClass.simpleName}")
                emptyList()
            }.also { loaded ->
                cachedCities = loaded
            }
        }
    }

    private fun hasInternetConnection(): Boolean = try {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.activeNetwork?.let(connectivity::getNetworkCapabilities)
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val TAG = "QiblaSearchRepo"
        const val MAX_RESULTS = 5
        const val SEARCH_TIMEOUT_MS = 6_000L
        const val OFFLINE_CITIES_ASSET = "qibla_cities.json"
    }
}
