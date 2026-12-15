package com.sightline.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin complementary filter fusing visual anchors (ZNCC / ML Kit) with 60 Hz gyroscope
 * deltas so the HUD reticle & brackets glide smoothly while staying rock-solid (zero micro-jitter)
 * when the phone is held still.
 */
class HybridSubjectPredictor {

    data class PredictedSubject(
        val point: NormPoint?,
        val box: NormBox?
    )

    private var predictedPoint: NormPoint? = null
    private var predictedBox: NormBox? = null
    private var lastVisualAnchorMs: Long = 0L
    private var hasVisualAnchor: Boolean = false
    private var isDirectedLock: Boolean = false

    @Synchronized
    fun reset() {
        predictedPoint = null
        predictedBox = null
        lastVisualAnchorMs = 0L
        hasVisualAnchor = false
        isDirectedLock = false
    }

    @Synchronized
    fun onVisualAnchor(
        point: NormPoint?,
        box: NormBox?,
        nowMs: Long,
        isSteady: Boolean = false,
        isDirectedTarget: Boolean = false
    ): PredictedSubject {
        if (point == null && box == null) {
            reset()
            return PredictedSubject(null, null)
        }
        lastVisualAnchorMs = nowMs
        isDirectedLock = isDirectedTarget

        if (!hasVisualAnchor || (predictedPoint == null && predictedBox == null)) {
            predictedPoint = point
            predictedBox = box
            hasVisualAnchor = true
            return PredictedSubject(predictedPoint, predictedBox)
        }

        if (point != null) {
            val prev = predictedPoint
            if (prev == null) {
                predictedPoint = point
            } else {
                val dist = hypot((point.x - prev.x).toDouble(), (point.y - prev.y).toDouble()).toFloat()
                val deadband = if (isDirectedTarget) STEADY_DIRECTED_DEADBAND else STEADY_POINT_DEADBAND
                if (isSteady && dist <= deadband) {
                    // Inside noise deadband while phone is steady -> freeze rock-solid
                    predictedPoint = prev
                } else {
                    val alpha = when {
                        !isSteady -> ALPHA_MOVING
                        dist >= 0.08f -> 0.55f
                        else -> ALPHA_STEADY
                    }
                    predictedPoint = NormPoint(
                        x = (prev.x + alpha * (point.x - prev.x)).coerceIn(0f, 1f),
                        y = (prev.y + alpha * (point.y - prev.y)).coerceIn(0f, 1f)
                    )
                }
            }
        } else {
            predictedPoint = null
        }

        if (box != null) {
            val prevBox = predictedBox
            if (prevBox == null) {
                predictedBox = box
            } else {
                val maxEdgeDelta = maxOf(
                    abs(box.left - prevBox.left),
                    abs(box.top - prevBox.top),
                    abs(box.right - prevBox.right),
                    abs(box.bottom - prevBox.bottom)
                )
                if (isSteady && maxEdgeDelta <= STEADY_BOX_DEADBAND) {
                    predictedBox = prevBox
                } else {
                    val alpha = when {
                        !isSteady -> ALPHA_MOVING
                        maxEdgeDelta >= 0.10f -> 0.55f
                        else -> ALPHA_BOX_STEADY
                    }
                    predictedBox = NormBox(
                        left = (prevBox.left + alpha * (box.left - prevBox.left)).coerceIn(0f, 1f),
                        top = (prevBox.top + alpha * (box.top - prevBox.top)).coerceIn(0f, 1f),
                        right = (prevBox.right + alpha * (box.right - prevBox.right)).coerceIn(0f, 1f),
                        bottom = (prevBox.bottom + alpha * (box.bottom - prevBox.bottom)).coerceIn(0f, 1f)
                    )
                }
            }
        } else {
            predictedBox = null
        }

        return PredictedSubject(predictedPoint, predictedBox)
    }

    @Synchronized
    fun onGyroDelta(dx: Float, dy: Float, nowMs: Long): PredictedSubject? {
        if (!hasVisualAnchor) return null
        if (abs(dx) < 1e-6f && abs(dy) < 1e-6f) return null
        val maxExtrap = if (isDirectedLock) MAX_DIRECTED_EXTRAPOLATION_MS else MAX_EXTRAPOLATION_MS
        if (nowMs - lastVisualAnchorMs > maxExtrap) {
            return null
        }

        val curPt = predictedPoint
        if (curPt != null) {
            predictedPoint = NormPoint(
                x = (curPt.x + dx).coerceIn(0f, 1f),
                y = (curPt.y + dy).coerceIn(0f, 1f)
            )
        }

        val curBox = predictedBox
        if (curBox != null) {
            val bw = (curBox.right - curBox.left).coerceAtLeast(0.02f)
            val bh = (curBox.bottom - curBox.top).coerceAtLeast(0.02f)
            val newLeft = (curBox.left + dx).coerceIn(0f, (1f - bw).coerceAtLeast(0f))
            val newTop = (curBox.top + dy).coerceIn(0f, (1f - bh).coerceAtLeast(0f))
            predictedBox = NormBox(
                left = newLeft,
                top = newTop,
                right = (newLeft + bw).coerceIn(0f, 1f),
                bottom = (newTop + bh).coerceIn(0f, 1f)
            )
        }

        return PredictedSubject(predictedPoint, predictedBox)
    }

    @Synchronized
    fun current(): PredictedSubject = PredictedSubject(predictedPoint, predictedBox)

    companion object {
        internal const val MAX_EXTRAPOLATION_MS = 1200L
        internal const val MAX_DIRECTED_EXTRAPOLATION_MS = 3500L
        internal const val ALPHA_MOVING = 0.32f
        internal const val ALPHA_STEADY = 0.22f
        internal const val ALPHA_BOX_STEADY = 0.20f
        internal const val STEADY_POINT_DEADBAND = 0.018f
        internal const val STEADY_DIRECTED_DEADBAND = 0.024f
        internal const val STEADY_BOX_DEADBAND = 0.024f
    }
}
