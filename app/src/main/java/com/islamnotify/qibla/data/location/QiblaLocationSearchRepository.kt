package com.islamnotify.qibla.data.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.os.ConfigurationCompat
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    /**
     * Proximity-biased search-on-submit overload. Defaults to [search] for test doubles and
     * implementations that do not apply viewport biasing.
     */
    suspend fun search(query: String, biasPoint: GeoPoint?): List<QiblaSearchResult> = search(query)

    /**
     * Resolves a human-readable city/locality name for [point] (online Geocoder with offline
     * nearest-city fallback). Returns `null` if unavailable or outside known offline city radius.
     */
    suspend fun reverseGeocode(point: GeoPoint): String? = null
}

/** Pure-Kotlin snapshot of [Address] fields for unit-testable sanitization and formatting. */
internal data class GeocoderAddressFields(
    val latitude: Double,
    val longitude: Double,
    val featureName: String? = null,
    val thoroughfare: String? = null,
    val subLocality: String? = null,
    val locality: String? = null,
    val subAdminArea: String? = null,
    val adminArea: String? = null,
    val countryName: String? = null,
    val postalCode: String? = null,
    val addressLine0: String? = null,
)

/** Clamped geographic viewport box passed to Android [Geocoder] for nearby bias queries. */
internal data class SearchBoundingBox(
    val lowerLeftLat: Double,
    val lowerLeftLon: Double,
    val upperRightLat: Double,
    val upperRightLon: Double,
)

/**
 * Pure-Kotlin sanitization, formatting, proximity-box calculation, and deduplicating ranker for
 * Android [Geocoder] responses.
 */
internal object GeocoderAddressFormatter {
    private const val NEARBY_PRIORITY_RADIUS_KM = 150.0
    private const val DEDUPE_COORDINATE_KM = 0.15
    private const val DEDUPE_SAME_LABEL_KM = 2.0
    private const val DEFAULT_BOX_DELTA_DEG = 0.8

    // Open Location Code (Google Plus Code) token: e.g. "C4W2+7RQ", "4MX2+JJV", "2G98+X2", "8G2Q4MX2+JJV"
    private val plusCodeTokenRegex = Regex(
        pattern = "^(?:[23456789CFGHJMPQRVWX0]{2,7}\\+[23456789CFGHJMPQRVWX]{2,4}|[23456789CFGHJMPQRVWX0]{8}\\+[23456789CFGHJMPQRVWX]{0,4})$",
        option = RegexOption.IGNORE_CASE,
    )
    private val leadingPlusCodeRegex = Regex(
        pattern = "^(?:[23456789CFGHJMPQRVWX0]{2,7}\\+[23456789CFGHJMPQRVWX]{2,4}|[23456789CFGHJMPQRVWX0]{8}\\+[23456789CFGHJMPQRVWX]{0,4})(?:[\\s,،\\-]+|$)",
        option = RegexOption.IGNORE_CASE,
    )
    private val trailingPostalCodeRegex = Regex("\\s+[0-9\\u0660-\\u0669\\u06F0-\\u06F9]{4,10}(?:-[0-9\\u0660-\\u0669\\u06F0-\\u06F9]{3,5})?$")
    private val addressSegmentSplitRegex = Regex("[,،]+")
    private val unnamedRoadValues = setOf(
        "unnamed road",
        "طريق بدون اسم",
        "شارع بدون اسم",
    )

