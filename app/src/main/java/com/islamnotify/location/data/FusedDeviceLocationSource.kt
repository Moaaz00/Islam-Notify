package com.islamnotify.location.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.islamnotify.location.domain.model.LocationFailureCause
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [DeviceLocationSource] backed by the fused location provider.
 *
 * Nothing here is sent to Crashlytics: location exceptions may carry coordinates.
 */
@Singleton
class FusedDeviceLocationSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val fusedClient: FusedLocationProviderClient
) : DeviceLocationSource {

    /** Owns the shared current-position request, so one caller giving up doesn't cancel it for the others. */
    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var currentRequest: Deferred<DeviceFix?>? = null

    override fun unavailableCause(): LocationFailureCause? {
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCoarse) return LocationFailureCause.PERMISSION_DENIED

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return LocationFailureCause.GPS_DISABLED
        // The device-wide location switch (API 28+), or "any provider enabled" before that.
        if (!LocationManagerCompat.isLocationEnabled(locationManager)) return LocationFailureCause.GPS_DISABLED
        return null
    }

    override suspend fun lastKnown(): DeviceFix? = try {
        withTimeoutOrNull(LAST_KNOWN_TIMEOUT_MS) { fusedClient.lastLocation.await() }?.toFix()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // SecurityException if the permission was revoked just now, ApiException without Play services.
        Log.w(TAG, "lastKnown failed: ${e.javaClass.simpleName}")
        null
    }

    override suspend fun current(): DeviceFix? {
        val request = synchronized(this) {
            currentRequest?.takeIf { it.isActive }
                ?: requestScope.async { requestCurrent() }.also { currentRequest = it }
        }
        return request.await()
    }

    private suspend fun requestCurrent(): DeviceFix? {
        // Fast path: if the fused provider already holds a fresh fix (within FRESH_LAST_KNOWN_MS),
        // return it at once instead of waiting seconds for a balanced-power Wi-Fi/cell scan.
        freshLastKnown()?.let { return it }

        val cancellation = CancellationTokenSource()
        return try {
            val request = CurrentLocationRequest.Builder()
                // Approximate location is all the app requests; balanced accuracy matches coarse
                // permission without waking GPS.
                .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                // A position this recent is good enough for prayer times and comes back at once.
                .setMaxUpdateAgeMillis(MAX_FIX_AGE_MS)
                .setDurationMillis(CURRENT_DURATION_MS)
                .build()
            // The provider ends the request after CURRENT_DURATION_MS; the extra margin only guards
            // against a provider that never answers.
            withTimeoutOrNull(CURRENT_DURATION_MS + 1_000L) {
                fusedClient.getCurrentLocation(request, cancellation.token).await()
            }?.toFix()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "current failed: ${e.javaClass.simpleName}")
            null
        } finally {
            cancellation.cancel()
        }
    }

    private suspend fun freshLastKnown(): DeviceFix? = try {
        val loc = withTimeoutOrNull(FRESH_LAST_KNOWN_TIMEOUT_MS) { fusedClient.lastLocation.await() }
            ?: return null
        val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
        if (ageMs in 0..FRESH_LAST_KNOWN_MS) loc.toFix() else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "freshLastKnown failed: ${e.javaClass.simpleName}")
        null
    }

    private fun Location.toFix() = DeviceFix(latitude, longitude)

    private companion object {
        const val TAG = "DeviceLocationSource"
        const val FRESH_LAST_KNOWN_TIMEOUT_MS = 1_500L
        const val FRESH_LAST_KNOWN_MS = 5 * 60_000L
        const val LAST_KNOWN_TIMEOUT_MS = 5_000L
        const val MAX_FIX_AGE_MS = 10 * 60_000L
        // Keep cold balanced-power scans short so indoors/offline devices fall back to lastKnown()
        // promptly instead of appearing frozen for 15+ seconds.
        const val CURRENT_DURATION_MS = 4_000L
    }
}
