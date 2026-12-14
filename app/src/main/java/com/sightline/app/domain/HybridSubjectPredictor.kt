package com.sightline.app.domain

/**
 * Pure-Kotlin complementary filter fusing ~2.2 FPS visual anchors (ZNCC / ML Kit) with
 * 60 Hz gyroscope deltas so the HUD reticle & brackets glide smoothly while still tracking
 * moving subjects. Caps unanchored extrapolation at 400 ms.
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

    @Synchronized
    fun reset() {
        predictedPoint = null
        predictedBox = null
        lastVisualAnchorMs = 0L
        hasVisualAnchor = false
    }

    @Synchronized
    fun onVisualAnchor(
        point: NormPoint?,
        box: NormBox?,
        nowMs: Long,
        isSteady: Boolean = false
    ): PredictedSubject {
        if (point == null && box == null) {
            reset()
            return PredictedSubject(null, null)
        }
        lastVisualAnchorMs = nowMs

        if (!hasVisualAnchor || predictedPoint == null) {
            predictedPoint = point
            predictedBox = box
            hasVisualAnchor = true
            return PredictedSubject(predictedPoint, predictedBox)
        }

        val alpha = if (isSteady) ALPHA_STEADY else ALPHA_MOVING
        if (point != null) {
            val prev = predictedPoint!!
            predictedPoint = NormPoint(
                x = (prev.x + alpha * (point.x - prev.x)).coerceIn(0f, 1f),
                y = (prev.y + alpha * (point.y - prev.y)).coerceIn(0f, 1f)
            )
        } else {
            predictedPoint = null
        }

        if (box != null) {
            val prevBox = predictedBox
            predictedBox = if (prevBox == null) {
                box
            } else {
                NormBox(
                    left = (prevBox.left + alpha * (box.left - prevBox.left)).coerceIn(0f, 1f),
                    top = (prevBox.top + alpha * (box.top - prevBox.top)).coerceIn(0f, 1f),
                    right = (prevBox.right + alpha * (box.right - prevBox.right)).coerceIn(0f, 1f),
                    bottom = (prevBox.bottom + alpha * (box.bottom - prevBox.bottom)).coerceIn(0f, 1f)
                )
            }
        } else {
            predictedBox = null
        }

        return PredictedSubject(predictedPoint, predictedBox)
    }

    @Synchronized
    fun onGyroDelta(dx: Float, dy: Float, nowMs: Long): PredictedSubject? {
        if (!hasVisualAnchor) return null
        if (nowMs - lastVisualAnchorMs > MAX_EXTRAPOLATION_MS) {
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
        internal const val MAX_EXTRAPOLATION_MS = 400L
        internal const val ALPHA_MOVING = 0.65f
        internal const val ALPHA_STEADY = 0.85f
    }
}
