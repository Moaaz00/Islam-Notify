package com.islamnotify.qibla.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.ConfigurationCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Snapshot of the device's latest/last-known GPS fix read from the app's existing location stack.
 */
data class QiblaAppLocationFix(
    val fix: LocationFix,
    val label: String? = null,
    val hasFineLocationPermission: Boolean = false,
)

/**
 * Result of a foreground-only, cancellable refresh requested by the user in Manual Map.
 */
sealed interface QiblaLocationRefreshResult {
    data class Success(val appFix: QiblaAppLocationFix) : QiblaLocationRefreshResult
    data object NoPermission : QiblaLocationRefreshResult
    data object LocationOff : QiblaLocationRefreshResult
    data object Timeout : QiblaLocationRefreshResult
    data object Unavailable : QiblaLocationRefreshResult
}

internal const val LAST_LOCATION_MAX_AGE_MS = 120_000L
internal const val NEAR_KAABA_MAX_AGE_MS = 10_000L
internal const val NEAR_KAABA_DISTANCE_KM = 5.0
internal const val INDOOR_FALLBACK_MAX_AGE_MS = 24L * 60L * 60L * 1_000L
internal const val CLOCK_SKEW_TOLERANCE_MS = 5L * 60L * 1_000L

/** Rejects out-of-bounds coordinates and `(0.0, 0.0)` Null Island placeholders from providers. */
internal fun isUsableDeviceCoordinate(point: GeoPoint): Boolean =
    point.isValid() && !(abs(point.latitude) < 1e-6 && abs(point.longitude) < 1e-6)

internal fun isNearKaaba(point: GeoPoint): Boolean =
    AngleMath.haversineDistanceKm(point, QiblaCalculator.KAABA) <= NEAR_KAABA_DISTANCE_KM

internal fun maxAgeMillisFor(point: GeoPoint, allowIndoorFallback: Boolean = false): Long = when {
    isNearKaaba(point) -> NEAR_KAABA_MAX_AGE_MS
    allowIndoorFallback -> INDOOR_FALLBACK_MAX_AGE_MS
    else -> LAST_LOCATION_MAX_AGE_MS
}

internal fun isSavedTimestampUsable(
    updatedAtMillis: Long,
    nowMillis: Long,
    point: GeoPoint,
): Boolean {
    if (updatedAtMillis <= 0L) return false
    val ageMs = nowMillis - updatedAtMillis
    val maxAgeMs = maxAgeMillisFor(point, allowIndoorFallback = true)
    return ageMs in -CLOCK_SKEW_TOLERANCE_MS..maxAgeMs
}

internal fun selectFallbackProvenance(ageMillis: Long): LocationProvenance =
    if (ageMillis > LAST_LOCATION_MAX_AGE_MS) LocationProvenance.SAVED else LocationProvenance.CACHED

/**
 * Returns [savedName] only when its [savedLanguageTag] matches [appLanguage] (or is blank/unknown
 * from older app versions that did not record a language tag).
 */
internal fun resolveMatchedLabel(
    savedName: String?,
    savedLanguageTag: String?,
    appLanguage: String,
): String? {
    val trimmed = savedName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val tag = savedLanguageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return trimmed
    val savedLanguage = Locale.forLanguageTag(tag).language
    return if (savedLanguage.isBlank() || savedLanguage.equals(appLanguage, ignoreCase = true)) {
        trimmed
    } else {
        null
    }
}

/**
 * Pure candidate representation for comparing cached vs fresh fixes in unit tests.
 */
internal data class CandidateFix(
    val accuracyMeters: Float?,
    val timestampMillis: Long,
    val provenance: LocationProvenance,
)

/**
 * Chooses the preferred fix without blindly favoring nominal accuracy over freshness.
 * Prefers a fresh live fix if it is strictly newer by >= 15 s and usable (<= 100 m or no worse
 * than cached), or if it is strictly more accurate.
 */
internal fun selectPreferredCandidateFix(
    cached: CandidateFix?,
    fresh: CandidateFix?,
): CandidateFix? {
    if (fresh == null) return cached
    if (cached == null) return fresh
    val freshAcc = fresh.accuracyMeters?.takeIf { it.isFinite() && it >= 0f }
    val cachedAcc = cached.accuracyMeters?.takeIf { it.isFinite() && it >= 0f }
    val ageGainMs = fresh.timestampMillis - cached.timestampMillis
    return when {
        freshAcc == null && cachedAcc != null -> cached
        cachedAcc == null -> fresh
        freshAcc == null -> fresh
        ageGainMs >= FRESH_PREFERENCE_AGE_MS && (freshAcc <= 100f || freshAcc <= cachedAcc) -> fresh
        freshAcc <= cachedAcc -> fresh
        else -> cached
    }
}

private const val FRESH_PREFERENCE_AGE_MS = 15_000L

