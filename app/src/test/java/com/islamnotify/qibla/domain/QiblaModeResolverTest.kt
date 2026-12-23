package com.islamnotify.qibla.domain

import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.QiblaModeInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaModeResolverTest {

    private fun baseInputs(
        hasMagnetometer: Boolean = true,
        magneticHealth: MagneticHealth = MagneticHealth.CLEAN,
        hasMapTilesOrInternet: Boolean = true,
        hasLocationForMap: Boolean = true,
        isLocationManuallyPinned: Boolean = false,
        isSunUsable: Boolean = false,
        isUserManualOverride: Boolean = false,
        isPanPinOpen: Boolean = false,
        allowAutoRotateOnCaution: Boolean = false,
        forceAutoRotate: Boolean = false,
    ) = QiblaModeInputs(
        hasMagnetometer = hasMagnetometer,
        magneticHealth = magneticHealth,
        hasMapTilesOrInternet = hasMapTilesOrInternet,
        hasLocationForMap = hasLocationForMap,
        isLocationManuallyPinned = isLocationManuallyPinned,
        isSunUsable = isSunUsable,
        isUserManualOverride = isUserManualOverride,
        isPanPinOpen = isPanPinOpen,
        allowAutoRotateOnCaution = allowAutoRotateOnCaution,
        forceAutoRotate = forceAutoRotate,
    )

    @Test
    fun `pan pin sheet open takes highest priority`() {
        assertEquals(QiblaMode.PAN_PIN, QiblaModeResolver.resolveMode(baseInputs(isPanPinOpen = true)))
        assertEquals(
            QiblaMode.PAN_PIN,
            QiblaModeResolver.resolveMode(baseInputs(isPanPinOpen = true, isUserManualOverride = true)),
        )
    }

    @Test
    fun `manual override selects MANUAL_MAP when map is available else falls back`() {
        assertEquals(
            QiblaMode.MANUAL_MAP,
            QiblaModeResolver.resolveMode(baseInputs(isUserManualOverride = true)),
        )
        assertEquals(
            QiblaMode.SHADOW_MATCH,
            QiblaModeResolver.resolveMode(
                baseInputs(
                    isUserManualOverride = true,
                    hasMapTilesOrInternet = false,
                    isSunUsable = true,
                ),
            ),
        )
        assertEquals(
            QiblaMode.HONEST_COMPASS,
            QiblaModeResolver.resolveMode(
                baseInputs(
                    isUserManualOverride = true,
                    hasMapTilesOrInternet = false,
                    isSunUsable = false,
                ),
            ),
        )
    }

    @Test
    fun `missing location opens PAN_PIN online or falls back offline`() {
        assertEquals(
            QiblaMode.PAN_PIN,
            QiblaModeResolver.resolveMode(baseInputs(hasLocationForMap = false, hasMapTilesOrInternet = true)),
        )
        assertEquals(
            QiblaMode.SHADOW_MATCH,
            QiblaModeResolver.resolveMode(
                baseInputs(hasLocationForMap = false, hasMapTilesOrInternet = false, isSunUsable = true),
            ),
        )
        assertEquals(
            QiblaMode.HONEST_COMPASS,
            QiblaModeResolver.resolveMode(
                baseInputs(hasLocationForMap = false, hasMapTilesOrInternet = false, isSunUsable = false),
            ),
        )
    }

    @Test
    fun `tier 1 auto rotate requires magnetometer clean health and map`() {
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, QiblaModeResolver.resolveMode(baseInputs()))
        assertEquals(
            QiblaMode.AUTO_ROTATE_MAP,
            QiblaModeResolver.resolveMode(baseInputs(isLocationManuallyPinned = true)),
        )
    }

    @Test
    fun `tier 2 falls back to MANUAL_MAP when magnetometer is missing or unhealthy`() {
        assertEquals(
            QiblaMode.MANUAL_MAP,
            QiblaModeResolver.resolveMode(baseInputs(hasMagnetometer = false)),
        )
        for (health in listOf(MagneticHealth.CAUTION, MagneticHealth.JAMMED, MagneticHealth.UNAVAILABLE)) {
            assertEquals(
                QiblaMode.MANUAL_MAP,
                QiblaModeResolver.resolveMode(baseInputs(magneticHealth = health)),
            )
        }
    }

    @Test
    fun `allowAutoRotateOnCaution keeps AUTO_ROTATE_MAP on CAUTION only`() {
        assertEquals(
            QiblaMode.AUTO_ROTATE_MAP,
            QiblaModeResolver.resolveMode(
                baseInputs(magneticHealth = MagneticHealth.CAUTION, allowAutoRotateOnCaution = true),
            ),
        )
        assertEquals(
            QiblaMode.MANUAL_MAP,
            QiblaModeResolver.resolveMode(
                baseInputs(magneticHealth = MagneticHealth.JAMMED, allowAutoRotateOnCaution = true),
            ),
        )
    }

    @Test
    fun `forceAutoRotate keeps AUTO_ROTATE_MAP even when JAMMED when magnetometer exists`() {
        assertEquals(
            QiblaMode.AUTO_ROTATE_MAP,
            QiblaModeResolver.resolveMode(
                baseInputs(magneticHealth = MagneticHealth.JAMMED, forceAutoRotate = true),
            ),
        )
        assertEquals(
            QiblaMode.MANUAL_MAP,
            QiblaModeResolver.resolveMode(
                baseInputs(hasMagnetometer = false, magneticHealth = MagneticHealth.UNAVAILABLE, forceAutoRotate = true),
            ),
        )
    }

    @Test
    fun `tier 3 and tier 4 fall back offline based on sun usability`() {
        assertEquals(
            QiblaMode.SHADOW_MATCH,
            QiblaModeResolver.resolveMode(baseInputs(hasMapTilesOrInternet = false, isSunUsable = true)),
        )
        assertEquals(
            QiblaMode.HONEST_COMPASS,
            QiblaModeResolver.resolveMode(baseInputs(hasMapTilesOrInternet = false, isSunUsable = false)),
        )
    }

    @Test
    fun `location state updates selectedLocation from GPS only when not manually pinned`() {
        val gps1 = LocationFix(GeoPoint(30.0444, 31.2357), accuracyMeters = 12f, timestampMillis = 1000L)
        val gps2 = LocationFix(GeoPoint(30.0500, 31.2400), accuracyMeters = 10f, timestampMillis = 2000L)
        val pinned = GeoPoint(24.7136, 46.6753)

        val afterGps1 = QiblaLocationState().withGpsUpdate(gps1)
        assertEquals(gps1, afterGps1.gpsFix)
        assertEquals(gps1.point, afterGps1.selectedLocation)
        assertFalse(afterGps1.isLocationManuallyPinned)

        val afterPin = afterGps1.withManualPin(pinned)
        assertEquals(pinned, afterPin.selectedLocation)
        assertTrue(afterPin.isLocationManuallyPinned)

        val afterGps2WhilePinned = afterPin.withGpsUpdate(gps2)
        assertEquals(gps2, afterGps2WhilePinned.gpsFix)
        assertEquals(pinned, afterGps2WhilePinned.selectedLocation)
        assertTrue(afterGps2WhilePinned.isLocationManuallyPinned)

        val recentered = afterGps2WhilePinned.recenterOnGps()
        assertEquals(gps2.point, recentered.selectedLocation)
        assertFalse(recentered.isLocationManuallyPinned)
    }

    @Test
    fun `recenterOnGps is a no-op when no GPS fix exists`() {
        val pinned = GeoPoint(24.7136, 46.6753)
        val state = QiblaLocationState().withManualPin(pinned)
        assertEquals(state, state.recenterOnGps())
    }

    @Test
    fun `isGpsWeak checks missing unknown invalid and threshold accuracy`() {
        val p = GeoPoint(30.0444, 31.2357)
        assertTrue(QiblaLocationState().isGpsWeak())
        assertTrue(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = null)).isGpsWeak())
        assertTrue(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = Float.NaN)).isGpsWeak())
        assertTrue(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = -1f)).isGpsWeak())
        assertTrue(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = 25.1f)).isGpsWeak())
        assertFalse(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = 25f)).isGpsWeak())
        assertFalse(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = 5f)).isGpsWeak())
        assertTrue(QiblaLocationState(gpsFix = LocationFix(p, accuracyMeters = 12f)).isGpsWeak(thresholdMeters = 10f))
    }
}
