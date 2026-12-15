package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudMotionSmootherTest {

    @Test
    fun convergesSmoothlyAndStopsAnimatingOnceSettled() {
        val smoother = HudMotionSmoother()
        smoother.setSubjectTarget(NormPoint(0.20f, 0.30f), snapImmediate = true)
        smoother.setSubjectTarget(NormPoint(0.80f, 0.70f))
        smoother.setTiltTarget(0f, snapImmediate = true)
        smoother.setTiltTarget(12f)

        var stillMoving = true
        var steps = 0
        while (stillMoving && steps < 120) {
            stillMoving = smoother.step(dtSec = 0.016f)
            steps++
        }

        assertFalse("Smoother should settle within 120 frames", stillMoving)
        assertTrue("Smoother should take multiple frames rather than jumping in 1 step", steps > 3)
        assertEquals(0.80f, smoother.subjectX!!, 1e-3f)
        assertEquals(0.70f, smoother.subjectY!!, 1e-3f)
        assertEquals(12f, smoother.currentTiltOr(-1f), 0.05f)
    }

    @Test
    fun boxAndGoalConvergeMonotonically() {
        val smoother = HudMotionSmoother()
        smoother.setGoalTarget(NormPoint(0.3f, 0.3f), snapImmediate = true)
        smoother.setGoalTarget(NormPoint(0.7f, 0.7f))
        smoother.setBoxTarget(NormBox(0.1f, 0.1f, 0.3f, 0.3f), snapImmediate = true)
        smoother.setBoxTarget(NormBox(0.4f, 0.4f, 0.6f, 0.6f))

        assertTrue(smoother.step(0.016f))
        val firstX = smoother.targetX!!
        assertTrue(firstX in 0.31f..0.69f)
        assertTrue(smoother.boxLeft!! in 0.11f..0.39f)

        repeat(40) { smoother.step(0.016f) }
        assertEquals(0.7f, smoother.targetX!!, 1e-3f)
        assertEquals(0.4f, smoother.boxLeft!!, 1e-3f)
    }
}
