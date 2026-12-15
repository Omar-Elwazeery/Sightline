package com.sightline.app.ai

import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin unbiased aesthetic composition hunter: searches an interior 5x7 grid [0.18..0.82]
 * plus ML Kit detections across four equal photographic pillars (figure-ground isolation,
 * light/color/tonal richness, leading-line convergence, and rule-of-thirds balance) with zero
 * vertical bias toward sky or buildings, returning up to N spatially diverse framing ideas.
 */
object WholeFrameHunter {

    private const val GRID_COLS = 5
    private const val GRID_ROWS = 7
    private const val MIN_COORD = 0.18f
    private const val MAX_COORD = 0.82f
    private const val MIN_CANDIDATE_DIST = 0.24f

    private data class CenterSurroundMetrics(
        val innerContrast: Float,
        val surroundContrast: Float,
        val lumaSeparation: Float,
        val perimeterCut: Float,
        val tonalRichness: Float,
        val highlightPop: Float
    )

    private data class ColorMetrics(
        val chromaPop: Float,
        val skinRatio: Float,
        val colorSeparation: Float
    )

    private data class ScoredCandidate(
        val score: Float,
        val rec: HuntRecommendation
    )

    fun hunt(
        luma: ByteArray,
        argb: IntArray,
        width: Int,
        height: Int,
        scene: SceneFeatures
    ): HuntRecommendation? = huntTopCandidates(luma, argb, width, height, scene, maxCandidates = 1).firstOrNull()

