package com.sightline.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuidePrimitives
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OrientationMath
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseJoint
import com.sightline.app.domain.PoseSkeletonSpec
import kotlin.math.abs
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
    private val posePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.2f * density
    }
    private val poseJointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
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

    private var predictedSubjectPoint: NormPoint? = null
    private var predictedTrackedBox: NormBox? = null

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

    fun updateState(newState: OverlayState) {
        val prevLocked = wasLocked
        val nowLocked = newState.aiSuggestEnabled && newState.coaching.status == CoachStatus.LOCKED
        if (!prevLocked && nowLocked && newState.hapticLockEnabled) {
            triggerLockHaptic()
        }
        wasLocked = nowLocked

        val prevState = state
        state = newState
        if (!newState.aiSuggestEnabled) {
            predictedSubjectPoint = null
            predictedTrackedBox = null
        } else {
            predictedSubjectPoint = newState.coaching.subjectPoint
            predictedTrackedBox = newState.coaching.trackedBox
        }
        val unchanged = newState == prevState || (
            !newState.showHorizonLevel && !prevState.showHorizonLevel &&
                newState.copy(
                    horizonTiltDegrees = prevState.horizonTiltDegrees,
                    isHorizonLevel = prevState.isHorizonLevel
                ) == prevState
            )
        if (!unchanged) {
            invalidate()
        }
    }

    /**
     * 60 Hz fast-path invoked by HybridSubjectPredictor without touching StateFlow or Compose.
     */
    fun updatePredictedSubject(point: NormPoint?, box: NormBox?) {
        if (!state.aiSuggestEnabled) return
        predictedSubjectPoint = point
        predictedTrackedBox = box
        invalidate()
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

        // 2. Tracked subject Leica-style corner brackets (padded outward so interior stays 100% clear)
        val coaching = state.coaching
        val isLocked = coaching.status == CoachStatus.LOCKED
        val trackedBoxUpright = predictedTrackedBox ?: coaching.trackedBox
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
        val targetUpright = coaching.targetPoint
        val subjectUpright = predictedSubjectPoint ?: coaching.subjectPoint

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
        val alpha = (state.poseOpacity.coerceIn(0.2f, 0.85f) * 255f).toInt()
        val feedbackMap = state.poseResult?.segments?.associateBy { it.segmentId } ?: emptyMap()

        // Map each joint pair through OrientationMath.uprightToScreen
        for ((aJoint, bJoint) in template.silhouetteSegments) {
            val aUpright = template.joints[aJoint] ?: continue
            val bUpright = template.joints[bJoint] ?: continue
            val aScr = OrientationMath.uprightToScreen(aUpright, rot)
            val bScr = OrientationMath.uprightToScreen(bUpright, rot)

            val segSpec = PoseSkeletonSpec.LIMB_SEGMENTS.firstOrNull {
                (it.a == aJoint && it.b == bJoint) || (it.a == bJoint && it.b == aJoint)
            }
            val segFeedback = segSpec?.let { feedbackMap[it.id] }
            posePaint.color = when {
                segFeedback == null -> Color.argb(alpha, 255, 255, 255)
                segFeedback.aligned -> Color.argb(alpha.coerceAtLeast(180), 34, 197, 94)
                else -> Color.argb(alpha.coerceAtLeast(165), 245, 158, 11)
            }
            canvas.drawLine(
                frameRect.left + aScr.x * fw,
                frameRect.top + aScr.y * fh,
                frameRect.left + bScr.x * fw,
                frameRect.top + bScr.y * fh,
                posePaint
            )
        }

        val noseUpright = template.joints[PoseJoint.NOSE]
        if (noseUpright != null) {
            val noseScr = OrientationMath.uprightToScreen(noseUpright, rot)
            val headR = template.headRadius * minOf(fw, fh)
            posePaint.color = if (state.poseResult?.isLocked == true) {
                Color.argb(alpha.coerceAtLeast(190), 34, 197, 94)
            } else {
                Color.argb(alpha, 255, 255, 255)
            }
            canvas.drawCircle(
                frameRect.left + noseScr.x * fw,
                frameRect.top + noseScr.y * fh,
                headR,
                posePaint
            )
        }

        poseJointPaint.color = Color.argb((alpha * 0.9f).toInt(), 255, 255, 255)
        for ((_, pt) in template.joints) {
            val scr = OrientationMath.uprightToScreen(pt, rot)
            canvas.drawCircle(frameRect.left + scr.x * fw, frameRect.top + scr.y * fh, 3.0f * density, poseJointPaint)
        }
    }

    private fun drawHorizonLevel(canvas: Canvas, cx: Float, cy: Float, isLandscape: Boolean) {
        val tilt = state.horizonTiltDegrees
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
    }
}
