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
 * Pure-Kotlin, content-blind composition hunter.
 *
 * Every candidate (interior grid spots at three subject sizes, ML Kit objects, ML Kit faces) is
 * measured with the same visual features. A spot wins because it stands out from the rest of
 * *this* frame — features are scored relative to the scene's own baseline (median and spread of
 * the grid spots) — never because of what it is. Detector hits only add a modest "a coherent
 * thing is here" prior. The framing of the resulting shot is scored too: thirds placement,
 * leading lines, busy crop edges and clipped exposure. Returns up to N spatially diverse ideas.
 */
object WholeFrameHunter {

    private const val GRID_COLS = 5
    private const val GRID_ROWS = 7
    private const val MIN_COORD = 0.18f
    private const val MAX_COORD = 0.82f
    private const val MIN_CANDIDATE_DIST = 0.24f
    private const val MIN_SCORE = 0.14f

    /** Runner-up ideas must reach this fraction of the best score, so ideas 2 and 3 are never filler. */
    private const val RUNNER_UP_RATIO = 0.40f

    /** Inner (subject) radii, as a fraction of the frame, tried at every grid position. */
    private val GRID_RADII = floatArrayOf(0.045f, 0.065f, 0.095f)

    /** Desired subject span in the final (zoomed) shot, as a fraction of the frame. */
    private const val TARGET_SUBJECT_SPAN = 0.30f

    private const val SURROUND_SCALE = 2.6f
    private const val MIN_SPREAD = 0.06f
    private const val REL_MIN = -1.5f
    private const val REL_MAX = 3.0f

    private enum class Source { GRID, OBJECT, FACE }

    private data class CenterSurroundMetrics(
        val innerContrast: Float,
        val surroundContrast: Float,
        val lumaSeparation: Float,
        val perimeterCut: Float,
        val tonalRichness: Float,
        val highlightPop: Float,
        val clipFraction: Float
    )

    private data class ColorMetrics(
        val chromaPop: Float,
        val skinRatio: Float,
        val colorSeparation: Float
    )

    private class Spot(
        val source: Source,
        val nx: Float,
        val ny: Float,
        val radius: Float,
        val detBox: NormalizedBox?,
        val cs: CenterSurroundMetrics,
        val cm: ColorMetrics,
        val saliency: Float,
        val fgConf: Float
    ) {
        /** Subject separates from its surroundings in brightness and edge energy. */
        val figureGround: Float =
            cs.lumaSeparation * 0.90f +
                max(0f, cs.innerContrast - cs.surroundContrast) * 1.55f +
                cs.innerContrast * 0.30f -
                cs.surroundContrast * 0.70f

        /** Saturation, color contrast against surroundings, tonal range and glow. Skin is NOT counted here. */
        val lightColor: Float =
            cm.chromaPop * 0.72f +
                cm.colorSeparation * 0.95f +
                cs.tonalRichness * 0.55f +
                cs.highlightPop * 0.35f
    }

