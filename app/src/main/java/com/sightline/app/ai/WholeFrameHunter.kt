package com.sightline.app.ai

import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin whole-frame composition hunter: searches an interior 5x7 grid [0.18..0.82]
 * (avoiding ultra-wide edge distortion) using ML Kit detections, local luma contrast, color
 * saturation pop, and rule-of-thirds / leading-line weighting, with a slight off-center bonus
 * so overlooked subjects are surfaced instead of always locking dead center.
 */
object WholeFrameHunter {

    private const val GRID_COLS = 5
    private const val GRID_ROWS = 7
    private const val MIN_COORD = 0.18f
    private const val MAX_COORD = 0.82f

    fun hunt(
        luma: ByteArray,
        argb: IntArray,
        width: Int,
        height: Int,
        scene: SceneFeatures
    ): HuntRecommendation? {
        if (width < 24 || height < 24 || luma.size < width * height) return null
        val geo = scene.geometry
        if (geo.meanLuma < 16f && scene.faces.isEmpty() && scene.objects.isEmpty()) return null

        val hasColor = argb.size >= width * height
        var bestScore = Float.NEGATIVE_INFINITY
        var bestX = 0.5f
        var bestY = 0.5f
        var bestBox = NormBox(0.38f, 0.38f, 0.62f, 0.62f)
        var bestZoom = 1.8f
        var bestStyle = "Detail"
        var bestHeadline = "Center subject"

        // 1. Score explicit ML Kit faces & objects inside usable interior zone
        for (face in scene.faces) {
            val cx = face.centerX
            val cy = face.eyeLineY
            if (cx !in MIN_COORD..MAX_COORD || cy !in MIN_COORD..MAX_COORD) continue
            val offCenter = hypot((cx - 0.5f).toDouble(), (cy - 0.5f).toDouble()).toFloat()
            val score = 1.8f + face.area * 2.5f + offCenter * 0.45f
            if (score > bestScore) {
                bestScore = score
                bestX = cx
                bestY = cy
                bestBox = NormBox(face.left, face.top, face.right, face.bottom)
                val h = (face.bottom - face.top).coerceAtLeast(0.08f)
                bestZoom = (0.42f / h).coerceIn(1.5f, 2.8f)
                bestStyle = "Portrait"
                bestHeadline = "Frame portrait"
            }
        }

        for (obj in scene.objects) {
            val cx = obj.centerX
            val cy = obj.centerY
            if (cx !in MIN_COORD..MAX_COORD || cy !in MIN_COORD..MAX_COORD) continue
            val offCenter = hypot((cx - 0.5f).toDouble(), (cy - 0.5f).toDouble()).toFloat()
            val contrast = regionContrast(luma, width, height, cx, cy)
            val score = 1.35f + contrast * 1.2f + offCenter * 0.55f
            if (score > bestScore) {
                bestScore = score
                bestX = cx
                bestY = cy
                bestBox = NormBox(obj.left, obj.top, obj.right, obj.bottom)
                val span = max(obj.right - obj.left, obj.bottom - obj.top).coerceAtLeast(0.12f)
                bestZoom = (0.52f / span).coerceIn(1.5f, 3.0f)
                bestStyle = "Subject"
                bestHeadline = "Isolate subject"
            }
        }

        // 2. Evaluate 5x7 interior grid cells for overlooked high-contrast / color / leading pockets
        val cellHalfW = 0.09f
        val cellHalfH = 0.08f
        for (gy in 0 until GRID_ROWS) {
            val ny = MIN_COORD + (MAX_COORD - MIN_COORD) * (gy.toFloat() / (GRID_ROWS - 1))
            for (gx in 0 until GRID_COLS) {
                val nx = MIN_COORD + (MAX_COORD - MIN_COORD) * (gx.toFloat() / (GRID_COLS - 1))
                val contrast = regionContrast(luma, width, height, nx, ny)
                val chromaPop = if (hasColor) regionChroma(argb, width, height, nx, ny) else 0f
                val offCenterDist = hypot((nx - 0.5f).toDouble(), (ny - 0.5f).toDouble()).toFloat()
                val offCenterBonus = if (offCenterDist in 0.08f..0.38f) 0.25f else 0f
                val vanishingBonus = if (geo.convergingLinesScore >= 0.25f) {
                    val vd = hypot((nx - geo.estimatedVanishingX).toDouble(), (ny - geo.estimatedVanishingY).toDouble()).toFloat()
                    (0.35f - vd).coerceAtLeast(0f) * 1.1f
                } else {
                    0f
                }

                val score = contrast * 1.4f + chromaPop * 0.9f + offCenterBonus + vanishingBonus
                if (score > bestScore) {
                    bestScore = score
                    bestX = nx
                    bestY = ny
                    bestBox = NormBox(
                        left = (nx - cellHalfW).coerceIn(0.05f, 0.95f),
                        top = (ny - cellHalfH).coerceIn(0.05f, 0.95f),
                        right = (nx + cellHalfW).coerceIn(0.05f, 0.95f),
                        bottom = (ny + cellHalfH).coerceIn(0.05f, 0.95f)
                    )
                    bestZoom = if (chromaPop > 0.35f) 2.0f else 2.2f
                    bestStyle = when {
                        geo.convergingLinesScore >= 0.28f -> "Perspective"
                        chromaPop >= 0.32f -> "Light & Color"
                        else -> "Detail"
                    }
                    bestHeadline = when (bestStyle) {
                        "Perspective" -> "Aim into lines"
                        "Light & Color" -> "Frame warm pocket"
                        else -> "Center detail"
                    }
                }
            }
        }

        if (bestScore <= 0.12f) return null

        return HuntRecommendation(
            subjectPoint = NormPoint(bestX.coerceIn(0f, 1f), bestY.coerceIn(0f, 1f)),
            box = bestBox,
            suggestedZoomRatio = bestZoom,
            styleTag = bestStyle,
            headline = bestHeadline
        )
    }

