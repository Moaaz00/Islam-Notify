package com.islamnotify.qibla.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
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
    data object Timeout : QiblaLocationRefreshResult
    data object Unavailable : QiblaLocationRefreshResult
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

    @SuppressLint("MissingPermission")
    override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? {
        val hasFine = hasFineLocationPermission()
        val hasCoarse = hasCoarseLocationPermission()
        if (!hasFine && !hasCoarse) return null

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
        }

        val lastLocation = cachedLocation?.takeIf(::isRecentFix)
        val needsFreshFix = lastLocation == null || (hasFine &&
            (!lastLocation.hasAccuracy() || lastLocation.accuracy > FINE_ACCURACY_THRESHOLD_METERS))
        val freshLocation = if (needsFreshFix) requestFreshLocation(hasFine)?.takeIf(::isRecentFix) else null
        val chosen = chooseBestLocationWithProvenance(lastLocation, freshLocation)

        if (chosen != null) {
            val (fusedLocation, provenance) = chosen
            val point = GeoPoint(fusedLocation.latitude, fusedLocation.longitude)
            if (point.isValid()) {
                val matchedLabel = savedAutomatic?.let { saved ->
                    if (isWithinMeters(point, saved.latitude, saved.longitude, LABEL_MATCH_RADIUS_METERS)) {
                        saved.name?.trim()?.takeIf { it.isNotEmpty() }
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
            val age = System.currentTimeMillis() - savedAutomatic.updatedAt
            if (point.isValid() && age in 0..maxAgeMillis(point)) {
                return QiblaAppLocationFix(
                    fix = LocationFix(
                        point = point,
                        accuracyMeters = null,
                        timestampMillis = savedAutomatic.updatedAt,
                        provenance = LocationProvenance.SAVED,
                    ),
                    label = savedAutomatic.name?.trim()?.takeIf { it.isNotEmpty() },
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

        val fresh = requestFreshLocation(hasFine)
        if (fresh != null) {
            val point = GeoPoint(fresh.latitude, fresh.longitude)
            if (point.isValid()) {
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

        val fallback = getLastKnownFixIfPermitted()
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
        return point.isValid() && location.elapsedRealtimeNanos > 0L &&
            ageNanos in 0..(maxAgeMillis(point) * 1_000_000L)
    }

    private fun maxAgeMillis(point: GeoPoint): Long =
        if (AngleMath.haversineDistanceKm(point, QiblaCalculator.KAABA) < 10.0) {
            NEAR_KAABA_MAX_AGE_MS
        } else {
            LAST_LOCATION_MAX_AGE_MS
        }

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
        const val LAST_LOCATION_MAX_AGE_MS = 120_000L
        const val NEAR_KAABA_MAX_AGE_MS = 10_000L
        const val FINE_ACCURACY_THRESHOLD_METERS = 25f
        const val LABEL_MATCH_RADIUS_METERS = 25_000f
    }
}
