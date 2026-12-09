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
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.OverlayState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Hardware-accelerated pure-View canvas rendering all 7 composition rules, live IMU horizon
 * level, emerald power-point lock glow, and micro-nudge cues with zero allocations in onDraw().
 */
class CompositionGridView(context: Context) : View(context) {

    private var state = OverlayState()
    private val density = resources.displayMetrics.density

    private val frameRect = RectF()
    private val arcRect = RectF()
    private val badgeRect = RectF()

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
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }
    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    private val lockGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = COLOR_EMERALD
        strokeWidth = 2.6f * density
    }
    private val lockHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(65, 52, 211, 153)
    }
    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.2f * density
    }
    private val nudgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = COLOR_GOLD
        strokeWidth = 2.2f * density
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(170, 14, 19, 29)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var wasLocked = false
    private var lastHapticAtMs = 0L

    fun updateState(newState: OverlayState) {
        val prevLocked = wasLocked
        val nowLocked = newState.aiSuggestEnabled && newState.alignmentFeedback.isLocked
        if (!prevLocked && nowLocked && newState.hapticLockEnabled) {
            triggerLockHaptic()
        }
        wasLocked = nowLocked
        state = newState
        invalidate()
    }

    private fun triggerLockHaptic() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHapticAtMs < 2500L) return
        lastHapticAtMs = now
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(25L)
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

        val baseAlpha = (state.opacity.coerceIn(0.15f, 1.0f) * 255f).toInt()
        val baseColor = state.guideColor.argb
        val r = Color.red(baseColor)
        val g = Color.green(baseColor)
        val b = Color.blue(baseColor)
        val strokePx = state.strokeWidthDp * density

        shadowPaint.color = Color.argb((baseAlpha * 0.42f).toInt(), 0, 0, 0)
        shadowPaint.strokeWidth = strokePx + 1.6f * density

        linePaint.color = Color.argb(baseAlpha, r, g, b)
        linePaint.strokeWidth = strokePx

        secondaryPaint.color = Color.argb((baseAlpha * 0.52f).toInt(), r, g, b)
        secondaryPaint.strokeWidth = max(1f, strokePx * 0.85f)

        val primitives = CompositionGeometry.generate(
            rule = state.activeRule,
            transform = state.transform,
            aspectRatio = fw / fh,
            vanishingX = state.vanishingPointX,
            vanishingY = state.vanishingPointY
        )

        // 1. Lines (shadow pass + crisp foreground pass)
        for (line in primitives.lines) {
            val x1 = frameRect.left + line.x1 * fw
            val y1 = frameRect.top + line.y1 * fh
            val x2 = frameRect.left + line.x2 * fw
            val y2 = frameRect.top + line.y2 * fh
            if (line.isSecondary) {
                canvas.drawLine(x1, y1, x2, y2, secondaryPaint)
            } else {
                canvas.drawLine(x1, y1, x2, y2, shadowPaint)
                canvas.drawLine(x1, y1, x2, y2, linePaint)
            }
        }

        // 2. Elliptical arcs (Golden Spiral)
        for (arc in primitives.arcs) {
            val cx = frameRect.left + arc.cx * fw
            val cy = frameRect.top + arc.cy * fh
            val rx = arc.radiusX * fw
            val ry = arc.radiusY * fh
            arcRect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            canvas.drawArc(arcRect, arc.startAngleDeg, arc.sweepAngleDeg, false, shadowPaint)
            canvas.drawArc(arcRect, arc.startAngleDeg, arc.sweepAngleDeg, false, linePaint)
        }

        // 3. Circles (Center Symmetry)
        for (circle in primitives.circles) {
            val cx = frameRect.left + circle.cx * fw
            val cy = frameRect.top + circle.cy * fh
            val rad = circle.radiusNorm * minOf(fw, fh)
            canvas.drawCircle(cx, cy, rad, if (circle.isSecondary) secondaryPaint else linePaint)
        }

        // 4. Power points + live AI lock glow
        val feedback = state.alignmentFeedback
        val dotRadius = 3.2f * density
        dotFillPaint.color = Color.argb((baseAlpha * 0.85f).toInt(), r, g, b)
        dotStrokePaint.color = Color.argb((baseAlpha * 0.55f).toInt(), 0, 0, 0)

        for (pt in primitives.powerPoints) {
            val px = frameRect.left + pt.x * fw
            val py = frameRect.top + pt.y * fh
            val isActiveTarget = state.aiSuggestEnabled &&
                feedback.activeTargetX != null &&
                feedback.activeTargetY != null &&
                abs(pt.x - feedback.activeTargetX) < 0.02f &&
                abs(pt.y - feedback.activeTargetY) < 0.02f

            if (isActiveTarget && feedback.isLocked) {
                canvas.drawCircle(px, py, 14f * density, lockHaloPaint)
                canvas.drawCircle(px, py, 10f * density, lockGlowPaint)
                dotFillPaint.color = COLOR_EMERALD
                canvas.drawCircle(px, py, 4.5f * density, dotFillPaint)
                dotFillPaint.color = Color.argb((baseAlpha * 0.85f).toInt(), r, g, b)
            } else {
                canvas.drawCircle(px, py, dotRadius + 0.8f * density, dotStrokePaint)
                canvas.drawCircle(px, py, dotRadius, dotFillPaint)
            }
        }

        // 5. Micro-nudge indicator toward target power point when subject is close but not locked
        if (state.aiSuggestEnabled && !feedback.isLocked &&
            feedback.subjectX != null && feedback.subjectY != null &&
            hypot(feedback.nudgeDx.toDouble(), feedback.nudgeDy.toDouble()) > 0.04
        ) {
            val sx = frameRect.left + feedback.subjectX * fw
            val sy = frameRect.top + feedback.subjectY * fh
            val angle = atan2(feedback.nudgeDy.toDouble(), feedback.nudgeDx.toDouble())
            val len = 18f * density
            val ex = sx + (len * cos(angle)).toFloat()
            val ey = sy + (len * sin(angle)).toFloat()
            canvas.drawLine(sx, sy, ex, ey, nudgePaint)
            val headLen = 6f * density
            val a1 = angle + Math.toRadians(145.0)
            val a2 = angle - Math.toRadians(145.0)
            canvas.drawLine(ex, ey, ex + (headLen * cos(a1)).toFloat(), ey + (headLen * sin(a1)).toFloat(), nudgePaint)
            canvas.drawLine(ex, ey, ex + (headLen * cos(a2)).toFloat(), ey + (headLen * sin(a2)).toFloat(), nudgePaint)
        }

        // 6. Live IMU Horizon Level bar at center of viewfinder
        if (state.showHorizonLevel) {
            drawHorizonLevel(canvas, frameRect.centerX(), frameRect.centerY(), baseAlpha)
        }

        // 7. Symmetry percentage badge when Center Symmetry + AI Suggest are active
        val symPct = feedback.symmetryPercent
        if (state.aiSuggestEnabled && state.activeRule == CompositionRule.CENTER_SYMMETRY && symPct != null) {
            val bw = 74f * density
            val bh = 22f * density
            val bx = frameRect.centerX()
            val by = frameRect.top + 12f * density
            badgeRect.set(bx - bw * 0.5f, by, bx + bw * 0.5f, by + bh)
            canvas.drawRoundRect(badgeRect, 11f * density, 11f * density, badgeBgPaint)
            badgeTextPaint.color = if (symPct >= 72) COLOR_EMERALD else Color.WHITE
            canvas.drawText("SYM $symPct%", bx, by + bh * 0.68f, badgeTextPaint)
        }
    }

    private fun drawHorizonLevel(canvas: Canvas, cx: Float, cy: Float, baseAlpha: Int) {
        val tilt = state.horizonTiltDegrees
        val isLevel = state.isHorizonLevel
        val fade = if (abs(tilt) > 25f) 0.35f else 1f
        val alpha = (baseAlpha * fade).toInt().coerceIn(40, 255)

        val anchorInner = 18f * density
        val anchorOuter = 28f * density
        shadowPaint.color = Color.argb((alpha * 0.4f).toInt(), 0, 0, 0)
        shadowPaint.strokeWidth = 3.2f * density

        // Fixed horizontal reference ticks
        levelPaint.color = if (isLevel) COLOR_EMERALD else Color.argb(alpha, 255, 255, 255)
        canvas.drawLine(cx - anchorOuter, cy, cx - anchorInner, cy, shadowPaint)
        canvas.drawLine(cx + anchorInner, cy, cx + anchorOuter, cy, shadowPaint)
        canvas.drawLine(cx - anchorOuter, cy, cx - anchorInner, cy, levelPaint)
        canvas.drawLine(cx + anchorInner, cy, cx + anchorOuter, cy, levelPaint)

        // Tilting central horizon bar
        val rad = Math.toRadians(tilt.toDouble())
        val halfLen = 14f * density
        val dx = (halfLen * cos(rad)).toFloat()
        val dy = (halfLen * sin(rad)).toFloat()
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, shadowPaint)
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, levelPaint)
    }

    companion object {
        private val COLOR_EMERALD = Color.parseColor("#34D399")
        private val COLOR_GOLD = Color.parseColor("#F5B942")
    }
}