    private fun regionContrast(luma: ByteArray, w: Int, h: Int, nx: Float, ny: Float): Float {
        val cx = (nx * (w - 1)).toInt().coerceIn(2, w - 3)
        val cy = (ny * (h - 1)).toInt().coerceIn(2, h - 3)
        val rx = max(3, (w * 0.06f).toInt())
        val ry = max(3, (h * 0.06f).toInt())
        val x0 = max(1, cx - rx)
        val x1 = min(w - 2, cx + rx)
        val y0 = max(1, cy - ry)
        val y1 = min(h - 2, cy + ry)

        var edgeSum = 0.0
        var count = 0
        for (y in y0..y1 step 2) {
            val row = y * w
            for (x in x0..x1 step 2) {
                val gx = abs((luma[row + x + 1].toInt() and 0xFF) - (luma[row + x - 1].toInt() and 0xFF))
                val gy = abs((luma[row + w + x].toInt() and 0xFF) - (luma[row - w + x].toInt() and 0xFF))
                edgeSum += gx + gy
                count++
            }
        }
        if (count == 0) return 0f
        return (edgeSum / (count * 120.0)).toFloat().coerceIn(0f, 1f)
    }

    private fun regionChroma(argb: IntArray, w: Int, h: Int, nx: Float, ny: Float): Float {
        val cx = (nx * (w - 1)).toInt().coerceIn(1, w - 2)
        val cy = (ny * (h - 1)).toInt().coerceIn(1, h - 2)
        val rx = max(3, (w * 0.06f).toInt())
        val ry = max(3, (h * 0.06f).toInt())
        val x0 = max(0, cx - rx)
        val x1 = min(w - 1, cx + rx)
        val y0 = max(0, cy - ry)
        val y1 = min(h - 1, cy + ry)

        var satSum = 0.0
        var count = 0
        for (y in y0..y1 step 2) {
            val row = y * w
            for (x in x0..x1 step 2) {
                val p = argb[row + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                if (mx > 20) {
                    satSum += (mx - mn).toDouble() / mx.toDouble()
                }
                count++
            }
        }
        if (count == 0) return 0f
        return (satSum / count).toFloat().coerceIn(0f, 1f)
    }
}
