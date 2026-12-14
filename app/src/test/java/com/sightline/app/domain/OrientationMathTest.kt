package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationMathTest {

    @Test
    fun `screenToUpright and uprightToScreen round-trip for all cardinal orientations`() {
        val sample = NormPoint(0.27f, 0.64f)
        for (rot in listOf(0, 90, 180, 270)) {
            val upright = OrientationMath.screenToUpright(sample, rot)
            val back = OrientationMath.uprightToScreen(upright, rot)
            assertEquals("Round-trip x failed for rot=$rot", sample.x, back.x, 1e-4f)
            assertEquals("Round-trip y failed for rot=$rot", sample.y, back.y, 1e-4f)
        }
    }

    @Test
    fun `uprightBoxToScreen preserves valid bounds across 90 and 270 rotations`() {
        val box = NormBox(left = 0.2f, top = 0.1f, right = 0.4f, bottom = 0.5f)
        val rot90 = OrientationMath.uprightBoxToScreen(box, 90)
        assertEquals(0.5f, rot90.left, 1e-4f)
        assertEquals(0.9f, rot90.right, 1e-4f)
        assertEquals(0.2f, rot90.top, 1e-4f)
        assertEquals(0.4f, rot90.bottom, 1e-4f)
    }

    @Test
    fun `mlKitRotationDegrees complements device orientation`() {
        assertEquals(0, OrientationMath.mlKitRotationDegrees(0))
        assertEquals(270, OrientationMath.mlKitRotationDegrees(90))
        assertEquals(180, OrientationMath.mlKitRotationDegrees(180))
        assertEquals(90, OrientationMath.mlKitRotationDegrees(270))
    }
}
