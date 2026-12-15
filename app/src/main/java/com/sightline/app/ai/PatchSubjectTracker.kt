package com.sightline.app.ai

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin Two-Tier RGB+ZNCC Visual Patch Tracker with Lowe-style uniqueness margin:
 * - Tier 1 (Local tracking): Tracks smoothly within a +-26-cell local window around the last
 *   known position with high precision (never teleports across the room).
 * - Tier 2 (Strict global re-acquire): Searches the full viewfinder only when lost/fast-panned,
 *   requiring BOTH strong RGB+ZNCC similarity AND a clear margin over the second-best distant
 *   peak so dark shadows or repetitive clutter cleanly emit "Subject out of view" instead of
 *   false-locking.
 */
class PatchSubjectTracker {

    private var origR: FloatArray? = null
    private var origG: FloatArray? = null
    private var origB: FloatArray? = null
    private var origNorm: Double = 0.0
    private var origMeanR: Double = 0.0
    private var origMeanG: Double = 0.0
    private var origMeanB: Double = 0.0

    private var normCenterX: Float = 0.5f
    private var normCenterY: Float = 0.5f
    private var missedFrames: Int = 0

    var lastScore: Double = 0.0
        private set
    var lastMargin: Double = 0.0
        private set

    // Reusable downsampled RGB buffers & coarse scan scratch
    private var gridR: FloatArray = FloatArray(0)
    private var gridG: FloatArray = FloatArray(0)
    private var gridB: FloatArray = FloatArray(0)
    private var coarseX: IntArray = IntArray(0)
    private var coarseY: IntArray = IntArray(0)
    private var coarseScore: DoubleArray = DoubleArray(0)

    val isActive: Boolean
        get() = origR != null

    fun clear() {
        origR = null
        origG = null
        origB = null
        origNorm = 0.0
        missedFrames = 0
        lastScore = 0.0
        lastMargin = 0.0
    }

    fun pinAt(argb: IntArray, w: Int, h: Int, normX: Float, normY: Float): Boolean {
        if (w < 32 || h < 32 || argb.size < w * h) return false
        val (gw, gh) = downsampleRgb(argb, w, h)
        if (gw < PATCH_DIM + 2 || gh < PATCH_DIM + 2) return false

        val half = PATCH_DIM / 2
        val candidates = listOf(
            0f to 0f,
            0.035f to 0f,
            -0.035f to 0f,
            0f to 0.035f,
            0f to -0.035f
        )
        var bestCx = -1
        var bestCy = -1
        var bestNorm = 0.0
        var bestR: FloatArray? = null
        var bestG: FloatArray? = null
        var bestB: FloatArray? = null
        var bestMr = 0.0
        var bestMg = 0.0
        var bestMb = 0.0

        for ((ox, oy) in candidates) {
            val cx = ((normX + ox).coerceIn(0f, 1f) * (gw - 1)).roundToInt().coerceIn(half, gw - 1 - half)
            val cy = ((normY + oy).coerceIn(0f, 1f) * (gh - 1)).roundToInt().coerceIn(half, gh - 1 - half)
            val rArr = FloatArray(PATCH_LEN)
            val gArr = FloatArray(PATCH_LEN)
            val bArr = FloatArray(PATCH_LEN)
            var sumR = 0.0
            var sumG = 0.0
            var sumB = 0.0
            var idx = 0
            val startY = cy - half
            val startX = cx - half
            for (py in 0 until PATCH_DIM) {
                val rowOff = (startY + py) * gw + startX
                for (px in 0 until PATCH_DIM) {
                    val gi = rowOff + px
                    val rv = gridR[gi]
                    val gv = gridG[gi]
                    val bv = gridB[gi]
                    rArr[idx] = rv
                    gArr[idx] = gv
                    bArr[idx] = bv
                    sumR += rv
                    sumG += gv
                    sumB += bv
                    idx++
                }
            }
            val mR = sumR / PATCH_LEN
            val mG = sumG / PATCH_LEN
            val mB = sumB / PATCH_LEN
            var normSq = 0.0
            for (i in 0 until PATCH_LEN) {
                val dr = (rArr[i] - mR).toFloat()
                val dg = (gArr[i] - mG).toFloat()
                val db = (bArr[i] - mB).toFloat()
                rArr[i] = dr
                gArr[i] = dg
                bArr[i] = db
                normSq += dr * dr + dg * dg + db * db
            }
            val norm = sqrt(normSq)
            if (norm > bestNorm) {
                bestNorm = norm
                bestCx = cx
                bestCy = cy
                bestR = rArr
                bestG = gArr
                bestB = bArr
                bestMr = mR
                bestMg = mG
                bestMb = mB
            }
            // Prefer exact center immediately if sufficiently textured
            if (ox == 0f && oy == 0f && norm >= 12.0) break
        }

        if (bestNorm < 12.0 || bestR == null || bestG == null || bestB == null) return false

        origR = bestR
        origG = bestG
        origB = bestB
        origNorm = bestNorm
        origMeanR = bestMr
        origMeanG = bestMg
        origMeanB = bestMb
        normCenterX = bestCx.toFloat() / max(1, gw - 1)
        normCenterY = bestCy.toFloat() / max(1, gh - 1)
        missedFrames = 0
        lastScore = 1.0
        lastMargin = 1.0
        return true
    }

