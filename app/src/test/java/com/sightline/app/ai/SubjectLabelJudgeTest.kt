package com.sightline.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubjectLabelJudgeTest {

    @Test
    fun personEvidenceNeedsConfidentHumanLabel() {
        assertTrue(SubjectLabelJudge.hasPersonEvidence(listOf(SceneLabel("Selfie", 0.8f))))
        assertFalse(SubjectLabelJudge.hasPersonEvidence(listOf(SceneLabel("Selfie", 0.4f))))
        assertFalse(SubjectLabelJudge.hasPersonEvidence(listOf(SceneLabel("Desk", 0.9f))))
    }

    @Test
    fun foregroundMaskAloneNoLongerYieldsPortrait() {
        val w = 120
        val h = 160
        val luma = ByteArray(w * h) { 60.toByte() }
        val argb = IntArray(w * h) { 0xFF3C3C3C.toInt() }
        // Bright textured block in the upper-right (a "monitor")
        for (y in 30 until 80) for (x in 70 until 110) {
            val c = if ((x + y) % 2 == 0) 230 else 90
            luma[y * w + x] = c.toByte()
            argb[y * w + x] = (0xFF shl 24) or (c shl 16) or (c shl 8) or c
        }
        // Segmenter claims the whole frame is "foreground" with high confidence
        val mask = FloatArray(32 * 32) { 0.9f }
        val scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 70f))
        val recs = WholeFrameHunter.huntTopCandidates(
            luma, argb, w, h, scene, maxCandidates = 3,
            foregroundMask = mask, maskWidth = 32, maskHeight = 32
        )
        assertTrue(recs.isNotEmpty())
        recs.forEach { assertNotEquals("Portrait", it.styleTag) }
    }
}
