package com.sightline.app.ai

import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GeometryFeatureExtractorTest {

    @Test
    fun `high bilateral symmetry for horizontally mirrored pattern`() {
        val w = 96
        val h = 96
        val buf = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w / 2) {
                val v = ((x * 5 + y * 3) % 200 + 25).toByte()
                buf[y * w + x] = v
                buf[y * w + (w - 1 - x)] = v
            }
        }
        val f = GeometryFeatureExtractor.extract(buf, w, h)
        assertTrue("Expected bilateralSymmetry > 0.90, got ${f.bilateralSymmetry}", f.bilateralSymmetry > 0.90f)
    }

    @Test
    fun `detects strong horizontal horizon split at expected height`() {
        val w = 96
        val h = 96
        val buf = ByteArray(w * h)
        val splitY = (h * 0.38f).toInt()
        for (y in 0 until h) {
            val valByte = (if (y < splitY) 220 else 45).toByte()
            for (x in 0 until w) {
                buf[y * w + x] = valByte
            }
        }
        val f = GeometryFeatureExtractor.extract(buf, w, h)
        assertTrue("Expected horizonStrength > 0.55, got ${f.horizonStrength}", f.horizonStrength > 0.55f)
        assertTrue("Expected horizonY near 0.38, got ${f.horizonY}", abs(f.horizonY - 0.38f) < 0.05f)
    }

    @Test
    fun `detects diagonal edges and slope polarity`() {
        val w = 96
        val h = 96
        val bufPos = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                // Stripes along x + y = const (/ diagonal)
                val stripe = ((x + y) / 10) % 2
                bufPos[y * w + x] = (if (stripe == 0) 210 else 35).toByte()
            }
        }
        val f = GeometryFeatureExtractor.extract(bufPos, w, h)
        assertTrue("Expected diagonalEnergyRatio > 0.55, got ${f.diagonalEnergyRatio}", f.diagonalEnergyRatio > 0.55f)
        assertTrue("Expected dominantDiagonalPositive = true", f.dominantDiagonalPositive)
    }

    @Test
    fun `detects converging leading lines and dark frame-in-frame border`() {
        val w = 96
        val h = 96
        // Dark outer frame around bright interior
        val frameBuf = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val inside = x in 16 until (w - 16) && y in 16 until (h - 16)
                frameBuf[y * w + x] = (if (inside) 200 else 20).toByte()
            }
        }
        val frameFeatures = GeometryFeatureExtractor.extract(frameBuf, w, h)
        assertTrue("Expected borderFrameContrast > 0.55, got ${frameFeatures.borderFrameContrast}", frameFeatures.borderFrameContrast > 0.55f)

        // Converging V-road in lower half
        val roadBuf = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val inRoad = y > h / 3 && abs(x - w / 2) < ((y - h / 3) * 0.6f)
                roadBuf[y * w + x] = (if (inRoad) 190 else 40).toByte()
            }
        }
        val roadFeatures = GeometryFeatureExtractor.extract(roadBuf, w, h)
        assertTrue("Expected convergingLinesScore > 0.30, got ${roadFeatures.convergingLinesScore}", roadFeatures.convergingLinesScore > 0.30f)
    }

    @Test
    fun `exclusion mask suppresses drawn overlay grid from creating false horizon`() {
        val w = 96
        val h = 96
        val blankWithGrid = ByteArray(w * h) { 100.toByte() }
        // Paint bright white Rule of Thirds lines directly onto the blank frame
        val y1 = h / 3
        val y2 = (2 * h) / 3
        for (x in 0 until w) {
            blankWithGrid[y1 * w + x] = 250.toByte()
            blankWithGrid[y2 * w + x] = 250.toByte()
        }

        val unmasked = GeometryFeatureExtractor.extract(blankWithGrid, w, h, exclusionMask = null)
        val mask = CompositionGeometry.buildOverlayExclusionMask(
            CompositionGeometry.generate(CompositionRule.RULE_OF_THIRDS),
            w,
            h,
            marginPx = 3
        )
        val masked = GeometryFeatureExtractor.extract(blankWithGrid, w, h, exclusionMask = mask)

        assertTrue("Unmasked grid created horizon energy", unmasked.horizonStrength > 0.30f)
        assertTrue("Masked grid suppressed horizon energy", masked.horizonStrength < 0.05f)
    }

    @Test
    fun `hud exclusion mask suppresses center horizon level bar`() {
        val w = 120
        val h = 160
        val blankWithLevelBar = ByteArray(w * h) { 90.toByte() }
        val cy = (h - 1) / 2
        val barHalf = (0.042f * w).toInt()
        val cx = (w - 1) / 2
        for (x in (cx - barHalf)..(cx + barHalf)) {
            blankWithLevelBar[cy * w + x] = 250.toByte()
        }

        val unmasked = GeometryFeatureExtractor.extract(blankWithLevelBar, w, h, exclusionMask = null)
        val mask = CompositionGeometry.applyHudExclusionMask(
            baseMask = null,
            width = w,
            height = h,
            showHorizonLevel = true,
            horizonTiltDegrees = 0f,
            coaching = null,
            aiSuggestEnabled = false
        )
        val masked = GeometryFeatureExtractor.extract(blankWithLevelBar, w, h, exclusionMask = mask)

        assertTrue("Unmasked level bar created edge energy", unmasked.horizonStrength > 0.02f)
        assertTrue("Masked level bar suppressed horizon energy", masked.horizonStrength < 0.001f)
    }
}
