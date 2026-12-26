package com.islamnotify.qibla.domain

import com.islamnotify.qibla.domain.math.LandmarkRejectionReason
import com.islamnotify.qibla.domain.math.LandmarkTapEvaluation
import com.islamnotify.qibla.domain.math.ManualMapReference
import com.islamnotify.qibla.domain.math.ManualRelativeDirection
import com.islamnotify.qibla.domain.math.RelativeDirectionKind
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualMapReferenceTest {

    private val origin = GeoPoint(0.0, 1.0)
    private val qibla138 = QiblaBearingResult.Bearing(degreesFromTrueNorth = 138.0, distanceKm = 4000.0, isNearKaaba = false)

    @Test
    fun `GeoPoint isValid rejects Null Island and accepts non-zero coordinates`() {
        assertFalse(GeoPoint(0.0, 0.0).isValid())
        assertTrue(GeoPoint(1.0, 1.0).isValid())
        assertTrue(GeoPoint(0.0, 1.0).isValid())
        assertTrue(GeoPoint(1.0, 0.0).isValid())
    }

    @Test
    fun `tap east of origin yields H 90 and relative arrow plus 48`() {
        val east = GeoPoint(origin.latitude, origin.longitude + 0.001)
        val eval = ManualMapReference.evaluateLandmarkTap(origin, east) as LandmarkTapEvaluation.Accepted
        assertEquals(90.0, eval.bearingDeg, 1e-3)

        val rel = ManualMapReference.resolveRelativeDirection(eval.bearingDeg, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(48.0, rel.signedDeltaDeg, 1e-3)
        assertEquals(48, rel.roundedAbsDeg)
        assertEquals(RelativeDirectionKind.RIGHT, rel.kind)
    }

    @Test
    fun `tap west of origin yields H 270 and relative arrow minus 132`() {
        val west = GeoPoint(origin.latitude, origin.longitude - 0.001)
        val eval = ManualMapReference.evaluateLandmarkTap(origin, west) as LandmarkTapEvaluation.Accepted
        assertEquals(270.0, eval.bearingDeg, 1e-3)

        val rel = ManualMapReference.resolveRelativeDirection(eval.bearingDeg, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(-132.0, rel.signedDeltaDeg, 1e-3)
        assertEquals(132, rel.roundedAbsDeg)
        assertEquals(RelativeDirectionKind.LEFT, rel.kind)
    }

    @Test
    fun `manual rotation to H 90 gives exact same result as tapping east`() {
        val east = GeoPoint(origin.latitude, origin.longitude + 0.001)
        val tapH = ManualMapReference.initialBearingDegrees(origin, east)!!
        val tapRel = ManualMapReference.resolveRelativeDirection(tapH, qibla138)
        val manualRel = ManualMapReference.resolveRelativeDirection(90.0, qibla138)
        assertEquals(tapRel, manualRel)
    }

    @Test
    fun `adjusting H from 90 to 100 yields plus 38 without snapping back`() {
        val adjustedRel = ManualMapReference.resolveRelativeDirection(100.0, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(38.0, adjustedRel.signedDeltaDeg, 1e-4)
        assertEquals(RelativeDirectionKind.RIGHT, adjustedRel.kind)
    }

    @Test
    fun `wraparound across north produces plus 4 and minus 4`() {
        val q2 = QiblaBearingResult.Bearing(2.0, 1000.0, false)
        val relPlus = ManualMapReference.resolveRelativeDirection(358.0, q2)
            as ManualRelativeDirection.Direction
        assertEquals(4.0, relPlus.signedDeltaDeg, 1e-4)
        assertEquals(RelativeDirectionKind.RIGHT, relPlus.kind)

        val q358 = QiblaBearingResult.Bearing(358.0, 1000.0, false)
        val relMinus = ManualMapReference.resolveRelativeDirection(2.0, q358)
            as ManualRelativeDirection.Direction
        assertEquals(-4.0, relMinus.signedDeltaDeg, 1e-4)
        assertEquals(RelativeDirectionKind.LEFT, relMinus.kind)
    }

    @Test
    fun `straight ahead and behind handle exact and rounding edges without 360`() {
        val ahead = ManualMapReference.resolveRelativeDirection(138.0, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(0, ahead.roundedAbsDeg)
        assertEquals(RelativeDirectionKind.STRAIGHT_AHEAD, ahead.kind)

        val almostZero = ManualMapReference.resolveRelativeDirection(138.2, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(0, almostZero.roundedAbsDeg)
        assertEquals(RelativeDirectionKind.STRAIGHT_AHEAD, almostZero.kind)

        val behind = ManualMapReference.resolveRelativeDirection(318.0, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(180, behind.roundedAbsDeg)
        assertEquals(RelativeDirectionKind.BEHIND, behind.kind)

        val almostBehind = ManualMapReference.resolveRelativeDirection(318.2, qibla138)
            as ManualRelativeDirection.Direction
        assertEquals(180, almostBehind.roundedAbsDeg)
        assertEquals(RelativeDirectionKind.BEHIND, almostBehind.kind)
    }

    @Test
    fun `opposite side of divided road uses exact tapped coordinate not centerline`() {
        val northSide = GeoPoint(origin.latitude + 0.00015, origin.longitude + 0.0002)
        val southSide = GeoPoint(origin.latitude - 0.00015, origin.longitude + 0.0002)
        val hNorth = ManualMapReference.initialBearingDegrees(origin, northSide)!!
        val hSouth = ManualMapReference.initialBearingDegrees(origin, southSide)!!
        assertTrue("North side should be NE (<90°)", hNorth < 90.0)
        assertTrue("South side should be SE (>90°)", hSouth > 90.0)
        assertTrue("Difference must remain significant", (hSouth - hNorth) > 60.0)
    }

    @Test
    fun `rejects invalid, pole, coincident, and antipodal pairs`() {
        assertNull(ManualMapReference.initialBearingDegrees(GeoPoint(95.0, 0.0), GeoPoint(1.0, 1.0)))
        assertNull(ManualMapReference.initialBearingDegrees(GeoPoint(0.0, 0.0), GeoPoint(1.0, 1.0)))
        assertNull(ManualMapReference.initialBearingDegrees(GeoPoint(90.0, 0.0), GeoPoint(1.0, 1.0)))
        assertNull(ManualMapReference.initialBearingDegrees(origin, origin))
        assertNull(ManualMapReference.initialBearingDegrees(GeoPoint(10.0, 20.0), GeoPoint(-10.0, -160.0)))

        val rejectedPole = ManualMapReference.evaluateLandmarkTap(GeoPoint(-90.0, 0.0), GeoPoint(1.0, 1.0))
            as LandmarkTapEvaluation.Rejected
        assertEquals(LandmarkRejectionReason.POLE, rejectedPole.reason)

        val rejectedNullIsland = ManualMapReference.evaluateLandmarkTap(GeoPoint(0.0, 0.0), origin)
            as LandmarkTapEvaluation.Rejected
        assertEquals(LandmarkRejectionReason.INVALID_COORDINATE, rejectedNullIsland.reason)

        val rejectedCoincident = ManualMapReference.evaluateLandmarkTap(origin, origin)
            as LandmarkTapEvaluation.Rejected
        assertEquals(LandmarkRejectionReason.COINCIDENT, rejectedCoincident.reason)
    }

    @Test
    fun `handles antimeridian crossing along shortest arc`() {
        val from = GeoPoint(1.0, 179.99)
        val to = GeoPoint(1.0, -179.99)
        val hEast = ManualMapReference.initialBearingDegrees(from, to)!!
        assertEquals(90.0, hEast, 1e-2)

        val hWest = ManualMapReference.initialBearingDegrees(to, from)!!
        assertEquals(270.0, hWest, 1e-2)
    }

    @Test
    fun `nearby visible landmarks are accepted without proximity nags while coincident points below 1m are rejected`() {
        // ~0.5 m east -> rejected as coincident with user's exact spot
        val halfMeterEast = GeoPoint(origin.latitude, origin.longitude + 0.0000045)
        val coincident = ManualMapReference.evaluateLandmarkTap(origin, halfMeterEast, originGpsAccuracyMeters = null)
            as LandmarkTapEvaluation.Rejected
        assertEquals(LandmarkRejectionReason.COINCIDENT, coincident.reason)

        // ~5 m east -> accepted cleanly with no caution even when GPS accuracy is 15 m
        val fiveMetersEast = GeoPoint(origin.latitude, origin.longitude + 0.000045)
        val nearbyPin = ManualMapReference.evaluateLandmarkTap(origin, fiveMetersEast, originGpsAccuracyMeters = null)
            as LandmarkTapEvaluation.Accepted
        assertFalse(nearbyPin.isCloseCaution)

        val nearbyWithIndoorGps = ManualMapReference.evaluateLandmarkTap(origin, fiveMetersEast, originGpsAccuracyMeters = 15f)
            as LandmarkTapEvaluation.Accepted
        assertFalse(nearbyWithIndoorGps.isCloseCaution)

        // ~60 m east with 45 m GPS -> accepted cleanly with no caution
        val sixtyMetersEast = GeoPoint(origin.latitude, origin.longitude + 0.00054)
        val acrossStreet = ManualMapReference.evaluateLandmarkTap(origin, sixtyMetersEast, originGpsAccuracyMeters = 45f)
            as LandmarkTapEvaluation.Accepted
        assertFalse(acrossStreet.isCloseCaution)
    }

    @Test
    fun `unavailable, at-kaaba, and antipodal qibla results never draw a bogus direction`() {
        assertEquals(ManualRelativeDirection.Unavailable, ManualMapReference.resolveRelativeDirection(90.0, null))
        assertEquals(ManualRelativeDirection.AtKaaba, ManualMapReference.resolveRelativeDirection(90.0, QiblaBearingResult.AtKaaba))
        assertEquals(ManualRelativeDirection.Antipodal, ManualMapReference.resolveRelativeDirection(90.0, QiblaBearingResult.Antipodal))
    }

    @Test
    fun `flip180 and shortestRotationDelta normalize cleanly`() {
        assertEquals(270.0, ManualMapReference.flip180(90.0), 1e-6)
        assertEquals(10.0, ManualMapReference.flip180(190.0), 1e-6)
        assertEquals(4.0, ManualMapReference.shortestRotationDelta(358.0, 2.0), 1e-6)
        assertEquals(-4.0, ManualMapReference.shortestRotationDelta(2.0, 358.0), 1e-6)
    }
}
