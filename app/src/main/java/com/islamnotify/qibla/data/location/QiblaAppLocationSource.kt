package com.islamnotify.qibla.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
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
)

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
        if (!hasLocationPermission()) return null

        val savedAutomatic = try {
            locationRepository.observeSavedLocation().firstOrNull()
                ?.takeIf { it.mode == LocationMode.AUTOMATIC }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }

        val fusedLocation = try {
            withTimeoutOrNull(LAST_KNOWN_TIMEOUT_MS) {
                fusedClient.lastLocation.await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }

        if (fusedLocation != null) {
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
                    ),
                    label = matchedLabel,
                )
            }
        }

        if (savedAutomatic != null) {
            val point = GeoPoint(savedAutomatic.latitude, savedAutomatic.longitude)
            if (point.isValid()) {
                return QiblaAppLocationFix(
                    fix = LocationFix(
                        point = point,
                        accuracyMeters = null,
                        timestampMillis = savedAutomatic.updatedAt,
                    ),
                    label = savedAutomatic.name?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        }

        return null
    }

    private fun hasLocationPermission(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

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
        const val LABEL_MATCH_RADIUS_METERS = 25_000f
    }
}
