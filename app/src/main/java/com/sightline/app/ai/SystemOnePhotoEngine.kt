package com.sightline.app.ai

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.sightline.app.domain.AutoDevelopSuggestion
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.DiagnosticKind
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.PhotoDiagnostic
import com.sightline.app.domain.PhotoScoreReport
import com.sightline.app.domain.PhotoSubScores
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PhotoLightColorStats(
    val meanLuma: Float = 128f,
    val lumaStd: Float = 48f,
    val highlightClipFraction: Float = 0f,
    val shadowClipFraction: Float = 0f,
    val meanSaturation: Float = 0.28f,
    val warmthBias: Float = 0f,          // -1 (cool) .. +1 (warm)
    val tintBias: Float = 0f,            // -1 (magenta) .. +1 (green)
    val subjectLumaDelta: Float = 0f,    // subjectMean - surroundMean (negative = backlit)
    val sharpnessScore: Float = 0.6f,    // 0..1 Laplacian edge crispness
    val p05Luma: Float? = null,          // 5th percentile luma (0..255)
    val p25Luma: Float? = null,          // 25th percentile luma (0..255)
    val p50Luma: Float? = null,          // median luma (0..255)
    val p95Luma: Float? = null           // 95th percentile luma (0..255)
)

/**
 * Deterministic, calibrated System-1 Photo Decision & Scoring Engine.
 *
 * Fuses:
 * 1. Google LiteRT NIMA Aesthetic (AVA human distribution) & Technical (TID2013) models
 * 2. U2-Netp salient subject mask metrics (separation, border cuts, edge clutter)
 * 3. Sightline's exact optical geometry, horizon tilt, and pixel colorimetry
 *
 * Unlike autoregressive LLM/VLM prompts that cluster scores around 75-82, empirical normal-CDF
 * calibration maps real-world photography cleanly across 0-100 with actionable diagnostics.
 */
object SystemOnePhotoEngine {

    // Empirical distribution parameters for NIMA MobileNetV2 on AVA / TID2013
    private const val AVA_MEAN = 5.15f
    private const val AVA_STD = 0.68f
    private const val TID_MEAN = 5.05f
    private const val TID_STD = 0.72f

