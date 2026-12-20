package com.sightline.app.camera

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Decides how Pro Cam reaches a scan's suggested zoom on *this* phone:
 *  1. a real optical lens near the target (read from the phone's own lens list), else
 *  2. a sensor crop, only if Auto Zoom is enabled, the hardware supports it, and the result stays >= [MIN_CROP_MP], else
 *  3. "Step closer", telling the user the manual crop they could take instead.
 *
 * Crop limits use the resolution apps actually receive (e.g. 12 MP binned on a "108 MP" phone)
 * and the camera's reported max zoom ratio, not marketing specs.
 */
object AutoZoomPolicy {

    const val MIN_CROP_MP = 3f
    private const val MIN_WORTH_ZOOMING = 1.55f
    private const val MAX_CROP_RATIO = 4f

    sealed interface Decision {
        /** Target close to 1×, nothing to do. */
        data object None : Decision
        data class Optical(val stop: ZoomStop) : Decision
        data class Crop(val ratio: Float, val resultMp: Float) : Decision
        /** No acceptable lens or crop: walk closer. [cropRatio]/[cropMp] describe the manual option, if any. */
        data class StepCloser(val targetRatio: Float, val cropRatio: Float?, val cropMp: Float?) : Decision
    }

    /** Largest crop ratio that still yields at least [MIN_CROP_MP] from [captureMp] within [maxZoomRatio]. */
    fun maxCropRatio(captureMp: Float, maxZoomRatio: Float = MAX_CROP_RATIO): Float {
        val qualityCap = if (captureMp <= MIN_CROP_MP) 1f else sqrt(captureMp / MIN_CROP_MP).coerceIn(1f, MAX_CROP_RATIO)
        val hardwareCap = maxZoomRatio.coerceIn(1f, MAX_CROP_RATIO)
        return minOf(qualityCap, hardwareCap)
    }

    /** True if this camera exposes either an optical tele lens or a safe >= [MIN_CROP_MP] crop stop. */
    fun canAutoZoom(
        stops: List<ZoomStop>,
        captureMp: Float,
        maxZoomRatio: Float
    ): Boolean = OpticalZoomStops.hasOpticalTele(stops) ||
        roundTenth(maxCropRatio(captureMp, maxZoomRatio)) >= MIN_WORTH_ZOOMING

    fun decide(
        suggestedRatio: Float?,
        stops: List<ZoomStop>,
        captureMp: Float,
        autoZoomEnabled: Boolean,
        maxZoomRatio: Float = MAX_CROP_RATIO
    ): Decision {
        if (suggestedRatio == null || suggestedRatio < MIN_WORTH_ZOOMING) return Decision.None
        OpticalZoomStops.bestOpticalStopFor(suggestedRatio, stops)?.let { return Decision.Optical(it) }

        val maxCrop = maxCropRatio(captureMp, maxZoomRatio)
        val cropRatio = roundTenth(suggestedRatio.coerceAtMost(maxCrop))
        val cropUseful = cropRatio >= MIN_WORTH_ZOOMING
        val cropMp = captureMp / (cropRatio * cropRatio)
        return if (autoZoomEnabled && cropUseful) {
            Decision.Crop(cropRatio, cropMp)
        } else {
            Decision.StepCloser(
                targetRatio = roundTenth(suggestedRatio),
                cropRatio = if (cropUseful) cropRatio else null,
                cropMp = if (cropUseful) cropMp else null
            )
        }
    }

    /** True once the current zoom (whether applied automatically or manually) satisfies [decision]. */
    fun isZoomReached(
        decision: Decision,
        displayZoom: Float,
        activeBaseRatio: Float = 1f
    ): Boolean = when (decision) {
        Decision.None -> true
        is Decision.Optical -> abs(displayZoom - decision.stop.ratio) <= 0.16f
        is Decision.Crop -> activeBaseRatio in 0.99f..1.01f && displayZoom >= decision.ratio - 0.15f
        is Decision.StepCloser -> decision.cropRatio != null &&
            activeBaseRatio in 0.99f..1.01f &&
            displayZoom >= decision.cropRatio - 0.15f
    }

    /** Coaching headline while locked on target, before / after the zoom has been applied. */
    fun lockedHeadline(decision: Decision, zoomApplied: Boolean): String = when (decision) {
        Decision.None -> "Take the shot"
        is Decision.Optical -> if (zoomApplied) "Take the shot" else "Zoom ${decision.stop.label}"
        is Decision.Crop -> if (zoomApplied) {
            "Take the shot · ${formatMp(decision.resultMp)} crop"
        } else {
            "Zoom ${fmtRatio(decision.ratio)} · crop"
        }
        is Decision.StepCloser -> if (decision.cropRatio != null) {
            "Step closer (≈${fmtRatio(decision.targetRatio)}) · or tap ${fmtRatio(decision.cropRatio)}"
        } else {
            "Step closer (≈${fmtRatio(decision.targetRatio)})"
        }
    }

    fun formatMp(mp: Float): String = if (mp >= 10f) "${mp.roundToInt()} MP" else "${String.format(Locale.US, "%.1f", mp)} MP"

    private fun fmtRatio(r: Float): String {
        val t = roundTenth(r)
        return if (abs(t - t.roundToInt()) < 0.05f) "${t.roundToInt()}×" else "${String.format(Locale.US, "%.1f", t)}×"
    }

    private fun roundTenth(v: Float): Float = (v * 10f).roundToInt() / 10f
}

/** Zoom ratio this decision will (or could) reach, for zoom hints; null when nothing to do. */
fun AutoZoomPolicy.Decision.targetRatioOrNull(): Float? = when (this) {
    AutoZoomPolicy.Decision.None -> null
    is AutoZoomPolicy.Decision.Optical -> stop.ratio
    is AutoZoomPolicy.Decision.Crop -> ratio
    is AutoZoomPolicy.Decision.StepCloser -> null
}
