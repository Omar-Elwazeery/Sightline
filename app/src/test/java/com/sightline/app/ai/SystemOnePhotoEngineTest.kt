package com.sightline.app.ai

import com.sightline.app.domain.DiagnosticKind
import com.sightline.app.domain.NormPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemOnePhotoEngineTest {

    @Test
    fun nimaAestheticCalibrationSpansFullDynamicRangeMonotonically() {
        val weak = NimaDistribution(mean = 4.0f, std = 1.2f, highProb = 0.03f)
        val average = NimaDistribution(mean = 5.15f, std = 1.2f, highProb = 0.14f)
        val strong = NimaDistribution(mean = 5.85f, std = 1.1f, highProb = 0.30f)
        val portfolio = NimaDistribution(mean = 6.55f, std = 1.0f, highProb = 0.48f)

        val sWeak = SystemOnePhotoEngine.calibrateNimaAesthetic(weak)
        val sAvg = SystemOnePhotoEngine.calibrateNimaAesthetic(average)
        val sStrong = SystemOnePhotoEngine.calibrateNimaAesthetic(strong)
        val sPort = SystemOnePhotoEngine.calibrateNimaAesthetic(portfolio)

        assertTrue("Weak ($sWeak) should be < 30", sWeak < 30)
        assertTrue("Average ($sAvg) should sit in 40..60", sAvg in 40..60)
        assertTrue("Strong ($sStrong) should sit in 70..88", sStrong in 70..88)
        assertTrue("Portfolio ($sPort) should be >= 90", sPort >= 90)
        assertTrue(sWeak < sAvg && sAvg < sStrong && sStrong < sPort)
    }

    @Test
    fun parseDistributionHandlesProbabilitiesAndLogits() {
        val probs = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0.5f, 0.5f, 0f, 0f)
        val dist = LiteRtSystemOneModels.parseDistribution(probs)
        assertEquals(7.5f, dist.mean, 0.01f)
        assertEquals(1.0f, dist.highProb, 0.01f)

        val logits = floatArrayOf(-2f, -2f, -2f, -1f, 0f, 1f, 3f, 2f, 0f, -1f)
        val fromLogits = LiteRtSystemOneModels.parseDistribution(logits)
        assertTrue("Logit mean should be near 7: ${fromLogits.mean}", fromLogits.mean in 6.5f..7.8f)
        assertTrue("Logit highProb should be high: ${fromLogits.highProb}", fromLogits.highProb > 0.7f)
    }

    @Test
    fun strongBalancedShotSignificantlyOutscoresFlawedSnapshot() {
        val goodReport = SystemOnePhotoEngine.scoreFromSignals(
            aesthetic = NimaDistribution(mean = 6.2f, std = 1.1f, highProb = 0.40f),
            technical = NimaDistribution(mean = 6.0f, std = 1.1f, highProb = 0.35f),
            salient = SalientSubjectMetrics(
                primaryBox = NormalizedBox(0.22f, 0.20f, 0.46f, 0.54f),
                centroid = NormPoint(1f / 3f, 1f / 3f),
                separationScore = 0.86f,
                borderCutFraction = 0.0f,
                edgeClutterScore = 0.05f,
                areaFraction = 0.16f,
                peakSaliency = 0.95f
            ),
            geometry = GeometryFeatures(meanLuma = 128f, saliencyConcentration = 0.75f),
            light = PhotoLightColorStats(
                meanLuma = 126f,
                lumaStd = 54f,
                highlightClipFraction = 0.01f,
                shadowClipFraction = 0.02f,
                meanSaturation = 0.34f,
                sharpnessScore = 0.85f
            ),
            horizonTiltDegrees = 0.4f
        )

        val badReport = SystemOnePhotoEngine.scoreFromSignals(
            aesthetic = NimaDistribution(mean = 4.2f, std = 1.5f, highProb = 0.04f),
            technical = NimaDistribution(mean = 4.1f, std = 1.5f, highProb = 0.03f),
            salient = SalientSubjectMetrics(
                primaryBox = NormalizedBox(0.0f, 0.0f, 0.32f, 0.36f),
                centroid = NormPoint(0.14f, 0.16f),
                separationScore = 0.25f,
                borderCutFraction = 0.55f,
                edgeClutterScore = 0.50f,
                clutterSide = "right",
                areaFraction = 0.12f,
                peakSaliency = 0.80f
            ),
            geometry = GeometryFeatures(meanLuma = 195f, saliencyConcentration = 0.22f),
            light = PhotoLightColorStats(
                meanLuma = 198f,
                lumaStd = 24f,
                highlightClipFraction = 0.24f,
                shadowClipFraction = 0.01f,
                meanSaturation = 0.18f,
                subjectLumaDelta = -52f,
                sharpnessScore = 0.20f
            ),
            horizonTiltDegrees = 4.2f
        )

        assertTrue(
            "Expected good (${goodReport.overallScore}) to beat flawed (${badReport.overallScore}) by >= 35 pts",
            goodReport.overallScore - badReport.overallScore >= 35
        )
        assertTrue("Good shot should be >= 80, got ${goodReport.overallScore}", goodReport.overallScore >= 80)
        assertTrue("Flawed shot should be <= 45, got ${badReport.overallScore}", badReport.overallScore <= 45)
        assertTrue(badReport.diagnostics.any { it.kind == DiagnosticKind.FIX && it.title.contains("Horizon") })
        assertNotNull(badReport.autoDevelop)
        assertTrue("Clipped highlights should trigger negative highlight recovery", badReport.autoDevelop!!.highlights < -0.2f)
    }

    @Test
    fun wholeFrameHunterReranksByNeuralAestheticScorerAndAttachesPredictedScore() {
        val w = 120
        val h = 160
        val luma = ByteArray(w * h) { 90.toByte() }
        val argb = IntArray(w * h) { (0xFF shl 24) or (90 shl 16) or (90 shl 8) or 90 }

        // Place two equally strong visual spots: one left-upper, one right-lower
        fun paintSpot(cx: Int, cy: Int) {
            for (y in (cy - 10)..(cy + 10)) {
                for (x in (cx - 10)..(cx + 10)) {
                    val v = if ((x + y) % 2 == 0) 225 else 30
                    luma[y * w + x] = v.toByte()
                    argb[y * w + x] = (0xFF shl 24) or (v shl 16) or (40 shl 8) or 40
                }
            }
        }
        paintSpot(34, 48)
        paintSpot(86, 112)

        val scene = SceneFeatures(geometry = GeometryFeatures(meanLuma = 95f))
        val results = WholeFrameHunter.huntTopCandidates(
            luma = luma,
            argb = argb,
            width = w,
            height = h,
            scene = scene,
            maxCandidates = 2,
            cropAestheticScorer = { cropBox ->
                // Favor the right-lower candidate aesthetically
                val cx = (cropBox.left + cropBox.right) * 0.5f
                if (cx > 0.5f) 93 else 42
            }
        )

        assertTrue("Expected at least 2 Hunt candidates, got ${results.size}", results.size >= 2)
        assertTrue("Aesthetically stronger right candidate should rank #1", results.first().subjectPoint.x > 0.5f)
        assertNotNull("Expected predictedScore on #1 candidate", results.first().predictedScore)
        assertTrue("Expected #1 predictedScore > #2", results[0].predictedScore!! > results[1].predictedScore!!)
    }
}
