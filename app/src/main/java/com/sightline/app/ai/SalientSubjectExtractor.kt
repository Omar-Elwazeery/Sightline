package com.sightline.app.ai

import com.sightline.app.domain.NormPoint
import kotlin.math.max
import kotlin.math.min

data class SalientSubjectMetrics(
    val primaryBox: NormalizedBox? = null,
    val centroid: NormPoint? = null,
    val separationScore: Float = 0f,
    val borderCutFraction: Float = 0f,
    val edgeClutterScore: Float = 0f,
    val clutterSide: String? = null,
    val areaFraction: Float = 0f,
    val peakSaliency: Float = 0f
)

/**
 * Extracts primary connected salient subject box, figure-ground separation, border cut-off,
 * and peripheral clutter direction from a normalized [0..1] saliency mask (e.g. U2-Netp 64x64).
 */
object SalientSubjectExtractor {

    fun extract(mask: FloatArray, width: Int, height: Int): SalientSubjectMetrics {
        if (width < 8 || height < 8 || mask.size < width * height) {
            return SalientSubjectMetrics()
        }
        val n = width * height
        var maxVal = 0f
        var meanSum = 0.0
        for (i in 0 until n) {
            val v = mask[i].coerceIn(0f, 1f)
            if (v > maxVal) maxVal = v
            meanSum += v
        }
        val globalMean = (meanSum / n).toFloat()
        if (maxVal < 0.25f) {
            return SalientSubjectMetrics(peakSaliency = maxVal)
        }

        // Adaptive threshold isolating coherent foreground mass without catching flat background.
        val thresh = max(0.32f, min(0.68f, max(maxVal * 0.48f, globalMean + 0.16f)))
        val visited = BooleanArray(n)
        val queue = IntArray(n)

        var bestMass = 0.0
        var bestPixels: IntArray? = null
        var bestCount = 0
        var bestMinX = width
        var bestMaxX = 0
        var bestMinY = height
        var bestMaxY = 0
        var bestWeightedX = 0.0
        var bestWeightedY = 0.0

        val scratch = IntArray(n)
        for (start in 0 until n) {
            if (visited[start] || mask[start] < thresh) continue
            var qHead = 0
            var qTail = 0
            queue[qTail++] = start
            visited[start] = true

            var mass = 0.0
            var count = 0
            var minX = width
            var maxX = 0
            var minY = height
            var maxY = 0
            var wx = 0.0
            var wy = 0.0

            while (qHead < qTail) {
                val idx = queue[qHead++]
                val x = idx % width
                val y = idx / width
                val v = mask[idx].coerceIn(0f, 1f).toDouble()
                scratch[count++] = idx
                mass += v
                wx += x * v
                wy += y * v
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y

                if (x > 0) {
                    val ni = idx - 1
                    if (!visited[ni] && mask[ni] >= thresh) {
                        visited[ni] = true
                        queue[qTail++] = ni
                    }
                }
                if (x + 1 < width) {
                    val ni = idx + 1
                    if (!visited[ni] && mask[ni] >= thresh) {
                        visited[ni] = true
                        queue[qTail++] = ni
                    }
                }
                if (y > 0) {
                    val ni = idx - width
                    if (!visited[ni] && mask[ni] >= thresh) {
                        visited[ni] = true
                        queue[qTail++] = ni
                    }
                }
                if (y + 1 < height) {
                    val ni = idx + width
                    if (!visited[ni] && mask[ni] >= thresh) {
                        visited[ni] = true
                        queue[qTail++] = ni
                    }
                }
            }

            if (mass > bestMass && count >= 3) {
                bestMass = mass
                bestCount = count
                bestMinX = minX
                bestMaxX = maxX
                bestMinY = minY
                bestMaxY = maxY
                bestWeightedX = wx
                bestWeightedY = wy
                bestPixels = scratch.copyOf(count)
            }
        }

        val primarySet = BooleanArray(n)
        if (bestPixels == null || bestMass < 1.5) {
            return SalientSubjectMetrics(peakSaliency = maxVal)
        }
        for (i in 0 until bestCount) {
            primarySet[bestPixels[i]] = true
        }

        val wF = (width - 1).coerceAtLeast(1).toFloat()
        val hF = (height - 1).coerceAtLeast(1).toFloat()
        val box = NormalizedBox(
            left = (bestMinX / wF).coerceIn(0f, 1f),
            top = (bestMinY / hF).coerceIn(0f, 1f),
            right = (bestMaxX / wF).coerceIn(0f, 1f),
            bottom = (bestMaxY / hF).coerceIn(0f, 1f)
        )
        val centroid = NormPoint(
            x = ((bestWeightedX / bestMass) / wF).toFloat().coerceIn(0f, 1f),
            y = ((bestWeightedY / bestMass) / hF).toFloat().coerceIn(0f, 1f)
        )

        var inSum = 0.0
        var inCnt = 0
        var outSum = 0.0
        var outCnt = 0

        val borderMarginX = max(1, (width * 0.04f).toInt())
        val borderMarginY = max(1, (height * 0.04f).toInt())
        var borderStrong = 0
        var borderTotal = 0

        val clutterBandX = max(2, (width * 0.14f).toInt())
        val clutterBandY = max(2, (height * 0.14f).toInt())
        var leftClutter = 0.0
        var rightClutter = 0.0
        var topClutter = 0.0
        var bottomClutter = 0.0
        var sideBandCount = 0

        for (y in 0 until height) {
            val row = y * width
            val onBorderY = y < borderMarginY || y >= height - borderMarginY
            val onBandTop = y < clutterBandY
            val onBandBot = y >= height - clutterBandY
            for (x in 0 until width) {
                val idx = row + x
                val v = mask[idx].coerceIn(0f, 1f)
                val isPrimary = primarySet[idx]
                if (isPrimary) {
                    inSum += v
                    inCnt++
                } else {
                    outSum += v
                    outCnt++
                }
                val onBorder = onBorderY || x < borderMarginX || x >= width - borderMarginX
                if (onBorder) {
                    borderTotal++
                    if (isPrimary && v >= 0.45f) borderStrong++
                }
                val onBandLeft = x < clutterBandX
                val onBandRight = x >= width - clutterBandX
                if (!isPrimary && (onBandLeft || onBandRight || onBandTop || onBandBot)) {
                    sideBandCount++
                    if (v >= 0.35f) {
                        val excess = (v - 0.30f).toDouble()
                        if (onBandLeft) leftClutter += excess
                        if (onBandRight) rightClutter += excess
                        if (onBandTop) topClutter += excess
                        if (onBandBot) bottomClutter += excess
                    }
                }
            }
        }

        val inMean = if (inCnt > 0) (inSum / inCnt).toFloat() else 0f
        val outMean = if (outCnt > 0) (outSum / outCnt).toFloat() else 0f
        val separation = ((inMean - outMean) / 0.65f).coerceIn(0f, 1f)
        val borderCut = if (borderTotal > 0) {
            (borderStrong.toFloat() / max(1, borderTotal / 4)).coerceIn(0f, 1f)
        } else {
            0f
        }

        val normFactor = max(12.0, sideBandCount * 0.12)
        val sideScores = listOf(
            "left" to (leftClutter / normFactor).toFloat(),
            "right" to (rightClutter / normFactor).toFloat(),
            "top" to (topClutter / normFactor).toFloat(),
            "bottom" to (bottomClutter / normFactor).toFloat()
        )
        val worstSide = sideScores.maxByOrNull { it.second }
        val clutterScore = (worstSide?.second ?: 0f).coerceIn(0f, 1f)
        val clutterSide = if (clutterScore >= 0.24f) worstSide?.first else null

        return SalientSubjectMetrics(
            primaryBox = box,
            centroid = centroid,
            separationScore = separation,
            borderCutFraction = borderCut,
            edgeClutterScore = clutterScore,
            clutterSide = clutterSide,
            areaFraction = (bestCount.toFloat() / n).coerceIn(0f, 1f),
            peakSaliency = maxVal
        )
    }
}