    private class Baseline(
        val fgMedian: Float, val fgSpread: Float,
        val lcMedian: Float, val lcSpread: Float,
        val salMedian: Float, val salSpread: Float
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
        maskHeight: Int = 0,
        neuralSaliency: SalientSubjectMetrics? = null,
        cropAestheticScorer: ((NormBox) -> Int?)? = null
    ): List<HuntRecommendation> {
        if (width < 24 || height < 24 || luma.size < width * height || maxCandidates <= 0) return emptyList()
        val geo = scene.geometry
        if (geo.meanLuma < 16f && scene.faces.isEmpty() && scene.objects.isEmpty()) return emptyList()

        val hasColor = argb.size >= width * height
        val saliency = saliencyMap ?: SaliencyMapExtractor.extract(luma, argb, width, height)
        val validFgMask = if (foregroundMask != null && maskWidth > 4 && maskHeight > 4 && foregroundMask.size >= maskWidth * maskHeight) {
            foregroundMask
        } else {
            null
        }
        // The selfie segmenter marks any near object as foreground, and skin-toned pixels also match
        // sand, wood and brick, so both only count when a face or person-type label confirms a human.
        val personEvidence = scene.faces.isNotEmpty() || SubjectLabelJudge.hasPersonEvidence(scene.labels)

        fun sampleFgMask(nx: Float, ny: Float, r: Float): Float {
            if (validFgMask == null) return 0f
            val x0 = ((nx - r) * (maskWidth - 1)).toInt().coerceIn(0, maskWidth - 1)
            val x1 = ((nx + r) * (maskWidth - 1)).toInt().coerceIn(x0, maskWidth - 1)
            val y0 = ((ny - r) * (maskHeight - 1)).toInt().coerceIn(0, maskHeight - 1)
            val y1 = ((ny + r) * (maskHeight - 1)).toInt().coerceIn(y0, maskHeight - 1)
            var sum = 0f
            var cnt = 0
            for (y in y0..y1) {
                val row = y * maskWidth
                for (x in x0..x1) {
                    sum += validFgMask[row + x]
                    cnt++
                }
            }
            return if (cnt > 0) (sum / cnt).coerceIn(0f, 1f) else 0f
        }

        fun measure(source: Source, nx: Float, ny: Float, r: Float, detBox: NormalizedBox? = null): Spot {
            val cs = measureCenterSurround(luma, width, height, nx, ny, r)
            val cm = if (hasColor) measureColorAndSkin(argb, width, height, nx, ny, r) else ColorMetrics(0f, 0f, 0f)
            return Spot(
                source = source,
                nx = nx,
                ny = ny,
                radius = r,
                detBox = detBox,
                cs = cs,
                cm = cm,
                saliency = saliency.sampleRegionMean(nx, ny, r, r),
                fgConf = sampleFgMask(nx, ny, r)
            )
        }

        // 1. Measure the scene: interior grid at three subject sizes. These spots also form the baseline.
        val gridSpots = ArrayList<Spot>(GRID_COLS * GRID_ROWS * GRID_RADII.size)
        for (gy in 0 until GRID_ROWS) {
            val ny = MIN_COORD + (MAX_COORD - MIN_COORD) * (gy.toFloat() / (GRID_ROWS - 1))
            for (gx in 0 until GRID_COLS) {
                val nx = MIN_COORD + (MAX_COORD - MIN_COORD) * (gx.toFloat() / (GRID_COLS - 1))
                for (r in GRID_RADII) gridSpots.add(measure(Source.GRID, nx, ny, r))
            }
        }

        // 2. Measure detections with the same features, at their own size. Category is never used.
        val detectionSpots = ArrayList<Spot>()
        for (obj in scene.objects) {
            val cx = obj.centerX
            val cy = obj.centerY
            if (cx !in MIN_COORD..MAX_COORD || cy !in MIN_COORD..MAX_COORD) continue
            detectionSpots.add(measure(Source.OBJECT, cx, cy, radiusForBox(obj), obj))
        }
        for (face in scene.faces) {
            val cx = face.centerX
            val cy = face.eyeLineY
            if (cx !in MIN_COORD..MAX_COORD || cy !in MIN_COORD..MAX_COORD) continue
            detectionSpots.add(measure(Source.FACE, cx, face.centerY, radiusForBox(face), face))
        }
        val neuralBox = neuralSaliency?.primaryBox
        if (neuralBox != null && neuralSaliency.separationScore >= 0.35f && neuralBox.area in 0.02f..0.60f) {
            val cx = (neuralSaliency.centroid?.x ?: neuralBox.centerX).coerceIn(MIN_COORD, MAX_COORD)
            val cy = (neuralSaliency.centroid?.y ?: neuralBox.centerY).coerceIn(MIN_COORD, MAX_COORD)
            detectionSpots.add(measure(Source.OBJECT, cx, cy, radiusForBox(neuralBox), neuralBox))
        }

        val baseline = buildBaseline(gridSpots)

        // 3. Score every spot the same way.
        val candidates = ArrayList<ScoredCandidate>(gridSpots.size + detectionSpots.size)
        for (spot in gridSpots + detectionSpots) {
            val scored = scoreSpot(spot, baseline, geo, personEvidence) ?: continue
            candidates.add(scored)
        }

        // 4. Pick spatially diverse ideas. Several sizes of the same grid spot collapse into the best one.
        val sorted = candidates.filter { it.score > MIN_SCORE }.sortedByDescending { it.score }
        val best = sorted.firstOrNull()?.score ?: return emptyList()
        val runnerUpFloor = max(MIN_SCORE, best * RUNNER_UP_RATIO)

        val poolLimit = if (cropAestheticScorer != null) maxCandidates + 2 else maxCandidates
        val picked = mutableListOf<ScoredCandidate>()
        for (cand in sorted) {
            if (picked.isNotEmpty() && cand.score < runnerUpFloor) break
            val pt = cand.rec.subjectPoint
            val tooClose = picked.any { prev ->
                hypot((pt.x - prev.rec.subjectPoint.x).toDouble(), (pt.y - prev.rec.subjectPoint.y).toDouble()).toFloat() < MIN_CANDIDATE_DIST
            }
            if (!tooClose) {
                picked.add(cand)
                if (picked.size >= poolLimit) break
            }
        }

        if (cropAestheticScorer == null) {
            return picked.take(maxCandidates).map { it.rec }
        }

        // 5. Re-rank top spatially diverse framing windows through System-1 NIMA Aesthetic.
        val reranked = picked.map { cand ->
            val cropWindow = framingWindowFor(cand.rec)
            val aesScore = cropAestheticScorer(cropWindow)
            if (aesScore != null) {
                val fused = cand.score * 0.58f + (aesScore / 100f) * 1.45f
                val geomHint = (cand.score / max(0.8f, best) * 86f).coerceIn(52f, 94f)
                val finalPredicted = (aesScore * 0.65f + geomHint * 0.35f).toInt().coerceIn(30, 98)
                ScoredCandidate(fused, cand.rec.copy(predictedScore = finalPredicted))
            } else {
                cand
            }
        }.sortedByDescending { it.score }

        return reranked.take(maxCandidates).map { it.rec }
    }

