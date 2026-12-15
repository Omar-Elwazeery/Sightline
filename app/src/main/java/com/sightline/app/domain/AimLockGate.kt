package com.sightline.app.domain

/**
 * Hysteresis + dwell gate for the attitude "Locked" state.
 *
 * Without it, hand shake crosses a single distance threshold many times per second and the
 * coaching flips Locked ↔ Pan. Rules:
 *  - Engage only after the aim has stayed within [enterRadius] (and roughly level) for [dwellMs].
 *  - Once engaged, stay engaged until the aim leaves [exitRadius] or tilt exceeds [exitTiltDeg].
 */
class AimLockGate(
    private val enterRadius: Float = 0.085f,
    private val exitRadius: Float = 0.15f,
    private val dwellMs: Long = 250L,
    private val enterTiltDeg: Float = 3.5f,
    private val exitTiltDeg: Float = 5.5f
) {
    enum class Phase { AIMING, SETTLING, ENGAGED }

    data class Result(val phase: Phase, val justEngaged: Boolean, val levelBlocked: Boolean)

    var isEngaged: Boolean = false
        private set
    private var insideSinceMs: Long = -1L

    fun reset() {
        isEngaged = false
        insideSinceMs = -1L
    }

    fun update(dist: Float, tiltDeg: Float, nowMs: Long): Result {
        val absTilt = kotlin.math.abs(tiltDeg)
        if (isEngaged) {
            if (dist <= exitRadius && absTilt <= exitTiltDeg) {
                return Result(Phase.ENGAGED, justEngaged = false, levelBlocked = false)
            }
            isEngaged = false
            insideSinceMs = -1L
        }
        val levelBlocked = absTilt > enterTiltDeg
        if (dist > enterRadius || levelBlocked) {
            insideSinceMs = -1L
            return Result(Phase.AIMING, justEngaged = false, levelBlocked = levelBlocked)
        }
        if (insideSinceMs < 0L) insideSinceMs = nowMs
        if (nowMs - insideSinceMs >= dwellMs) {
            isEngaged = true
            return Result(Phase.ENGAGED, justEngaged = true, levelBlocked = false)
        }
        return Result(Phase.SETTLING, justEngaged = false, levelBlocked = false)
    }
}
