package com.sightline.app.domain

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin 3D quaternion world-ray projector driven by Android's TYPE_GAME_ROTATION_VECTOR
 * (drift-free 60 Hz 3D attitude) and true Camera2 optical HFOV/VFOV.
 *
 * Once a scan/box/pin locks a target, its 3D direction is anchored in world space and projected
 * back into viewer-upright coordinates at display refresh rate with zero ML Kit frame jitter.
 * For moving subjects (portraits/people), low-rate ZNCC observations gently nudge the world ray.
 */
class AttitudeRayProjector {

    data class Quaternion(
        val w: Float,
        val x: Float,
        val y: Float,
        val z: Float
    ) {
        fun normalized(): Quaternion {
            val n = sqrt((w * w + x * x + y * y + z * z).toDouble()).toFloat()
            return if (n > 1e-6f) Quaternion(w / n, x / n, y / n, z / n) else IDENTITY
        }

        fun conjugate(): Quaternion = Quaternion(w, -x, -y, -z)

        fun rotate(vx: Float, vy: Float, vz: Float): FloatArray {
            val tx = 2f * (y * vz - z * vy)
            val ty = 2f * (z * vx - x * vz)
            val tz = 2f * (x * vy - y * vx)
            val rx = vx + w * tx + (y * tz - z * ty)
            val ry = vy + w * ty + (z * tx - x * tz)
            val rz = vz + w * tz + (x * ty - y * tx)
            return floatArrayOf(rx, ry, rz)
        }

        companion object {
            val IDENTITY = Quaternion(1f, 0f, 0f, 0f)

            fun fromRotationVector(values: FloatArray): Quaternion {
                if (values.size < 3) return IDENTITY
                val qx = values[0]
                val qy = values[1]
                val qz = values[2]
                val qw = if (values.size >= 4 && !values[3].isNaN()) {
                    values[3]
                } else {
                    sqrt(max(0.0, 1.0 - (qx * qx + qy * qy + qz * qz).toDouble())).toFloat()
                }
                return Quaternion(qw, qx, qy, qz).normalized()
            }
        }
    }

    data class ProjectedTarget(
        val point: NormPoint,
        val box: NormBox?,
        val inFront: Boolean
    )

    private var anchored: Boolean = false
    private var worldX: Float = 0f
    private var worldY: Float = 0f
    private var worldZ: Float = -1f
    private var halfAngleX: Float = 0f
    private var halfAngleY: Float = 0f
    private var hasBox: Boolean = false

    val isAnchored: Boolean
        @Synchronized get() = anchored

    @Synchronized
    fun clear() {
        anchored = false
        hasBox = false
    }

    @Synchronized
    fun anchor(
        screenPoint: NormPoint,
        screenBox: NormBox?,
        deviceQuat: Quaternion,
        hFovRad: Float,
        vFovRad: Float,
        deviceRotDeg: Int
    ) {
        val portraitPt = OrientationMath.uprightToScreen(screenPoint, deviceRotDeg)
        val camRay = portraitPointToCameraRay(portraitPt, hFovRad, vFovRad)
        val q = deviceQuat.normalized()
        val world = q.rotate(camRay[0], camRay[1], camRay[2])
        val wNorm = sqrt((world[0] * world[0] + world[1] * world[1] + world[2] * world[2]).toDouble())
            .toFloat()
            .coerceAtLeast(1e-6f)
        worldX = world[0] / wNorm
        worldY = world[1] / wNorm
        worldZ = world[2] / wNorm

        if (screenBox != null) {
            val pBox = OrientationMath.uprightBoxToScreen(screenBox, deviceRotDeg)
            val bw = (pBox.right - pBox.left).coerceIn(0.06f, 0.90f)
            val bh = (pBox.bottom - pBox.top).coerceIn(0.06f, 0.90f)
            halfAngleX = (bw * 0.5f) * hFovRad
            halfAngleY = (bh * 0.5f) * vFovRad
            hasBox = true
        } else {
            halfAngleX = 0f
            halfAngleY = 0f
            hasBox = false
        }
        anchored = true
    }

