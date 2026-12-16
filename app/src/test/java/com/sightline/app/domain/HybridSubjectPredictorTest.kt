package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridSubjectPredictorTest {

    @Test
    fun gyroDeltaAdvancesPredictedSubjectAndBoxBetweenVisualFrames() {
        val predictor = HybridSubjectPredictor()
        val start = predictor.onVisualAnchor(
            point = NormPoint(0.50f, 0.50f),
            box = NormBox(0.40f, 0.40f, 0.60f, 0.60f),
            nowMs = 1000L
        )
        assertEquals(0.50f, start.point!!.x, 1e-4f)

        val stepped = predictor.onGyroDelta(dx = 0.05f, dy = -0.04f, nowMs = 1016L)
        assertNotNull(stepped)
        val steppedPt = stepped!!.point!!
        val steppedBox = stepped.box!!
        assertEquals(0.55f, steppedPt.x, 1e-4f)
        assertEquals(0.46f, steppedPt.y, 1e-4f)
        assertEquals(0.45f, steppedBox.left, 1e-4f)
        assertEquals(0.36f, steppedBox.top, 1e-4f)
    }

    @Test
    fun visualAnchorExponentiallyBlendsGyroDriftCorrection() {
        val predictor = HybridSubjectPredictor()
        predictor.onVisualAnchor(NormPoint(0.50f, 0.50f), null, nowMs = 1000L)
        predictor.onGyroDelta(dx = 0.10f, dy = 0f, nowMs = 1050L)

        // Visual anchor reports 0.52 (drift was 0.08). Moving alpha=0.32 -> 0.60 + 0.32*(0.52 - 0.60) = 0.5744
        val corrected = predictor.onVisualAnchor(NormPoint(0.52f, 0.50f), null, nowMs = 1450L, isSteady = false)
        assertEquals(0.5744f, corrected.point!!.x, 1e-3f)
    }

    @Test
    fun stopsExtrapolatingAfter1200MsWithoutVisualAnchor() {
        val predictor = HybridSubjectPredictor()
        predictor.onVisualAnchor(NormPoint(0.50f, 0.50f), null, nowMs = 1000L)
        assertNotNull(predictor.onGyroDelta(dx = 0.01f, dy = 0f, nowMs = 2100L))
        assertNull(predictor.onGyroDelta(dx = 0.01f, dy = 0f, nowMs = 2300L))
    }

    @Test
    fun directedTargetExtrapolatesBeyond1200MsAndCapsAt3500Ms() {
        val predictor = HybridSubjectPredictor()
        predictor.onVisualAnchor(
            point = NormPoint(0.50f, 0.50f),
            box = NormBox(0.35f, 0.35f, 0.65f, 0.65f),
            nowMs = 1000L,
            isDirectedTarget = true
        )
        val midPan = predictor.onGyroDelta(dx = 0.08f, dy = -0.05f, nowMs = 3000L)
        assertNotNull(midPan)
        val midPt = midPan!!.point!!
        assertEquals(0.58f, midPt.x, 1e-4f)
        assertEquals(0.45f, midPt.y, 1e-4f)

        assertNull(predictor.onGyroDelta(dx = 0.01f, dy = 0f, nowMs = 4600L))
    }

    @Test
    fun gyroRatesRotateAcrossPortraitAndLandscape() {
        val (dx0, dy0) = com.sightline.app.sensor.GyroMotionTracker.mapAngularRatesToUpright(0.2f, 0.5f, 0)
        assertEquals(0.5f, dx0, 1e-4f)
        assertEquals(0.2f, dy0, 1e-4f)

        val (dx90, dy90) = com.sightline.app.sensor.GyroMotionTracker.mapAngularRatesToUpright(0.2f, 0.5f, 90)
        assertEquals(0.2f, dx90, 1e-4f)
        assertEquals(-0.5f, dy90, 1e-4f)
        assertTrue(dx90 != dx0)
    }

    @Test
    fun steadyMicroJitterInsideDeadband_holdsPositionAndBoxFrozen() {
        val predictor = HybridSubjectPredictor()
        val initPt = NormPoint(0.50f, 0.50f)
        val initBox = NormBox(0.38f, 0.36f, 0.62f, 0.64f)
        predictor.onVisualAnchor(initPt, initBox, nowMs = 1000L, isSteady = true, isDirectedTarget = true)

        // Small +-1.2% ML Kit / ZNCC frame noise while steady must produce zero movement
        val jittered = predictor.onVisualAnchor(
            point = NormPoint(0.512f, 0.491f),
            box = NormBox(0.391f, 0.352f, 0.631f, 0.633f),
            nowMs = 1120L,
            isSteady = true,
            isDirectedTarget = true
        )
        val jitteredPt = jittered.point!!
        val jitteredBox = jittered.box!!
        assertEquals(0.50f, jitteredPt.x, 1e-5f)
        assertEquals(0.50f, jitteredPt.y, 1e-5f)
        assertEquals(0.38f, jitteredBox.left, 1e-5f)
        assertEquals(0.64f, jitteredBox.bottom, 1e-5f)

        // Zero gyro delta returns null (no redundant redraw)
        assertNull(predictor.onGyroDelta(0f, 0f, nowMs = 1136L))
    }
}
