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

    @Test
    fun `hunt directed target bridges brief interior blur without flashing out of view`() {
        val coach = FramingCoachEngine()
        val rec = com.sightline.app.domain.HuntRecommendation(
            subjectPoint = NormPoint(0.50f, 0.50f),
            box = com.sightline.app.domain.NormBox(0.40f, 0.40f, 0.60f, 0.60f),
            suggestedZoomRatio = 1.6f,
            styleTag = "Subject",
            headline = "Isolate subject"
        )
        val initial = coach.evaluate(
            coachMode = CoachMode.AUTO,
            scene = SceneFeatures(),
            horizonTiltDegrees = 0f,
            pinnedPatchBox = NormalizedBox(0.40f, 0.40f, 0.60f, 0.60f),
            isPatchTrackerActive = true,
            huntRecommendation = rec
        )
        assertEquals(CoachStatus.LOCKED, initial.status)

        // 3 consecutive AF/zoom blur frames while target is centered inside interior -> holds lock cleanly
        repeat(3) {
            val bridged = coach.evaluate(
                coachMode = CoachMode.AUTO,
                scene = SceneFeatures(),
                horizonTiltDegrees = 0f,
                pinnedPatchBox = null,
                isPatchTrackerActive = true
            )
            assertNotNull("Expected grace frame to hold target box", bridged.trackedBox)
            assertFalse("Must not flash out of view during brief interior blur", bridged.headline.contains("out of view", ignoreCase = true))
        }

        // After grace expires (frame 5), emits Subject out of view
        coach.evaluate(CoachMode.AUTO, SceneFeatures(), 0f, pinnedPatchBox = null, isPatchTrackerActive = true)
        val lost = coach.evaluate(CoachMode.AUTO, SceneFeatures(), 0f, pinnedPatchBox = null, isPatchTrackerActive = true)
        assertNull(lost.trackedBox)
        assertTrue(lost.headline.contains("out of view", ignoreCase = true))
    }

    @Test
    fun `off-center building slab does NOT hijack auto away from landscape horizon`() {
        val coach = FramingCoachEngine()
        val sideBuilding = NormalizedBox(left = 0.65f, top = 0.30f, right = 0.98f, bottom = 0.85f)
        val scene = SceneFeatures(
            objects = listOf(sideBuilding),
            geometry = GeometryFeatures(
                horizonStrength = 0.55f,
                horizonY = 0.48f,
                upperRegionInterest = 0.72f,
                lowerRegionInterest = 0.25f
            )
        )
        // Auto mode transitions cleanly to Landscape in 2 frames instead of hijacking to Object
        coach.evaluate(CoachMode.AUTO, scene, horizonTiltDegrees = 0f)
        val second = coach.evaluate(CoachMode.AUTO, scene, horizonTiltDegrees = 0f)
        assertEquals("Landscape", second.modeTag)
        assertEquals(2f / 3f, second.horizonTargetY ?: 0f, 0.02f)
    }

    @Test
    fun `landscape horizon favors whichever half has richer visual content symmetrically`() {
        val coach = FramingCoachEngine()
        val upperRich = coach.evaluate(
            coachMode = CoachMode.LANDSCAPE,
            scene = SceneFeatures(
                geometry = GeometryFeatures(
                    horizonStrength = 0.60f,
                    horizonY = 0.40f,
                    upperRegionInterest = 0.75f,
                    lowerRegionInterest = 0.25f
                )
            ),
            horizonTiltDegrees = 0f
        )
        assertEquals(2f / 3f, upperRich.horizonTargetY ?: 0f, 0.02f)
        assertTrue(upperRich.headline.contains("Tilt up", ignoreCase = true))

        val lowerRich = coach.evaluate(
            coachMode = CoachMode.LANDSCAPE,
            scene = SceneFeatures(
                geometry = GeometryFeatures(
                    horizonStrength = 0.60f,
                    horizonY = 0.60f,
                    upperRegionInterest = 0.20f,
                    lowerRegionInterest = 0.74f
                )
            ),
            horizonTiltDegrees = 0f
        )
        assertEquals(1f / 3f, lowerRich.horizonTargetY ?: 0f, 0.02f)
        assertTrue(lowerRich.headline.contains("Tilt down", ignoreCase = true))
    }

    @Test
    fun `geometry extractor measures upper and lower region interest symmetrically`() {
        val w = 80
        val h = 100
        // Frame A: rich vibrant upper half, flat dark lower half
        val lumaA = ByteArray(w * h)
        val argbA = IntArray(w * h)
        // Frame B: flat dark upper half, rich vibrant lower half (exact vertical mirror)
        val lumaB = ByteArray(w * h)
        val argbB = IntArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val richR = if ((x / 3 + y / 3) % 2 == 0) 245 else 110
                val richG = if ((x / 4) % 2 == 0) 140 else 45
                val richB = 30
                val richL = ((77 * richR + 150 * richG + 29 * richB) ushr 8).toByte()
                val richP = (0xFF shl 24) or (richR shl 16) or (richG shl 8) or richB
                val flatL = 40.toByte()
                val flatP = 0xFF282828.toInt()
                if (y < h / 2) {
                    lumaA[y * w + x] = richL; argbA[y * w + x] = richP
                    lumaB[y * w + x] = flatL; argbB[y * w + x] = flatP
                } else {
                    lumaA[y * w + x] = flatL; argbA[y * w + x] = flatP
                    lumaB[y * w + x] = richL; argbB[y * w + x] = richP
                }
            }
        }
        val geoA = GeometryFeatureExtractor.extract(lumaA, w, h, argb = argbA)
        val geoB = GeometryFeatureExtractor.extract(lumaB, w, h, argb = argbB)
        assertTrue("Upper-rich frame should score higher upper interest", geoA.upperRegionInterest > geoA.lowerRegionInterest + 0.15f)
        assertTrue("Lower-rich frame should score higher lower interest", geoB.lowerRegionInterest > geoB.upperRegionInterest + 0.15f)
    }
}
