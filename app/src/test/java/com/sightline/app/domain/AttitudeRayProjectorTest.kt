package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class AttitudeRayProjectorTest {

    private fun rotAxis(ax: Float, ay: Float, az: Float, angleRad: Float): AttitudeRayProjector.Quaternion {
        val half = angleRad * 0.5f
        val s = sin(half.toDouble()).toFloat()
        val c = cos(half.toDouble()).toFloat()
        return AttitudeRayProjector.Quaternion(c, ax * s, ay * s, az * s).normalized()
    }

    @Test
    fun identityRotation_roundTripsExactScreenPointAndBoxAcrossOrientations() {
        val (hFov, vFov) = AttitudeRayProjector.computePortraitFovPair(6.4f, 4.8f, 5.0f, 1.0f)
        for (rot in listOf(0, 90, 180, 270)) {
            val projector = AttitudeRayProjector()
            val pt = NormPoint(0.32f, 0.64f)
            val box = NormBox(0.22f, 0.54f, 0.42f, 0.74f)
            projector.anchor(pt, box, AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, rot)
            val proj = projector.project(AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, rot)
            assertNotNull("Expected projection at rot=$rot", proj)
            assertEquals(pt.x, proj!!.point.x, 1e-3f)
            assertEquals(pt.y, proj.point.y, 1e-3f)
            assertNotNull(proj.box)
            val projBox = proj.box!!
            assertEquals(box.left, projBox.left, 0.01f)
            assertEquals(box.bottom, projBox.bottom, 0.01f)
        }
    }

    @Test
    fun yawRightAndTiltUp_shiftProjectedPointInPhysicalDirection() {
        val (hFov, vFov) = AttitudeRayProjector.computePortraitFovPair(6.4f, 4.8f, 5.0f, 1.0f)
        val projector = AttitudeRayProjector()
        projector.anchor(NormPoint(0.50f, 0.50f), null, AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, 0)

        // Turning phone RIGHT (negative rotation around +Y) shifts stationary target LEFT on screen (x < 0.5)
        val yawRight = rotAxis(0f, 1f, 0f, -0.15f)
        val afterYaw = projector.project(yawRight, hFov, vFov, 0)
        assertNotNull(afterYaw)
        assertTrue("Expected x < 0.40 after yaw right, got ${afterYaw!!.point.x}", afterYaw.point.x < 0.40f)
        assertEquals(0.50f, afterYaw.point.y, 0.02f)

        // Tilting phone UP (positive rotation around +X) shifts stationary target DOWN on screen (y > 0.5)
        val tiltUp = rotAxis(1f, 0f, 0f, 0.15f)
        val afterTilt = projector.project(tiltUp, hFov, vFov, 0)
        assertNotNull(afterTilt)
        assertTrue("Expected y > 0.60 after tilt up, got ${afterTilt!!.point.y}", afterTilt.point.y > 0.60f)
    }

    @Test
    fun zoomingIn_scalesProjectedBoxProportionally() {
        val (h1, v1) = AttitudeRayProjector.computePortraitFovPair(6.4f, 4.8f, 5.0f, 1.0f)
        val (h2, v2) = AttitudeRayProjector.computePortraitFovPair(6.4f, 4.8f, 5.0f, 2.0f)
        val projector = AttitudeRayProjector()
        projector.anchor(
            NormPoint(0.50f, 0.50f),
            NormBox(0.40f, 0.40f, 0.60f, 0.60f),
            AttitudeRayProjector.Quaternion.IDENTITY,
            h1,
            v1,
            0
        )
        val zoomed = projector.project(AttitudeRayProjector.Quaternion.IDENTITY, h2, v2, 0)
        assertNotNull(zoomed?.box)
        val zoomedBox = zoomed!!.box!!
        val zoomedW = zoomedBox.right - zoomedBox.left
        assertTrue("Expected 2x zoom to roughly double box width (was 0.20), got $zoomedW", zoomedW > 0.34f)
    }

    @Test
    fun rotatingBehindTarget_returnsNullOutOfView() {
        val (hFov, vFov) = AttitudeRayProjector.computePortraitFovPair(6.4f, 4.8f, 5.0f, 1.0f)
        val projector = AttitudeRayProjector()
        projector.anchor(NormPoint(0.50f, 0.50f), null, AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, 0)
        val turnedAway = rotAxis(0f, 1f, 0f, (PI * 0.75).toFloat())
        assertNull(projector.project(turnedAway, hFov, vFov, 0))
    }

    @Test
    fun nudgeTowardVisual_tracksMovingSubjectSmoothly() {
        val (hFov, vFov) = AttitudeRayProjector.computePortraitFovPair(6.4f, 4.8f, 5.0f, 1.0f)
        val projector = AttitudeRayProjector()
        projector.anchor(NormPoint(0.50f, 0.50f), null, AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, 0)

        // Subject walks right to 0.70 while camera stays still
        projector.nudgeTowardVisual(NormPoint(0.70f, 0.50f), AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, 0, weight = 0.25f)
        val after = projector.project(AttitudeRayProjector.Quaternion.IDENTITY, hFov, vFov, 0)
        assertNotNull(after)
        assertTrue("Expected world ray nudged right toward 0.70, got ${after!!.point.x}", after.point.x in 0.53f..0.59f)
    }
}
