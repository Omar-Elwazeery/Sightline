package com.sightline.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SalientSubjectExtractorTest {

    @Test
    fun extractsCleanCenteredSubjectWithHighSeparation() {
        val w = 64
        val h = 64
        val mask = FloatArray(w * h) { 0.04f }
        // Clean subject near upper-left thirds intersection (14..28, 14..32)
        for (y in 14..32) {
            for (x in 14..28) {
                mask[y * w + x] = 0.92f
            }
        }

        val m = SalientSubjectExtractor.extract(mask, w, h)
        assertNotNull(m.primaryBox)
        assertNotNull(m.centroid)
        assertTrue("Expected high separation, got ${m.separationScore}", m.separationScore > 0.75f)
        assertTrue("Expected zero border cut, got ${m.borderCutFraction}", m.borderCutFraction < 0.05f)
        assertNull("Expected no clutter side, got ${m.clutterSide}", m.clutterSide)
        assertEquals(21f / 63f, m.centroid!!.x, 0.04f)
        assertEquals(23f / 63f, m.centroid.y, 0.04f)
    }

    @Test
    fun detectsBorderCutWhenPrimarySubjectMeetsFrameEdge() {
        val w = 64
        val h = 64
        val mask = FloatArray(w * h) { 0.02f }
        // Large subject cut off along the top & left edges
        for (y in 0..24) {
            for (x in 0..24) {
                mask[y * w + x] = 0.95f
            }
        }

        val m = SalientSubjectExtractor.extract(mask, w, h)
        assertNotNull(m.primaryBox)
        assertTrue("Expected strong borderCutFraction, got ${m.borderCutFraction}", m.borderCutFraction >= 0.35f)
    }

    @Test
    fun detectsRightEdgePeripheralClutter() {
        val w = 64
        val h = 64
        val mask = FloatArray(w * h) { 0.02f }
        // Primary subject in interior (16..34, 18..42)
        for (y in 18..42) {
            for (x in 16..34) {
                mask[y * w + x] = 0.95f
            }
        }
        // Competing bright distraction along the right margin (56..63, 10..54)
        for (y in 10..54) {
            for (x in 56..63) {
                mask[y * w + x] = 0.85f
            }
        }

        val m = SalientSubjectExtractor.extract(mask, w, h)
        assertEquals("right", m.clutterSide)
        assertTrue("Expected noticeable edgeClutterScore, got ${m.edgeClutterScore}", m.edgeClutterScore >= 0.25f)
    }
}
