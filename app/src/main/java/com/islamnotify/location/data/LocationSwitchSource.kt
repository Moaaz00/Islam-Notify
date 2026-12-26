package com.islamnotify.location.data

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/** How the phone's location switch can be turned on. */
sealed interface LocationSwitch {
    /** Already on (as needed for a position). */
    data object On : LocationSwitch

    /** Off; Android's own "Turn on location" dialog can switch it on: launch [resolution]. */
    data class CanTurnOn(val resolution: PendingIntent) : LocationSwitch

    /** Off, and no dialog is possible (no Google Play services, or an error): open the settings. */
    data object NeedsSettings : LocationSwitch
}

/** Checks the phone's location switch with Google Play services' SettingsClient. */
class LocationSwitchSource @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    suspend fun check(): LocationSwitch = try {
        val request = LocationSettingsRequest.Builder()
            // Uses balanced power accuracy to check the location switch without triggering a
            // high-accuracy prompt; the app supports both fine and coarse location permissions.
            .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, INTERVAL_MS).build())
            .setAlwaysShow(true)
            .build()
        LocationServices.getSettingsClient(context).checkLocationSettings(request).await()
        LocationSwitch.On
    } catch (e: CancellationException) {
        throw e
    } catch (e: ResolvableApiException) {
        LocationSwitch.CanTurnOn(e.resolution)
    } catch (e: Exception) {
        Log.w(TAG, "location settings check failed: ${e.javaClass.simpleName}")
        LocationSwitch.NeedsSettings
    }

    private companion object {
        const val TAG = "LocationSwitch"
        const val INTERVAL_MS = 10_000L
    }
}
