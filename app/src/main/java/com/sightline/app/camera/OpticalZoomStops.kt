package com.sightline.app.camera

import kotlin.math.abs
import kotlin.math.roundToInt

data class ZoomStop(
    val ratio: Float,
    val label: String,
    val isOptical: Boolean,
    val standaloneCameraId: String? = null
)

/**
 * Pure-Kotlin descriptor for any back-facing camera exposed by Android Camera2/CameraX.
 */
data class BackCameraDescriptor(
    val cameraId: String,
    val focal35mm: Float,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 4f,
    val isDefaultLogical: Boolean = false,
    val isBackwardCompatible: Boolean = true
)

/**
 * Pure-Kotlin calculator mapping physical focal lengths, CameraX min/max zoom ratios,
 * and standalone back cameras into discrete optical stops (e.g., 0.5x, 0.6x, 1x, 2x, 3x, 5x).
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
            val label = formatStopLabel(key, rounded)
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

    /**
     * Universally discovers optical stops across both logical multi-camera devices (Pixel/Samsung/OnePlus)
     * and devices exposing ultrawide/telephoto as standalone back-facing camera IDs.
     * Automatically filters out low-resolution auxiliary sensors (< 2800x2000, such as 2MP depth / 5MP macro).
     */
    fun computeUniversalStops(
        defaultPhysicalFocalsMm: List<Float>,
        defaultMinZoom: Float,
        defaultMaxZoom: Float,
        defaultMainFocal35mm: Float,
        allBackCameras: List<BackCameraDescriptor>
    ): List<ZoomStop> {
        val stops = computeStops(
            physicalFocalLengthsMm = defaultPhysicalFocalsMm,
            minZoomRatio = defaultMinZoom,
            maxZoomRatio = defaultMaxZoom
        ).toMutableList()

        val base35 = defaultMainFocal35mm.coerceIn(18f, 40f)
        val qualifyingStandalone = allBackCameras.filter { cam ->
            !cam.isDefaultLogical &&
                cam.isBackwardCompatible &&
                cam.pixelWidth >= 2800 &&
                cam.pixelHeight >= 2000 &&
                cam.focal35mm in 10f..250f
        }

        // 1. Supplement ultrawide if the default logical camera does not already expose <0.85x optically
        val hasLogicalUltrawide = stops.any { it.isOptical && it.ratio < 0.85f }
        if (!hasLogicalUltrawide) {
            val widest = qualifyingStandalone
                .filter { it.focal35mm <= base35 * 0.75f }
                .minByOrNull { it.focal35mm }
            if (widest != null) {
                val rawRatio = (widest.focal35mm / base35).coerceIn(0.45f, 0.80f)
                val key = (rawRatio * 10f).roundToInt()
                val rounded = key / 10f
                stops.add(
                    ZoomStop(
                        ratio = rounded,
                        label = formatStopLabel(key, rounded),
                        isOptical = true,
                        standaloneCameraId = widest.cameraId
                    )
                )
            }
        }

        // 2. Supplement standalone optical telephoto lenses (replacing nearby digital crop stops)
        val teleCandidates = qualifyingStandalone
            .filter { it.focal35mm >= base35 * 1.75f }
            .sortedBy { it.focal35mm }
        for (tele in teleCandidates) {
            val rawRatio = (tele.focal35mm / base35).coerceIn(1.8f, 10.0f)
            val nearestInt = rawRatio.roundToInt().toFloat()
            val snapped = if (abs(rawRatio - nearestInt) <= 0.15f) nearestInt else rawRatio
            val key = (snapped * 10f).roundToInt()
            val rounded = key / 10f

            val hasNearbyOptical = stops.any { it.isOptical && abs(it.ratio - rounded) <= 0.25f }
            if (!hasNearbyOptical) {
                stops.removeAll { !it.isOptical && abs(it.ratio - rounded) <= 0.25f }
                stops.add(
                    ZoomStop(
                        ratio = rounded,
                        label = formatStopLabel(key, rounded),
                        isOptical = true,
                        standaloneCameraId = tele.cameraId
                    )
                )
            }
        }

        return stops.sortedBy { it.ratio }
    }

    fun hasOpticalTele(stops: List<ZoomStop>): Boolean =
        stops.any { it.isOptical && it.ratio >= 1.7f }

    fun bestOpticalStopFor(
        targetRatio: Float,
        stops: List<ZoomStop>,
        maxDelta: Float = 0.75f
    ): ZoomStop? {
        val clamped = targetRatio.coerceAtLeast(1.0f)
        val candidate = stops
            .filter { it.isOptical && it.ratio >= 1.5f }
            .minByOrNull { abs(it.ratio - clamped) }
        return if (candidate != null && abs(candidate.ratio - clamped) <= maxDelta) {
            candidate
        } else {
            null
        }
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

    private fun formatStopLabel(keyTenths: Int, rounded: Float): String =
        if (keyTenths % 10 == 0) "${keyTenths / 10}×" else "${"%.1f".format(rounded)}×"
}