    private fun framingWindowFor(rec: HuntRecommendation): NormBox {
        val zoom = rec.suggestedZoomRatio.coerceIn(1.1f, 3.0f)
        val halfW = (0.5f / zoom).coerceIn(0.16f, 0.48f)
        val halfH = (0.5f / zoom).coerceIn(0.16f, 0.48f)
        val cx = rec.subjectPoint.x.coerceIn(halfW, 1f - halfW)
        val cy = rec.subjectPoint.y.coerceIn(halfH, 1f - halfH)
        return NormBox(
            left = (cx - halfW).coerceIn(0f, 1f),
            top = (cy - halfH).coerceIn(0f, 1f),
            right = (cx + halfW).coerceIn(0f, 1f),
            bottom = (cy + halfH).coerceIn(0f, 1f)
        )
    }

    private fun scoreSpot(
        spot: Spot,
        baseline: Baseline,
        geo: GeometryFeatures,
        personEvidence: Boolean
    ): ScoredCandidate? {
        val cs = spot.cs
        val cm = spot.cm
        val nx = spot.nx
        val ny = spot.ny

        // How much this spot stands out from the rest of this scene (scene-relative, robust).
        val standout =
            rel(spot.figureGround, baseline.fgMedian, baseline.fgSpread) * 0.45f +
                rel(spot.lightColor, baseline.lcMedian, baseline.lcSpread) * 0.35f +
                rel(spot.saliency, baseline.salMedian, baseline.salSpread) * 0.30f

        // Absolute interest keeps a genuinely strong scene from flattening to zero.
        val absolute = spot.figureGround * 0.50f + spot.lightColor * 0.45f + spot.saliency * 0.35f

        val people = if (personEvidence) {
            val fgBoost = if (spot.fgConf >= 0.45f) (spot.fgConf - 0.35f) * 1.35f else 0f
            cm.skinRatio * 0.90f + fgBoost
        } else {
            0f
        }

        // Framing quality of the resulting shot.
        val offCenterDist = hypot((nx - 0.5f).toDouble(), (ny - 0.5f).toDouble()).toFloat()
        val offCenterBonus = if (offCenterDist in 0.08f..0.38f) 0.18f else 0f
        val thirdsBonus = ruleOfThirdsProximity(nx, ny) * 0.22f
        val vanishingBonus = if (geo.convergingLinesScore >= 0.25f) {
            val vd = hypot((nx - geo.estimatedVanishingX).toDouble(), (ny - geo.estimatedVanishingY).toDouble()).toFloat()
            (0.35f - vd).coerceAtLeast(0f) * 1.15f
        } else {
            0f
        }
        val clipPenalty = ((cs.clipFraction - 0.30f) / 0.70f).coerceAtLeast(0f) * 0.60f
        val composition = offCenterBonus + thirdsBonus + vanishingBonus - cs.perimeterCut * 0.35f - clipPenalty

        // Detector evidence says "a coherent thing is here", never what it is.
        val det = spot.detBox
        val prior = when (spot.source) {
            Source.GRID -> 0f
            Source.OBJECT -> 0.20f - (if (det != null && det.area > 0.35f) 0.55f else 0f)
            Source.FACE -> 0.55f + min(det?.area ?: 0f, 0.12f) * 4.0f
        }

        val score = standout * 0.55f + absolute + people + composition + prior
        if (score <= MIN_SCORE) return null

        val style = when {
            spot.source == Source.FACE -> "Portrait"
            personEvidence && (cm.skinRatio >= 0.24f || spot.fgConf >= 0.62f) -> "Portrait"
            geo.convergingLinesScore >= 0.28f && vanishingBonus > 0.14f -> "Perspective"
            spot.source == Source.OBJECT -> "Subject"
            cm.colorSeparation >= 0.20f || cm.chromaPop >= 0.32f || cs.tonalRichness >= 0.38f -> "Light & Color"
            else -> "Detail"
        }

        val rec = when (spot.source) {
            Source.FACE -> {
                val face = det!!
                val h = (face.bottom - face.top).coerceAtLeast(0.08f)
                HuntRecommendation(
                    subjectPoint = NormPoint(nx.coerceIn(0f, 1f), face.eyeLineY.coerceIn(0f, 1f)),
                    box = NormBox(face.left, face.top, face.right, face.bottom),
                    suggestedZoomRatio = (0.42f / h).coerceIn(1.5f, 2.8f),
                    styleTag = style,
                    headline = if (face.eyeLineY < 0.32f) "Tilt up · frame portrait" else "Frame portrait"
                )
            }
            Source.OBJECT -> {
                val obj = det!!
                val span = max(obj.right - obj.left, obj.bottom - obj.top).coerceAtLeast(0.12f)
                HuntRecommendation(
                    subjectPoint = NormPoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f)),
                    box = NormBox(obj.left, obj.top, obj.right, obj.bottom),
                    suggestedZoomRatio = (0.52f / span).coerceIn(1.5f, 3.0f),
                    styleTag = style,
                    headline = headlineFor(style, ny)
                )
            }
            Source.GRID -> {
                val halfW = spot.radius * 1.65f
                val halfH = spot.radius * 1.45f
                HuntRecommendation(
                    subjectPoint = NormPoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f)),
                    box = NormBox(
                        left = (nx - halfW).coerceIn(0.05f, 0.95f),
                        top = (ny - halfH).coerceIn(0.05f, 0.95f),
                        right = (nx + halfW).coerceIn(0.05f, 0.95f),
                        bottom = (ny + halfH).coerceIn(0.05f, 0.95f)
                    ),
                    suggestedZoomRatio = zoomForRadius(spot.radius),
                    styleTag = style,
                    headline = headlineFor(style, ny)
                )
            }
        }
        return ScoredCandidate(score, rec)
    }

    private fun headlineFor(style: String, ny: Float): String = when (style) {
        "Portrait" -> elevationHeadline(ny, "Frame portrait")
        "Perspective" -> "Aim into lines"
        "Subject" -> elevationHeadline(ny, "Isolate subject")
        "Light & Color" -> elevationHeadline(ny, "Frame light & color")
        else -> elevationHeadline(ny, "Frame focal spot")
    }

    /** Zoom so a subject of this radius fills about [TARGET_SUBJECT_SPAN] of the final frame. */
    private fun zoomForRadius(r: Float): Float = (TARGET_SUBJECT_SPAN / (2f * r)).coerceIn(1.2f, 3.0f)

    private fun radiusForBox(box: NormalizedBox): Float =
        (max(box.right - box.left, box.bottom - box.top) * 0.5f).coerceIn(0.04f, 0.14f)

    private fun buildBaseline(spots: List<Spot>): Baseline {
        val fg = FloatArray(spots.size) { spots[it].figureGround }
        val lc = FloatArray(spots.size) { spots[it].lightColor }
        val sal = FloatArray(spots.size) { spots[it].saliency }
        fg.sort(); lc.sort(); sal.sort()
        return Baseline(
            fgMedian = percentile(fg, 0.5f), fgSpread = spread(fg),
            lcMedian = percentile(lc, 0.5f), lcSpread = spread(lc),
            salMedian = percentile(sal, 0.5f), salSpread = spread(sal)
        )
    }

    private fun spread(sorted: FloatArray): Float =
        max(MIN_SPREAD, percentile(sorted, 0.80f) - percentile(sorted, 0.20f))

    private fun percentile(sorted: FloatArray, p: Float): Float {
        if (sorted.isEmpty()) return 0f
        val idx = (p * (sorted.size - 1)).coerceIn(0f, (sorted.size - 1).toFloat())
        val lo = idx.toInt()
        val hi = min(lo + 1, sorted.size - 1)
        val t = idx - lo
        return sorted[lo] * (1f - t) + sorted[hi] * t
    }

    private fun rel(v: Float, median: Float, spread: Float): Float =
        ((v - median) / spread).coerceIn(REL_MIN, REL_MAX)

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
        ny: Float,
        r: Float
    ): CenterSurroundMetrics {
        val cx = (nx * (w - 1)).toInt().coerceIn(2, w - 3)
        val cy = (ny * (h - 1)).toInt().coerceIn(2, h - 3)
        val inRx = max(3, (w * r).toInt())
        val inRy = max(3, (h * r).toInt())
        val outRx = max(inRx + 3, (w * r * SURROUND_SCALE).toInt())
        val outRy = max(inRy + 3, (h * r * SURROUND_SCALE).toInt())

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
        var inClipped = 0
        var inCount = 0

        var outEdgeSum = 0.0
        var outLumaSum = 0.0
        var outCount = 0

        for (y in oy0..oy1 step 2) {
            val row = y * w
            val inY = y in iy0..iy1
            for (x in ox0..ox1 step 2) {
                val li = luma[row + x].toInt() and 0xFF
                val lv = li.toDouble()
                val gx = abs((luma[row + x + 1].toInt() and 0xFF) - (luma[row + x - 1].toInt() and 0xFF))
                val gy = abs((luma[row + w + x].toInt() and 0xFF) - (luma[row - w + x].toInt() and 0xFF))
                val edge = (gx + gy).toDouble()
                if (inY && x in ix0..ix1) {
                    inEdgeSum += edge
                    inLumaSum += lv
                    inLumaSqSum += lv * lv
                    if (li >= 250 || li <= 6) inClipped++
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
        val clipFraction = if (inCount > 0) inClipped.toFloat() / inCount else 0f

        // Edge energy along the crop boundary of the suggested framing: busy edges mean cut-off clutter.
        val pRx = max(4, (w * r * 1.65f).toInt())
        val pRy = max(4, (h * r * 1.45f).toInt())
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
            highlightPop = highlightPop,
            clipFraction = clipFraction
        )
    }

    private fun measureColorAndSkin(
        argb: IntArray,
        w: Int,
        h: Int,
        nx: Float,
        ny: Float,
        r: Float
    ): ColorMetrics {
        val cx = (nx * (w - 1)).toInt().coerceIn(1, w - 2)
        val cy = (ny * (h - 1)).toInt().coerceIn(1, h - 2)
        val inRx = max(3, (w * r).toInt())
        val inRy = max(3, (h * r).toInt())
        val outRx = max(inRx + 3, (w * r * SURROUND_SCALE).toInt())
        val outRy = max(inRy + 3, (h * r * SURROUND_SCALE).toInt())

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
                val rr = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (inY && x in ix0..ix1) {
                    inR += rr; inG += g; inB += b; inN++
                    val mx = max(rr, max(g, b))
                    val mn = min(rr, min(g, b))
                    if (mx > 20) satSum += (mx - mn).toDouble() / mx.toDouble()
                    // Standard BT.601 YCrCb skin-tone cluster
                    val yv = 0.299 * rr + 0.587 * g + 0.114 * b
                    val cb = 128.0 - 0.168736 * rr - 0.331264 * g + 0.5 * b
                    val cr = 128.0 + 0.5 * rr - 0.418688 * g - 0.081312 * b
                    if (yv > 45.0 && cr in 135.0..178.0 && cb in 85.0..128.0) {
                        skinHits++
                    }
                } else {
                    outR += rr; outG += g; outB += b; outN++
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
