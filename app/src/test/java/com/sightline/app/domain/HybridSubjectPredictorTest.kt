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
        assertEquals(0.55f, stepped!!.point!!.x, 1e-4f)
        assertEquals(0.46f, stepped.point!!.y, 1e-4f)
        assertEquals(0.45f, stepped.box!!.left, 1e-4f)
        assertEquals(0.36f, stepped.box!!.top, 1e-4f)
    }

    @Test
    fun visualAnchorExponentiallyBlendsGyroDriftCorrection() {
        val predictor = HybridSubjectPredictor()
        predictor.onVisualAnchor(NormPoint(0.50f, 0.50f), null, nowMs = 1000L)
        predictor.onGyroDelta(dx = 0.10f, dy = 0f, nowMs = 1050L)

        // Visual anchor reports 0.52 (drift was 0.08). Moving alpha=0.65 -> 0.60 + 0.65*(0.52 - 0.60) = 0.548
        val corrected = predictor.onVisualAnchor(NormPoint(0.52f, 0.50f), null, nowMs = 1450L, isSteady = false)
        assertEquals(0.548f, corrected.point!!.x, 1e-3f)
    }

    @Test
    fun stopsExtrapolatingAfter400MsWithoutVisualAnchor() {
        val predictor = HybridSubjectPredictor()
        predictor.onVisualAnchor(NormPoint(0.50f, 0.50f), null, nowMs = 1000L)
        assertNotNull(predictor.onGyroDelta(dx = 0.01f, dy = 0f, nowMs = 1350L))
        assertNull(predictor.onGyroDelta(dx = 0.01f, dy = 0f, nowMs = 1450L))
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
}
