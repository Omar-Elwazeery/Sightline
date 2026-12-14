package com.sightline.app.ai

import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.NormPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingCoachEngineTest {

    @Test
    fun `portrait subject left of upper-third target coaches pan left`() {
        val coach = FramingCoachEngine()
        val face = NormalizedBox(left = 0.10f, top = 0.22f, right = 0.26f, bottom = 0.54f)
        val instruction = coach.evaluate(
            coachMode = CoachMode.PORTRAIT,
            scene = SceneFeatures(faces = listOf(face)),
            horizonTiltDegrees = 0f
        )
        assertEquals(CoachStatus.ADJUST, instruction.status)
        assertTrue("Expected Pan left, got '${instruction.headline}'", instruction.headline.contains("Pan left"))
    }

    @Test
    fun `portrait face too close to top edge coaches headroom`() {
        val coach = FramingCoachEngine()
        val face = NormalizedBox(left = 0.26f, top = 0.02f, right = 0.42f, bottom = 0.32f)
        val instruction = coach.evaluate(
            coachMode = CoachMode.PORTRAIT,
            scene = SceneFeatures(faces = listOf(face)),
            horizonTiltDegrees = 0f
        )
        assertEquals(CoachStatus.ADJUST, instruction.status)
        assertTrue(instruction.headline.contains("headroom", ignoreCase = true))
    }

    @Test
    fun `portrait aligned on power point and level locks shot`() {
        val coach = FramingCoachEngine()
        val face = NormalizedBox(left = 0.25f, top = 0.22f, right = 0.41f, bottom = 0.53f)
        val instruction = coach.evaluate(
            coachMode = CoachMode.PORTRAIT,
            scene = SceneFeatures(faces = listOf(face)),
            horizonTiltDegrees = 0.5f
        )
        assertEquals(CoachStatus.LOCKED, instruction.status)
        assertTrue(instruction.headline.contains("Take the shot", ignoreCase = true))
    }

    @Test
    fun `landscape tilted phone coaches level the horizon`() {
        val coach = FramingCoachEngine()
        val instruction = coach.evaluate(
            coachMode = CoachMode.LANDSCAPE,
            scene = SceneFeatures(geometry = GeometryFeatures(horizonStrength = 0.6f, horizonY = 0.34f)),
            horizonTiltDegrees = 4.2f
        )
        assertEquals(CoachStatus.ADJUST, instruction.status)
        assertTrue(instruction.headline.contains("Level", ignoreCase = true))
    }

    @Test
    fun `dark scene without face warns about low light`() {
        val coach = FramingCoachEngine()
        val instruction = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 10f)),
            horizonTiltDegrees = 0f
        )
        assertEquals(CoachStatus.ADJUST, instruction.status)
        assertTrue(instruction.headline.contains("dark", ignoreCase = true))
    }

    @Test
    fun `center mode locks when symmetric and centered`() {
        val coach = FramingCoachEngine()
        val instruction = coach.evaluate(
            coachMode = CoachMode.CENTER,
            scene = SceneFeatures(
                geometry = GeometryFeatures(
                    bilateralSymmetry = 0.86f,
                    saliencyCentroidX = 0.50f,
                    saliencyCentroidY = 0.50f,
                    saliencyConcentration = 0.6f
                )
            ),
            horizonTiltDegrees = 0.4f
        )
        assertEquals(CoachStatus.LOCKED, instruction.status)
        assertTrue(instruction.headline.contains("Centered", ignoreCase = true))
    }

    @Test
    fun `cluttered off-center objects do NOT auto-lock randomly`() {
        val coach = FramingCoachEngine()
        val cornerMonitor = NormalizedBox(left = 0.72f, top = 0.08f, right = 0.96f, bottom = 0.48f)
        val cornerCable = NormalizedBox(left = 0.05f, top = 0.70f, right = 0.25f, bottom = 0.90f)
        val instruction = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(objects = listOf(cornerMonitor, cornerCable)),
            horizonTiltDegrees = 0f
        )
        assertEquals(CoachStatus.SEARCHING, instruction.status)
        assertNull(instruction.trackedBox)
        assertTrue(instruction.headline.contains("Center subject", ignoreCase = true))
    }

    @Test
    fun `centered object is acquired and stays sticky when larger clutter appears`() {
        val coach = FramingCoachEngine()
        val bottle = NormalizedBox(left = 0.44f, top = 0.35f, right = 0.56f, bottom = 0.65f)
        val bigMonitor = NormalizedBox(left = 0.68f, top = 0.10f, right = 0.98f, bottom = 0.55f)

        val f1 = coach.evaluate(
            coachMode = CoachMode.OBJECT,
            scene = SceneFeatures(objects = listOf(bottle, bigMonitor)),
            horizonTiltDegrees = 0f
        )
        val tracked1 = f1.trackedBox
        assertNotNull(tracked1)
        assertTrue(tracked1!!.left < 0.60f)

        val movedBottle = NormalizedBox(left = 0.34f, top = 0.35f, right = 0.46f, bottom = 0.65f)
        val f2 = coach.evaluate(
            coachMode = CoachMode.OBJECT,
            scene = SceneFeatures(objects = listOf(movedBottle, bigMonitor)),
            horizonTiltDegrees = 0f
        )
        val tracked2 = f2.trackedBox
        assertNotNull(tracked2)
        assertTrue("Expected sticky tracking to stay on bottle, got $tracked2", tracked2!!.right < 0.55f)
    }

    @Test
    fun `explicit user pin and zncc patch box override clutter`() {
        val coach = FramingCoachEngine()
        val smallCup = NormalizedBox(left = 0.12f, top = 0.55f, right = 0.24f, bottom = 0.75f)
        val bigBottle = NormalizedBox(left = 0.40f, top = 0.20f, right = 0.62f, bottom = 0.80f)

        val pinned = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(objects = listOf(smallCup, bigBottle)),
            horizonTiltDegrees = 0f,
            pendingPinPoint = NormPoint(0.18f, 0.65f)
        )
        assertTrue(pinned.isSubjectPinned)
        assertTrue(pinned.trackedBox != null && pinned.trackedBox.right < 0.30f)

        // Subsequent frame driven by ZNCC patch box even if ML Kit loses smallCup
        val znccBox = NormalizedBox(left = 0.15f, top = 0.52f, right = 0.29f, bottom = 0.68f)
        val trackedByPatch = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(objects = listOf(bigBottle)),
            horizonTiltDegrees = 0f,
            pinnedPatchBox = znccBox,
            isPatchTrackerActive = true
        )
        assertTrue(trackedByPatch.isSubjectPinned)
        assertTrue(trackedByPatch.trackedBox != null && trackedByPatch.trackedBox.right < 0.35f)

        // When pinned object temporarily leaves frame, coach holds pin cleanly without hopping to clutter
        val outOfView = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(objects = listOf(bigBottle)),
            horizonTiltDegrees = 0f,
            pinnedPatchBox = null,
            isPatchTrackerActive = true
        )
        assertTrue(outOfView.isSubjectPinned)
        assertNull(outOfView.trackedBox)
        assertTrue(outOfView.headline.contains("out of view", ignoreCase = true))

        // Object returns -> immediately resumes tracking
        val returned = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(objects = listOf(bigBottle)),
            horizonTiltDegrees = 0f,
            pinnedPatchBox = znccBox,
            isPatchTrackerActive = true
        )
        assertTrue(returned.isSubjectPinned)
        assertTrue(returned.trackedBox != null && returned.trackedBox.right < 0.35f)

        // Clear pin restores unpinned tracking
        val cleared = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(objects = listOf(smallCup, bigBottle)),
            horizonTiltDegrees = 0f,
            clearPinNonce = 1,
            isPatchTrackerActive = false
        )
        assertFalse(cleared.isSubjectPinned)
        assertTrue(cleared.trackedBox != null && cleared.trackedBox.right > 0.50f)
    }
}
