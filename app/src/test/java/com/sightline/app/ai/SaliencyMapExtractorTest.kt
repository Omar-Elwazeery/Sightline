package com.sightline.app.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class SaliencyMapExtractorTest {

    @Test
    fun peaksOnDistinctColoredSubjectRegardlessOfVerticalPosition() {
        val w = 120
        val h = 150
        val luma = ByteArray(w * h) { 70.toByte() }
        val argb = IntArray(w * h) { 0xFF464646.toInt() }

        // Vivid glowing amber pocket at upper-right (0.72, 0.25)
        val cx = (w * 0.72f).toInt()
        val cy = (h * 0.25f).toInt()
        for (y in (cy - 12)..(cy + 12)) {
            for (x in (cx - 12)..(cx + 12)) {
                luma[y * w + x] = 190.toByte()
                argb[y * w + x] = 0xFFF5A623.toInt()
            }
        }

        val map = SaliencyMapExtractor.extract(luma, argb, w, h)
        val targetSal = map.sampleRegionMean(0.72f, 0.25f)
        val bgSal = map.sampleRegionMean(0.25f, 0.75f)
        assertTrue("Expected target saliency ($targetSal) >> background ($bgSal)", targetSal > bgSal + 0.35f)
    }

    @Test
    fun uniformFlatFrame_producesNearZeroSaliency() {
        val w = 80
        val h = 100
        val luma = ByteArray(w * h) { 100.toByte() }
        val argb = IntArray(w * h) { 0xFF646464.toInt() }
        val map = SaliencyMapExtractor.extract(luma, argb, w, h)
        assertTrue(map.sampleRegionMean(0.5f, 0.5f) < 0.05f)
    }
}