/**
 * Zero-nag bridge to IslamNotify2's existing location permission & provider stack.
 *
 * Implementations must **never** request permissions, trigger settings dialogs, or log coordinates.
 */
interface QiblaAppLocationSource {
    /**
     * Returns true when either `ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION` is currently granted.
     * Defaults to `true` for backward compatibility with fakes simulating temporary GPS loss.
     */
    fun hasAnyLocationPermission(): Boolean = true

    /**
     * Returns the latest/last-known GPS fix if `ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION`
     * is already granted, or `null` otherwise.
     */
    suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix?

    /**
     * Performs a bounded, cancellable, foreground-only refresh for explicit user requests.
     */
    suspend fun refreshCurrentFixIfPermitted(): QiblaLocationRefreshResult {
        val fix = getLastKnownFixIfPermitted()
        return if (fix != null) QiblaLocationRefreshResult.Success(fix) else QiblaLocationRefreshResult.Unavailable
    }
}

/**
 * Production implementation backed by [FusedLocationProviderClient] (preserving accuracy meters
 * for the Pan/Pin blue dot halo) with fallback to [LocationRepository]'s saved automatic location.
 *
 * Chosen-city selections are intentionally **not** returned as a GPS blue dot.
 */
class AndroidQiblaAppLocationSource(
    context: Context,
    private val fusedClient: FusedLocationProviderClient,
    private val locationRepository: LocationRepository,
) : QiblaAppLocationSource {

    private val appContext: Context = context.applicationContext

    override fun hasAnyLocationPermission(): Boolean =
        hasFineLocationPermission() || hasCoarseLocationPermission()

    @SuppressLint("MissingPermission")
    override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? =
        getLastKnownFixIfPermitted(allowFreshRequest = true)

    @SuppressLint("MissingPermission")
    private suspend fun getLastKnownFixIfPermitted(allowFreshRequest: Boolean): QiblaAppLocationFix? {
        val hasFine = hasFineLocationPermission()
        val hasCoarse = hasCoarseLocationPermission()
        if (!hasFine && !hasCoarse) return null

        val appLanguage = currentAppLanguage()
        val savedAutomatic = try {
            locationRepository.observeSavedLocation().firstOrNull()
                ?.takeIf { it.mode == LocationMode.AUTOMATIC }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }

        val cachedLocation = try {
            withTimeoutOrNull(LAST_KNOWN_TIMEOUT_MS) {
                fusedClient.lastLocation.await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }?.takeIf { isUsableDeviceCoordinate(GeoPoint(it.latitude, it.longitude)) }

        val lastLocation = cachedLocation?.takeIf(::isRecentFix)
        val needsFreshFix = allowFreshRequest && (lastLocation == null || (hasFine &&
            (!lastLocation.hasAccuracy() || lastLocation.accuracy > FINE_ACCURACY_THRESHOLD_METERS)))
        val freshLocation = if (needsFreshFix) requestFreshLocation(hasFine)?.takeIf(::isRecentFix) else null
        val chosen = chooseBestLocationWithProvenance(lastLocation, freshLocation)
            ?: cachedLocation?.let(::toIndoorFallback)

        if (chosen != null) {
            val (fusedLocation, provenance) = chosen
            val point = GeoPoint(fusedLocation.latitude, fusedLocation.longitude)
            if (isUsableDeviceCoordinate(point)) {
                val matchedLabel = savedAutomatic?.let { saved ->
                    if (isWithinMeters(point, saved.latitude, saved.longitude, LABEL_MATCH_RADIUS_METERS)) {
                        resolveMatchedLabel(saved.name, saved.nameLanguageTag, appLanguage)
                    } else {
                        null
                    }
                }
                return QiblaAppLocationFix(
                    fix = LocationFix(
                        point = point,
                        accuracyMeters = fusedLocation.accuracy.takeIf { fusedLocation.hasAccuracy() },
                        timestampMillis = fusedLocation.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        provenance = provenance,
                    ),
                    label = matchedLabel,
                    hasFineLocationPermission = hasFine,
                )
            }
        }

        if (savedAutomatic != null) {
            val point = GeoPoint(savedAutomatic.latitude, savedAutomatic.longitude)
            if (isUsableDeviceCoordinate(point) &&
                isSavedTimestampUsable(savedAutomatic.updatedAt, System.currentTimeMillis(), point)
            ) {
                return QiblaAppLocationFix(
                    fix = LocationFix(
                        point = point,
                        accuracyMeters = null,
                        timestampMillis = savedAutomatic.updatedAt,
                        provenance = LocationProvenance.SAVED,
                    ),
                    label = resolveMatchedLabel(savedAutomatic.name, savedAutomatic.nameLanguageTag, appLanguage),
                    hasFineLocationPermission = hasFine,
                )
            }
        }

        return null
    }

    @SuppressLint("MissingPermission")
    override suspend fun refreshCurrentFixIfPermitted(): QiblaLocationRefreshResult {
        val hasFine = hasFineLocationPermission()
        val hasCoarse = hasCoarseLocationPermission()
        if (!hasFine && !hasCoarse) return QiblaLocationRefreshResult.NoPermission
        if (!isLocationEnabled()) return QiblaLocationRefreshResult.LocationOff

        val fresh = requestFreshLocation(hasFine)
        if (fresh != null) {
            val point = GeoPoint(fresh.latitude, fresh.longitude)
            if (isUsableDeviceCoordinate(point)) {
                return QiblaLocationRefreshResult.Success(
                    QiblaAppLocationFix(
                        fix = LocationFix(
                            point = point,
                            accuracyMeters = fresh.accuracy.takeIf { fresh.hasAccuracy() },
                            timestampMillis = fresh.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            provenance = LocationProvenance.LIVE,
                        ),
                        label = null,
                        hasFineLocationPermission = hasFine,
                    ),
                )
            }
        }

        val fallback = getLastKnownFixIfPermitted(allowFreshRequest = false)
        return if (fallback != null) {
            QiblaLocationRefreshResult.Success(fallback)
        } else {
            QiblaLocationRefreshResult.Timeout
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestFreshLocation(hasFine: Boolean): Location? {
        val cancellation = CancellationTokenSource()
        return try {
            val request = CurrentLocationRequest.Builder()
                .setPriority(if (hasFine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                .setMaxUpdateAgeMillis(0L)
                .setDurationMillis(FRESH_DURATION_MS)
                .build()
            withTimeoutOrNull(FRESH_DURATION_MS + 500L) {
                fusedClient.getCurrentLocation(request, cancellation.token).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } finally {
            cancellation.cancel()
        }
    }

    private fun isRecentFix(location: Location): Boolean {
        val point = GeoPoint(location.latitude, location.longitude)
        val ageNanos = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
        return isUsableDeviceCoordinate(point) && location.elapsedRealtimeNanos > 0L &&
            ageNanos in -ELAPSED_FUTURE_SKEW_NANOS..(maxAgeMillisFor(point, allowIndoorFallback = false) * 1_000_000L)
    }

    private fun toIndoorFallback(location: Location): Pair<Location, LocationProvenance>? {
        val point = GeoPoint(location.latitude, location.longitude)
        if (!isUsableDeviceCoordinate(point) || isNearKaaba(point)) return null
        if (location.elapsedRealtimeNanos <= 0L) return null
        val ageNanos = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
        if (ageNanos !in -ELAPSED_FUTURE_SKEW_NANOS..(INDOOR_FALLBACK_MAX_AGE_MS * 1_000_000L)) return null
        val ageMillis = ageNanos.coerceAtLeast(0L) / 1_000_000L
        return location to selectFallbackProvenance(ageMillis)
    }

    private fun isLocationEnabled(): Boolean {
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    private fun currentAppLanguage(): String =
        (ConfigurationCompat.getLocales(appContext.getLocalizedContext().resources.configuration)[0]
            ?: Locale.getDefault()).language

    private fun chooseBestLocationWithProvenance(
        last: Location?,
        fresh: Location?,
    ): Pair<Location, LocationProvenance>? {
        val lastCandidate = last?.let {
            CandidateFix(
                accuracyMeters = it.accuracy.takeIf { _ -> it.hasAccuracy() },
                timestampMillis = it.time.takeIf { t -> t > 0L } ?: 0L,
                provenance = LocationProvenance.CACHED,
            )
        }
        val freshCandidate = fresh?.let {
            CandidateFix(
                accuracyMeters = it.accuracy.takeIf { _ -> it.hasAccuracy() },
                timestampMillis = it.time.takeIf { t -> t > 0L } ?: System.currentTimeMillis(),
                provenance = LocationProvenance.LIVE,
            )
        }
        val picked = selectPreferredCandidateFix(lastCandidate, freshCandidate) ?: return null
        return if (picked.provenance == LocationProvenance.LIVE && fresh != null) {
            fresh to LocationProvenance.LIVE
        } else if (last != null) {
            last to LocationProvenance.CACHED
        } else {
            null
        }
    }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasCoarseLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    private fun isWithinMeters(
        point: GeoPoint,
        otherLat: Double,
        otherLng: Double,
        maxMeters: Float,
    ): Boolean {
        val results = FloatArray(1)
        return try {
            Location.distanceBetween(point.latitude, point.longitude, otherLat, otherLng, results)
            results[0] <= maxMeters
        } catch (_: Throwable) {
            false
        }
    }

    private companion object {
        const val LAST_KNOWN_TIMEOUT_MS = 2_000L
        const val FRESH_DURATION_MS = 3_500L
        const val ELAPSED_FUTURE_SKEW_NANOS = 5_000_000_000L
        const val FINE_ACCURACY_THRESHOLD_METERS = 25f
        const val LABEL_MATCH_RADIUS_METERS = 25_000f
    }
}
