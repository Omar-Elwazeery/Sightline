package com.sightline.app.ai

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class GeometryFeatures(
    val bilateralSymmetry: Float = 0f,
    val horizonStrength: Float = 0f,
    val horizonY: Float = 0.5f,
    val diagonalEnergyRatio: Float = 0f,
    val dominantDiagonalPositive: Boolean = true,
    val convergingLinesScore: Float = 0f,
    val estimatedVanishingX: Float = 0.5f,
    val estimatedVanishingY: Float = 0.382f,
    val borderFrameContrast: Float = 0f,
    val saliencyCentroidX: Float = 0.5f,
    val saliencyCentroidY: Float = 0.5f,
    val saliencyConcentration: Float = 0f,
    val meanLuma: Float = 128f,
    val upperRegionInterest: Float = 0f,
    val lowerRegionInterest: Float = 0f
)

/**
 * Pure-Kotlin visual geometry analyzer operating on a downscaled grayscale crop.
 * Honors an optional boolean exclusion mask so Sightline's own drawn composition lines
 * never create false-positive horizons, symmetry, or diagonals.
 */
object GeometryFeatureExtractor {

    fun extract(
        luma: ByteArray,
        width: Int,
        height: Int,
        exclusionMask: BooleanArray? = null,
        argb: IntArray = IntArray(0)
    ): GeometryFeatures {
        if (width < 16 || height < 16 || luma.size < width * height) {
            return GeometryFeatures()
        }

        val hasMask = exclusionMask != null && exclusionMask.size >= width * height

        fun pixel(x: Int, y: Int): Int = luma[y * width + x].toInt() and 0xFF
        fun isMasked(x: Int, y: Int): Boolean = hasMask && exclusionMask[y * width + x]

        // 1. Bilateral horizontal symmetry (left half vs mirrored right half)
        var sumDiff = 0.0
        var sumSqA = 0.0
        var sumSqB = 0.0
        var meanA = 0.0
        var meanB = 0.0
        var symSamples = 0

        val startY = (height * 0.10f).toInt()
        val endY = (height * 0.90f).toInt()
        val halfW = width / 2

        for (y in startY until endY step 2) {
            for (x in 1 until halfW step 2) {
                val mx = width - 1 - x
                if (isMasked(x, y) || isMasked(mx, y)) continue
                val a = pixel(x, y).toDouble()
                val b = pixel(mx, y).toDouble()
                meanA += a
                meanB += b
                symSamples++
            }
        }

        val bilateralSymmetry = if (symSamples > 16) {
            meanA /= symSamples
            meanB /= symSamples
            var cov = 0.0
            for (y in startY until endY step 2) {
                for (x in 1 until halfW step 2) {
                    val mx = width - 1 - x
                    if (isMasked(x, y) || isMasked(mx, y)) continue
                    val da = pixel(x, y) - meanA
                    val db = pixel(mx, y) - meanB
                    cov += da * db
                    sumSqA += da * da
                    sumSqB += db * db
                    sumDiff += abs(pixel(x, y) - pixel(mx, y))
                }
            }
            val denom = sqrt(sumSqA * sumSqB)
            val corr = if (denom > 1e-3) ((cov / denom) + 1.0) * 0.5 else 0.0
            val l1Sim = (1.0 - (sumDiff / (symSamples * 255.0))).coerceIn(0.0, 1.0)
            // Blend structural correlation with absolute brightness symmetry
            (corr * 0.55 + l1Sim * 0.45).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        // 2. Sobel gradient orientation, horizon scan, converging leading lines, & saliency
        val rowHorizEnergy = FloatArray(height)
        var totalEdgeEnergy = 0.0
        var horizEdgeEnergy = 0.0
        var diagPosEnergy = 0.0 // "/" diagonal (bottom-left to top-right, gx*gy > 0 in screen coords)
        var diagNegEnergy = 0.0 // "\" diagonal (top-left to bottom-right, gx*gy < 0 in screen coords)

        // Converging perspective: left half rising toward center (+45), right half falling from center (-45)
        var leftConvergeEnergy = 0.0
        var rightConvergeEnergy = 0.0

        var salSumW = 0.0
        var activePixels = 0

        val gridCols = 6
        val gridRows = 8
        val cellCount = gridCols * gridRows
        val cellEnergy = DoubleArray(cellCount)
        val cellSumX = DoubleArray(cellCount)
        val cellSumY = DoubleArray(cellCount)

        for (y in 1 until height - 1) {
            var rowH = 0f
            for (x in 1 until width - 1) {
                if (isMasked(x, y) || isMasked(x - 1, y) || isMasked(x + 1, y) ||
                    isMasked(x, y - 1) || isMasked(x, y + 1)
                ) {
                    continue
                }
                activePixels++

                val p00 = pixel(x - 1, y - 1)
                val p10 = pixel(x, y - 1)
                val p20 = pixel(x + 1, y - 1)
                val p01 = pixel(x - 1, y)
                val p21 = pixel(x + 1, y)
                val p02 = pixel(x - 1, y + 1)
                val p12 = pixel(x, y + 1)
                val p22 = pixel(x + 1, y + 1)

                val gx = (-p00 + p20 - 2 * p01 + 2 * p21 - p02 + p22).toDouble()
                val gy = (-p00 - 2 * p10 - p20 + p02 + 2 * p12 + p22).toDouble()
                val mag = hypot(gx, gy)
                if (mag < 24.0) continue

                totalEdgeEnergy += mag

                // Edge orientation angle (tangent direction perpendicular to gradient)
                // Gradient angle theta in [-pi, pi]
                val gradAngleDeg = abs(atan2(gy, gx) * 180.0 / PI)
                // Horizontal edge has vertical gradient (~90 deg)
                if (gradAngleDeg in 70.0..110.0) {
                    horizEdgeEnergy += mag
                    rowH += mag.toFloat()
                } else if (gradAngleDeg in 22.0..68.0 || gradAngleDeg in 112.0..158.0) {
                    // Screen coordinates: Y points down.
                    // Top-left to bottom-right line (\) has gx and gy with opposite signs?
                    // Line y = x => f(x,y) = g(x - y) => df/dx = +g', df/dy = -g' => gx*gy < 0.
                    // Bottom-left to top-right line (/) has f(x,y) = g(x + y) => gx*gy > 0.
                    if (gx * gy > 0) {
                        diagPosEnergy += mag
                        if (x < halfW && y > height / 3) leftConvergeEnergy += mag
                    } else {
                        diagNegEnergy += mag
                        if (x >= halfW && y > height / 3) rightConvergeEnergy += mag
                    }
                }

                // Saliency grid accumulation (ignore outer 8% border chrome, mild center focus)
                val nx = x.toDouble() / (width - 1)
                val ny = y.toDouble() / (height - 1)
                if (nx in 0.08..0.92 && ny in 0.08..0.92) {
                    val dxCenter = nx - 0.5
                    val dyCenter = ny - 0.5
                    val radialFalloff = (1.0 - (dxCenter * dxCenter + dyCenter * dyCenter) * 1.1).coerceIn(0.35, 1.0)
                    val w = mag * radialFalloff
                    val col = (nx * gridCols).toInt().coerceIn(0, gridCols - 1)
                    val row = (ny * gridRows).toInt().coerceIn(0, gridRows - 1)
                    val idx = row * gridCols + col
                    cellEnergy[idx] += w
                    cellSumX[idx] += w * nx
                    cellSumY[idx] += w * ny
                    salSumW += w
                }
            }
            rowHorizEnergy[y] = rowH
        }

        // 3. Horizon peak in the middle [20%..80%] vertical band
        val hStart = max(2, (height * 0.20f).toInt())
        val hEnd = min(height - 3, (height * 0.80f).toInt())
        var bestRow = height / 2
        var bestBandSum = 0f
        for (y in hStart..hEnd) {
            val band = rowHorizEnergy[y - 1] + rowHorizEnergy[y] + rowHorizEnergy[y + 1]
            if (band > bestBandSum) {
                bestBandSum = band
                bestRow = y
            }
        }
        val maxTheoreticalBand = 3f * width * 320f
        val horizonStrength = (bestBandSum / max(1f, maxTheoreticalBand * 0.35f)).coerceIn(0f, 1f)
        val horizonY = bestRow.toFloat() / (height - 1)

        // 4. Diagonal energy & converging perspective score
        val diagTotal = diagPosEnergy + diagNegEnergy
        val diagonalEnergyRatio = if (totalEdgeEnergy > 1.0) {
            (diagTotal / totalEdgeEnergy).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
        val dominantDiagonalPositive = diagPosEnergy >= diagNegEnergy

        val convergingLinesScore = if (totalEdgeEnergy > 1.0) {
            val pairedMin = min(leftConvergeEnergy, rightConvergeEnergy) * 2.0
            ((pairedMin / totalEdgeEnergy) * 1.45).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        val convergeSum = leftConvergeEnergy + rightConvergeEnergy
        val estimatedVanishingX = if (convergeSum > 1.0 && convergingLinesScore > 0.15f) {
            (0.5 + 0.25 * (rightConvergeEnergy - leftConvergeEnergy) / convergeSum)
                .toFloat()
                .coerceIn(0.25f, 0.75f)
        } else {
            0.5f
        }

        val estimatedVanishingY = if (horizonStrength > 0.25f) {
            horizonY.coerceIn(0.20f, 0.65f)
        } else {
            0.382f
        }

        // 5. Border frame-in-frame contrast (outer 14% ring vs inner 60% core)
        var borderSum = 0.0
        var borderCount = 0
        var centerSum = 0.0
        var centerCount = 0
        var totalLumaSum = 0.0
        var totalLumaSamples = 0
        val bx0 = (width * 0.14f).toInt()
        val bx1 = (width * 0.86f).toInt()
        val by0 = (height * 0.14f).toInt()
        val by1 = (height * 0.86f).toInt()
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                if (isMasked(x, y)) continue
                val v = pixel(x, y).toDouble()
                totalLumaSum += v
                totalLumaSamples++
                val inCenter = x in bx0..bx1 && y in by0..by1
                if (inCenter) {
                    centerSum += v
                    centerCount++
                } else {
                    borderSum += v
                    borderCount++
                }
            }
        }
        val meanLuma = if (totalLumaSamples > 0) (totalLumaSum / totalLumaSamples).toFloat() else 128f
        val borderFrameContrast = if (borderCount > 8 && centerCount > 8) {
            val bMean = borderSum / borderCount
            val cMean = centerSum / centerCount
            // Strong dark outer frame surrounding brighter interior
            val darkFrame = ((cMean - bMean) / 110.0).coerceIn(0.0, 1.0)
            if (bMean < 75.0 && cMean > bMean + 25.0) darkFrame.toFloat() else 0f
        } else {
            0f
        }

        // 6. Local 6x8 grid-peak saliency centroid & peak-to-mean concentration
        val cx: Float
        val cy: Float
        val concentration: Float
        if (salSumW > 1e-3 && activePixels > 0) {
            var bestIdx = 0
            var bestEnergy = -1.0
            for (i in 0 until cellCount) {
                if (cellEnergy[i] > bestEnergy) {
                    bestEnergy = cellEnergy[i]
                    bestIdx = i
                }
            }
            val bestRowIdx = bestIdx / gridCols
            val bestColIdx = bestIdx % gridCols
            var localW = 0.0
            var localX = 0.0
            var localY = 0.0
            for (dr in -1..1) {
                for (dc in -1..1) {
                    val rr = bestRowIdx + dr
                    val cc = bestColIdx + dc
                    if (rr in 0 until gridRows && cc in 0 until gridCols) {
                        val idx = rr * gridCols + cc
                        localW += cellEnergy[idx]
                        localX += cellSumX[idx]
                        localY += cellSumY[idx]
                    }
                }
            }
            cx = if (localW > 1e-3) (localX / localW).toFloat().coerceIn(0.08f, 0.92f) else 0.5f
            cy = if (localW > 1e-3) (localY / localW).toFloat().coerceIn(0.08f, 0.92f) else 0.5f

            val meanCell = salSumW / cellCount
            val peakRatio = if (meanCell > 1e-3) bestEnergy / meanCell else 1.0
            concentration = ((peakRatio - 1.0) / 3.0).toFloat().coerceIn(0f, 1f)
        } else {
            cx = 0.5f
            cy = 0.5f
            concentration = 0f
        }

        // 7. Symmetrical, unbiased visual richness above vs below the horizon split
        val splitY = (if (horizonStrength >= 0.22f) bestRow else height / 2)
            .coerceIn(max(2, (height * 0.20f).toInt()), min(height - 3, (height * 0.80f).toInt()))
        val hasColor = argb.size >= width * height

        fun computeRegionInterest(yStart: Int, yEnd: Int): Float {
            var count = 0
            var lSum = 0.0
            var lSqSum = 0.0
            var edgeSum = 0.0
            var satSum = 0.0
            var rSum = 0.0; var gSum = 0.0; var bSum = 0.0
            var rSq = 0.0; var gSq = 0.0; var bSq = 0.0
            val y0 = max(1, yStart)
            val y1 = min(height - 2, yEnd)
            for (y in y0..y1 step 2) {
                val row = y * width
                for (x in 1 until width - 1 step 2) {
                    if (isMasked(x, y)) continue
                    val lv = pixel(x, y).toDouble()
                    lSum += lv
                    lSqSum += lv * lv
                    val gx = abs(pixel(x + 1, y) - pixel(x - 1, y)).toDouble()
                    val gy = abs(pixel(x, y + 1) - pixel(x, y - 1)).toDouble()
                    edgeSum += gx + gy
                    if (hasColor) {
                        val p = argb[row + x]
                        val r = ((p shr 16) and 0xFF).toDouble()
                        val g = ((p shr 8) and 0xFF).toDouble()
                        val b = (p and 0xFF).toDouble()
                        val mx = max(r, max(g, b))
                        val mn = min(r, min(g, b))
                        if (mx > 18.0) satSum += (mx - mn) / mx
                        rSum += r; gSum += g; bSum += b
                        rSq += r * r; gSq += g * g; bSq += b * b
                    }
                    count++
                }
            }
            if (count < 8) return 0f
            val meanL = lSum / count
            val lumaStd = sqrt(max(0.0, lSqSum / count - meanL * meanL))
            val tonalRange = (lumaStd / 68.0).coerceIn(0.0, 1.0)
            val detail = ((edgeSum / count) / 85.0).coerceIn(0.0, 1.0)
            return if (hasColor) {
                val meanSat = (satSum / count).coerceIn(0.0, 1.0)
                val rStd = sqrt(max(0.0, rSq / count - (rSum / count) * (rSum / count)))
                val gStd = sqrt(max(0.0, gSq / count - (gSum / count) * (gSum / count)))
                val bStd = sqrt(max(0.0, bSq / count - (bSum / count) * (bSum / count)))
                val rgbSpread = ((rStd + gStd + bStd) / (3.0 * 55.0)).coerceIn(0.0, 1.0)
                val colorRichness = (0.65 * meanSat + 0.35 * rgbSpread).coerceIn(0.0, 1.0)
                (0.40 * tonalRange + 0.30 * detail + 0.30 * colorRichness).toFloat().coerceIn(0f, 1f)
            } else {
                (0.55 * tonalRange + 0.45 * detail).toFloat().coerceIn(0f, 1f)
            }
        }

        val upperRegionInterest = computeRegionInterest(1, splitY - 1)
        val lowerRegionInterest = computeRegionInterest(splitY, height - 2)

        return GeometryFeatures(
            bilateralSymmetry = bilateralSymmetry,
            horizonStrength = horizonStrength,
            horizonY = horizonY,
            diagonalEnergyRatio = diagonalEnergyRatio,
            dominantDiagonalPositive = dominantDiagonalPositive,
            convergingLinesScore = convergingLinesScore,
            estimatedVanishingX = estimatedVanishingX,
            estimatedVanishingY = estimatedVanishingY,
            borderFrameContrast = borderFrameContrast,
            saliencyCentroidX = cx,
            saliencyCentroidY = cy,
            saliencyConcentration = concentration,
            meanLuma = meanLuma,
            upperRegionInterest = upperRegionInterest,
            lowerRegionInterest = lowerRegionInterest
        )
    }
}
