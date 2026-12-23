package com.islamnotify.qibla.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Observes whether the device currently has validated internet connectivity.
 */
interface QiblaConnectivityObserver {
    /** Cold flow emitting `true` when internet is available and validated, `false` otherwise. */
    fun observeIsOnline(): Flow<Boolean>
}

/**
 * Lightweight [ConnectivityManager.NetworkCallback] observer safe on `minSdk = 24`.
 *
 * Checks both [NetworkCapabilities.NET_CAPABILITY_INTERNET] and
 * [NetworkCapabilities.NET_CAPABILITY_VALIDATED], emits the initial state immediately, and
 * gracefully unregisters its callback on flow cancellation without crashing if
 * [ConnectivityManager] is unavailable or rejects registration.
 */
class AndroidQiblaConnectivityObserver(
    context: Context,
) : QiblaConnectivityObserver {

    private val appContext: Context = context.applicationContext

    override fun observeIsOnline(): Flow<Boolean> = callbackFlow {
        val connectivity = try {
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        } catch (_: Throwable) {
            null
        }

        if (connectivity == null) {
            trySend(false)
            close()
            return@callbackFlow
        }

        fun checkCurrentOnline(): Boolean = try {
            val activeNetwork = connectivity.activeNetwork
            val capabilities = activeNetwork?.let(connectivity::getNetworkCapabilities)
            isValidatedInternet(capabilities)
        } catch (_: Throwable) {
            false
        }

        trySend(checkCurrentOnline())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(checkCurrentOnline())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trySend(isValidatedInternet(networkCapabilities) || checkCurrentOnline())
            }

            override fun onLost(network: Network) {
                val active = connectivity.activeNetwork
                if (active == null || active == network) {
                    trySend(checkCurrentOnline())
                }
            }

            override fun onUnavailable() {
                trySend(false)
            }
        }

        var registered = false
        try {
            connectivity.registerDefaultNetworkCallback(callback)
            registered = true
        } catch (_: Throwable) {
            trySend(checkCurrentOnline())
        }

        awaitClose {
            if (registered) {
                try {
                    connectivity.unregisterNetworkCallback(callback)
                } catch (_: Throwable) {
                    // Best-effort cleanup across vendor OEM variations.
                }
            }
        }
    }.distinctUntilChanged()

    private fun isValidatedInternet(capabilities: NetworkCapabilities?): Boolean {
        if (capabilities == null) return false
        return hasValidatedInternet(
            hasInternetCapability = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            hasValidatedCapability = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
    }

    internal companion object {
        internal fun hasValidatedInternet(
            hasInternetCapability: Boolean,
            hasValidatedCapability: Boolean,
        ): Boolean = hasInternetCapability && hasValidatedCapability
    }
}
