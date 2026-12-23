package com.islamnotify.qibla.domain

import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.QiblaModeInputs

/**
 * Pure, deterministic resolver for the 4-tier adaptive Qibla fallback hierarchy:
 *
 * 1. Explicit pan/pin sheet open -> [QiblaMode.PAN_PIN]
 * 2. Manual map override (when tiles/internet are available) -> [QiblaMode.MANUAL_MAP]
 * 3. Missing location -> [QiblaMode.PAN_PIN] if map is available, else sun/compass fallback
 * 4. Tier 1: clean magnetometer + map -> [QiblaMode.AUTO_ROTATE_MAP]
 *    Tier 2: map available without clean magnetometer -> [QiblaMode.MANUAL_MAP]
 *    Tier 3: offline with usable sun -> [QiblaMode.SHADOW_MATCH]
 *    Tier 4: offline without usable sun -> [QiblaMode.HONEST_COMPASS]
 */
object QiblaModeResolver {
    fun resolveMode(inputs: QiblaModeInputs): QiblaMode {
        val magAllowsAutoRotate = when {
            inputs.forceAutoRotate -> inputs.hasMagnetometer
            inputs.allowAutoRotateOnCaution ->
                inputs.hasMagnetometer &&
                    (inputs.magneticHealth == MagneticHealth.CLEAN || inputs.magneticHealth == MagneticHealth.CAUTION)
            else ->
                inputs.hasMagnetometer && inputs.magneticHealth == MagneticHealth.CLEAN
        }
        return when {
            inputs.isPanPinOpen -> QiblaMode.PAN_PIN
            inputs.isUserManualOverride && inputs.hasMapTilesOrInternet -> QiblaMode.MANUAL_MAP
            !inputs.hasLocationForMap -> when {
                inputs.hasMapTilesOrInternet -> QiblaMode.PAN_PIN
                inputs.isSunUsable -> QiblaMode.SHADOW_MATCH
                else -> QiblaMode.HONEST_COMPASS
            }
            magAllowsAutoRotate && inputs.hasMapTilesOrInternet -> QiblaMode.AUTO_ROTATE_MAP
            inputs.hasMapTilesOrInternet -> QiblaMode.MANUAL_MAP
            inputs.isSunUsable -> QiblaMode.SHADOW_MATCH
            else -> QiblaMode.HONEST_COMPASS
        }
    }
}
