package com.sightline.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Choreographer
import android.view.View
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuidePrimitives
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.HudMotionSmoother
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OrientationMath
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseJoint
import com.sightline.app.domain.PoseSegmentFeedback
import com.sightline.app.domain.PoseSkeletonSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Clean, distraction-free optical rangefinder HUD supporting seamless Portrait + Landscape
 * orientation:
 * - Subtle hairline composition lines (toggleable)
 * - Tracked subject Leica-style corner brackets
 * - Live target ring + tracked subject dot + guiding vector
 * - Landscape horizon target markers
 * - Razor-thin live IMU horizon level bar
 */
class CompositionGridView(context: Context) : View(context) {

    private var state = OverlayState()
    private val density = resources.displayMetrics.density

    private val frameRect = RectF()
    private val arcRect = RectF()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 6f * density), 0f)
    }
    private val targetRingShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(120, 0, 0, 0)
        strokeWidth = 3.4f * density
    }
    private val targetRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
    }
    private val bracketShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(120, 0, 0, 0)
        strokeWidth = 2.8f * density
    }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.5f * density
    }
    private val lockHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(46, 34, 197, 94)
    }
    private val guideVectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.4f * density
        color = Color.argb(175, 255, 255, 255)
    }
    private val subjectDotRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(160, 0, 0, 0)
    }
    private val subjectDotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val aimReticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.2f * density
        color = Color.argb(110, 255, 255, 255)
    }
    private val horizonMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.0f * density
    }
    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.0f * density
    }
    private val poseFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val poseRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.7f * density
    }
    private val poseSheathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val poseSpinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.0f * density
    }
    private val poseTorsoPath = Path()
    private val poseHeadRect = RectF()
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(190, 12, 12, 12)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD60A")
        textSize = 11.5f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val cropGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7.5f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val cropFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.1f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val cropVectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.8f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val cropCrosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.0f * density
    }
    private val matteFillPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Color.argb(175, 8, 8, 8)
    }
    private val matteBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
        color = Color.argb(150, 244, 241, 234)
    }
    private val cropRect = RectF()
    private val smoother = HudMotionSmoother()
    private var choreographerRunning = false
    private var lastFrameNs = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dtSec = if (lastFrameNs == 0L) {
                0.016f
            } else {
                ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.002f, 0.06f)
            }
            lastFrameNs = frameTimeNanos
            val keepGoing = smoother.step(dtSec)
            invalidate()
            if (keepGoing && isAttachedToWindow) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                choreographerRunning = false
                lastFrameNs = 0L
            }
        }
    }

    private var predictedSubjectPoint: NormPoint? = null
    private var predictedTrackedBox: NormBox? = null
    private var hasExternalPrediction: Boolean = false

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var wasLocked = false
    private var lastHapticAtMs = 0L

    private var cachedRule: CompositionRule? = null
    private var cachedTransform: GuideTransform? = null
    private var cachedAspect: Float = -1f
    private var cachedVanishX: Float = -1f
    private var cachedVanishY: Float = -1f
    private var cachedPrimitives: GuidePrimitives? = null

    private fun scheduleSmoother() {
        if (!choreographerRunning && isAttachedToWindow) {
            choreographerRunning = true
            lastFrameNs = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    override fun onDetachedFromWindow() {
        if (choreographerRunning) {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            choreographerRunning = false
            lastFrameNs = 0L
        }
        super.onDetachedFromWindow()
    }

    fun updateState(newState: OverlayState) {
        val prevLocked = wasLocked
        val nowLocked = newState.aiSuggestEnabled && newState.coaching.status == CoachStatus.LOCKED
        if (!prevLocked && nowLocked && newState.hapticLockEnabled) {
            triggerLockHaptic()
        }
        wasLocked = nowLocked

        val prevState = state
        state = newState
        if (!newState.aiSuggestEnabled || (newState.coaching.subjectPoint == null && newState.coaching.trackedBox == null)) {
            hasExternalPrediction = false
            predictedSubjectPoint = null
            predictedTrackedBox = null
            smoother.setSubjectTarget(null)
            smoother.setBoxTarget(null)
        } else if (!hasExternalPrediction) {
            predictedSubjectPoint = newState.coaching.subjectPoint
            predictedTrackedBox = newState.coaching.trackedBox
            smoother.setSubjectTarget(newState.coaching.subjectPoint)
            smoother.setBoxTarget(newState.coaching.trackedBox)
        }
        smoother.setGoalTarget(if (newState.aiSuggestEnabled) newState.coaching.targetPoint else null)
        smoother.setTiltTarget(newState.horizonTiltDegrees)
        val unchanged = newState == prevState || (
            !newState.showHorizonLevel && !prevState.showHorizonLevel &&
                newState.copy(
                    horizonTiltDegrees = prevState.horizonTiltDegrees,
                    isHorizonLevel = prevState.isHorizonLevel
                ) == prevState
            )
        if (!unchanged) {
            invalidate()
            scheduleSmoother()
        }
    }

    /**
     * 60 Hz fast-path invoked by HybridSubjectPredictor without touching StateFlow or Compose.
     * Gyro micro-increments snap immediately; 9 Hz visual anchor corrections glide smoothly via Choreographer.
     */
    fun updatePredictedSubject(point: NormPoint?, box: NormBox?, fromGyro: Boolean = false) {
        if (!state.aiSuggestEnabled) return
        hasExternalPrediction = (point != null || box != null)
        predictedSubjectPoint = point
        predictedTrackedBox = box
        smoother.setSubjectTarget(point, snapImmediate = fromGyro)
        smoother.setBoxTarget(box, snapImmediate = fromGyro)
        invalidate()
        if (!fromGyro) {
            scheduleSmoother()
        }
    }

    /**
     * 60 Hz fast-path invoked directly by HorizonLevelTracker so the center spirit bar never waits on StateFlow.
     */
    fun updateLiveHorizonTilt(tiltDegrees: Float, orientationDegrees: Int) {
        val isLevel = abs(tiltDegrees) <= 1.5f
        state = state.copy(
            horizonTiltDegrees = tiltDegrees,
            isHorizonLevel = isLevel,
            deviceOrientationDegrees = orientationDegrees
        )
        if (!state.showHorizonLevel) return
        smoother.setTiltTarget(tiltDegrees)
        invalidate()
        scheduleSmoother()
    }

    private fun triggerLockHaptic() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHapticAtMs < 2400L) return
        lastHapticAtMs = now
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(20L)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bounds = state.viewfinderBounds.clamped()
        frameRect.set(
            bounds.leftFraction * w,
            bounds.topFraction * h,
            bounds.rightFraction * w,
            bounds.bottomFraction * h
        )
        val fw = frameRect.width()
        val fh = frameRect.height()
        if (fw <= 4f || fh <= 4f) return

        val rot = OrientationMath.normalizeQuarterRotation(state.deviceOrientationDegrees)
        val isLandscape = OrientationMath.isLandscape(rot)

        // 0. Optional 65:24 XPan panoramic crop matte over OEM stock camera
        if (state.showXPanMatte) {
            val xpanRatio = 65f / 24f
            if (!isLandscape) {
                val bandH = (fw / xpanRatio).coerceIn(fh * 0.18f, fh * 0.82f)
                val topY = frameRect.top + (fh - bandH) * 0.5f
                val botY = topY + bandH
                canvas.drawRect(frameRect.left, frameRect.top, frameRect.right, topY, matteFillPaint)
                canvas.drawRect(frameRect.left, botY, frameRect.right, frameRect.bottom, matteFillPaint)
                canvas.drawLine(frameRect.left, topY, frameRect.right, topY, matteBorderPaint)
                canvas.drawLine(frameRect.left, botY, frameRect.right, botY, matteBorderPaint)
            } else {
                val bandW = (fh / xpanRatio).coerceIn(fw * 0.18f, fw * 0.82f)
                val leftX = frameRect.left + (fw - bandW) * 0.5f
                val rightX = leftX + bandW
                canvas.drawRect(frameRect.left, frameRect.top, leftX, frameRect.bottom, matteFillPaint)
                canvas.drawRect(rightX, frameRect.top, frameRect.right, frameRect.bottom, matteFillPaint)
                canvas.drawLine(leftX, frameRect.top, leftX, frameRect.bottom, matteBorderPaint)
                canvas.drawLine(rightX, frameRect.top, rightX, frameRect.bottom, matteBorderPaint)
            }
        }

        // 1. Subtle hairline guide lines (mapped upright -> screen)
        if (state.showGuideLines) {
            val guideAlpha = (state.opacity.coerceIn(0.15f, 0.75f) * 255f).toInt()
            val strokePx = max(1f, state.strokeWidthDp * density)
            shadowPaint.color = Color.argb((guideAlpha * 0.35f).toInt(), 0, 0, 0)
            shadowPaint.strokeWidth = strokePx + 1.2f * density

            linePaint.color = Color.argb(guideAlpha, 255, 255, 255)
            linePaint.strokeWidth = strokePx

            secondaryPaint.color = Color.argb((guideAlpha * 0.50f).toInt(), 255, 255, 255)
            secondaryPaint.strokeWidth = max(1f, strokePx * 0.85f)

            val uprightAspect = if (isLandscape) fh / fw else fw / fh
            val primitives = getOrGeneratePrimitives(
                rule = state.activeRule,
                transform = state.transform,
                aspectRatio = uprightAspect,
                vanishingX = state.vanishingPointX,
                vanishingY = state.vanishingPointY
            )
            for (line in primitives.lines) {
                val p1 = OrientationMath.uprightToScreen(NormPoint(line.x1, line.y1), rot)
                val p2 = OrientationMath.uprightToScreen(NormPoint(line.x2, line.y2), rot)
                val x1 = frameRect.left + p1.x * fw
                val y1 = frameRect.top + p1.y * fh
                val x2 = frameRect.left + p2.x * fw
                val y2 = frameRect.top + p2.y * fh
                if (line.isSecondary) {
                    canvas.drawLine(x1, y1, x2, y2, secondaryPaint)
                } else {
                    canvas.drawLine(x1, y1, x2, y2, shadowPaint)
                    canvas.drawLine(x1, y1, x2, y2, linePaint)
                }
            }
            for (arc in primitives.arcs) {
                val center = OrientationMath.uprightToScreen(NormPoint(arc.cx, arc.cy), rot)
                val cx = frameRect.left + center.x * fw
                val cy = frameRect.top + center.y * fh
                val rx = (if (isLandscape) arc.radiusY else arc.radiusX) * fw
                val ry = (if (isLandscape) arc.radiusX else arc.radiusY) * fh
                val startDeg = arc.startAngleDeg + OrientationMath.pillViewRotationDegrees(rot)
                arcRect.set(cx - rx, cy - ry, cx + rx, cy + ry)
                canvas.drawArc(arcRect, startDeg, arc.sweepAngleDeg, false, shadowPaint)
                canvas.drawArc(arcRect, startDeg, arc.sweepAngleDeg, false, linePaint)
            }
            for (circle in primitives.circles) {
                val center = OrientationMath.uprightToScreen(NormPoint(circle.cx, circle.cy), rot)
                val cx = frameRect.left + center.x * fw
                val cy = frameRect.top + center.y * fh
                val rad = circle.radiusNorm * minOf(fw, fh)
                canvas.drawCircle(cx, cy, rad, secondaryPaint)
            }
        }

        // 2. Tracked subject Leica-style corner brackets or glowing crop frame
        val coaching = state.coaching
        val isLocked = coaching.status == CoachStatus.LOCKED
        val isDirectedMode = coaching.isSubjectPinned ||
            state.activeManualFrame != null ||
            coaching.modeTag == "Hunt" ||
            coaching.modeTag == "Box"
        val smoothedBox = run {
            val l = smoother.boxLeft
            val t = smoother.boxTop
            val r = smoother.boxRight
            val b = smoother.boxBottom
            if (l != null && t != null && r != null && b != null) NormBox(l, t, r, b) else null
        }
        val trackedBoxUpright = smoothedBox ?: predictedTrackedBox ?: coaching.trackedBox
        val targetUpright = run {
            val tx = smoother.targetX
            val ty = smoother.targetY
            if (tx != null && ty != null) NormPoint(tx, ty) else coaching.targetPoint
        }
        val subjectUpright = run {
            val sx = smoother.subjectX
            val sy = smoother.subjectY
            if (sx != null && sy != null) NormPoint(sx, sy) else (predictedSubjectPoint ?: coaching.subjectPoint)
        }

        if (state.aiSuggestEnabled && isDirectedMode && subjectUpright != null && targetUpright != null) {
            drawDirectedCropFrame(
                canvas = canvas,
                fw = fw,
                fh = fh,
                rot = rot,
                subjectUpright = subjectUpright,
                targetUpright = targetUpright,
                trackedBoxUpright = trackedBoxUpright,
                suggestedZoom = coaching.suggestedZoomRatio,
                isLocked = isLocked
            )
        } else {
            var paddedBx0 = 0f
            var paddedBy0 = 0f
            var paddedBx1 = 0f
            var paddedBy1 = 0f
            var hasTrackedBox = false

            if (state.aiSuggestEnabled && trackedBoxUpright != null) {
                hasTrackedBox = true
                val trackedBox = OrientationMath.uprightBoxToScreen(trackedBoxUpright, rot)
                val pad = 6f * density
                paddedBx0 = (frameRect.left + trackedBox.left * fw - pad).coerceAtLeast(frameRect.left + 2f)
                paddedBy0 = (frameRect.top + trackedBox.top * fh - pad).coerceAtLeast(frameRect.top + 2f)
                paddedBx1 = (frameRect.left + trackedBox.right * fw + pad).coerceAtMost(frameRect.right - 2f)
                paddedBy1 = (frameRect.top + trackedBox.bottom * fh + pad).coerceAtMost(frameRect.bottom - 2f)
                val arm = minOf(14f * density, (paddedBx1 - paddedBx0) * 0.25f, (paddedBy1 - paddedBy0) * 0.25f)
                    .coerceAtLeast(6f * density)

                bracketPaint.color = when {
                    isLocked -> COLOR_GREEN
                    coaching.isSubjectPinned -> Color.argb(235, 255, 255, 255)
                    else -> Color.argb(165, 255, 255, 255)
                }

                canvas.drawLine(paddedBx0, paddedBy0 + arm, paddedBx0, paddedBy0, bracketShadowPaint)
                canvas.drawLine(paddedBx0, paddedBy0, paddedBx0 + arm, paddedBy0, bracketShadowPaint)
                canvas.drawLine(paddedBx0, paddedBy0 + arm, paddedBx0, paddedBy0, bracketPaint)
                canvas.drawLine(paddedBx0, paddedBy0, paddedBx0 + arm, paddedBy0, bracketPaint)

                canvas.drawLine(paddedBx1 - arm, paddedBy0, paddedBx1, paddedBy0, bracketShadowPaint)
                canvas.drawLine(paddedBx1, paddedBy0, paddedBx1, paddedBy0 + arm, bracketShadowPaint)
                canvas.drawLine(paddedBx1 - arm, paddedBy0, paddedBx1, paddedBy0, bracketPaint)
                canvas.drawLine(paddedBx1, paddedBy0, paddedBx1, paddedBy0 + arm, bracketPaint)

                canvas.drawLine(paddedBx0, paddedBy1 - arm, paddedBx0, paddedBy1, bracketShadowPaint)
                canvas.drawLine(paddedBx0, paddedBy1, paddedBx0 + arm, paddedBy1, bracketShadowPaint)
                canvas.drawLine(paddedBx0, paddedBy1 - arm, paddedBx0, paddedBy1, bracketPaint)
                canvas.drawLine(paddedBx0, paddedBy1, paddedBx0 + arm, paddedBy1, bracketPaint)

                canvas.drawLine(paddedBx1 - arm, paddedBy1, paddedBx1, paddedBy1, bracketShadowPaint)
                canvas.drawLine(paddedBx1, paddedBy1 - arm, paddedBx1, paddedBy1, bracketShadowPaint)
                canvas.drawLine(paddedBx1 - arm, paddedBy1, paddedBx1, paddedBy1, bracketPaint)
                canvas.drawLine(paddedBx1, paddedBy1 - arm, paddedBx1, paddedBy1, bracketPaint)
            }

            // 3. Optical rangefinder target ring + perimeter guiding vector (no center dot over tracked box!)
            if (state.aiSuggestEnabled && targetUpright != null) {
                val target = OrientationMath.uprightToScreen(targetUpright, rot)
                val tx = frameRect.left + target.x * fw
                val ty = frameRect.top + target.y * fh
                val ringRadius = 18f * density

                if (isLocked) {
                    canvas.drawCircle(tx, ty, 24f * density, lockHaloPaint)
                }

                if (subjectUpright != null) {
                    val subject = OrientationMath.uprightToScreen(subjectUpright, rot)
                    val sx = frameRect.left + subject.x * fw
                    val sy = frameRect.top + subject.y * fh

                    // Start guiding line from outside the tracked box perimeter (no interior pixels covered)
                    val startX = if (hasTrackedBox) tx.coerceIn(paddedBx0, paddedBx1) else sx
                    val startY = if (hasTrackedBox) ty.coerceIn(paddedBy0, paddedBy1) else sy
                    val vecDx = tx - startX
                    val vecDy = ty - startY
                    val distPx = hypot(vecDx.toDouble(), vecDy.toDouble()).toFloat()

                    if (!isLocked && distPx > ringRadius + 4f * density) {
                        val scale = (distPx - ringRadius) / distPx
                        canvas.drawLine(
                            startX,
                            startY,
                            startX + vecDx * scale,
                            startY + vecDy * scale,
                            guideVectorPaint
                        )
                    }

                    if (!hasTrackedBox) {
                        subjectDotFill.color = if (isLocked) COLOR_GREEN else Color.WHITE
                        canvas.drawCircle(sx, sy, 6.8f * density, subjectDotRim)
                        canvas.drawCircle(sx, sy, 5.0f * density, subjectDotFill)
                    }
                }

                targetRingPaint.color = if (isLocked) COLOR_GREEN else Color.argb(230, 255, 255, 255)
                canvas.drawCircle(tx, ty, ringRadius, targetRingShadow)
                canvas.drawCircle(tx, ty, ringRadius, targetRingPaint)
            } else if (state.aiSuggestEnabled && coaching.status == CoachStatus.SEARCHING) {
                // Subtle center aiming reticle when waiting for user to center an object
                val cx = frameRect.centerX()
                val cy = frameRect.centerY()
                val gap = 14f * density
                val arm = 6f * density
                canvas.drawLine(cx - gap - arm, cy, cx - gap, cy, aimReticlePaint)
                canvas.drawLine(cx + gap, cy, cx + gap + arm, cy, aimReticlePaint)
                canvas.drawLine(cx, cy - gap - arm, cx, cy - gap, aimReticlePaint)
                canvas.drawLine(cx, cy + gap, cx, cy + gap + arm, aimReticlePaint)
            }
        }

        // 4. Landscape horizon placement markers (rotated properly into viewer orientation)
        val horizonTargetY = coaching.horizonTargetY
        if (state.aiSuggestEnabled && horizonTargetY != null) {
            val leftTickStart = OrientationMath.uprightToScreen(NormPoint(0.02f, horizonTargetY), rot)
            val leftTickEnd = OrientationMath.uprightToScreen(NormPoint(0.07f, horizonTargetY), rot)
            val rightTickStart = OrientationMath.uprightToScreen(NormPoint(0.93f, horizonTargetY), rot)
            val rightTickEnd = OrientationMath.uprightToScreen(NormPoint(0.98f, horizonTargetY), rot)
            horizonMarkerPaint.color = if (isLocked) COLOR_GREEN else Color.argb(210, 255, 255, 255)
            canvas.drawLine(
                frameRect.left + leftTickStart.x * fw,
                frameRect.top + leftTickStart.y * fh,
                frameRect.left + leftTickEnd.x * fw,
                frameRect.top + leftTickEnd.y * fh,
                horizonMarkerPaint
            )
            canvas.drawLine(
                frameRect.left + rightTickStart.x * fw,
                frameRect.top + rightTickStart.y * fh,
                frameRect.left + rightTickEnd.x * fw,
                frameRect.top + rightTickEnd.y * fh,
                horizonMarkerPaint
            )
        }

        // 5. Minimalist IMU Horizon Level at center (rotates into landscape automatically)
        if (state.showHorizonLevel) {
            drawHorizonLevel(canvas, frameRect.centerX(), frameRect.centerY(), isLandscape)
        }

        // 6. Live Offline Pose Silhouette Overlay
        if (state.aiSuggestEnabled && (state.coachMode == CoachMode.POSE || state.activePoseId != null)) {
            drawPoseSilhouette(canvas, fw, fh, rot)
        }

        // 7. ManualFrame / Hunt zoom suggestion badge
        val zoomRatio = coaching.suggestedZoomRatio
        if (state.aiSuggestEnabled && zoomRatio != null && zoomRatio > 1.15f) {
            val bx = frameRect.centerX()
            val by = frameRect.bottom - 24f * density
            val badgeW = 84f * density
            val badgeH = 24f * density
            arcRect.set(bx - badgeW * 0.5f, by - badgeH * 0.5f, bx + badgeW * 0.5f, by + badgeH * 0.5f)
            canvas.drawRoundRect(arcRect, 12f * density, 12f * density, badgeBgPaint)
            canvas.drawText("Zoom ~${"%.1f".format(zoomRatio)}×", bx, by + 4f * density, badgeTextPaint)
        }
    }

    private fun drawPoseSilhouette(canvas: Canvas, fw: Float, fh: Float, rot: Int) {
        val template = PoseCatalog.byId(state.activePoseId) ?: return
        val baseAlpha = (state.poseOpacity.coerceIn(0.2f, 0.85f) * 255f).toInt()
        val feedbackMap = state.poseResult?.segments?.associateBy { it.segmentId } ?: emptyMap()
        val isLocked = state.poseResult?.isLocked == true

        // Draw extra group figures & partner silhouette first at slightly softer depth opacity
        for (extra in template.extraFigures) {
            if (extra.joints.isEmpty()) continue
            drawFigureContour(
                canvas = canvas,
                rawJoints = extra.joints,
                segments = extra.silhouetteSegments.ifEmpty { template.silhouetteSegments },
                headRadiusNorm = extra.headRadius,
                feedbackMap = emptyMap(),
                isLocked = isLocked,
                alpha = (baseAlpha * 0.72f).toInt().coerceIn(28, 210),
                fw = fw,
                fh = fh,
                rot = rot
            )
        }

        val partnerJoints = template.partnerJoints
        if (partnerJoints != null && partnerJoints.isNotEmpty()) {
            drawFigureContour(
                canvas = canvas,
                rawJoints = partnerJoints,
                segments = template.partnerSilhouetteSegments.ifEmpty { template.silhouetteSegments },
                headRadiusNorm = template.partnerHeadRadius,
                feedbackMap = emptyMap(),
                isLocked = isLocked,
                alpha = (baseAlpha * 0.78f).toInt().coerceIn(30, 220),
                fw = fw,
                fh = fh,
                rot = rot
            )
        }

        drawFigureContour(
            canvas = canvas,
            rawJoints = template.joints,
            segments = template.silhouetteSegments,
            headRadiusNorm = template.headRadius,
            feedbackMap = feedbackMap,
            isLocked = isLocked,
            alpha = baseAlpha,
            fw = fw,
            fh = fh,
            rot = rot
        )
    }

    private fun drawFigureContour(
        canvas: Canvas,
        rawJoints: Map<PoseJoint, NormPoint>,
        segments: List<Pair<PoseJoint, PoseJoint>>,
        headRadiusNorm: Float,
        feedbackMap: Map<String, PoseSegmentFeedback>,
        isLocked: Boolean,
        alpha: Int,
        fw: Float,
        fh: Float,
        rot: Int
    ) {
        val transform = state.poseTransform
        val poseScale = transform.scale.coerceIn(0.55f, 1.65f)
        fun toScreen(joint: PoseJoint): Pair<Float, Float>? {
            val raw = rawJoints[joint] ?: return null
            val mapped = transform.mapPoint(raw)
            val scr = OrientationMath.uprightToScreen(mapped, rot)
            return (frameRect.left + scr.x * fw) to (frameRect.top + scr.y * fh)
        }

        val fillColor = if (isLocked) {
            Color.argb((alpha * 0.28f).toInt().coerceIn(18, 96), 34, 197, 94)
        } else {
            Color.argb((alpha * 0.24f).toInt().coerceIn(16, 86), 244, 241, 234)
        }
        val rimColor = if (isLocked) {
            Color.argb((alpha * 0.85f).toInt().coerceIn(70, 235), 34, 197, 94)
        } else {
            Color.argb((alpha * 0.74f).toInt().coerceIn(60, 220), 244, 241, 234)
        }
        poseFillPaint.color = fillColor
        poseRimPaint.color = rimColor

        // 1. Tapered anatomical limb sheaths + crisp alignment spines (no stick-man dots!)
        val torsoEdges = setOf(
            PoseJoint.LEFT_SHOULDER to PoseJoint.RIGHT_SHOULDER,
            PoseJoint.LEFT_SHOULDER to PoseJoint.LEFT_HIP,
            PoseJoint.RIGHT_SHOULDER to PoseJoint.RIGHT_HIP,
            PoseJoint.LEFT_HIP to PoseJoint.RIGHT_HIP
        )
        for ((aJoint, bJoint) in segments) {
            if ((aJoint to bJoint) in torsoEdges || (bJoint to aJoint) in torsoEdges) continue
            val aPx = toScreen(aJoint) ?: continue
            val bPx = toScreen(bJoint) ?: continue
            val segSpec = PoseSkeletonSpec.LIMB_SEGMENTS.firstOrNull {
                (it.a == aJoint && it.b == bJoint) || (it.a == bJoint && it.b == aJoint)
            }
            val sheathWidthDp = when {
                segSpec?.id?.startsWith("thigh") == true -> 13.0f
                segSpec?.id?.startsWith("shin") == true -> 10.0f
                segSpec?.id?.startsWith("arm") == true -> 10.0f
                else -> 8.5f
            }
            val segFeedback = segSpec?.let { feedbackMap[it.id] }
            poseSheathPaint.strokeWidth = sheathWidthDp * density * poseScale
            poseSheathPaint.color = when {
                segFeedback == null -> fillColor
                segFeedback.aligned -> Color.argb((alpha * 0.30f).toInt().coerceIn(22, 105), 34, 197, 94)
                else -> Color.argb((alpha * 0.26f).toInt().coerceIn(20, 96), 245, 158, 11)
            }
            canvas.drawLine(aPx.first, aPx.second, bPx.first, bPx.second, poseSheathPaint)

            poseSpinePaint.color = when {
                segFeedback == null -> Color.argb((alpha * 0.62f).toInt().coerceIn(48, 195), 244, 241, 234)
                segFeedback.aligned -> Color.argb(alpha.coerceAtLeast(185), 34, 197, 94)
                else -> Color.argb(alpha.coerceAtLeast(170), 245, 158, 11)
            }
            canvas.drawLine(aPx.first, aPx.second, bPx.first, bPx.second, poseSpinePaint)
        }

        // 2. Sculpted Bezier torso silhouette with natural waist taper
        val lSh = toScreen(PoseJoint.LEFT_SHOULDER)
        val rSh = toScreen(PoseJoint.RIGHT_SHOULDER)
        val lHip = toScreen(PoseJoint.LEFT_HIP)
        val rHip = toScreen(PoseJoint.RIGHT_HIP)
        if (lSh != null && rSh != null && lHip != null && rHip != null) {
            val shMidX = (lSh.first + rSh.first) * 0.5f
            val shMidY = (lSh.second + rSh.second) * 0.5f
            val hipMidX = (lHip.first + rHip.first) * 0.5f
            val hipMidY = (lHip.second + rHip.second) * 0.5f
            val waistMidX = shMidX * 0.44f + hipMidX * 0.56f
            val waistMidY = shMidY * 0.44f + hipMidY * 0.56f
            val lWaistX = waistMidX + ((lSh.first + lHip.first) * 0.5f - waistMidX) * 0.80f
            val lWaistY = waistMidY + ((lSh.second + lHip.second) * 0.5f - waistMidY) * 0.80f
            val rWaistX = waistMidX + ((rSh.first + rHip.first) * 0.5f - waistMidX) * 0.80f
            val rWaistY = waistMidY + ((rSh.second + rHip.second) * 0.5f - waistMidY) * 0.80f

            poseTorsoPath.reset()
            poseTorsoPath.moveTo(lSh.first, lSh.second)
            poseTorsoPath.quadTo(shMidX, shMidY - 3f * density * poseScale, rSh.first, rSh.second)
            poseTorsoPath.quadTo(rWaistX, rWaistY, rHip.first, rHip.second)
            poseTorsoPath.quadTo(hipMidX, hipMidY + 4f * density * poseScale, lHip.first, lHip.second)
            poseTorsoPath.quadTo(lWaistX, lWaistY, lSh.first, lSh.second)
            poseTorsoPath.close()

            canvas.drawPath(poseTorsoPath, poseFillPaint)
            canvas.drawPath(poseTorsoPath, poseRimPaint)

            // Shoulder alignment accent if feedback exists
            val shFeedback = feedbackMap["shoulders"]
            if (shFeedback != null) {
                poseSpinePaint.color = if (shFeedback.aligned) {
                    Color.argb(alpha.coerceAtLeast(185), 34, 197, 94)
                } else {
                    Color.argb(alpha.coerceAtLeast(170), 245, 158, 11)
                }
                canvas.drawLine(lSh.first, lSh.second, rSh.first, rSh.second, poseSpinePaint)
            }
        }

        // 3. Sculpted oval head + neck connector
        val nosePx = toScreen(PoseJoint.NOSE)
        if (nosePx != null) {
            val headR = headRadiusNorm * minOf(fw, fh) * poseScale
            val rx = headR * 0.80f
            val ry = headR * 1.05f
            var headTiltDeg = 0f
            if (lSh != null && rSh != null) {
                val shMidX = (lSh.first + rSh.first) * 0.5f
                val shMidY = (lSh.second + rSh.second) * 0.5f
                val dx = nosePx.first - shMidX
                val dy = nosePx.second - shMidY
                headTiltDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 90f
                // Soft neck connector
                poseSheathPaint.strokeWidth = (rx * 0.72f).coerceAtLeast(5f * density)
                poseSheathPaint.color = fillColor
                val neckTopX = shMidX + dx * 0.45f
                val neckTopY = shMidY + dy * 0.45f
                canvas.drawLine(shMidX, shMidY, neckTopX, neckTopY, poseSheathPaint)
            }
            canvas.save()
            canvas.rotate(headTiltDeg, nosePx.first, nosePx.second)
            poseHeadRect.set(nosePx.first - rx, nosePx.second - ry, nosePx.first + rx, nosePx.second + ry)
            canvas.drawOval(poseHeadRect, poseFillPaint)
            canvas.drawOval(poseHeadRect, poseRimPaint)
            canvas.restore()
        }
    }

    private fun drawDirectedCropFrame(
        canvas: Canvas,
        fw: Float,
        fh: Float,
        rot: Int,
        subjectUpright: NormPoint,
        targetUpright: NormPoint,
        trackedBoxUpright: NormBox?,
        suggestedZoom: Float?,
        isLocked: Boolean
    ) {
        val subjectScr = OrientationMath.uprightToScreen(subjectUpright, rot)
        val targetScr = OrientationMath.uprightToScreen(targetUpright, rot)
        val sx = frameRect.left + subjectScr.x * fw
        val sy = frameRect.top + subjectScr.y * fh
        val tx = frameRect.left + targetScr.x * fw
        val ty = frameRect.top + targetScr.y * fh

        val zoom = (suggestedZoom ?: 1.8f).coerceIn(1.15f, 3.5f)
        val baseSpan = (1f / zoom).coerceIn(0.28f, 0.78f)
        val trackedScreen = trackedBoxUpright?.let { OrientationMath.uprightBoxToScreen(it, rot) }
        val boxW: Float
        val boxH: Float
        if (trackedScreen != null &&
            (trackedScreen.right - trackedScreen.left) > 0.18f &&
            (trackedScreen.bottom - trackedScreen.top) > 0.18f
        ) {
            val rawW = (trackedScreen.right - trackedScreen.left) * fw
            val rawH = (trackedScreen.bottom - trackedScreen.top) * fh
            boxW = maxOf(rawW, fw * baseSpan * 0.78f).coerceAtMost(fw * 0.86f)
            boxH = maxOf(rawH, fh * baseSpan * 0.78f).coerceAtMost(fh * 0.86f)
        } else {
            boxW = fw * baseSpan
            boxH = fh * baseSpan
        }

        val inset = 8f * density
        val minL = frameRect.left + inset
        val maxL = (frameRect.right - inset - boxW).coerceAtLeast(minL)
        val minT = frameRect.top + inset
        val maxT = (frameRect.bottom - inset - boxH).coerceAtLeast(minT)
        val left = (sx - boxW * 0.5f).coerceIn(minL, maxL)
        val top = (sy - boxH * 0.5f).coerceIn(minT, maxT)
        cropRect.set(left, top, left + boxW, top + boxH)

        cropGlowPaint.color = if (isLocked) Color.argb(66, 34, 197, 94) else Color.argb(59, 255, 214, 10)
        cropFramePaint.color = if (isLocked) COLOR_GREEN else COLOR_GOLD
        cropVectorPaint.color = if (isLocked) COLOR_GREEN else Color.argb(217, 255, 214, 10)
        cropCrosshairPaint.color = if (isLocked) COLOR_GREEN else COLOR_GOLD

        val cornerR = 15f * density
        canvas.drawRoundRect(cropRect, cornerR, cornerR, cropGlowPaint)
        canvas.drawRoundRect(cropRect, cornerR, cornerR, cropFramePaint)

        val cxBox = cropRect.centerX()
        val cyBox = cropRect.centerY()
        if (!isLocked) {
            val distPx = hypot((tx - cxBox).toDouble(), (ty - cyBox).toDouble()).toFloat()
            if (distPx > 10f * density) {
                canvas.drawLine(cxBox, cyBox, tx, ty, cropVectorPaint)
            }
        }

        val crossArm = 7f * density
        canvas.drawLine(tx - crossArm, ty, tx + crossArm, ty, cropCrosshairPaint)
        canvas.drawLine(tx, ty - crossArm, tx, ty + crossArm, cropCrosshairPaint)
    }

    private fun drawHorizonLevel(canvas: Canvas, cx: Float, cy: Float, isLandscape: Boolean) {
        val tilt = smoother.currentTiltOr(state.horizonTiltDegrees)
        val isLevel = state.isHorizonLevel
        val fade = if (abs(tilt) > 25f) 0.30f else 0.85f
        val alpha = (255f * fade).toInt().coerceIn(45, 235)
        val baseDeg = if (isLandscape) 90.0 else 0.0

        val baseRad = Math.toRadians(baseDeg)
        val bx = cos(baseRad).toFloat()
        val by = sin(baseRad).toFloat()

        val anchorInner = 16f * density
        val anchorOuter = 24f * density
        shadowPaint.color = Color.argb((alpha * 0.38f).toInt(), 0, 0, 0)
        shadowPaint.strokeWidth = 3.0f * density

        levelPaint.color = if (isLevel) COLOR_GREEN else Color.argb(alpha, 255, 255, 255)
        canvas.drawLine(cx - anchorOuter * bx, cy - anchorOuter * by, cx - anchorInner * bx, cy - anchorInner * by, shadowPaint)
        canvas.drawLine(cx + anchorInner * bx, cy + anchorInner * by, cx + anchorOuter * bx, cy + anchorOuter * by, shadowPaint)
        canvas.drawLine(cx - anchorOuter * bx, cy - anchorOuter * by, cx - anchorInner * bx, cy - anchorInner * by, levelPaint)
        canvas.drawLine(cx + anchorInner * bx, cy + anchorInner * by, cx + anchorOuter * bx, cy + anchorOuter * by, levelPaint)

        val tiltRad = Math.toRadians(baseDeg + tilt.toDouble())
        val halfLen = 12f * density
        val dx = (halfLen * cos(tiltRad)).toFloat()
        val dy = (halfLen * sin(tiltRad)).toFloat()
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, shadowPaint)
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, levelPaint)
    }

    private fun getOrGeneratePrimitives(
        rule: CompositionRule,
        transform: GuideTransform,
        aspectRatio: Float,
        vanishingX: Float,
        vanishingY: Float
    ): GuidePrimitives {
        val existing = cachedPrimitives
        if (existing != null &&
            cachedRule == rule &&
            cachedTransform == transform &&
            abs(cachedAspect - aspectRatio) < 1e-3f &&
            abs(cachedVanishX - vanishingX) < 1e-3f &&
            abs(cachedVanishY - vanishingY) < 1e-3f
        ) {
            return existing
        }
        return CompositionGeometry.generate(
            rule = rule,
            transform = transform,
            aspectRatio = aspectRatio,
            vanishingX = vanishingX,
            vanishingY = vanishingY
        ).also {
            cachedPrimitives = it
            cachedRule = rule
            cachedTransform = transform
            cachedAspect = aspectRatio
            cachedVanishX = vanishingX
            cachedVanishY = vanishingY
        }
    }

    companion object {
        private val COLOR_GREEN = Color.parseColor("#22C55E")
        private val COLOR_GOLD = Color.parseColor("#FFD60A")
    }
}
