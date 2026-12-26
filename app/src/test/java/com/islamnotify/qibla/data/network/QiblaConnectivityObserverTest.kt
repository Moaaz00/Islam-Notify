package com.islamnotify.qibla.data.network

import com.islamnotify.qibla.data.network.AndroidQiblaConnectivityObserver.NetworkSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaConnectivityObserverTest {

    @Test
    fun `active validated Wi-Fi reports online`() {
        val wifi = NetworkSnapshot(
            isVpn = false,
            hasInternet = true,
            hasValidated = true,
            hasPhysicalTransport = true,
        )
        assertTrue(AndroidQiblaConnectivityObserver.evaluateOnline(wifi, listOf(wifi)))
    }

    @Test
    fun `active unvalidated Wi-Fi reports offline`() {
        val captiveWifi = NetworkSnapshot(
            isVpn = false,
            hasInternet = true,
            hasValidated = false,
            hasPhysicalTransport = true,
        )
        assertFalse(AndroidQiblaConnectivityObserver.evaluateOnline(captiveWifi, listOf(captiveWifi)))
    }

    @Test
    fun `active VPN with no underlying physical network reports offline`() {
        // Reproduces local/persistent VPN (e.g., AdGuard/NetGuard/WireGuard) staying active
        // while Wi-Fi and cellular are turned off on Android.
        val vpn = NetworkSnapshot(
            isVpn = true,
            hasInternet = true,
            hasValidated = true,
            hasPhysicalTransport = false,
        )
        assertFalse(AndroidQiblaConnectivityObserver.evaluateOnline(vpn, listOf(vpn)))
    }

    @Test
    fun `active VPN with underlying unvalidated Wi-Fi reports offline`() {
        val vpn = NetworkSnapshot(
            isVpn = true,
            hasInternet = true,
            hasValidated = true,
            hasPhysicalTransport = false,
        )
        val unvalidatedWifi = NetworkSnapshot(
            isVpn = false,
            hasInternet = true,
            hasValidated = false,
            hasPhysicalTransport = true,
        )
        assertFalse(AndroidQiblaConnectivityObserver.evaluateOnline(vpn, listOf(vpn, unvalidatedWifi)))
    }

    @Test
    fun `active VPN with underlying validated cellular or Wi-Fi reports online`() {
        val vpn = NetworkSnapshot(
            isVpn = true,
            hasInternet = true,
            hasValidated = true,
            hasPhysicalTransport = false,
        )
        val cellular = NetworkSnapshot(
            isVpn = false,
            hasInternet = true,
            hasValidated = true,
            hasPhysicalTransport = true,
        )
        assertTrue(AndroidQiblaConnectivityObserver.evaluateOnline(vpn, listOf(vpn, cellular)))
    }

    @Test
    fun `null active network reports offline`() {
        assertFalse(AndroidQiblaConnectivityObserver.evaluateOnline(null, emptyList()))
    }
}