    fun track(argb: IntArray, w: Int, h: Int): NormalizedBox? {
        val tR = origR ?: return null
        val tG = origG ?: return null
        val tB = origB ?: return null
        if (w < 32 || h < 32 || argb.size < w * h) return null

        val (gw, gh) = downsampleRgb(argb, w, h)
        val half = PATCH_DIM / 2
        if (gw < PATCH_DIM + 2 || gh < PATCH_DIM + 2) return null

        val minCx = half
        val maxCx = gw - 1 - half
        val minCy = half
        val maxCy = gh - 1 - half

        // Tier 1: Local tracking around last known position (prevents cross-room teleporting; 2+ missed frames enter Tier 2 global uniqueness)
        if (missedFrames <= 1) {
            val prevCx = (normCenterX * max(1, gw - 1)).roundToInt().coerceIn(minCx, maxCx)
            val prevCy = (normCenterY * max(1, gh - 1)).roundToInt().coerceIn(minCy, maxCy)
            val localRadius = 26

            var bestCx = prevCx
            var bestCy = prevCy
            var bestCombined = 0.0
            var bestZncc = 0.0
            var bestColorL1 = 255.0
            var bestMeanR = origMeanR
            var bestMeanG = origMeanG
            var bestMeanB = origMeanB

            val lMinY = max(minCy, prevCy - localRadius)
            val lMaxY = min(maxCy, prevCy + localRadius)
            val lMinX = max(minCx, prevCx - localRadius)
            val lMaxX = min(maxCx, prevCx + localRadius)

            var cy = lMinY
            while (cy <= lMaxY) {
                var cx = lMinX
                while (cx <= lMaxX) {
                    val res = scorePatch(gw, cx, cy, half, tR, tG, tB)
                    if (res.combined > bestCombined) {
                        bestCombined = res.combined
                        bestZncc = res.zncc
                        bestColorL1 = res.colorL1
                        bestMeanR = res.meanR
                        bestMeanG = res.meanG
                        bestMeanB = res.meanB
                        bestCx = cx
                        bestCy = cy
                    }
                    cx += 2
                }
                cy += 2
            }

            // Fine 1-cell refinement
            var fineCx = bestCx
            var fineCy = bestCy
            for (fy in max(minCy, bestCy - 2)..min(maxCy, bestCy + 2)) {
                for (fx in max(minCx, bestCx - 2)..min(maxCx, bestCx + 2)) {
                    val res = scorePatch(gw, fx, fy, half, tR, tG, tB)
                    if (res.combined > bestCombined) {
                        bestCombined = res.combined
                        bestZncc = res.zncc
                        bestColorL1 = res.colorL1
                        bestMeanR = res.meanR
                        bestMeanG = res.meanG
                        bestMeanB = res.meanB
                        fineCx = fx
                        fineCy = fy
                    }
                }
            }

            if (bestCombined >= LOCAL_COMBINED_THRESHOLD &&
                bestZncc >= LOCAL_ZNCC_THRESHOLD &&
                bestColorL1 <= LOCAL_MAX_COLOR_L1
            ) {
                missedFrames = 0
                lastScore = bestCombined
                lastMargin = 1.0
                if (bestZncc >= 0.76 && bestCombined >= 0.72) {
                    // Gently adapt to Auto-Exposure shifts while keeping template structure locked
                    origMeanR += 0.12 * (bestMeanR - origMeanR)
                    origMeanG += 0.12 * (bestMeanG - origMeanG)
                    origMeanB += 0.12 * (bestMeanB - origMeanB)
                }
                val (subX, subY) = refineSubPixel(gw, fineCx, fineCy, minCx, maxCx, minCy, maxCy, half, bestCombined, tR, tG, tB)
                normCenterX = subX / max(1, gw - 1)
                normCenterY = subY / max(1, gh - 1)
                return currentBox()
            }
        }

        // Tier 2: Strict global re-acquire with Lowe uniqueness margin
        val maxCoarseCount = ((gw / 3) + 2) * ((gh / 3) + 2)
        if (coarseX.size < maxCoarseCount) {
            coarseX = IntArray(maxCoarseCount)
            coarseY = IntArray(maxCoarseCount)
            coarseScore = DoubleArray(maxCoarseCount)
        }

        var count = 0
        var bestIdx = -1
        var bestCoarseScore = -1.0

        var cy = minCy
        while (cy <= maxCy) {
            var cx = minCx
            while (cx <= maxCx) {
                val res = scorePatch(gw, cx, cy, half, tR, tG, tB)
                if (count < coarseX.size) {
                    coarseX[count] = cx
                    coarseY[count] = cy
                    coarseScore[count] = res.combined
                    if (res.combined > bestCoarseScore) {
                        bestCoarseScore = res.combined
                        bestIdx = count
                    }
                    count++
                }
                cx += 3
            }
            cy += 3
        }

        if (bestIdx >= 0) {
            val (fineCx, fineCy, fineRes) = refinePeak(
                gw, minCx, maxCx, minCy, maxCy, coarseX[bestIdx], coarseY[bestIdx], half, tR, tG, tB
            )

            // Also refine the best distant coarse peak (>= 12 grid cells away) so coarse phase
            // misalignment never inflates the uniqueness margin against duplicate clutter.
            var secondCoarseIdx = -1
            var secondCoarseScore = -1.0
            for (i in 0 until count) {
                val dist = hypot((coarseX[i] - fineCx).toDouble(), (coarseY[i] - fineCy).toDouble())
                if (dist >= 12.0 && coarseScore[i] > secondCoarseScore) {
                    secondCoarseScore = coarseScore[i]
                    secondCoarseIdx = i
                }
            }

            val secondBest = if (secondCoarseIdx >= 0) {
                refinePeak(
                    gw, minCx, maxCx, minCy, maxCy,
                    coarseX[secondCoarseIdx], coarseY[secondCoarseIdx], half, tR, tG, tB
                ).third.combined
            } else {
                0.0
            }

            val margin = fineRes.combined - secondBest
            lastScore = fineRes.combined
            lastMargin = margin

            if (fineRes.combined >= GLOBAL_COMBINED_THRESHOLD &&
                fineRes.zncc >= GLOBAL_ZNCC_THRESHOLD &&
                fineRes.colorL1 <= GLOBAL_MAX_COLOR_L1 &&
                margin >= GLOBAL_MIN_MARGIN
            ) {
                missedFrames = 0
                val (subX, subY) = refineSubPixel(gw, fineCx, fineCy, minCx, maxCx, minCy, maxCy, half, fineRes.combined, tR, tG, tB)
                normCenterX = subX / max(1, gw - 1)
                normCenterY = subY / max(1, gh - 1)
                return currentBox()
            }
        } else {
            lastScore = 0.0
            lastMargin = 0.0
        }

        missedFrames++
        // Bridge 1 brief motion-blur frame; then return null while keeping template alive
        return if (missedFrames == 1) currentBox() else null
    }