    fun huntTopCandidates(
        luma: ByteArray,
        argb: IntArray,
        width: Int,
        height: Int,
        scene: SceneFeatures,
        maxCandidates: Int = 3,
        saliencyMap: SaliencyMap? = null,
        foregroundMask: FloatArray? = null,
        maskWidth: Int = 0,
        maskHeight: Int = 0
    ): List<HuntRecommendation> {
        if (width < 24 || height < 24 || luma.size < width * height || maxCandidates <= 0) return emptyList()
        val geo = scene.geometry
        if (geo.meanLuma < 16f && scene.faces.isEmpty() && scene.objects.isEmpty()) return emptyList()

        val hasColor = argb.size >= width * height
        val computedSaliency = saliencyMap ?: SaliencyMapExtractor.extract(luma, argb, width, height)
        val hasFgMask = foregroundMask != null && maskWidth > 4 && maskHeight > 4 && foregroundMask.size >= maskWidth * maskHeight
        val candidates = mutableListOf<ScoredCandidate>()
        // The selfie segmenter marks any near object as foreground, so it only counts as a
        // person signal when something else (a face or person-type label) confirms a human.
        val personEvidence = scene.faces.isNotEmpty() || SubjectLabelJudge.hasPersonEvidence(scene.labels)

        fun sampleFgMask(nx: Float, ny: Float): Float {
            if (!hasFgMask || foregroundMask == null) return 0f
            val x0 = ((nx - 0.055f) * (maskWidth - 1)).toInt().coerceIn(0, maskWidth - 1)
            val x1 = ((nx + 0.055f) * (maskWidth - 1)).toInt().coerceIn(x0, maskWidth - 1)
            val y0 = ((ny - 0.055f) * (maskHeight - 1)).toInt().coerceIn(0, maskHeight - 1)
            val y1 = ((ny + 0.055f) * (maskHeight - 1)).toInt().coerceIn(y0, maskHeight - 1)
            var sum = 0f
            var cnt = 0
            for (y in y0..y1) {
                val row = y * maskWidth
                for (x in x0..x1) {
                    sum += foregroundMask[row + x]
                    cnt++
                }
            }
            return if (cnt > 0) (sum / cnt).coerceIn(0f, 1f) else 0f
        }

        // 1. Score explicit ML Kit faces inside usable interior zone
        for (face in scene.faces) {
            val cx = face.centerX
            val cy = face.eyeLineY
            if (cx !in MIN_COORD..MAX_COORD || cy !in MIN_COORD..MAX_COORD) continue
            val offCenter = hypot((cx - 0.5f).toDouble(), (cy - 0.5f).toDouble()).toFloat()
            val score = 1.65f + face.area * 2.2f + offCenter * 0.35f
            val h = (face.bottom - face.top).coerceAtLeast(0.08f)
            candidates.add(
                ScoredCandidate(
                    score = score,
                    rec = HuntRecommendation(
                        subjectPoint = NormPoint(cx.coerceIn(0f, 1f), cy.coerceIn(0f, 1f)),
                        box = NormBox(face.left, face.top, face.right, face.bottom),
                        suggestedZoomRatio = (0.42f / h).coerceIn(1.5f, 2.8f),
                        styleTag = "Portrait",
                        headline = if (cy < 0.32f) "Tilt up · frame portrait" else "Frame portrait"
                    )
                )
            )
        }

        // 2. Score ML Kit objects fairly (no oversized constant bonus; dull slabs don't beat richer visual spots)
        for (obj in scene.objects) {
            val cx = obj.centerX
            val cy = obj.centerY
            if (cx !in MIN_COORD..MAX_COORD || cy !in MIN_COORD..MAX_COORD) continue
            val offCenter = hypot((cx - 0.5f).toDouble(), (cy - 0.5f).toDouble()).toFloat()
            val cs = measureCenterSurround(luma, width, height, cx, cy)
            val cm = if (hasColor) measureColorAndSkin(argb, width, height, cx, cy) else ColorMetrics(0f, 0f, 0f)
            val isolation = cs.lumaSeparation * 0.85f +
                max(0f, cs.innerContrast - cs.surroundContrast) * 1.40f -
                cs.surroundContrast * 0.60f
            val visualPop = cm.chromaPop * 0.45f + cm.colorSeparation * 0.65f + cs.tonalRichness * 0.35f
            val slabPenalty = if (obj.area > 0.35f) 0.55f else 0f
            val score = 0.78f + isolation + visualPop + offCenter * 0.30f - cs.perimeterCut * 0.25f - slabPenalty
            val span = max(obj.right - obj.left, obj.bottom - obj.top).coerceAtLeast(0.12f)
            candidates.add(
                ScoredCandidate(
                    score = score,
                    rec = HuntRecommendation(
                        subjectPoint = NormPoint(cx.coerceIn(0f, 1f), cy.coerceIn(0f, 1f)),
                        box = NormBox(obj.left, obj.top, obj.right, obj.bottom),
                        suggestedZoomRatio = (0.52f / span).coerceIn(1.5f, 3.0f),
                        styleTag = "Subject",
                        headline = elevationHeadline(cy, "Isolate subject")
                    )
                )
            )
        }

        // 3. Evaluate 5x7 interior grid cells symmetrically across figure-ground, light/color, lines, and thirds
        val cellHalfW = 0.09f
        val cellHalfH = 0.08f
        for (gy in 0 until GRID_ROWS) {
            val ny = MIN_COORD + (MAX_COORD - MIN_COORD) * (gy.toFloat() / (GRID_ROWS - 1))
            for (gx in 0 until GRID_COLS) {
                val nx = MIN_COORD + (MAX_COORD - MIN_COORD) * (gx.toFloat() / (GRID_COLS - 1))
                val cs = measureCenterSurround(luma, width, height, nx, ny)
                val cm = if (hasColor) measureColorAndSkin(argb, width, height, nx, ny) else ColorMetrics(0f, 0f, 0f)

                val figureGround = cs.lumaSeparation * 0.90f +
                    max(0f, cs.innerContrast - cs.surroundContrast) * 1.55f +
                    cs.innerContrast * 0.30f -
                    cs.surroundContrast * 0.70f

                val lightAndColor = cm.chromaPop * 0.72f +
                    cm.colorSeparation * 0.95f +
                    cs.tonalRichness * 0.55f +
                    cs.highlightPop * 0.35f +
                    cm.skinRatio * 1.25f

                val saliencyBoost = computedSaliency.sampleRegionMean(nx, ny) * 0.58f
                val fgConf = sampleFgMask(nx, ny)
                val fgBoost = if (personEvidence && fgConf >= 0.45f) (fgConf - 0.35f) * 1.35f else 0f

                val offCenterDist = hypot((nx - 0.5f).toDouble(), (ny - 0.5f).toDouble()).toFloat()
                val offCenterBonus = if (offCenterDist in 0.08f..0.38f) 0.18f else 0f

                val thirdsBonus = ruleOfThirdsProximity(nx, ny) * 0.22f

                val vanishingBonus = if (geo.convergingLinesScore >= 0.25f) {
                    val vd = hypot((nx - geo.estimatedVanishingX).toDouble(), (ny - geo.estimatedVanishingY).toDouble()).toFloat()
                    (0.35f - vd).coerceAtLeast(0f) * 1.15f
                } else {
                    0f
                }

                val score = figureGround + lightAndColor + saliencyBoost + fgBoost + offCenterBonus + thirdsBonus + vanishingBonus -
                    cs.perimeterCut * 0.35f

                if (score <= 0.14f) continue

                val style = when {
                    personEvidence && (cm.skinRatio >= 0.24f || fgConf >= 0.62f) -> "Portrait"
                    geo.convergingLinesScore >= 0.28f && vanishingBonus > 0.14f -> "Perspective"
                    cm.colorSeparation >= 0.20f || cm.chromaPop >= 0.32f || cs.tonalRichness >= 0.38f -> "Light & Color"
                    else -> "Detail"
                }
                val headline = when (style) {
                    "Portrait" -> elevationHeadline(ny, "Frame portrait")
                    "Perspective" -> "Aim into lines"
                    "Light & Color" -> elevationHeadline(ny, "Frame light & color")
                    else -> elevationHeadline(ny, "Frame focal spot")
                }
                val zoom = when {
                    style == "Portrait" -> 1.9f
                    style == "Light & Color" -> 1.7f
                    else -> 2.1f
                }

                candidates.add(
                    ScoredCandidate(
                        score = score,
                        rec = HuntRecommendation(
                            subjectPoint = NormPoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f)),
                            box = NormBox(
                                left = (nx - cellHalfW).coerceIn(0.05f, 0.95f),
                                top = (ny - cellHalfH).coerceIn(0.05f, 0.95f),
                                right = (nx + cellHalfW).coerceIn(0.05f, 0.95f),
                                bottom = (ny + cellHalfH).coerceIn(0.05f, 0.95f)
                            ),
                            suggestedZoomRatio = zoom,
                            styleTag = style,
                            headline = headline
                        )
                    )
                )
            }
        }

        val sorted = candidates
            .filter { it.score > 0.14f }
            .sortedByDescending { it.score }

        val picked = mutableListOf<HuntRecommendation>()
        for (cand in sorted) {
            val pt = cand.rec.subjectPoint
            val tooClose = picked.any { prev ->
                hypot((pt.x - prev.subjectPoint.x).toDouble(), (pt.y - prev.subjectPoint.y).toDouble()).toFloat() < MIN_CANDIDATE_DIST
            }
            if (!tooClose) {
                picked.add(cand.rec)
                if (picked.size >= maxCandidates) break
            }
        }
        return picked
    }

    private fun elevationHeadline(ny: Float, fallback: String): String = when {
        ny < 0.34f -> "Tilt up · $fallback".replaceFirstChar { it.uppercase() }
        ny > 0.66f -> "Tilt down · $fallback".replaceFirstChar { it.uppercase() }
        else -> fallback
    }

    private fun ruleOfThirdsProximity(nx: Float, ny: Float): Float {
        val dx = min(abs(nx - 1f / 3f), abs(nx - 2f / 3f))
        val dy = min(abs(ny - 1f / 3f), abs(ny - 2f / 3f))
        val d = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        return (1f - d / 0.28f).coerceIn(0f, 1f)
    }

    private fun measureCenterSurround(
        luma: ByteArray,
        w: Int,
        h: Int,
        nx: Float,
        ny: Float
    ): CenterSurroundMetrics {
        val cx = (nx * (w - 1)).toInt().coerceIn(2, w - 3)
        val cy = (ny * (h - 1)).toInt().coerceIn(2, h - 3)
        val inRx = max(3, (w * 0.055f).toInt())
        val inRy = max(3, (h * 0.055f).toInt())
        val outRx = max(inRx + 3, (w * 0.145f).toInt())
        val outRy = max(inRy + 3, (h * 0.145f).toInt())

        val ox0 = max(1, cx - outRx)
        val ox1 = min(w - 2, cx + outRx)
        val oy0 = max(1, cy - outRy)
        val oy1 = min(h - 2, cy + outRy)

        val ix0 = max(1, cx - inRx)
        val ix1 = min(w - 2, cx + inRx)
        val iy0 = max(1, cy - inRy)
        val iy1 = min(h - 2, cy + inRy)

        var inEdgeSum = 0.0
        var inLumaSum = 0.0
        var inLumaSqSum = 0.0
        var inCount = 0

        var outEdgeSum = 0.0
        var outLumaSum = 0.0
        var outCount = 0

        for (y in oy0..oy1 step 2) {
            val row = y * w
            val inY = y in iy0..iy1
            for (x in ox0..ox1 step 2) {
                val lv = (luma[row + x].toInt() and 0xFF).toDouble()
                val gx = abs((luma[row + x + 1].toInt() and 0xFF) - (luma[row + x - 1].toInt() and 0xFF))
                val gy = abs((luma[row + w + x].toInt() and 0xFF) - (luma[row - w + x].toInt() and 0xFF))
                val edge = (gx + gy).toDouble()
                if (inY && x in ix0..ix1) {
                    inEdgeSum += edge
                    inLumaSum += lv
                    inLumaSqSum += lv * lv
                    inCount++
                } else {
                    outEdgeSum += edge
                    outLumaSum += lv
                    outCount++
                }
            }
        }

        val innerContrast = if (inCount > 0) (inEdgeSum / (inCount * 120.0)).toFloat().coerceIn(0f, 1f) else 0f
        val surroundContrast = if (outCount > 0) (outEdgeSum / (outCount * 120.0)).toFloat().coerceIn(0f, 1f) else 0f
        val inMean = if (inCount > 0) inLumaSum / inCount else 0.0
        val outMean = if (outCount > 0) outLumaSum / outCount else 0.0
        val lumaSep = if (inCount > 0 && outCount > 0) {
            (abs(inMean - outMean) / 255.0).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
        val inStd = if (inCount > 1) sqrt(max(0.0, inLumaSqSum / inCount - inMean * inMean)) else 0.0
        val tonalRichness = (inStd / 58.0).toFloat().coerceIn(0f, 1f)
        val highlightPop = if (inCount > 0 && outCount > 0) {
            ((inMean - outMean) / 110.0).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        // Measure quiet-perimeter edge cut along the candidate crop boundary
        val pRx = max(4, (w * 0.09f).toInt())
        val pRy = max(4, (h * 0.08f).toInt())
        val px0 = max(1, cx - pRx)
        val px1 = min(w - 2, cx + pRx)
        val py0 = max(1, cy - pRy)
        val py1 = min(h - 2, cy + pRy)
        var perimEdge = 0.0
        var perimCount = 0
        for (x in px0..px1 step 2) {
            val rTop = py0 * w
            val rBot = py1 * w
            perimEdge += abs((luma[rTop + w + x].toInt() and 0xFF) - (luma[rTop - w + x].toInt() and 0xFF))
            perimEdge += abs((luma[rBot + w + x].toInt() and 0xFF) - (luma[rBot - w + x].toInt() and 0xFF))
            perimCount += 2
        }
        for (y in py0..py1 step 2) {
            val row = y * w
            perimEdge += abs((luma[row + px0 + 1].toInt() and 0xFF) - (luma[row + px0 - 1].toInt() and 0xFF))
            perimEdge += abs((luma[row + px1 + 1].toInt() and 0xFF) - (luma[row + px1 - 1].toInt() and 0xFF))
            perimCount += 2
        }
        val perimeterCut = if (perimCount > 0) (perimEdge / (perimCount * 90.0)).toFloat().coerceIn(0f, 1f) else 0f

        return CenterSurroundMetrics(
            innerContrast = innerContrast,
            surroundContrast = surroundContrast,
            lumaSeparation = lumaSep,
            perimeterCut = perimeterCut,
            tonalRichness = tonalRichness,
            highlightPop = highlightPop
        )
    }

    private fun measureColorAndSkin(
        argb: IntArray,
        w: Int,
        h: Int,
        nx: Float,
        ny: Float
    ): ColorMetrics {
        val cx = (nx * (w - 1)).toInt().coerceIn(1, w - 2)
        val cy = (ny * (h - 1)).toInt().coerceIn(1, h - 2)
        val inRx = max(3, (w * 0.055f).toInt())
        val inRy = max(3, (h * 0.055f).toInt())
        val outRx = max(inRx + 3, (w * 0.145f).toInt())
        val outRy = max(inRy + 3, (h * 0.145f).toInt())

        val ox0 = max(0, cx - outRx)
        val ox1 = min(w - 1, cx + outRx)
        val oy0 = max(0, cy - outRy)
        val oy1 = min(h - 1, cy + outRy)

        val ix0 = max(0, cx - inRx)
        val ix1 = min(w - 1, cx + inRx)
        val iy0 = max(0, cy - inRy)
        val iy1 = min(h - 1, cy + inRy)

        var satSum = 0.0
        var skinHits = 0
        var inR = 0.0; var inG = 0.0; var inB = 0.0; var inN = 0
        var outR = 0.0; var outG = 0.0; var outB = 0.0; var outN = 0

        for (y in oy0..oy1 step 2) {
            val row = y * w
            val inY = y in iy0..iy1
            for (x in ox0..ox1 step 2) {
                val p = argb[row + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (inY && x in ix0..ix1) {
                    inR += r; inG += g; inB += b; inN++
                    val mx = max(r, max(g, b))
                    val mn = min(r, min(g, b))
                    if (mx > 20) satSum += (mx - mn).toDouble() / mx.toDouble()
                    // Standard BT.601 YCrCb skin-tone cluster
                    val yv = 0.299 * r + 0.587 * g + 0.114 * b
                    val cb = 128.0 - 0.168736 * r - 0.331264 * g + 0.5 * b
                    val cr = 128.0 + 0.5 * r - 0.418688 * g - 0.081312 * b
                    if (yv > 45.0 && cr in 135.0..178.0 && cb in 85.0..128.0) {
                        skinHits++
                    }
                } else {
                    outR += r; outG += g; outB += b; outN++
                }
            }
        }

        val chromaPop = if (inN > 0) (satSum / inN).toFloat().coerceIn(0f, 1f) else 0f
        val skinRatio = if (inN > 0) (skinHits.toFloat() / inN).coerceIn(0f, 1f) else 0f
        val colorSep = if (inN > 0 && outN > 0) {
            val dr = (inR / inN - outR / outN) / 255.0
            val dg = (inG / inN - outG / outN) / 255.0
            val db = (inB / inN - outB / outN) / 255.0
            (sqrt(dr * dr + dg * dg + db * db) / 1.15).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
        return ColorMetrics(chromaPop = chromaPop, skinRatio = skinRatio, colorSeparation = colorSep)
    }
}
