package com.islamnotify.location.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import com.islamnotify.common.AppUtils.getLocalizedContext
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
 * [PlaceInfoSource] backed by the platform [Geocoder] (needs the network on most phones) and the
 * mobile network's country.
 *
 * Nothing here is sent to Crashlytics: geocoder errors embed the coordinates in their message.
 */
@Singleton
class AndroidPlaceInfoSource @Inject constructor(
    @param:ApplicationContext private val context: Context
) : PlaceInfoSource {

    /** Runs the blocking pre-Android-13 geocoder call so a hung call can't hold the caller. */
    private val blockingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** At most one blocking lookup at a time: a hung call must not pile up threads behind it. */
    private val blockingLookupRunning = AtomicBoolean(false)

    override fun currentLanguageTag(): String =
        context.getLocalizedContext().resources.configuration.locales.get(0).toLanguageTag()

    override suspend fun lookup(latitude: Double, longitude: Double, languageTag: String): PlaceLookup {
        if (!Geocoder.isPresent()) return PlaceLookup.Unavailable(PlaceLookup.Reason.NO_GEOCODER)

        return try {
            val geocoder = Geocoder(context, Locale.forLanguageTag(languageTag))
            val outcome = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                lookupAsync(geocoder, latitude, longitude)
            } else {
                lookupBlocking(geocoder, latitude, longitude)
            }
            when (outcome) {
                is Outcome.Addresses -> outcome.addresses.firstOrNull()
                    ?.toPlaceLookup(languageTag)
                    ?: PlaceLookup.Unavailable(PlaceLookup.Reason.NO_RESULT)

                is Outcome.Failed -> PlaceLookup.Unavailable(outcome.reason)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "lookup failed: ${e.javaClass.simpleName}")
            PlaceLookup.Unavailable(PlaceLookup.Reason.ERROR)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun lookupAsync(geocoder: Geocoder, latitude: Double, longitude: Double): Outcome =
        withTimeoutOrNull(LOOKUP_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                // Exactly one of the callbacks is expected, but never resume twice.
                val answered = AtomicBoolean(false)
                geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (answered.compareAndSet(false, true)) {
                            continuation.resume(Outcome.Addresses(addresses))
                        }
                    }

                    // Without this override an error (e.g. no network) is silently dropped and the
                    // caller waits for the full timeout.
                    override fun onError(errorMessage: String?) {
                        if (answered.compareAndSet(false, true)) {
                            Log.w(TAG, "geocoder error")
                            continuation.resume(Outcome.Failed(PlaceLookup.Reason.ERROR))
                        }
                    }
                })
            }
        } ?: Outcome.Failed(PlaceLookup.Reason.TIMEOUT)

    private suspend fun lookupBlocking(geocoder: Geocoder, latitude: Double, longitude: Double): Outcome {
        if (!blockingLookupRunning.compareAndSet(false, true)) {
            return Outcome.Failed(PlaceLookup.Reason.BUSY)
        }
        val result = awaitBlockingCall(blockingScope, LOOKUP_TIMEOUT_MS) {
            try {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1).orEmpty()
            } finally {
                // Released when the call really ends, not when the caller stops waiting.
                blockingLookupRunning.set(false)
            }
        } ?: return Outcome.Failed(PlaceLookup.Reason.TIMEOUT)

        return result.fold(
            onSuccess = { Outcome.Addresses(it) },
            onFailure = {
                // IOException ("grpc failed", "Service not Available") when offline or flaky.
                Log.w(TAG, "geocoder error: ${it.javaClass.simpleName}")
                Outcome.Failed(PlaceLookup.Reason.ERROR)
            }
        )
    }

    override fun networkCountryCode(): String? = try {
        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        PlaceNamePolicy.normalizeCountryCode(telephony?.networkCountryIso)
    } catch (e: Exception) {
        Log.w(TAG, "networkCountryCode failed: ${e.javaClass.simpleName}")
        null
    }

    private fun Address.toPlaceLookup(languageTag: String): PlaceLookup.Found {
        val name = listOf(locality, subAdminArea, adminArea)
            .firstOrNull { !it.isNullOrBlank() }
            ?.trim()
        return PlaceLookup.Found(
            name = name,
            countryCode = PlaceNamePolicy.normalizeCountryCode(countryCode),
            languageTag = languageTag
        )
    }

    private sealed interface Outcome {
        class Addresses(val addresses: List<Address>) : Outcome
        class Failed(val reason: PlaceLookup.Reason) : Outcome
    }

    private companion object {
        const val TAG = "PlaceInfoSource"
        const val LOOKUP_TIMEOUT_MS = 6_000L
    }
}