    private fun refinePeak(
        gw: Int,
        minCx: Int,
        maxCx: Int,
        minCy: Int,
        maxCy: Int,
        peakCx: Int,
        peakCy: Int,
        half: Int,
        tR: FloatArray,
        tG: FloatArray,
        tB: FloatArray
    ): Triple<Int, Int, PatchScore> {
        var bestCx = peakCx
        var bestCy = peakCy
        var bestRes = PatchScore(0.0, 0.0, 255.0)
        for (fy in max(minCy, peakCy - 3)..min(maxCy, peakCy + 3)) {
            for (fx in max(minCx, peakCx - 3)..min(maxCx, peakCx + 3)) {
                val res = scorePatch(gw, fx, fy, half, tR, tG, tB)
                if (res.combined > bestRes.combined) {
                    bestRes = res
                    bestCx = fx
                    bestCy = fy
                }
            }
        }
        return Triple(bestCx, bestCy, bestRes)
    }

    private fun refineSubPixel(
        gw: Int,
        cx: Int,
        cy: Int,
        minCx: Int,
        maxCx: Int,
        minCy: Int,
        maxCy: Int,
        half: Int,
        centerScore: Double,
        tR: FloatArray,
        tG: FloatArray,
        tB: FloatArray
    ): Pair<Float, Float> {
        val ox = if (cx in (minCx + 1)..(maxCx - 1)) {
            val sL = scorePatch(gw, cx - 1, cy, half, tR, tG, tB).combined
            val sR = scorePatch(gw, cx + 1, cy, half, tR, tG, tB).combined
            parabolicOffset(sL, centerScore, sR)
        } else 0f
        val oy = if (cy in (minCy + 1)..(maxCy - 1)) {
            val sU = scorePatch(gw, cx, cy - 1, half, tR, tG, tB).combined
            val sD = scorePatch(gw, cx, cy + 1, half, tR, tG, tB).combined
            parabolicOffset(sU, centerScore, sD)
        } else 0f
        return (cx + ox) to (cy + oy)
    }

