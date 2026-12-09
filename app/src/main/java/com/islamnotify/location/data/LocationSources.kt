package com.islamnotify.location.data

import com.islamnotify.location.domain.model.LocationFailureCause
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** A position from the device. */
data class DeviceFix(val latitude: Double, val longitude: Double)

/** Where positions come from (fused location provider in the app, a fake in tests). */
interface DeviceLocationSource {

    /** Why no position can be read right now (permission, location switched off), or null if it can. */
    fun unavailableCause(): LocationFailureCause?

    /** The provider's last known position: instant and battery-free, but may be old. Null if none. */
    suspend fun lastKnown(): DeviceFix?

    /**
     * A current position: a recent cached one when available, otherwise a new one, within a bounded
     * time. Null if none could be had. Concurrent callers share one request.
     */
    suspend fun current(): DeviceFix?
}

/** Turns coordinates into a place name and country (Android geocoder in the app, a fake in tests). */
interface PlaceInfoSource {

    /**
     * The app's UI language (BCP-47). Only reliable while an activity is alive: in a process started
     * in the background, AppCompat hasn't loaded the per-app language yet (on every API level,
     * checked in appcompat 1.7.1), so this falls back to the system language there.
     */
    fun currentLanguageTag(): String

    /** Reverse-geocodes the point, naming it in [languageTag]. Bounded in time; never throws. */
    suspend fun lookup(latitude: Double, longitude: Double, languageTag: String): PlaceLookup

    /**
     * ISO country of the mobile network the phone is registered on (no permission, no data needed),
     * or null (no SIM, Wi-Fi-only device, airplane mode).
     */
    fun networkCountryCode(): String?
}

/**
 * Runs a blocking [block] on [scope] and waits at most [timeoutMillis] for it.
 *
 * `withTimeout { withContext(IO) { blockingCall() } }` does NOT bound a blocking call: cancellation
 * is cooperative, so withContext waits for the call to return however long it takes (measured: a
 * 500 ms timeout around a 3 s blocking call returned after 3 s). Here the call runs detached in
 * [scope] and only the wait is bounded, so the caller always gets control back on time; a call that
 * outlives the timeout finishes in the background and its result is dropped.
 *
 * Returns null on timeout, otherwise the call's result or its exception as a [Result].
 */
internal suspend fun <T> awaitBlockingCall(
    scope: CoroutineScope,
    timeoutMillis: Long,
    block: () -> T
): Result<T>? {
    val call = scope.async { runCatching(block) }
    return withTimeoutOrNull(timeoutMillis) { call.await() }
}
