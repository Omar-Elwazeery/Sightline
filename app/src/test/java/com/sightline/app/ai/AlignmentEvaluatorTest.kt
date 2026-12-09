package com.sightline.app.ai

import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlignmentEvaluatorTest {

    @Test
    fun `face eye-line near upper third power point locks cleanly`() {
        // Face box whose eyeLineY (top + 0.36 * height) is right at (0.333, 0.333)
        val face = NormalizedBox(left = 0.25f, top = 0.22f, right = 0.41f, bottom = 0.53f)
        val feedback = AlignmentEvaluator.evaluate(
            activeRule = CompositionRule.RULE_OF_THIRDS,
            transform = GuideTransform(),
            aspectRatio = 0.75f,
            vanishingX = 0.5f,
            vanishingY = 0.382f,
            scene = SceneFeatures(faces = listOf(face))
        )
        assertTrue(feedback.isLocked)
        assertTrue(feedback.lockScore > 0.85f)
    }

    @Test
    fun `off-target subject produces directional nudge vector toward nearest power point`() {
        // Subject at (0.45, 0.45) is slightly right and below upper-left power point (0.333, 0.333)
        val feedback = AlignmentEvaluator.evaluate(
            activeRule = CompositionRule.RULE_OF_THIRDS,
            transform = GuideTransform(),
            aspectRatio = 0.75f,
            vanishingX = 0.5f,
            vanishingY = 0.382f,
            scene = SceneFeatures(
                geometry = GeometryFeatures(
                    saliencyCentroidX = 0.45f,
                    saliencyCentroidY = 0.45f,
                    saliencyConcentration = 0.65f
                )
            )
        )
        assertFalse(feedback.isLocked)
        assertTrue("Expected nudgeDx < 0 toward 0.333, got ${feedback.nudgeDx}", feedback.nudgeDx < 0f)
        assertTrue("Expected nudgeDy < 0 toward 0.333, got ${feedback.nudgeDy}", feedback.nudgeDy < 0f)
    }

    @Test
    fun `center symmetry reports symmetry percentage and locks when aligned`() {
        val feedback = AlignmentEvaluator.evaluate(
            activeRule = CompositionRule.CENTER_SYMMETRY,
            transform = GuideTransform(),
            aspectRatio = 0.75f,
            vanishingX = 0.5f,
            vanishingY = 0.382f,
            scene = SceneFeatures(
                geometry = GeometryFeatures(bilateralSymmetry = 0.84f)
            )
        )
        assertTrue(feedback.isLocked)
        assertEquals(84, feedback.symmetryPercent)
    }
}
