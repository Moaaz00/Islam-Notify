package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.math.AngleMath

/**
 * Converts raw sensor headings to True North without double-applying magnetic declination.
 *
 * CRITICAL: Google Play Services `FusedOrientationProviderClient` already reports headings
 * relative to True North whenever device location is available. Applying `declinationDeg`
 * again would introduce a double-correction error.
 */
object DeclinationHelper {

    /**
     * Returns the heading normalized to `[0.0, 360.0)`, applying [declinationDeg] only when
     * the heading source is NOT already True North corrected.
     */
    fun toTrueNorth(
        rawHeadingDeg: Double,
        provider: HeadingProviderType,
        isFopLocationAvailable: Boolean,
        declinationDeg: Double?,
    ): Double {
        if (provider == HeadingProviderType.FUSED_ORIENTATION_PROVIDER && isFopLocationAvailable) {
            return AngleMath.normalizeDegrees(rawHeadingDeg)
        }
        val offset = if (declinationDeg != null && declinationDeg.isFinite()) declinationDeg else 0.0
        return AngleMath.normalizeDegrees(rawHeadingDeg + offset)
    }

    /**
     * Returns `true` when the resulting heading from [toTrueNorth] accounts for declination.
     */
    fun isTrueNorthCorrected(
        provider: HeadingProviderType,
        isFopLocationAvailable: Boolean,
        declinationDeg: Double?,
    ): Boolean {
        if (provider == HeadingProviderType.FUSED_ORIENTATION_PROVIDER && isFopLocationAvailable) {
            return true
        }
        return declinationDeg != null && declinationDeg.isFinite()
    }
}