    internal fun isPlusCodeToken(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || !trimmed.contains('+')) return false
        return plusCodeTokenRegex.matches(trimmed)
    }

    internal fun cleanField(raw: String?, postalCode: String? = null): String? {
        var cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null

        // Strip leading Plus Code tokens (e.g. "C4W2+7RQ الدمام" -> "الدمام").
        cleaned = cleaned.replace(leadingPlusCodeRegex, "").trim()
        if (cleaned.isEmpty()) return null

        // Strip trailing exact postal code or standalone numeric postal suffix.
        val trimmedPostal = postalCode?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedPostal != null) {
            if (cleaned.equals(trimmedPostal, ignoreCase = true)) return null
            if (cleaned.endsWith(" $trimmedPostal", ignoreCase = true)) {
                cleaned = cleaned.dropLast(trimmedPostal.length).trim()
            }
        }
        cleaned = cleaned.replace(trailingPostalCodeRegex, "").trim()

        if (cleaned.isEmpty() || isNonDescriptive(cleaned)) return null
        return cleaned
    }

    private fun isNonDescriptive(value: String): Boolean {
        if (isPlusCodeToken(value)) return true
        val normalizedLower = value.lowercase(Locale.ROOT)
        if (normalizedLower in unnamedRoadValues) return true
        if (value.all { ch -> ch.isDigit() || ch == '-' || ch == '/' || ch == '#' || ch == '.' || ch == ',' || ch.isWhitespace() }) {
            return true
        }
        return false
    }

    internal fun extractCityName(fields: GeocoderAddressFields): String? =
        listOfNotNull(
            cleanField(fields.locality, fields.postalCode),
            cleanField(fields.subAdminArea, fields.postalCode),
            cleanField(fields.adminArea, fields.postalCode),
            cleanField(fields.countryName, fields.postalCode),
        ).firstOrNull()

    internal fun formatSearchResult(
        fields: GeocoderAddressFields,
        preferArabic: Boolean,
    ): QiblaSearchResult? {
        val point = GeoPoint(fields.latitude, fields.longitude)
        if (!point.isValid()) return null

        val postal = fields.postalCode
        val feature = cleanField(fields.featureName, postal)
        val street = cleanField(fields.thoroughfare, postal)
        val subLocality = cleanField(fields.subLocality, postal)
        val locality = cleanField(fields.locality, postal)
        val subAdmin = cleanField(fields.subAdminArea, postal)
        val admin = cleanField(fields.adminArea, postal)
        val country = cleanField(fields.countryName, postal)

        val broadAdminNorms = listOfNotNull(locality, subAdmin, admin, country)
            .mapTo(mutableSetOf()) { OfflineCityMatcher.normalize(it) }

        val cleanedLineSegments = fields.addressLine0
            ?.split(addressSegmentSplitRegex)
            .orEmpty()
            .mapNotNull { cleanField(it, postal) }

        val specificLineSegment = cleanedLineSegments.firstOrNull { segment ->
            OfflineCityMatcher.normalize(segment) !in broadAdminNorms
        }

        val primaryName = listOfNotNull(
            feature,
            street,
            subLocality,
            specificLineSegment,
            locality,
            subAdmin,
            admin,
            country,
            cleanedLineSegments.firstOrNull(),
        ).firstOrNull() ?: return null

        val normPrimary = OfflineCityMatcher.normalize(primaryName)
        val useArabicSeparator = preferArabic || containsArabic(primaryName) ||
            listOfNotNull(locality, admin, country).any(::containsArabic)
        val separator = if (useArabicSeparator) "، " else ", "

        val seenNorms = mutableSetOf(normPrimary)
        val regionCandidates = buildList {
            if (locality == null && subLocality != null) add(subLocality)
            if (locality != null) add(locality)
            if (admin != null) add(admin)
            if (country != null) add(country)
        }
        val regionParts = regionCandidates.filter { candidate ->
            seenNorms.add(OfflineCityMatcher.normalize(candidate))
        }
        val region = regionParts.joinToString(separator).takeIf { it.isNotBlank() }

        return QiblaSearchResult(
            name = primaryName,
            region = region,
            point = point,
            isOfflineFallback = false,
        )
    }

    internal fun computeSearchBoundingBox(
        biasPoint: GeoPoint?,
        deltaDeg: Double = DEFAULT_BOX_DELTA_DEG,
    ): SearchBoundingBox? {
        if (biasPoint == null || !biasPoint.isValid() || !deltaDeg.isFinite() || deltaDeg <= 0.0) {
            return null
        }
        val lowerLat = (biasPoint.latitude - deltaDeg).coerceIn(-89.9, 89.9)
        val upperLat = (biasPoint.latitude + deltaDeg).coerceIn(-89.9, 89.9)
        if (lowerLat >= upperLat) return null

        val cosLat = cos(Math.toRadians(biasPoint.latitude)).coerceAtLeast(0.25)
        val lonDelta = (deltaDeg / cosLat).coerceAtMost(5.0)
        val lowerLon = biasPoint.longitude - lonDelta
        val upperLon = biasPoint.longitude + lonDelta
        if (lowerLon < -180.0 || upperLon > 180.0 || lowerLon >= upperLon) {
            // Skip local viewport box near the antimeridian so Geocoder never throws IllegalArgumentException.
            return null
        }
        return SearchBoundingBox(
            lowerLeftLat = lowerLat,
            lowerLeftLon = lowerLon,
            upperRightLat = upperLat,
            upperRightLon = upperLon,
        )
    }

    internal fun mergeAndRankSearchResults(
        query: String,
        globalResults: List<QiblaSearchResult>,
        localResults: List<QiblaSearchResult>,
        biasPoint: GeoPoint?,
        maxResults: Int,
    ): List<QiblaSearchResult> {
        if (maxResults <= 0) return emptyList()
        val combined = globalResults + localResults
        if (combined.isEmpty()) return emptyList()

        // Deduplicate by close coordinates or identical normalized (name, region) within 2 km.
        val deduped = mutableListOf<QiblaSearchResult>()
        for (candidate in combined) {
            if (!candidate.point.isValid()) continue
            val candKey = normalizedLabelKey(candidate)
            val existingIdx = deduped.indexOfFirst { existing ->
                val distKm = AngleMath.haversineDistanceKm(existing.point, candidate.point)
                distKm <= DEDUPE_COORDINATE_KM ||
                    (distKm <= DEDUPE_SAME_LABEL_KM && normalizedLabelKey(existing) == candKey)
            }
            if (existingIdx < 0) {
                deduped += candidate
            } else {
                // Keep whichever duplicate carries richer subtitle detail.
                val existing = deduped[existingIdx]
                if (existing.region.isNullOrBlank() && !candidate.region.isNullOrBlank()) {
                    deduped[existingIdx] = candidate
                }
            }
        }

        val normQuery = OfflineCityMatcher.normalize(query)
        val validBias = biasPoint?.takeIf { it.isValid() }

        return deduped.mapIndexed { index, result ->
            val normName = OfflineCityMatcher.normalize(result.name)
            val isExactMatch = normQuery.isNotEmpty() && normName == normQuery
            val isPrefixMatch = normQuery.isNotEmpty() && !isExactMatch && normName.startsWith(normQuery)
            val distanceKm = validBias?.let { AngleMath.haversineDistanceKm(it, result.point) }
            val tier = when {
                isExactMatch -> 0
                isPrefixMatch -> 1
                distanceKm != null && distanceKm <= NEARBY_PRIORITY_RADIUS_KM -> 2
                else -> 3
            }
            RankedCandidate(
                tier = tier,
                distanceKm = distanceKm ?: Double.POSITIVE_INFINITY,
                originalIndex = index,
                result = result,
            )
        }
            .sortedWith(
                compareBy<RankedCandidate>(
                    { it.tier },
                    { it.distanceKm },
                    { it.originalIndex },
                ),
            )
            .take(maxResults)
            .map { it.result }
    }

    private fun normalizedLabelKey(result: QiblaSearchResult): String =
        "${OfflineCityMatcher.normalize(result.name)}|${OfflineCityMatcher.normalize(result.region.orEmpty())}"

    private fun containsArabic(text: String): Boolean =
        text.any { ch -> ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' }

    private data class RankedCandidate(
        val tier: Int,
        val distanceKm: Double,
        val originalIndex: Int,
        val result: QiblaSearchResult,
    )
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

    /**
     * Runs blocking pre-API-33 geocoder calls one at a time on a detached scope so a hung call
     * cannot stall `withTimeoutOrNull` or pile up IO threads.
     */
    private val blockingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val citiesLock = Any()

    @Volatile
    private var cachedCities: List<OfflineCity>? = null

    override suspend fun search(query: String): List<QiblaSearchResult> =
        search(query = query, biasPoint = null)

    override suspend fun search(query: String, biasPoint: GeoPoint?): List<QiblaSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val locale = currentAppLocale()
        val preferArabic = locale.language.equals("ar", ignoreCase = true)

        val geocoderResults = if (Geocoder.isPresent() && hasInternetConnection()) {
            queryGeocoder(trimmed, locale, biasPoint, preferArabic)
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

    override suspend fun reverseGeocode(point: GeoPoint): String? {
        if (!point.isValid()) return null

        val locale = currentAppLocale()
        val preferArabic = locale.language.equals("ar", ignoreCase = true)

        val onlineCity = if (Geocoder.isPresent() && hasInternetConnection()) {
            queryReverseGeocoder(point, locale)
        } else {
            null
        }
        if (!onlineCity.isNullOrBlank()) {
            return onlineCity
        }

        val cities = loadOfflineCities()
        return OfflineCityMatcher.findNearestCity(
            cities = cities,
            point = point,
            preferArabic = preferArabic,
        )
    }

    private suspend fun queryReverseGeocoder(point: GeoPoint, locale: Locale): String? {
        val addresses = try {
            val geocoder = Geocoder(context, locale)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                reverseAsync(geocoder, point)
            } else {
                reverseBlocking(geocoder, point)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "reverse geocoder failed: ${e.javaClass.simpleName}")
            null
        }

        return addresses.orEmpty()
            .firstNotNullOfOrNull { address ->
                address.toFields()?.let(GeocoderAddressFormatter::extractCityName)
            }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun reverseAsync(geocoder: Geocoder, point: GeoPoint): List<Address>? =
        withTimeoutOrNull(REVERSE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val answered = AtomicBoolean(false)
                geocoder.getFromLocation(
                    point.latitude,
                    point.longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (answered.compareAndSet(false, true)) {
                                continuation.resume(addresses)
                            }
                        }

                        override fun onError(errorMessage: String?) {
                            if (answered.compareAndSet(false, true)) {
                                Log.w(TAG, "reverse geocoder returned error")
                                continuation.resume(null)
                            }
                        }
                    },
                )
            }
        }

    private suspend fun reverseBlocking(geocoder: Geocoder, point: GeoPoint): List<Address>? {
        val wanted = AtomicBoolean(true)
        val result: Result<List<Address>> = try {
            awaitBlockingCall(REVERSE_TIMEOUT_MS) {
                if (!wanted.get()) {
                    emptyList()
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(point.latitude, point.longitude, 1).orEmpty()
                }
            }
        } finally {
            wanted.set(false)
        } ?: return null

        return result.getOrElse {
            Log.w(TAG, "reverse geocoder error: ${it.javaClass.simpleName}")
            null
        }
    }

    private suspend fun queryGeocoder(
        query: String,
        locale: Locale,
        biasPoint: GeoPoint?,
        preferArabic: Boolean,
    ): List<QiblaSearchResult> = coroutineScope {
        val localBox = GeocoderAddressFormatter.computeSearchBoundingBox(biasPoint)
        val globalAddresses: List<Address>
        val localAddresses: List<Address>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val globalDeferred = async {
                fetchGeocoderAddresses(
                    query = query,
                    locale = locale,
                    maxResults = MAX_RESULTS,
                    box = null,
                    timeoutMs = SEARCH_TIMEOUT_MS,
                )
            }
            val localDeferred = localBox?.let { box ->
                async {
                    fetchGeocoderAddresses(
                        query = query,
                        locale = locale,
                        maxResults = LOCAL_MAX_RESULTS,
                        box = box,
                        timeoutMs = SEARCH_TIMEOUT_MS,
                    )
                }
            }
            globalAddresses = globalDeferred.await()
            localAddresses = localDeferred?.await().orEmpty()
        } else {
            // Serialize on pre-API-33 because blockingScope is single-threaded; share one deadline.
            val deadlineMs = SystemClock.elapsedRealtime() + SEARCH_TIMEOUT_MS
            globalAddresses = fetchGeocoderAddresses(
                query = query,
                locale = locale,
                maxResults = MAX_RESULTS,
                box = null,
                timeoutMs = SEARCH_TIMEOUT_MS,
            )
            val remainingMs = deadlineMs - SystemClock.elapsedRealtime()
            localAddresses = if (localBox != null && remainingMs > MIN_LOCAL_BUDGET_MS) {
                fetchGeocoderAddresses(
                    query = query,
                    locale = locale,
                    maxResults = LOCAL_MAX_RESULTS,
                    box = localBox,
                    timeoutMs = remainingMs,
                )
            } else {
                emptyList()
            }
        }

        val globalResults = globalAddresses.mapNotNull { address ->
            address.toFields()?.let { GeocoderAddressFormatter.formatSearchResult(it, preferArabic) }
        }
        val localResults = localAddresses.mapNotNull { address ->
            address.toFields()?.let { GeocoderAddressFormatter.formatSearchResult(it, preferArabic) }
        }

        GeocoderAddressFormatter.mergeAndRankSearchResults(
            query = query,
            globalResults = globalResults,
            localResults = localResults,
            biasPoint = biasPoint,
            maxResults = MAX_RESULTS,
        )
    }

    private suspend fun fetchGeocoderAddresses(
        query: String,
        locale: Locale,
        maxResults: Int,
        box: SearchBoundingBox?,
        timeoutMs: Long,
    ): List<Address> {
        return try {
            val geocoder = Geocoder(context, locale)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                searchAsync(geocoder, query, maxResults, box, timeoutMs)
            } else {
                searchBlocking(geocoder, query, maxResults, box, timeoutMs)
            }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "geocoder search failed: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun searchAsync(
        geocoder: Geocoder,
        query: String,
        maxResults: Int,
        box: SearchBoundingBox?,
        timeoutMs: Long,
    ): List<Address>? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                val answered = AtomicBoolean(false)
                val listener = object : Geocoder.GeocodeListener {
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
                }
                if (box != null) {
                    geocoder.getFromLocationName(
                        query,
                        maxResults,
                        box.lowerLeftLat,
                        box.lowerLeftLon,
                        box.upperRightLat,
                        box.upperRightLon,
                        listener,
                    )
                } else {
                    geocoder.getFromLocationName(query, maxResults, listener)
                }
            }
        }

    private suspend fun searchBlocking(
        geocoder: Geocoder,
        query: String,
        maxResults: Int,
        box: SearchBoundingBox?,
        timeoutMs: Long,
    ): List<Address>? {
        val wanted = AtomicBoolean(true)
        val result: Result<List<Address>> = try {
            awaitBlockingCall(timeoutMs) {
                if (!wanted.get()) {
                    emptyList()
                } else {
                    @Suppress("DEPRECATION")
                    if (box != null) {
                        geocoder.getFromLocationName(
                            query,
                            maxResults,
                            box.lowerLeftLat,
                            box.lowerLeftLon,
                            box.upperRightLat,
                            box.upperRightLon,
                        ).orEmpty()
                    } else {
                        geocoder.getFromLocationName(query, maxResults).orEmpty()
                    }
                }
            }
        } finally {
            wanted.set(false)
        } ?: return null

        return result.getOrElse {
            Log.w(TAG, "geocoder error: ${it.javaClass.simpleName}")
            null
        }
    }

    /** Mirrors `com.islamnotify.location.data.awaitBlockingCall` so pre-API-33 hangs never stall callers. */
    private suspend fun <T> awaitBlockingCall(
        timeoutMillis: Long,
        block: () -> T,
    ): Result<T>? {
        val call = blockingScope.async { runCatching(block) }
        return withTimeoutOrNull(timeoutMillis) { call.await() }
    }

    private fun Address.toFields(): GeocoderAddressFields? {
        if (!hasLatitude() || !hasLongitude()) return null
        return GeocoderAddressFields(
            latitude = latitude,
            longitude = longitude,
            featureName = featureName,
            thoroughfare = thoroughfare,
            subLocality = subLocality,
            locality = locality,
            subAdminArea = subAdminArea,
            adminArea = adminArea,
            countryName = countryName,
            postalCode = postalCode,
            addressLine0 = if (maxAddressLineIndex >= 0) getAddressLine(0) else null,
        )
    }

    private suspend fun loadOfflineCities(): List<OfflineCity> {
        cachedCities?.let { return it }
        return withContext(Dispatchers.IO) {
            synchronized(citiesLock) {
                cachedCities?.let { return@synchronized it }
                val loaded = try {
                    context.assets.open(OFFLINE_CITIES_ASSET).bufferedReader().use { reader ->
                        OfflineCityMatcher.parseCitiesJson(reader.readText())
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "failed reading offline cities asset: ${e.javaClass.simpleName}")
                    emptyList()
                }
                cachedCities = loaded
                loaded
            }
        }
    }

    private fun currentAppLocale(): Locale =
        ConfigurationCompat.getLocales(context.getLocalizedContext().resources.configuration)[0]
            ?: Locale.getDefault()

    private fun hasInternetConnection(): Boolean = try {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val TAG = "QiblaSearchRepo"
        const val MAX_RESULTS = 5
        const val LOCAL_MAX_RESULTS = 3
        const val SEARCH_TIMEOUT_MS = 6_000L
        const val MIN_LOCAL_BUDGET_MS = 500L
        const val REVERSE_TIMEOUT_MS = 2_500L
        const val OFFLINE_CITIES_ASSET = "qibla_cities.json"
    }
}