    @Synchronized
    fun project(
        deviceQuat: Quaternion,
        hFovRad: Float,
        vFovRad: Float,
        deviceRotDeg: Int
    ): ProjectedTarget? {
        if (!anchored) return null
        val qInv = deviceQuat.normalized().conjugate()
        val cam = qInv.rotate(worldX, worldY, worldZ)
        val cx = cam[0]
        val cy = cam[1]
        val cz = cam[2]
        if (cz >= -0.05f) {
            return null
        }
        val safeH = hFovRad.coerceIn(0.08f, 2.6f)
        val safeV = vFovRad.coerceIn(0.08f, 2.6f)
        val angX = atan2(cx.toDouble(), (-cz).toDouble()).toFloat()
        val angY = atan2((-cy).toDouble(), (-cz).toDouble()).toFloat()
        val px = 0.5f + angX / safeH
        val py = 0.5f + angY / safeV

        if (px < -0.20f || px > 1.20f || py < -0.20f || py > 1.20f) {
            return null
        }

        val clampedPt = NormPoint(px.coerceIn(0f, 1f), py.coerceIn(0f, 1f))
        val uprightPt = OrientationMath.screenToUpright(clampedPt, deviceRotDeg)

        val uprightBox = if (hasBox) {
            val halfW = (halfAngleX / safeH).coerceIn(0.04f, 0.45f)
            val halfH = (halfAngleY / safeV).coerceIn(0.04f, 0.45f)
            val pBox = NormBox(
                left = (clampedPt.x - halfW).coerceIn(0f, 1f),
                top = (clampedPt.y - halfH).coerceIn(0f, 1f),
                right = (clampedPt.x + halfW).coerceIn(0f, 1f),
                bottom = (clampedPt.y + halfH).coerceIn(0f, 1f)
            )
            OrientationMath.screenBoxToUpright(pBox, deviceRotDeg)
        } else {
            null
        }
        return ProjectedTarget(point = uprightPt, box = uprightBox, inFront = true)
    }

    @Synchronized
    fun nudgeTowardVisual(
        visualPoint: NormPoint,
        deviceQuat: Quaternion,
        hFovRad: Float,
        vFovRad: Float,
        deviceRotDeg: Int,
        weight: Float = 0.22f
    ) {
        if (!anchored) return
        val w = weight.coerceIn(0.02f, 1.0f)
        val portraitPt = OrientationMath.uprightToScreen(visualPoint, deviceRotDeg)
        val camRay = portraitPointToCameraRay(portraitPt, hFovRad, vFovRad)
        val obs = deviceQuat.normalized().rotate(camRay[0], camRay[1], camRay[2])
        val nx = worldX * (1f - w) + obs[0] * w
        val ny = worldY * (1f - w) + obs[1] * w
        val nz = worldZ * (1f - w) + obs[2] * w
        val norm = sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
        if (norm > 1e-6f) {
            worldX = nx / norm
            worldY = ny / norm
            worldZ = nz / norm
        }
    }

    private fun portraitPointToCameraRay(
        pt: NormPoint,
        hFovRad: Float,
        vFovRad: Float
    ): FloatArray {
        val safeH = hFovRad.coerceIn(0.08f, 2.6f)
        val safeV = vFovRad.coerceIn(0.08f, 2.6f)
        val ax = ((pt.x - 0.5f) * safeH).coerceIn(-1.25f, 1.25f)
        val ay = ((pt.y - 0.5f) * safeV).coerceIn(-1.25f, 1.25f)
        val rx = tan(ax.toDouble()).toFloat()
        val ry = -tan(ay.toDouble()).toFloat()
        val rz = -1f
        val norm = sqrt((rx * rx + ry * ry + rz * rz).toDouble()).toFloat().coerceAtLeast(1e-6f)
        return floatArrayOf(rx / norm, ry / norm, rz / norm)
    }

    companion object {
        fun computeFovRadians(
            sensorDimMm: Float,
            focalMm: Float,
            zoomRatio: Float = 1f
        ): Float {
            val dim = sensorDimMm.coerceIn(1.0f, 36.0f)
            val focal = focalMm.coerceIn(0.8f, 200.0f)
            val zoom = zoomRatio.coerceAtLeast(0.4f)
            val halfRatio = (dim / (2.0 * focal * zoom)).coerceIn(0.04, 4.0)
            return (2.0 * atan(halfRatio)).toFloat()
        }

        fun computePortraitFovPair(
            sensorWidthMm: Float,
            sensorHeightMm: Float,
            focalMm: Float,
            zoomRatio: Float = 1f
        ): Pair<Float, Float> {
            val shortSide = min(sensorWidthMm, sensorHeightMm)
            val longSide = max(sensorWidthMm, sensorHeightMm)
            val hFov = computeFovRadians(shortSide, focalMm, zoomRatio)
            val vFov = computeFovRadians(longSide, focalMm, zoomRatio)
            return hFov to vFov
        }
    }
}
