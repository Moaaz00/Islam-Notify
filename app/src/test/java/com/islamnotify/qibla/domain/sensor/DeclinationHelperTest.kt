package com.islamnotify.qibla.domain.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeclinationHelperTest {

    @Test
    fun `FOP with location does NOT double-apply declination`() {
        val heading = DeclinationHelper.toTrueNorth(
            rawHeadingDeg = 135.0,
            provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
            isFopLocationAvailable = true,
            declinationDeg = 15.0,
        )
        assertEquals(135.0, heading, 1e-9)
        assertTrue(
            DeclinationHelper.isTrueNorthCorrected(
                provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
                isFopLocationAvailable = true,
                declinationDeg = null,
            ),
        )
    }

    @Test
    fun `FOP without location DOES apply declination`() {
        val heading = DeclinationHelper.toTrueNorth(
            rawHeadingDeg = 135.0,
            provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
            isFopLocationAvailable = false,
            declinationDeg = 4.5,
        )
        assertEquals(139.5, heading, 1e-9)
        assertTrue(
            DeclinationHelper.isTrueNorthCorrected(
                provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
                isFopLocationAvailable = false,
                declinationDeg = 4.5,
            ),
        )
        assertFalse(
            DeclinationHelper.isTrueNorthCorrected(
                provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
                isFopLocationAvailable = false,
                declinationDeg = null,
            ),
        )
    }

    @Test
    fun `all AOSP fallback providers apply declination`() {
        val fallbacks = listOf(
            HeadingProviderType.ROTATION_VECTOR,
            HeadingProviderType.GEOMAGNETIC_ROTATION_VECTOR,
            HeadingProviderType.ACCEL_MAG_RAW,
        )
        for (provider in fallbacks) {
            assertEquals(
                104.5,
                DeclinationHelper.toTrueNorth(
                    rawHeadingDeg = 100.0,
                    provider = provider,
                    isFopLocationAvailable = true,
                    declinationDeg = 4.5,
                ),
                1e-9,
            )
            assertEquals(
                90.0,
                DeclinationHelper.toTrueNorth(
                    rawHeadingDeg = 100.0,
                    provider = provider,
                    isFopLocationAvailable = false,
                    declinationDeg = -10.0,
                ),
                1e-9,
            )
        }
    }

    @Test
    fun `wrap-around across 0 and 360 normalizes cleanly`() {
        assertEquals(
            2.0,
            DeclinationHelper.toTrueNorth(
                rawHeadingDeg = 355.0,
                provider = HeadingProviderType.ROTATION_VECTOR,
                isFopLocationAvailable = false,
                declinationDeg = 7.0,
            ),
            1e-9,
        )
        assertEquals(
            356.0,
            DeclinationHelper.toTrueNorth(
                rawHeadingDeg = 3.0,
                provider = HeadingProviderType.ACCEL_MAG_RAW,
                isFopLocationAvailable = false,
                declinationDeg = -7.0,
            ),
            1e-9,
        )
        assertEquals(
            0.0,
            DeclinationHelper.toTrueNorth(
                rawHeadingDeg = 360.0,
                provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
                isFopLocationAvailable = true,
                declinationDeg = 10.0,
            ),
            1e-9,
        )
        assertEquals(
            120.0,
            DeclinationHelper.toTrueNorth(
                rawHeadingDeg = 120.0,
                provider = HeadingProviderType.ROTATION_VECTOR,
                isFopLocationAvailable = false,
                declinationDeg = null,
            ),
            1e-9,
        )
    }
}
