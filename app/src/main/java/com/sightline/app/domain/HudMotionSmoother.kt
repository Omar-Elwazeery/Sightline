package com.sightline.app.domain

import kotlin.math.abs
import kotlin.math.exp

/**
 * Zero-allocation continuous-time exponential HUD smoother driven at display refresh rate
 * (60/120 Hz) so visual anchor updates and horizon tilt settle smoothly without stepping.
 */
class HudMotionSmoother {

    private var hasSubject = false
    private var curSubX = 0.5f
    private var curSubY = 0.5f
    private var tgtSubX = 0.5f
    private var tgtSubY = 0.5f

    private var hasTarget = false
    private var curTgtX = 0.5f
    private var curTgtY = 0.5f
    private var tgtTgtX = 0.5f
    private var tgtTgtY = 0.5f

    private var hasBox = false
    private var curBoxL = 0f
    private var curBoxT = 0f
    private var curBoxR = 0f
    private var curBoxB = 0f
    private var tgtBoxL = 0f
    private var tgtBoxT = 0f
    private var tgtBoxR = 0f
    private var tgtBoxB = 0f

    private var hasTilt = false
    private var curTilt = 0f
    private var tgtTilt = 0f

    fun setSubjectTarget(point: NormPoint?, snapImmediate: Boolean = false) {
        if (point == null) {
            hasSubject = false
            return
        }
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        if (!hasSubject || snapImmediate) {
            curSubX = x
            curSubY = y
            hasSubject = true
        }
        tgtSubX = x
        tgtSubY = y
    }

    fun setGoalTarget(point: NormPoint?, snapImmediate: Boolean = false) {
        if (point == null) {
            hasTarget = false
            return
        }
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        if (!hasTarget || snapImmediate) {
            curTgtX = x
            curTgtY = y
            hasTarget = true
        }
        tgtTgtX = x
        tgtTgtY = y
    }

    fun setBoxTarget(box: NormBox?, snapImmediate: Boolean = false) {
        if (box == null) {
            hasBox = false
            return
        }
        val l = box.left.coerceIn(0f, 1f)
        val t = box.top.coerceIn(0f, 1f)
        val r = box.right.coerceIn(0f, 1f)
        val b = box.bottom.coerceIn(0f, 1f)
        if (!hasBox || snapImmediate) {
            curBoxL = l
            curBoxT = t
            curBoxR = r
            curBoxB = b
            hasBox = true
        }
        tgtBoxL = l
        tgtBoxT = t
        tgtBoxR = r
        tgtBoxB = b
    }

    fun setTiltTarget(tiltDegrees: Float, snapImmediate: Boolean = false) {
        if (!hasTilt || snapImmediate) {
            curTilt = tiltDegrees
            hasTilt = true
        }
        tgtTilt = tiltDegrees
    }

    fun reset() {
        hasSubject = false
        hasTarget = false
        hasBox = false
        hasTilt = false
    }

    /**
     * Advances smoothed values by [dtSec]. Returns true if further animation steps are needed,
     * or false once all active channels have converged onto their targets.
     */
    fun step(dtSec: Float, tauSec: Float = DEFAULT_TAU_SEC): Boolean {
        val safeDt = dtSec.coerceIn(0.001f, 0.1f)
        val safeTau = tauSec.coerceAtLeast(0.004f)
        val alpha = (1f - exp(-safeDt / safeTau)).coerceIn(0f, 1f)
        var animating = false

        if (hasSubject) {
            val dx = tgtSubX - curSubX
            val dy = tgtSubY - curSubY
            if (abs(dx) < SNAP_EPS_NORM && abs(dy) < SNAP_EPS_NORM) {
                curSubX = tgtSubX
                curSubY = tgtSubY
            } else {
                curSubX += alpha * dx
                curSubY += alpha * dy
                animating = true
            }
        }

        if (hasTarget) {
            val dx = tgtTgtX - curTgtX
            val dy = tgtTgtY - curTgtY
            if (abs(dx) < SNAP_EPS_NORM && abs(dy) < SNAP_EPS_NORM) {
                curTgtX = tgtTgtX
                curTgtY = tgtTgtY
            } else {
                curTgtX += alpha * dx
                curTgtY += alpha * dy
                animating = true
            }
        }

        if (hasBox) {
            val dl = tgtBoxL - curBoxL
            val dt = tgtBoxT - curBoxT
            val dr = tgtBoxR - curBoxR
            val db = tgtBoxB - curBoxB
            if (abs(dl) < SNAP_EPS_NORM && abs(dt) < SNAP_EPS_NORM &&
                abs(dr) < SNAP_EPS_NORM && abs(db) < SNAP_EPS_NORM
            ) {
                curBoxL = tgtBoxL
                curBoxT = tgtBoxT
                curBoxR = tgtBoxR
                curBoxB = tgtBoxB
            } else {
                curBoxL += alpha * dl
                curBoxT += alpha * dt
                curBoxR += alpha * dr
                curBoxB += alpha * db
                animating = true
            }
        }

        if (hasTilt) {
            val dtilt = tgtTilt - curTilt
            if (abs(dtilt) < SNAP_EPS_DEG) {
                curTilt = tgtTilt
            } else {
                curTilt += alpha * dtilt
                animating = true
            }
        }

        return animating
    }

    val subjectX: Float? get() = if (hasSubject) curSubX else null
    val subjectY: Float? get() = if (hasSubject) curSubY else null
    val targetX: Float? get() = if (hasTarget) curTgtX else null
    val targetY: Float? get() = if (hasTarget) curTgtY else null

    val boxLeft: Float? get() = if (hasBox) curBoxL else null
    val boxTop: Float? get() = if (hasBox) curBoxT else null
    val boxRight: Float? get() = if (hasBox) curBoxR else null
    val boxBottom: Float? get() = if (hasBox) curBoxB else null

    fun currentTiltOr(fallback: Float): Float = if (hasTilt) curTilt else fallback

    companion object {
        internal const val DEFAULT_TAU_SEC = 0.055f
        private const val SNAP_EPS_NORM = 0.0004f
        private const val SNAP_EPS_DEG = 0.03f
    }
}