    /**
     * Evaluates a full Bitmap (e.g. Darkroom post-shot or See/Take comparison frame) using
     * LiteRT NIMA Aesthetic + NIMA Technical + U2-Netp + Geometry + Colorimetry.
     */
    fun evaluateBitmap(
        bitmap: Bitmap,
        horizonTiltDegrees: Float = 0f,
        faces: List<NormalizedBox> = emptyList(),
        objects: List<NormalizedBox> = emptyList()
    ): PhotoScoreReport {
        val scaled = downscaleForAnalysis(bitmap, maxEdge = 360)
        val w = scaled.width
        val h = scaled.height
        val detectedFaces = faces.ifEmpty { detectFacesOffline(scaled, w, h) }
        val argb = IntArray(w * h)
        scaled.getPixels(argb, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) scaled.recycle()

        val luma = ByteArray(w * h)
        for (i in argb.indices) {
            val p = argb[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
        }

        val geometry = GeometryFeatureExtractor.extract(luma = luma, width = w, height = h, argb = argb)
        val signals = LiteRtSystemOneModels.runFull(
            argb = argb,
            width = w,
            height = h,
            includeTechnical = true,
            includeSaliency = true
        )
        val salientMetrics = if (signals.saliency != null) {
            SalientSubjectExtractor.extract(signals.saliency.mask, signals.saliency.width, signals.saliency.height)
        } else {
            val fallback = SaliencyMapExtractor.extract(luma, argb, w, h)
            SalientSubjectExtractor.extract(fallback.values, fallback.width, fallback.height)
        }
        val subjectBox = detectedFaces.firstOrNull() ?: salientMetrics.primaryBox ?: objects.firstOrNull()
        val lightStats = measureLightAndColor(luma, argb, w, h, subjectBox)

        return scoreFromSignals(
            aesthetic = signals.aesthetic,
            technical = signals.technical,
            salient = salientMetrics,
            geometry = geometry,
            light = lightStats,
            horizonTiltDegrees = horizonTiltDegrees,
            faces = detectedFaces,
            objects = objects
        )
    }

    private fun detectFacesOffline(bitmap: Bitmap, w: Int, h: Int): List<NormalizedBox> {
        return runCatching {
            val opts = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .build()
            val detector = FaceDetection.getClient(opts)
            var found = emptyList<NormalizedBox>()
            val latch = CountDownLatch(1)
            detector.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { list ->
                    found = list.map { face ->
                        val b = face.boundingBox
                        NormalizedBox(
                            left = (b.left.toFloat() / max(1, w)).coerceIn(0f, 1f),
                            top = (b.top.toFloat() / max(1, h)).coerceIn(0f, 1f),
                            right = (b.right.toFloat() / max(1, w)).coerceIn(0f, 1f),
                            bottom = (b.bottom.toFloat() / max(1, h)).coerceIn(0f, 1f)
                        )
                    }
                }
                .addOnCompleteListener { latch.countDown() }
            latch.await(260L, TimeUnit.MILLISECONDS)
            detector.close()
            found
        }.getOrDefault(emptyList())
    }

    /**
     * Pure JVM-testable scoring core fusing neural distributions, salient subject geometry,
     * light/color stats, and optical geometry into a calibrated 0-100 report.
     */
    fun scoreFromSignals(
        aesthetic: NimaDistribution?,
        technical: NimaDistribution?,
        salient: SalientSubjectMetrics,
        geometry: GeometryFeatures,
        light: PhotoLightColorStats,
        horizonTiltDegrees: Float = 0f,
        faces: List<NormalizedBox> = emptyList(),
        objects: List<NormalizedBox> = emptyList()
    ): PhotoScoreReport {
        val subjectBox = faces.firstOrNull() ?: salient.primaryBox ?: objects.firstOrNull()
        val subjectPt = when {
            faces.isNotEmpty() -> NormPoint(faces.first().centerX, faces.first().eyeLineY)
            salient.centroid != null -> salient.centroid
            objects.isNotEmpty() -> NormPoint(objects.first().centerX, objects.first().centerY)
            geometry.saliencyConcentration >= 0.24f -> NormPoint(geometry.saliencyCentroidX, geometry.saliencyCentroidY)
            else -> null
        }

        // 1. Composition & Balance (35%)
        val (bestRule, ruleAlignment) = evaluateBestCompositionRule(subjectPt, geometry)
        val separationComponent = if (salient.primaryBox != null) {
            salient.separationScore
        } else {
            geometry.saliencyConcentration.coerceIn(0f, 1f)
        }
        val sizeBalance = when {
            subjectBox == null -> 0.55f
            subjectBox.area in 0.06f..0.48f -> 1.0f
            subjectBox.area < 0.03f -> 0.45f
            subjectBox.area > 0.72f -> 0.50f
            else -> 0.78f
        }
        val horizonPenalty = (abs(horizonTiltDegrees) - 1.5f).coerceAtLeast(0f) * 0.055f
        val deadCenterHorizonPenalty = if (geometry.horizonStrength >= 0.32f && geometry.horizonY in 0.45f..0.55f && bestRule != CompositionRule.CENTER_SYMMETRY) {
            0.10f
        } else {
            0f
        }
        val borderCutPenalty = salient.borderCutFraction * 0.24f
        val clutterPenalty = salient.edgeClutterScore * 0.22f
        val headroomPenalty = if (faces.isNotEmpty() && faces.first().top < 0.05f) 0.14f else 0f

        val rawComp = (
            ruleAlignment * 0.42f +
                separationComponent * 0.30f +
                sizeBalance * 0.28f -
                horizonPenalty -
                deadCenterHorizonPenalty -
                borderCutPenalty -
                clutterPenalty -
                headroomPenalty
            ).coerceIn(0.08f, 0.99f)
        val compScore = (rawComp * 100f).roundToInt().coerceIn(5, 99)

        // 2. Light & Color (20%)
        val exposureComfort = 1f - (abs(light.meanLuma - 124f) / 118f).coerceIn(0f, 0.85f)
        val dynamicRange = (light.lumaStd / 58f).coerceIn(0.18f, 1f)
        val clipPenalty = (light.highlightClipFraction * 1.15f + light.shadowClipFraction * 0.85f).coerceIn(0f, 0.55f)
        val chromaComfort = when {
            light.meanSaturation in 0.16f..0.58f -> 0.95f
            light.meanSaturation < 0.08f -> 0.72f // monochrome/minimalist can still be strong
            light.meanSaturation > 0.78f -> 0.62f // oversaturated
            else -> 0.82f
        }
        val backlightPenalty = if (light.subjectLumaDelta < -42f) {
            ((-light.subjectLumaDelta - 42f) / 85f).coerceIn(0f, 0.28f)
        } else {
            0f
        }
        val rawLight = (
            exposureComfort * 0.34f +
                dynamicRange * 0.32f +
                chromaComfort * 0.34f -
                clipPenalty -
                backlightPenalty
            ).coerceIn(0.08f, 0.99f)
        val lightScore = (rawLight * 100f).roundToInt().coerceIn(5, 99)

        // 3. Aesthetic Appeal (30%) — Empirical CDF calibrated NIMA Aesthetic
        val aestheticScore = if (aesthetic != null) {
            calibrateNimaAesthetic(aesthetic)
        } else {
            ((compScore * 0.55f + lightScore * 0.45f)).roundToInt().coerceIn(10, 96)
        }

        // 4. Technical & Sharpness (15%) — Empirical CDF calibrated NIMA Technical + micro-contrast
        val techSharpness100 = (light.sharpnessScore * 100f).roundToInt().coerceIn(10, 98)
        val tiltTechPenalty = (abs(horizonTiltDegrees) * 2.4f).coerceAtMost(22f)
        val technicalScore = if (technical != null) {
            val nimaTech = calibrateNimaTechnical(technical)
            ((nimaTech * 0.72f + techSharpness100 * 0.28f) - tiltTechPenalty * 0.5f)
                .roundToInt().coerceIn(5, 99)
        } else {
            (techSharpness100 - tiltTechPenalty).roundToInt().coerceIn(5, 99)
        }

        val weightedOverall = (
            compScore * 0.35f +
                aestheticScore * 0.30f +
                lightScore * 0.20f +
                technicalScore * 0.15f
            ).roundToInt().coerceIn(5, 99)

        val confidence = computeConfidence(aesthetic, technical)
        val tier = tierForScore(weightedOverall)
        val diagnostics = buildDiagnostics(
            compScore = compScore,
            aestheticScore = aestheticScore,
            lightScore = lightScore,
            technicalScore = technicalScore,
            bestRule = bestRule,
            ruleAlignment = ruleAlignment,
            salient = salient,
            light = light,
            horizonTiltDegrees = horizonTiltDegrees,
            faces = faces
        )
        val autoDevelop = buildAutoDevelopSuggestion(light, aestheticScore, faces.isNotEmpty())

        return PhotoScoreReport(
            overallScore = weightedOverall,
            tierLabel = tier,
            confidence = confidence,
            subScores = PhotoSubScores(
                composition = compScore,
                aesthetics = aestheticScore,
                lightAndColor = lightScore,
                technical = technicalScore
            ),
            bestRule = bestRule,
            salientBox = subjectBox?.let { NormBox(it.left, it.top, it.right, it.bottom) },
            diagnostics = diagnostics,
            autoDevelop = autoDevelop,
            isNeuralBacked = aesthetic != null || technical != null
        )
    }

    /**
     * Calibrates raw NIMA AVA distribution (mean 1..10) onto a well-spread 0..100 photography scale.
     */
    fun calibrateNimaAesthetic(dist: NimaDistribution): Int {
        val z = (dist.mean - AVA_MEAN) / AVA_STD
        val cdf = logisticCdf(z)
        // Blend CDF (82%) with keeper probability P(s >= 7) (18%)
        val keeperBoost = (dist.highProb / 0.45f).coerceIn(0f, 1f)
        val blended = (cdf * 0.82f + keeperBoost * 0.18f).coerceIn(0.05f, 0.99f)
        return (blended * 100f).roundToInt().coerceIn(5, 99)
    }

    /**
     * Calibrates raw NIMA TID2013 technical distribution onto 0..100.
     */
    fun calibrateNimaTechnical(dist: NimaDistribution): Int {
        val z = (dist.mean - TID_MEAN) / TID_STD
        val cdf = logisticCdf(z)
        return (cdf * 100f).roundToInt().coerceIn(5, 99)
    }

    /**
     * Concise live-viewfinder warning cue emitted by System-1 when a real lighting or edge-clutter
     * issue is detected while framing (null when no extra warning is needed).
     */
    fun liveSystemOneHint(
        salient: SalientSubjectMetrics,
        light: PhotoLightColorStats
    ): String? = when {
        light.subjectLumaDelta < -48f && light.highlightClipFraction > 0.08f -> "Backlit · tap subject"
        light.highlightClipFraction > 0.16f -> "Highlights clipped · lower EV"
        salient.borderCutFraction > 0.42f -> "Subject clipped · step back"
        salient.edgeClutterScore > 0.42f && salient.clutterSide != null -> {
            when (salient.clutterSide) {
                "left" -> "Left clutter · pan right"
                "right" -> "Right clutter · pan left"
                "top" -> "Top clutter · tilt down"
                else -> "Edge clutter · step closer"
            }
        }
        else -> null
    }

    /**
     * Fast single-pass luminance, clipping, saturation, warmth, backlight, and Laplacian sharpness stats.
     */
    fun measureLightAndColor(
        luma: ByteArray,
        argb: IntArray,
        width: Int,
        height: Int,
        subjectBox: NormalizedBox? = null
    ): PhotoLightColorStats {
        if (width < 8 || height < 8 || luma.size < width * height) return PhotoLightColorStats()
        val hasColor = argb.size >= width * height
        val step = max(1, min(width, height) / 96)

        var lSum = 0.0
        var lSqSum = 0.0
        var hiClip = 0
        var loClip = 0
        var satSum = 0.0
        var warmSum = 0.0
        var tintSum = 0.0
        var lapSum = 0.0
        var count = 0
        val hist = IntArray(256)

        var subLumaSum = 0.0
        var subCount = 0
        var bgLumaSum = 0.0
        var bgCount = 0

        val sx0 = ((subjectBox?.left ?: -1f) * width).toInt()
        val sx1 = ((subjectBox?.right ?: -1f) * width).toInt()
        val sy0 = ((subjectBox?.top ?: -1f) * height).toInt()
        val sy1 = ((subjectBox?.bottom ?: -1f) * height).toInt()

        for (y in 1 until height - 1 step step) {
            val row = y * width
            val inSubY = subjectBox != null && y in sy0..sy1
            for (x in 1 until width - 1 step step) {
                val li = luma[row + x].toInt() and 0xFF
                hist[li]++
                val lv = li.toDouble()
                lSum += lv
                lSqSum += lv * lv
                if (li >= 246) hiClip++
                if (li <= 10) loClip++

                // Discrete Laplacian magnitude for micro-contrast sharpness
                val lL = luma[row + x - 1].toInt() and 0xFF
                val lR = luma[row + x + 1].toInt() and 0xFF
                val lU = luma[row - width + x].toInt() and 0xFF
                val lD = luma[row + width + x].toInt() and 0xFF
                lapSum += abs(4 * li - lL - lR - lU - lD).toDouble()

                if (subjectBox != null) {
                    if (inSubY && x in sx0..sx1) {
                        subLumaSum += lv
                        subCount++
                    } else {
                        bgLumaSum += lv
                        bgCount++
                    }
                }

                if (hasColor) {
                    val p = argb[row + x]
                    val r = (p ushr 16) and 0xFF
                    val g = (p ushr 8) and 0xFF
                    val b = p and 0xFF
                    val mx = max(r, max(g, b))
                    val mn = min(r, min(g, b))
                    if (mx > 18) satSum += (mx - mn).toDouble() / mx.toDouble()
                    warmSum += (r - b) / 255.0
                    tintSum += (g - 0.5 * (r + b)) / 255.0
                }
                count++
            }
        }
        if (count == 0) return PhotoLightColorStats()

        val meanL = (lSum / count).toFloat()
        val stdL = sqrt(max(0.0, lSqSum / count - meanL * meanL)).toFloat()
        val subDelta = if (subCount > 8 && bgCount > 16) {
            (subLumaSum / subCount - bgLumaSum / bgCount).toFloat()
        } else {
            0f
        }
        val sharpness = ((lapSum / count) / 26.0).toFloat().coerceIn(0f, 1f)

        return PhotoLightColorStats(
            meanLuma = meanL,
            lumaStd = stdL,
            highlightClipFraction = (hiClip.toFloat() / count).coerceIn(0f, 1f),
            shadowClipFraction = (loClip.toFloat() / count).coerceIn(0f, 1f),
            meanSaturation = if (hasColor) (satSum / count).toFloat().coerceIn(0f, 1f) else 0.25f,
            warmthBias = if (hasColor) (warmSum / count).toFloat().coerceIn(-1f, 1f) else 0f,
            tintBias = if (hasColor) (tintSum / count).toFloat().coerceIn(-1f, 1f) else 0f,
            subjectLumaDelta = subDelta,
            sharpnessScore = sharpness,
            p05Luma = histogramPercentile(hist, count, 0.05f),
            p25Luma = histogramPercentile(hist, count, 0.25f),
            p50Luma = histogramPercentile(hist, count, 0.50f),
            p95Luma = histogramPercentile(hist, count, 0.95f)
        )
    }

    private fun histogramPercentile(hist: IntArray, total: Int, fraction: Float): Float {
        if (total <= 0) return 128f
        val target = (total * fraction.coerceIn(0f, 1f)).roundToInt().coerceIn(1, total)
        var acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= target) return i.toFloat()
        }
        return 255f
    }

    private fun evaluateBestCompositionRule(
        subject: NormPoint?,
        geo: GeometryFeatures
    ): Pair<CompositionRule, Float> {
        var bestRule = CompositionRule.RULE_OF_THIRDS
        var bestScore = 0.52f

        if (subject != null) {
            // Rule of Thirds power points
            val thirdsPts = listOf(
                NormPoint(1f / 3f, 1f / 3f), NormPoint(2f / 3f, 1f / 3f),
                NormPoint(1f / 3f, 2f / 3f), NormPoint(2f / 3f, 2f / 3f)
            )
            val dThirds = thirdsPts.minOf { dist(subject, it) }
            val thirdsScore = (1f - dThirds / 0.34f).coerceIn(0.20f, 1f)
            if (thirdsScore > bestScore) {
                bestScore = thirdsScore
                bestRule = CompositionRule.RULE_OF_THIRDS
            }

            // Golden Ratio (Phi = 0.382 / 0.618)
            val phiPts = listOf(
                NormPoint(0.382f, 0.382f), NormPoint(0.618f, 0.382f),
                NormPoint(0.382f, 0.618f), NormPoint(0.618f, 0.618f)
            )
            val dPhi = phiPts.minOf { dist(subject, it) }
            val phiScore = (1f - dPhi / 0.30f).coerceIn(0.20f, 0.98f)
            if (phiScore > bestScore + 0.03f) {
                bestScore = phiScore
                bestRule = CompositionRule.GOLDEN_RATIO
            }

            // Center Symmetry
            val dCenter = dist(subject, NormPoint(0.5f, 0.5f))
            val symScore = (1f - dCenter / 0.22f).coerceIn(0f, 1f) * 0.55f + geo.bilateralSymmetry * 0.45f
            if (geo.bilateralSymmetry >= 0.58f && symScore > bestScore) {
                bestScore = symScore.coerceIn(0.25f, 0.98f)
                bestRule = CompositionRule.CENTER_SYMMETRY
            }

            // Leading lines / Vanishing point
            if (geo.convergingLinesScore >= 0.30f) {
                val vd = dist(subject, NormPoint(geo.estimatedVanishingX, geo.estimatedVanishingY))
                val leadScore = ((1f - vd / 0.38f).coerceIn(0f, 1f) * 0.65f + geo.convergingLinesScore * 0.35f)
                if (leadScore > bestScore) {
                    bestScore = leadScore.coerceIn(0.25f, 0.98f)
                    bestRule = CompositionRule.LEADING_LINES
                }
            }
        } else {
            if (geo.bilateralSymmetry >= 0.66f) {
                bestRule = CompositionRule.CENTER_SYMMETRY
                bestScore = geo.bilateralSymmetry.coerceIn(0.55f, 0.92f)
            } else if (geo.convergingLinesScore >= 0.35f) {
                bestRule = CompositionRule.LEADING_LINES
                bestScore = (0.55f + geo.convergingLinesScore * 0.40f).coerceIn(0.55f, 0.92f)
            } else if (geo.horizonStrength >= 0.30f) {
                bestRule = CompositionRule.RULE_OF_THIRDS
                val dHoriz = min(abs(geo.horizonY - 1f / 3f), abs(geo.horizonY - 2f / 3f))
                bestScore = (1f - dHoriz / 0.25f).coerceIn(0.35f, 0.92f)
            }
        }
        return bestRule to bestScore
    }

    private fun buildDiagnostics(
        compScore: Int,
        aestheticScore: Int,
        lightScore: Int,
        technicalScore: Int,
        bestRule: CompositionRule,
        ruleAlignment: Float,
        salient: SalientSubjectMetrics,
        light: PhotoLightColorStats,
        horizonTiltDegrees: Float,
        faces: List<NormalizedBox>
    ): List<PhotoDiagnostic> {
        val out = mutableListOf<PhotoDiagnostic>()

        // Strengths
        if (ruleAlignment >= 0.74f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.STRENGTH,
                    title = "Strong ${bestRule.displayName}",
                    detail = "Focal subject locks cleanly onto a natural anchor."
                )
            )
        }
        if (salient.separationScore >= 0.56f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.STRENGTH,
                    title = "Clean subject separation",
                    detail = "Primary subject stands out clearly from the background."
                )
            )
        }
        if (lightScore >= 76 && light.highlightClipFraction < 0.05f && light.shadowClipFraction < 0.08f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.STRENGTH,
                    title = "Balanced tonal range",
                    detail = "Highlights and shadows preserve rich detail without clipping."
                )
            )
        }
        if (aestheticScore >= 80) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.STRENGTH,
                    title = "High visual appeal",
                    detail = "Rated strongly against human photography aesthetics."
                )
            )
        }

        // Actionable fixes
        if (abs(horizonTiltDegrees) > 2.0f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Horizon tilted ${"%.1f".format(abs(horizonTiltDegrees))}°",
                    detail = "Level the camera slightly for cleaner architectural balance."
                )
            )
        }
        if (salient.borderCutFraction >= 0.34f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Tight frame edge",
                    detail = "Part of the subject meets the border — give it breathing room."
                )
            )
        }
        if (salient.edgeClutterScore >= 0.30f && salient.clutterSide != null) {
            val side = salient.clutterSide.replaceFirstChar { it.uppercase() }
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "$side-edge distraction",
                    detail = "Competing detail near the ${salient.clutterSide} border pulls the eye away."
                )
            )
        }
        if (light.highlightClipFraction >= 0.10f) {
            val pct = (light.highlightClipFraction * 100f).roundToInt()
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Clipped highlights ($pct%)",
                    detail = "Pull Highlights down in Darkroom to recover sky or bright tones."
                )
            )
        } else if (light.subjectLumaDelta < -38f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Backlit subject",
                    detail = "Lift Shadows in Darkroom or meter directly on the subject."
                )
            )
        } else if (light.meanLuma < 68f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Underexposed frame",
                    detail = "Raise Exposure slightly to open up midtone texture."
                )
            )
        }
        if (faces.isNotEmpty() && faces.first().top < 0.05f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Tight headroom",
                    detail = "Leave a little breathing room above the head."
                )
            )
        }
        if (technicalScore < 55 || light.sharpnessScore < 0.25f) {
            out.add(
                PhotoDiagnostic(
                    kind = DiagnosticKind.FIX,
                    title = "Soft focus / micro-contrast",
                    detail = "Hold steady or add gentle Sharpen in Darkroom."
                )
            )
        }

        if (out.isEmpty()) {
            out.add(
                PhotoDiagnostic(
                    kind = if (compScore >= 65) DiagnosticKind.STRENGTH else DiagnosticKind.FIX,
                    title = if (compScore >= 65) "Solid overall balance" else "Simplify the frame",
                    detail = if (compScore >= 65) "Clean composition ready for subtle film grading."
                    else "Move closer or isolate one clear focal anchor."
                )
            )
        }
        // Keep top 2 strengths + top 2 fixes (max 4 items) for crisp editorial presentation
        val strengths = out.filter { it.kind == DiagnosticKind.STRENGTH }.take(2)
        val fixes = out.filter { it.kind == DiagnosticKind.FIX }.take(2)
        return (strengths + fixes).take(4)
    }

    private fun buildAutoDevelopSuggestion(
        light: PhotoLightColorStats,
        aestheticScore: Int,
        hasFace: Boolean
    ): AutoDevelopSuggestion {
        val p05 = light.p05Luma ?: (light.meanLuma - 1.55f * light.lumaStd).coerceIn(0f, 255f)
        val p25 = light.p25Luma ?: (light.meanLuma - 0.68f * light.lumaStd).coerceIn(0f, 255f)
        val p50 = light.p50Luma ?: light.meanLuma.coerceIn(0f, 255f)
        val p95 = light.p95Luma ?: (light.meanLuma + 1.55f * light.lumaStd).coerceIn(0f, 255f)

        // 1. Scene-matched film look across the full 16-stock catalog
        val (lookId, lookLabel) = when {
            light.meanSaturation < 0.11f && p50 > 150f -> "high_key_mono" to "Bright Mono"
            light.meanSaturation < 0.11f -> "classic_mono" to "Mono 400"
            p50 < 82f && light.warmthBias < 0.03f -> "night_tungsten" to "Tungsten"
            p50 < 82f -> "cine_teal" to "Cine 500"
            hasFace && light.warmthBias >= 0.03f -> "warm_gold" to "Warm Gold"
            hasFace && p50 > 142f -> "soft_pastel" to "Soft Pastel"
            hasFace && light.lumaStd < 46f -> "honey_glow" to "Honey"
            light.warmthBias >= 0.10f -> "golden_dusk" to "Dusk"
            light.warmthBias >= 0.05f && p25 < 72f -> "sienna_earth" to "Sienna"
            light.lumaStd > 58f && aestheticScore >= 68 -> "editorial_mute" to "Editorial"
            p50 > 155f -> "soft_pastel" to "Soft Pastel"
            light.lumaStd < 40f -> "crisp_clean" to "Crisp Clean"
            light.meanSaturation >= 0.42f -> "velvet_chrome" to "Chrome 100"
            light.warmthBias < -0.04f -> "cine_teal" to "Cine 500"
            else -> "daylight_400" to "Daylight 400"
        }

        // 2. Continuous per-photo exposure targeting comfortable midtones without blowing highlights
        val effectiveMid = 0.65f * p50 + 0.35f * light.meanLuma
        val targetMid = if (hasFace) 128f else 120f
        var rawEv = ((targetMid - effectiveMid) / 96f).coerceIn(-0.75f, 0.85f)
        if (rawEv > 0f && light.highlightClipFraction > 0.04f) {
            val headroomScale = (1f - (light.highlightClipFraction - 0.04f) * 3.5f).coerceIn(0.25f, 1f)
            rawEv *= headroomScale
        }
        val exposure = quantizeSlider(rawEv, deadzone = 0.03f)

        // 3. Continuous highlight recovery / lift based on clipping + 95th percentile headroom
        val rawHighlights = when {
            light.highlightClipFraction > 0.015f || p95 > 224f -> {
                val clipPull = (light.highlightClipFraction * 1.9f).coerceIn(0f, 0.55f)
                val peakPull = ((p95 - 220f) / 140f).coerceIn(0f, 0.25f)
                -(clipPull + peakPull).coerceIn(0f, 0.65f)
            }
            p95 < 185f && exposure <= 0.15f -> {
                ((185f - p95) / 180f).coerceIn(0f, 0.18f)
            }
            else -> 0f
        }
        val highlights = quantizeSlider(rawHighlights, deadzone = 0.03f)

        // 4. Continuous shadow lift (backlight + crushed shadow recovery) or subtle shadow anchoring
        val backlitLift = if (light.subjectLumaDelta < -18f) {
            ((-light.subjectLumaDelta - 18f) / 110f).coerceIn(0f, 0.42f)
        } else {
            0f
        }
        val crushLift = (light.shadowClipFraction * 1.4f + ((68f - p25) / 140f).coerceIn(0f, 0.22f))
            .coerceIn(0f, 0.36f)
        val rawShadows = if (backlitLift > 0.02f || crushLift > 0.02f) {
            (backlitLift + crushLift).coerceIn(0f, 0.60f)
        } else if (p25 > 118f && p05 > 45f) {
            -((p25 - 118f) / 220f).coerceIn(0f, 0.18f)
        } else {
            0f
        }
        val shadows = quantizeSlider(rawShadows, deadzone = 0.03f)

        // 5. Dynamic black & white point anchors from p05 and p95 percentiles
        val rawWhites = when {
            p95 < 218f -> ((226f - p95) / 190f).coerceIn(0f, 0.35f)
            light.highlightClipFraction > 0.10f -> -((light.highlightClipFraction - 0.08f) * 0.9f).coerceIn(0f, 0.25f)
            else -> 0f
        }
        val whites = quantizeSlider(rawWhites, deadzone = 0.03f)

        val rawBlacks = when {
            p05 > 26f -> -((p05 - 22f) / 160f).coerceIn(0f, 0.30f)
            light.shadowClipFraction > 0.14f -> ((light.shadowClipFraction - 0.12f) * 0.85f).coerceIn(0f, 0.22f)
            else -> 0f
        }
        val blacks = quantizeSlider(rawBlacks, deadzone = 0.03f)

        // 6. Continuous contrast from tonal standard deviation (target ~54)
        val contrast = quantizeSlider(((54f - light.lumaStd) / 85f).coerceIn(-0.22f, 0.35f), deadzone = 0.03f)

        // 7. Gentle white-balance correction (preserves natural warmth/mood, neutralizes heavy casts)
        val rawTemp = when {
            light.warmthBias < -0.04f -> ((-light.warmthBias - 0.02f) * 1.15f).coerceIn(0f, 0.35f)
            light.warmthBias > 0.14f -> -((light.warmthBias - 0.11f) * 0.95f).coerceIn(0f, 0.32f)
            else -> 0f
        }
        val temperature = quantizeSlider(rawTemp, deadzone = 0.03f)

        val rawTint = when {
            light.tintBias > 0.025f -> ((light.tintBias - 0.02f) * 1.6f).coerceIn(0f, 0.22f)
            light.tintBias < -0.025f -> ((light.tintBias + 0.02f) * 1.6f).coerceIn(-0.22f, 0f)
            else -> 0f
        }
        val tint = quantizeSlider(rawTint, deadzone = 0.02f)

        // 8. Vibrance & sharpness scaled continuously to the photo's actual color & micro-contrast
        val rawVibrance = when {
            light.meanSaturation < 0.08f -> 0f // keep monochrome clean
            light.meanSaturation < 0.32f -> ((0.34f - light.meanSaturation) * 1.15f).coerceIn(0f, 0.32f)
            light.meanSaturation > 0.56f -> -((light.meanSaturation - 0.54f) * 0.65f).coerceIn(0f, 0.18f)
            else -> 0f
        }
        val vibrance = quantizeSlider(rawVibrance, deadzone = 0.03f)

        val sharpen = quantizeSlider(((0.72f - light.sharpnessScore) * 0.36f).coerceIn(0.04f, 0.28f), deadzone = 0f)

        // Dial LUT strength slightly back when heavy tonal recovery is already applied
        val correctionMagnitude = abs(exposure) * 0.6f + abs(highlights) * 0.5f + abs(shadows) * 0.5f + abs(contrast) * 0.4f
        val lookIntensity = quantizeSlider((0.84f - correctionMagnitude * 0.28f).coerceIn(0.55f, 0.85f), deadzone = 0f)

        val rankedTweaks = buildList {
            if (abs(exposure) >= 0.05f) add(abs(exposure) to "EV ${if (exposure > 0) "+" else ""}${"%.1f".format(exposure)}")
            if (abs(highlights) >= 0.05f) add(abs(highlights) to "Highlights ${signedPct(highlights)}")
            if (abs(shadows) >= 0.05f) add(abs(shadows) to "Shadows ${signedPct(shadows)}")
            if (abs(contrast) >= 0.05f) add(abs(contrast) to "Contrast ${signedPct(contrast)}")
            if (abs(temperature) >= 0.05f) add(abs(temperature) to "Temp ${signedPct(temperature)}")
            if (abs(whites) >= 0.06f) add(abs(whites) * 0.8f to "Whites ${signedPct(whites)}")
            if (abs(blacks) >= 0.06f) add(abs(blacks) * 0.8f to "Blacks ${signedPct(blacks)}")
            if (abs(vibrance) >= 0.05f) add(abs(vibrance) * 0.8f to "Vibrance ${signedPct(vibrance)}")
        }.sortedByDescending { it.first }.take(3).map { it.second }

        val summary = (listOf(lookLabel) + rankedTweaks).joinToString(" · ")
        return AutoDevelopSuggestion(
            lookId = lookId,
            lookLabel = lookLabel,
            lookIntensity = lookIntensity,
            exposure = exposure,
            contrast = contrast,
            highlights = highlights,
            shadows = shadows,
            whites = whites,
            blacks = blacks,
            temperature = temperature,
            tint = tint,
            vibrance = vibrance,
            sharpen = sharpen,
            summary = summary
        )
    }

    private fun quantizeSlider(v: Float, deadzone: Float): Float {
        if (abs(v) < deadzone) return 0f
        return (v * 50f).roundToInt() / 50f
    }

    private fun signedPct(v: Float): String {
        val pct = (v * 100f).roundToInt()
        return if (pct > 0) "+$pct" else "$pct"
    }

    private fun computeConfidence(aes: NimaDistribution?, tech: NimaDistribution?): Float {
        if (aes == null && tech == null) return 0.62f
        val std = listOfNotNull(aes?.std, tech?.std).average().toFloat()
        // Lower rater variance => higher System-1 confidence (typical NIMA std is 1.1..1.8)
        return (1f - ((std - 0.95f) / 1.45f)).coerceIn(0.55f, 0.97f)
    }

    private fun tierForScore(score: Int): String = when {
        score >= 86 -> "Portfolio"
        score >= 72 -> "Strong"
        score >= 54 -> "Promising"
        else -> "Needs Work"
    }

    private fun logisticCdf(z: Float): Float =
        (1.0 / (1.0 + exp((-1.702 * z).coerceIn(-12.0, 12.0)))).toFloat()

    private fun dist(a: NormPoint, b: NormPoint): Float =
        hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

    private fun downscaleForAnalysis(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = max(w, h)
        if (longest <= maxEdge) return src
        val scale = maxEdge.toFloat() / longest.toFloat()
        val nw = max(32, (w * scale).roundToInt())
        val nh = max(32, (h * scale).roundToInt())
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }
}
