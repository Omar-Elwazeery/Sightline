package com.sightline.app.ai

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WholeFrameHunterTest {

    @Test
    fun discoversOffCenterHighContrastSubjectInInteriorZone() {
        val w = 120
        val h = 160
        val luma = ByteArray(w * h) { 40.toByte() }
        val argb = IntArray(w * h) { 0xFF282828.toInt() }

        // Place a bright saturated object around (0.28, 0.30)
        val cx = (w * 0.28f).toInt()
        val cy = (h * 0.30f).toInt()
        for (y in (cy - 12)..(cy + 12)) {
            for (x in (cx - 12)..(cx + 12)) {
                val checker = if ((x + y) % 2 == 0) 240 else 70
                luma[y * w + x] = checker.toByte()
                argb[y * w + x] = (0xFF shl 24) or (checker shl 16) or (30 shl 8) or 30
            }
        }

        val scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 60f))
        val rec = WholeFrameHunter.hunt(luma, argb, w, h, scene)
        assertNotNull(rec)
        assertTrue(rec!!.subjectPoint.x in 0.18f..0.82f)
        assertTrue(rec.subjectPoint.y in 0.18f..0.82f)
        assertTrue(rec.subjectPoint.x < 0.45f)
        assertTrue(rec.suggestedZoomRatio in 1.2f..3.5f)
    }

    @Test
    fun returnsNullOnPitchDarkUniformScene() {
        val w = 64
        val h = 64
        val luma = ByteArray(w * h) { 5.toByte() }
        val argb = IntArray(w * h) { 0xFF050505.toInt() }
        val scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 5f))
        assertNull(WholeFrameHunter.hunt(luma, argb, w, h, scene))
    }

    @Test
    fun isolatedSubject_beatsRepetitiveClutterPatch() {
        val w = 160
        val h = 200
        // Clean mid-dark background
        val luma = ByteArray(w * h) { 42.toByte() }
        val argb = IntArray(w * h) { 0xFF2A2A2A.toInt() }

        // Large noisy repetitive clutter texture covering the entire bottom-right quadrant (x >= 0.45, y >= 0.50)
        for (y in (h / 2) until h) {
            for (x in (w * 45 / 100) until w) {
                val c = if ((x + y) % 2 == 0) 210 else 30
                luma[y * w + x] = c.toByte()
                argb[y * w + x] = (0xFF shl 24) or (c shl 16) or (c shl 8) or c
            }
        }

        // Clean isolated warm subject at upper-left (0.28, 0.30) surrounded by quiet negative space
        val sx = (w * 0.28f).toInt()
        val sy = (h * 0.30f).toInt()
        for (y in (sy - 10)..(sy + 10)) {
            for (x in (sx - 10)..(sx + 10)) {
                val r = 225
                val g = 165
                val b = 125
                val lv = ((77 * r + 150 * g + 29 * b) ushr 8)
                luma[y * w + x] = lv.toByte()
                argb[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 85f))
        val rec = WholeFrameHunter.hunt(luma, argb, w, h, scene)
        assertNotNull(rec)
        assertTrue(
            "Expected isolated subject near (0.28, 0.30), got (${rec!!.subjectPoint.x}, ${rec.subjectPoint.y})",
            rec.subjectPoint.x < 0.45f && rec.subjectPoint.y < 0.48f
        )
    }

    @Test
    fun vividLuminousPocket_competesFairlyAgainstDullBackgroundObjectSlab() {
        val w = 160
        val h = 200
        // Neutral twilight backdrop
        val luma = ByteArray(w * h) { 55.toByte() }
        val argb = IntArray(w * h) { 0xFF373737.toInt() }

        // Smooth vivid sunset / glowing light pocket in upper-left (0.30, 0.26) — low sharp edges, rich color/light
        val lx = (w * 0.30f).toInt()
        val ly = (h * 0.26f).toInt()
        for (y in (ly - 14)..(ly + 14)) {
            for (x in (lx - 14)..(lx + 14)) {
                val dist = kotlin.math.hypot((x - lx).toDouble(), (y - ly).toDouble()).toFloat()
                val t = (1f - dist / 18f).coerceIn(0f, 1f)
                val r = (70 + t * 180).toInt().coerceIn(0, 255)
                val g = (55 + t * 95).toInt().coerceIn(0, 255)
                val b = (50 - t * 20).toInt().coerceIn(0, 255)
                luma[y * w + x] = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
                argb[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        // Large dull gray building slab detected by ML Kit in lower-right
        val dullBuilding = NormalizedBox(left = 0.40f, top = 0.48f, right = 0.96f, bottom = 0.96f)
        val scene = SceneFeatures(
            objects = listOf(dullBuilding),
            geometry = GeometryFeatures(meanLuma = 75f)
        )
        val top = WholeFrameHunter.huntTopCandidates(luma, argb, w, h, scene, maxCandidates = 3)
        assertTrue("Expected at least 1 candidate", top.isNotEmpty())
        val first = top.first()
        assertTrue(
            "Vivid glowing pocket should beat dull building slab; got (${first.subjectPoint.x}, ${first.subjectPoint.y})",
            first.subjectPoint.y < 0.45f
        )
    }

    private fun blankScene(w: Int, h: Int, gray: Int): Pair<ByteArray, IntArray> {
        val luma = ByteArray(w * h) { gray.toByte() }
        val argb = IntArray(w * h) { (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray }
        return luma to argb
    }

    private fun paintBlock(
        luma: ByteArray, argb: IntArray, w: Int,
        fx: Float, fy: Float, half: Int, r: Int, g: Int, b: Int, h: Int
    ) {
        val cx = (w * fx).toInt()
        val cy = (h * fy).toInt()
        val lv = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
        val px = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        for (y in (cy - half)..(cy + half)) {
            for (x in (cx - half)..(cx + half)) {
                luma[y * w + x] = lv
                argb[y * w + x] = px
            }
        }
    }

    @Test
    fun skinTonedSurface_isNotCalledPortraitWithoutPersonEvidence() {
        val w = 160
        val h = 200
        val (luma, argb) = blankScene(w, h, 45)
        // Beige / skin-toned patch (sand, wood, brick) with no face and no person label
        paintBlock(luma, argb, w, 0.30f, 0.32f, 12, 225, 165, 125, h)

        val rec = WholeFrameHunter.hunt(luma, argb, w, h, SceneFeatures(geometry = GeometryFeatures(meanLuma = 60f)))
        assertNotNull(rec)
        assertTrue("Expected a non-portrait style, got ${rec!!.styleTag}", rec.styleTag != "Portrait")
    }

    @Test
    fun suggestedZoom_followsSubjectSize() {
        val w = 160
        val h = 200

        val (smallLuma, smallArgb) = blankScene(w, h, 45)
        paintBlock(smallLuma, smallArgb, w, 0.34f, 0.34f, 6, 230, 120, 40, h)
        val small = WholeFrameHunter.hunt(smallLuma, smallArgb, w, h, SceneFeatures(geometry = GeometryFeatures(meanLuma = 50f)))

        val (bigLuma, bigArgb) = blankScene(w, h, 45)
        paintBlock(bigLuma, bigArgb, w, 0.34f, 0.34f, 17, 230, 120, 40, h)
        val big = WholeFrameHunter.hunt(bigLuma, bigArgb, w, h, SceneFeatures(geometry = GeometryFeatures(meanLuma = 60f)))

        assertNotNull(small)
        assertNotNull(big)
        assertTrue(
            "Small subject should get more zoom than a big one (small=${small!!.suggestedZoomRatio}, big=${big!!.suggestedZoomRatio})",
            small.suggestedZoomRatio > big.suggestedZoomRatio
        )
    }

    @Test
    fun detectedObject_doesNotWinOnDetectionAlone() {
        val w = 160
        val h = 200
        val (luma, argb) = blankScene(w, h, 50)
        // Vivid isolated subject the detector missed
        paintBlock(luma, argb, w, 0.30f, 0.30f, 12, 240, 150, 30, h)
        // Detector box over a flat, featureless area (e.g. a plain parked car body in shadow)
        val flatObject = NormalizedBox(left = 0.55f, top = 0.58f, right = 0.80f, bottom = 0.80f)

        val scene = SceneFeatures(objects = listOf(flatObject), geometry = GeometryFeatures(meanLuma = 60f))
        val rec = WholeFrameHunter.hunt(luma, argb, w, h, scene)
        assertNotNull(rec)
        assertTrue(
            "Vivid spot should beat a flat detection; got (${rec!!.subjectPoint.x}, ${rec.subjectPoint.y})",
            rec.subjectPoint.x < 0.45f && rec.subjectPoint.y < 0.45f
        )
    }

    @Test
    fun prominentFace_stillLeads() {
        val w = 160
        val h = 200
        val (luma, argb) = blankScene(w, h, 50)
        // Moderately colorful spot elsewhere
        paintBlock(luma, argb, w, 0.70f, 0.70f, 10, 60, 150, 200, h)
        // Skin-toned face region at upper-left third
        paintBlock(luma, argb, w, 0.33f, 0.34f, 18, 225, 165, 125, h)
        val face = NormalizedBox(left = 0.22f, top = 0.25f, right = 0.44f, bottom = 0.43f)

        val scene = SceneFeatures(faces = listOf(face), geometry = GeometryFeatures(meanLuma = 70f))
        val rec = WholeFrameHunter.hunt(luma, argb, w, h, scene)
        assertNotNull(rec)
        assertTrue("Expected Portrait, got ${rec!!.styleTag}", rec.styleTag == "Portrait")
        assertTrue(rec.subjectPoint.x < 0.45f)
    }

    @Test
    fun featurelessScene_doesNotPadIdeasWithFiller() {
        val w = 160
        val h = 200
        val (luma, argb) = blankScene(w, h, 60)
        // One clear standout; everything else is flat
        paintBlock(luma, argb, w, 0.30f, 0.30f, 11, 235, 80, 60, h)

        val ideas = WholeFrameHunter.huntTopCandidates(
            luma, argb, w, h, SceneFeatures(geometry = GeometryFeatures(meanLuma = 65f)), maxCandidates = 3
        )
        assertTrue("Expected the standout first", ideas.isNotEmpty() && ideas.first().subjectPoint.x < 0.45f)
        assertTrue("Expected no filler ideas from flat wall, got ${ideas.size}", ideas.size == 1)
    }

    @Test
    fun huntTopCandidates_returnsSpatiallyDistinctFramingIdeas() {
        val w = 160
        val h = 200
        val luma = ByteArray(w * h) { 45.toByte() }
        val argb = IntArray(w * h) { 0xFF2D2D2D.toInt() }

        fun paintSpot(fx: Float, fy: Float, r: Int, g: Int, b: Int) {
            val cx = (w * fx).toInt()
            val cy = (h * fy).toInt()
            val lv = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
            val px = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            for (y in (cy - 10)..(cy + 10)) {
                for (x in (cx - 10)..(cx + 10)) {
                    luma[y * w + x] = lv
                    argb[y * w + x] = px
                }
            }
        }
        paintSpot(0.25f, 0.25f, 240, 140, 40)
        paintSpot(0.75f, 0.30f, 50, 210, 230)
        paintSpot(0.50f, 0.76f, 235, 70, 140)

        val scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 75f))
        val ideas = WholeFrameHunter.huntTopCandidates(luma, argb, w, h, scene, maxCandidates = 3)
        assertTrue("Expected 3 distinct framing ideas, got ${ideas.size}", ideas.size == 3)
        for (i in ideas.indices) {
            for (j in i + 1 until ideas.size) {
                val d = kotlin.math.hypot(
                    (ideas[i].subjectPoint.x - ideas[j].subjectPoint.x).toDouble(),
                    (ideas[i].subjectPoint.y - ideas[j].subjectPoint.y).toDouble()
                )
                assertTrue("Expected candidates $i and $j to be >= 0.24 apart, got $d", d >= 0.239)
            }
        }
    }
}