    private fun parabolicOffset(left: Double, center: Double, right: Double): Float {
        val denom = left - 2.0 * center + right
        if (denom >= -1e-6) return 0f
        return (0.5 * (left - right) / denom).toFloat().coerceIn(-0.48f, 0.48f)
    }

    private data class PatchScore(
        val combined: Double,
        val zncc: Double,
        val colorL1: Double,
        val meanR: Double = 0.0,
        val meanG: Double = 0.0,
        val meanB: Double = 0.0
    )

    private fun scorePatch(
        gw: Int,
        cx: Int,
        cy: Int,
        half: Int,
        tR: FloatArray,
        tG: FloatArray,
        tB: FloatArray
    ): PatchScore {
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumR2 = 0.0
        var sumG2 = 0.0
        var sumB2 = 0.0
        var dot = 0.0
        var idx = 0
        val startY = cy - half
        val startX = cx - half

        for (py in 0 until PATCH_DIM) {
            val rowOff = (startY + py) * gw + startX
            for (px in 0 until PATCH_DIM) {
                val gi = rowOff + px
                val rv = gridR[gi].toDouble()
                val gv = gridG[gi].toDouble()
                val bv = gridB[gi].toDouble()
                sumR += rv
                sumG += gv
                sumB += bv
                sumR2 += rv * rv
                sumG2 += gv * gv
                sumB2 += bv * bv
                dot += tR[idx] * rv + tG[idx] * gv + tB[idx] * bv
                idx++
            }
        }

        val mR = sumR / PATCH_LEN
        val mG = sumG / PATCH_LEN
        val mB = sumB / PATCH_LEN
        val dR = abs(mR - origMeanR)
        val dG = abs(mG - origMeanG)
        val dB = abs(mB - origMeanB)
        val colorL1 = (dR + dG + dB) / 3.0

        val varSum = (sumR2 - PATCH_LEN * mR * mR) +
            (sumG2 - PATCH_LEN * mG * mG) +
            (sumB2 - PATCH_LEN * mB * mB)
        if (varSum < 24.0) return PatchScore(0.0, 0.0, colorL1)

        val zncc = (dot / (origNorm * sqrt(varSum))).coerceIn(-1.0, 1.0)
        if (zncc <= 0.0) return PatchScore(0.0, zncc, colorL1)

        val colorDistSq = dR * dR + dG * dG + dB * dB
        val colorFactor = exp(-colorDistSq / (COLOR_SIGMA * COLOR_SIGMA))
        val combined = zncc * (0.45 + 0.55 * colorFactor)
        return PatchScore(combined, zncc, colorL1, mR, mG, mB)
    }

