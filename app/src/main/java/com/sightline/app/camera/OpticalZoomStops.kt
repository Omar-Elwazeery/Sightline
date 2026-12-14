package com.sightline.app.camera

import kotlin.math.abs
import kotlin.math.roundToInt

data class ZoomStop(
    val ratio: Float,
    val label: String,
    val isOptical: Boolean
)

/**
 * Pure-Kotlin calculator mapping physical focal lengths + CameraX min/max zoom ratios
 * into discrete lossless optical stops (e.g., 0.5x, 1x, 2x, 3x, 5x).
 */
object OpticalZoomStops {

    fun computeStops(
        physicalFocalLengthsMm: List<Float>,
        minZoomRatio: Float,
        maxZoomRatio: Float,
        defaultMainFocalMm: Float? = null
    ): List<ZoomStop> {
        val minZ = minZoomRatio.coerceAtLeast(0.4f)
        val maxZ = maxZoomRatio.coerceAtLeast(minZ)
        val stops = linkedMapOf<Int, ZoomStop>()

        fun addStop(ratio: Float, isOptical: Boolean) {
            val clamped = ratio.coerceIn(minZ, maxZ)
            val key = (clamped * 10f).roundToInt()
            val rounded = key / 10f
            val label = if (key % 10 == 0) "${key / 10}×" else "${"%.1f".format(rounded)}×"
            val existing = stops[key]
            if (existing == null || (!existing.isOptical && isOptical)) {
                stops[key] = ZoomStop(rounded, label, isOptical)
            }
        }

        if (minZ < 0.85f) {
            addStop(minZ.coerceAtLeast(0.5f), isOptical = true)
        }
        addStop(1.0f, isOptical = true)

        val sortedFocals = physicalFocalLengthsMm.filter { it > 0.5f }.distinct().sorted()
        val baseFocal = defaultMainFocalMm
            ?: sortedFocals.firstOrNull { it >= 3.5f }
            ?: sortedFocals.firstOrNull()

        if (baseFocal != null && baseFocal > 0.5f) {
            for (f in sortedFocals) {
                val ratio = f / baseFocal
                if (ratio in minZ..maxZ) {
                    addStop(ratio, isOptical = true)
                }
            }
        }

        // Add clean 2x crop stop if camera supports >=2x and no optical ~2x lens exists
        if (maxZ >= 2.0f && stops.keys.none { abs(it - 20) <= 2 }) {
            addStop(2.0f, isOptical = false)
        }

        return stops.values.sortedBy { it.ratio }
    }

    fun snapToNearestOptical(targetRatio: Float, stops: List<ZoomStop>, tolerance: Float = 0.16f): Float {
        val clamped = targetRatio.coerceAtLeast(0.5f)
        val bestOptical = stops.filter { it.isOptical }.minByOrNull { abs(it.ratio - clamped) }
        return if (bestOptical != null && abs(bestOptical.ratio - clamped) <= tolerance) {
            bestOptical.ratio
        } else {
            clamped
        }
    }
}
