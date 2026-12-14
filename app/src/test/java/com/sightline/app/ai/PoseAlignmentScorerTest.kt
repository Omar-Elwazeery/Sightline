package com.sightline.app.ai

import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.PoseJoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseAlignmentScorerTest {

    @Test
    fun exactTemplateJointsScore100AndLock() {
        val template = PoseCatalog.ALL.first()
        val result = PoseAlignmentScorer.score(template.joints, template)
        assertEquals(100, result.score)
        assertTrue(result.isLocked)
        assertTrue(result.segments.all { it.aligned })
    }

    @Test
    fun scaleInvariancePreservesHighScoreWhenSubjectSmallerWithinTolerance() {
        val template = PoseCatalog.byId("stand_confident_stride")!!
        val scaled = template.joints.mapValues { (_, pt) ->
            NormPoint(
                x = 0.5f + (pt.x - 0.5f) * 0.85f,
                y = 0.5f + (pt.y - 0.5f) * 0.85f
            )
        }
        val result = PoseAlignmentScorer.score(scaled, template)
        assertTrue("Expected score >= 95, got ${result.score}", result.score >= 95)
        assertTrue(result.isLocked)
    }

    @Test
    fun singleMisalignedArmLowersScoreAndIdentifiesArmCue() {
        val template = PoseCatalog.byId("stand_confident_stride")!!
        val modified = template.joints.toMutableMap()
        // Raise left wrist straight up horizontally instead of hanging down
        val elbow = modified[PoseJoint.LEFT_ELBOW]!!
        modified[PoseJoint.LEFT_WRIST] = NormPoint(elbow.x - 0.14f, elbow.y - 0.08f)

        val result = PoseAlignmentScorer.score(modified, template)
        assertFalse(result.isLocked)
        assertTrue(result.headlineCue.contains("left", ignoreCase = true) || result.headlineCue.contains("arm", ignoreCase = true))
    }

    @Test
    fun oversizedTorsoPromptsStepBack() {
        val template = PoseCatalog.byId("stand_confident_stride")!!
        val huge = template.joints.mapValues { (_, pt) ->
            NormPoint(
                x = (0.5f + (pt.x - 0.5f) * 1.6f).coerceIn(0f, 1f),
                y = (0.5f + (pt.y - 0.5f) * 1.6f).coerceIn(0f, 1f)
            )
        }
        val result = PoseAlignmentScorer.score(huge, template)
        assertFalse(result.isLocked)
        assertEquals("Step back slightly", result.headlineCue)
    }
}
