package com.sightline.app.ai

import com.sightline.app.domain.ViewfinderBounds
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin detector that locates dark camera UI chrome bars (top/bottom in portrait,
 * left/right in landscape) in a downscaled grayscale frame so the overlay grid automatically
 * snaps to the live viewfinder area across 4:3, 16:9, 1:1, and Full modes.
 */
object ViewfinderBoundsDetector {

    fun detect(luma: ByteArray, width: Int, height: Int): ViewfinderBounds? {
        if (width < 24 || height < 24 || luma.size < width * height) return null

        val rowDark = BooleanArray(height)
        val rowMean = FloatArray(height)
        val rowGrad = FloatArray(height)

        for (y in 0 until height) {
            val offset = y * width
            var sum = 0
            var darkCount = 0
            var gradSum = 0
            var prev = luma[offset].toInt() and 0xFF
            for (x in 0 until width) {
                val v = luma[offset + x].toInt() and 0xFF
                sum += v
                if (v <= 38) darkCount++
                gradSum += abs(v - prev)
                prev = v
            }
            val mean = sum.toFloat() / width
            val darkFraction = darkCount.toFloat() / width
            val meanGrad = gradSum.toFloat() / width
            rowMean[y] = mean
            rowGrad[y] = meanGrad
            rowDark[y] = darkFraction >= 0.72f && mean <= 44f
        }

        // Scan from top edge down (cap at 38% of height)
        var topRow = 0
        val maxTop = (height * 0.38f).toInt()
        while (topRow < maxTop && rowDark[topRow]) {
            topRow++
        }

        // Scan from bottom edge up (cap at 38% of height from bottom)
        var bottomRow = height - 1
        val minBottom = (height * 0.62f).toInt()
        while (bottomRow > minBottom && rowDark[bottomRow]) {
            bottomRow--
        }

        // Scan left/right columns for landscape camera pillarboxes
        val colDark = BooleanArray(width)
        val colMean = FloatArray(width)
        for (x in 0 until width) {
            var sum = 0
            var darkCount = 0
            for (y in topRow..bottomRow) {
                val v = luma[y * width + x].toInt() and 0xFF
                sum += v
                if (v <= 38) darkCount++
            }
            val span = max(1, bottomRow - topRow + 1)
            val mean = sum.toFloat() / span
            colMean[x] = mean
            colDark[x] = (darkCount.toFloat() / span) >= 0.72f && mean <= 44f
        }

        var leftCol = 0
        val maxLeft = (width * 0.25f).toInt()
        while (leftCol < maxLeft && colDark[leftCol]) {
            leftCol++
        }

        var rightCol = width - 1
        val minRight = (width * 0.75f).toInt()
        while (rightCol > minRight && colDark[rightCol]) {
            rightCol--
        }

        val activeHeight = bottomRow - topRow + 1
        val activeWidth = rightCol - leftCol + 1
        if (activeHeight < height * 0.36f || activeWidth < width * 0.58f) {
            return null
        }

        // Guard against pitch-black night scenes: ensure the detected interior actually has
        // noticeably brighter luminance or scene texture than the stripped dark bars.
        val hasBar = topRow > 2 || bottomRow < height - 3 || leftCol > 2 || rightCol < width - 3
        if (hasBar) {
            var innerLumaSum = 0f
            var innerGradSum = 0f
            val innerStartY = min(bottomRow, topRow + max(1, activeHeight / 6))
            val innerEndY = max(innerStartY, bottomRow - max(1, activeHeight / 6))
            for (y in innerStartY..innerEndY) {
                innerLumaSum += rowMean[y]
                innerGradSum += rowGrad[y]
            }
            val count = max(1, innerEndY - innerStartY + 1)
            val innerMean = innerLumaSum / count
            val innerGrad = innerGradSum / count
            if (innerMean < 24f && innerGrad < 3.5f) {
                return null
            }
        }

        return ViewfinderBounds(
            leftFraction = if (leftCol <= 2) 0f else leftCol.toFloat() / width,
            topFraction = if (topRow <= 2) 0f else topRow.toFloat() / height,
            rightFraction = if (rightCol >= width - 3) 1f else (rightCol + 1).toFloat() / width,
            bottomFraction = if (bottomRow >= height - 3) 1f else (bottomRow + 1).toFloat() / height
        ).clamped()
    }
}

/**
 * Smooths detected viewfinder bounds over time with deadband jitter suppression.
 */
class ViewfinderBoundsSmoother(
    private val alpha: Float = 0.30f,
    private val deadband: Float = 0.015f
) {
    private var current: ViewfinderBounds? = null

    fun update(detected: ViewfinderBounds?): ViewfinderBounds? {
        if (detected == null) return current
        val prev = current
        if (prev == null) {
            current = detected
            return detected
        }

        val maxDelta = max(
            max(abs(detected.leftFraction - prev.leftFraction), abs(detected.rightFraction - prev.rightFraction)),
            max(abs(detected.topFraction - prev.topFraction), abs(detected.bottomFraction - prev.bottomFraction))
        )
        if (maxDelta < deadband) {
            return prev
        }

        val next = ViewfinderBounds(
            leftFraction = prev.leftFraction + alpha * (detected.leftFraction - prev.leftFraction),
            topFraction = prev.topFraction + alpha * (detected.topFraction - prev.topFraction),
            rightFraction = prev.rightFraction + alpha * (detected.rightFraction - prev.rightFraction),
            bottomFraction = prev.bottomFraction + alpha * (detected.bottomFraction - prev.bottomFraction)
        ).clamped()
        current = next
        return next
    }

    fun reset() {
        current = null
    }
}
