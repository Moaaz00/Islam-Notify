package com.islamnotify.qibla.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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
 * [NetworkCapabilities.NET_CAPABILITY_VALIDATED], and guards against local/persistent VPNs
 * (`TRANSPORT_VPN`) reporting `INTERNET + VALIDATED` when no underlying physical transport
 * (Wi-Fi, cellular, ethernet, or bluetooth) is actually validated online.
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

        fun checkCurrentOnline(): Boolean = isConnectivityOnline(connectivity)

        trySend(checkCurrentOnline())

        val defaultCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(checkCurrentOnline())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trySend(checkCurrentOnline())
            }

            override fun onLost(network: Network) {
                trySend(checkCurrentOnline())
            }

            override fun onUnavailable() {
                trySend(checkCurrentOnline())
            }
        }

        // Track underlying non-VPN internet networks too so turning off Wi-Fi/Cellular while a
        // local VPN stays active triggers an immediate offline emission.
        val physicalCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(checkCurrentOnline())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trySend(checkCurrentOnline())
            }

            override fun onLost(network: Network) {
                trySend(checkCurrentOnline())
            }
        }

        var defaultRegistered = false
        try {
            connectivity.registerDefaultNetworkCallback(defaultCallback)
            defaultRegistered = true
        } catch (_: Throwable) {
            trySend(checkCurrentOnline())
        }

        var physicalRegistered = false
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            connectivity.registerNetworkCallback(request, physicalCallback)
            physicalRegistered = true
        } catch (_: Throwable) {
            // Best-effort secondary callback across vendor OEM variations.
        }

        awaitClose {
            if (defaultRegistered) {
                try {
                    connectivity.unregisterNetworkCallback(defaultCallback)
                } catch (_: Throwable) {
                    // Best-effort cleanup across vendor OEM variations.
                }
            }
            if (physicalRegistered) {
                try {
                    connectivity.unregisterNetworkCallback(physicalCallback)
                } catch (_: Throwable) {
                    // Best-effort cleanup across vendor OEM variations.
                }
            }
        }
    }.distinctUntilChanged()

    internal data class NetworkSnapshot(
        val isVpn: Boolean,
        val hasInternet: Boolean,
        val hasValidated: Boolean,
        val hasPhysicalTransport: Boolean,
    )

    internal companion object {
        @Suppress("DEPRECATION")
        internal fun isConnectivityOnline(connectivity: ConnectivityManager?): Boolean {
            if (connectivity == null) return false
            return try {
                val activeSnapshot = connectivity.activeNetwork
                    ?.let(connectivity::getNetworkCapabilities)
                    ?.toSnapshot()
                val allSnapshots = connectivity.allNetworks.mapNotNull { net ->
                    connectivity.getNetworkCapabilities(net)?.toSnapshot()
                }
                evaluateOnline(activeSnapshot, allSnapshots)
            } catch (_: Throwable) {
                false
            }
        }

        private fun NetworkCapabilities.toSnapshot(): NetworkSnapshot = NetworkSnapshot(
            isVpn = hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
            hasInternet = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            hasValidated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            hasPhysicalTransport = hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH),
        )

        internal fun evaluateOnline(
            activeNetwork: NetworkSnapshot?,
            allNetworks: List<NetworkSnapshot>,
        ): Boolean {
            if (activeNetwork == null) return false
            if (!activeNetwork.isVpn) {
                return hasValidatedInternet(
                    hasInternetCapability = activeNetwork.hasInternet,
                    hasValidatedCapability = activeNetwork.hasValidated,
                )
            }
            // A VPN interface can stay active & claim VALIDATED even when Wi-Fi and Cellular
            // are turned off. Require at least one real validated non-VPN physical transport.
            return allNetworks.any { candidate ->
                !candidate.isVpn &&
                    candidate.hasPhysicalTransport &&
                    hasValidatedInternet(
                        hasInternetCapability = candidate.hasInternet,
                        hasValidatedCapability = candidate.hasValidated,
                    )
            }
        }

        internal fun hasValidatedInternet(
            hasInternetCapability: Boolean,
            hasValidatedCapability: Boolean,
        ): Boolean = hasInternetCapability && hasValidatedCapability
    }
}
