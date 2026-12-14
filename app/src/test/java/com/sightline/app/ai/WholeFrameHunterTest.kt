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
}