    private fun downsampleRgb(argb: IntArray, w: Int, h: Int): Pair<Int, Int> {
        val shortSide = min(w, h)
        val stride = max(1, (shortSide / TARGET_GRID_SHORT_SIDE))
        val gw = w / stride
        val gh = h / stride
        val needed = gw * gh
        if (gridR.size < needed) {
            gridR = FloatArray(needed)
            gridG = FloatArray(needed)
            gridB = FloatArray(needed)
        }

        val boxArea = (stride * stride).toFloat()
        for (gy in 0 until gh) {
            val sy0 = gy * stride
            val outRow = gy * gw
            for (gx in 0 until gw) {
                val sx0 = gx * stride
                var sr = 0
                var sg = 0
                var sb = 0
                for (dy in 0 until stride) {
                    val rowOff = (sy0 + dy) * w + sx0
                    for (dx in 0 until stride) {
                        val c = argb[rowOff + dx]
                        sr += (c ushr 16) and 0xFF
                        sg += (c ushr 8) and 0xFF
                        sb += c and 0xFF
                    }
                }
                val gi = outRow + gx
                gridR[gi] = sr / boxArea
                gridG[gi] = sg / boxArea
                gridB[gi] = sb / boxArea
            }
        }
        return gw to gh
    }

    private fun currentBox(): NormalizedBox = NormalizedBox(
        left = (normCenterX - 0.08f).coerceIn(0f, 0.84f),
        top = (normCenterY - 0.07f).coerceIn(0f, 0.86f),
        right = (normCenterX + 0.08f).coerceIn(0.16f, 1f),
        bottom = (normCenterY + 0.07f).coerceIn(0.14f, 1f)
    )

    companion object {
        private const val TARGET_GRID_SHORT_SIDE = 90
        private const val PATCH_DIM = 11
        private const val PATCH_LEN = PATCH_DIM * PATCH_DIM
        private const val COLOR_SIGMA = 58.0

        private const val LOCAL_COMBINED_THRESHOLD = 0.54
        private const val LOCAL_ZNCC_THRESHOLD = 0.52
        private const val LOCAL_MAX_COLOR_L1 = 62.0

        private const val GLOBAL_COMBINED_THRESHOLD = 0.72
        private const val GLOBAL_ZNCC_THRESHOLD = 0.68
        private const val GLOBAL_MAX_COLOR_L1 = 36.0
        private const val GLOBAL_MIN_MARGIN = 0.055
    }
}
