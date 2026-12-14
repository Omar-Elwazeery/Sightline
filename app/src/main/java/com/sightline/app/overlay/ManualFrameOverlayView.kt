package com.sightline.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OrientationMath
import com.sightline.app.domain.ViewfinderBounds
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Ephemeral full-screen touch overlay allowing the user to draw/drag/pinch a yellow (#FFD60A)
 * crop box inside the active viewfinder bounds. Commits via "Done" button or 900 ms idle.
 */
@SuppressLint("ClickableViewAccessibility")
class ManualFrameOverlayView(
    context: Context,
    private val boundsProvider: () -> ViewfinderBounds,
    private val orientationProvider: () -> Int,
    private val onCommit: (ManualFrameTarget) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private val boxRect = RectF()
    private val doneRect = RectF()

    private var normCx = 0.5f
    private var normCy = 0.5f
    private var normW = 0.42f
    private var normH = 0.42f

    private var dragMode = DragMode.NONE
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var startPinchDist = 0f
    private var startNormW = 0.42f
    private var startNormH = 0.42f

    private val autoCommitRunnable = Runnable { commitNow() }

    private val dimPaint = Paint().apply {
        color = Color.argb(72, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_YELLOW
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.0f * density
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6141414")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_YELLOW
        textSize = 12.5f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private enum class DragMode {
        NONE, MOVE, RESIZE_CORNER, PINCH
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(autoCommitRunnable)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val b = boundsProvider().clamped()
        val vfLeft = b.leftFraction * w
        val vfTop = b.topFraction * h
        val vfW = b.widthFraction * w
        val vfH = b.heightFraction * h

        val halfW = normW * vfW * 0.5f
        val halfH = normH * vfH * 0.5f
        val cx = vfLeft + normCx * vfW
        val cy = vfTop + normCy * vfH
        boxRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)

        // Dim outside the crop box
        canvas.drawRect(0f, 0f, w, boxRect.top, dimPaint)
        canvas.drawRect(0f, boxRect.bottom, w, h, dimPaint)
        canvas.drawRect(0f, boxRect.top, boxRect.left, boxRect.bottom, dimPaint)
        canvas.drawRect(boxRect.right, boxRect.top, w, boxRect.bottom, dimPaint)

        canvas.drawRoundRect(boxRect, 8f * density, 8f * density, boxStrokePaint)

        val arm = minOf(18f * density, boxRect.width() * 0.25f, boxRect.height() * 0.25f)
        // 4 corner handles
        canvas.drawLine(boxRect.left, boxRect.top + arm, boxRect.left, boxRect.top, cornerPaint)
        canvas.drawLine(boxRect.left, boxRect.top, boxRect.left + arm, boxRect.top, cornerPaint)

        canvas.drawLine(boxRect.right - arm, boxRect.top, boxRect.right, boxRect.top, cornerPaint)
        canvas.drawLine(boxRect.right, boxRect.top, boxRect.right, boxRect.top + arm, cornerPaint)

        canvas.drawLine(boxRect.left, boxRect.bottom - arm, boxRect.left, boxRect.bottom, cornerPaint)
        canvas.drawLine(boxRect.left, boxRect.bottom, boxRect.left + arm, boxRect.bottom, cornerPaint)

        canvas.drawLine(boxRect.right - arm, boxRect.bottom, boxRect.right, boxRect.bottom, cornerPaint)
        canvas.drawLine(boxRect.right, boxRect.bottom - arm, boxRect.right, boxRect.bottom, cornerPaint)

        val zoom = suggestedZoom()
        val label = "Lock ${"%.1f".format(zoom)}×"
        val btnW = 104f * density
        val btnH = 34f * density
        val btnX = cx.coerceIn(vfLeft + btnW * 0.5f + 8f * density, vfLeft + vfW - btnW * 0.5f - 8f * density)
        val btnY = (boxRect.bottom + 26f * density).coerceAtMost(vfTop + vfH - btnH)
        doneRect.set(btnX - btnW * 0.5f, btnY - btnH * 0.5f, btnX + btnW * 0.5f, btnY + btnH * 0.5f)
        canvas.drawRoundRect(doneRect, 17f * density, 17f * density, pillPaint)
        canvas.drawText(label, doneRect.centerX(), doneRect.centerY() + 4.5f * density, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val b = boundsProvider().clamped()
        val vfLeft = b.leftFraction * w
        val vfTop = b.topFraction * h
        val vfW = (b.widthFraction * w).coerceAtLeast(1f)
        val vfH = (b.heightFraction * h).coerceAtLeast(1f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mainHandler.removeCallbacks(autoCommitRunnable)
                val x = event.x
                val y = event.y
                if (doneRect.contains(x, y)) {
                    commitNow()
                    return true
                }
                activePointerId = event.getPointerId(0)
                lastTouchX = x
                lastTouchY = y
                dragMode = if (isNearCorner(x, y)) DragMode.RESIZE_CORNER else DragMode.MOVE
                if (dragMode == DragMode.MOVE && !boxRect.contains(x, y)) {
                    normCx = ((x - vfLeft) / vfW).coerceIn(normW * 0.5f, 1f - normW * 0.5f)
                    normCy = ((y - vfTop) / vfH).coerceIn(normH * 0.5f, 1f - normH * 0.5f)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    mainHandler.removeCallbacks(autoCommitRunnable)
                    dragMode = DragMode.PINCH
                    startPinchDist = pinchDist(event).coerceAtLeast(1f)
                    startNormW = normW
                    startNormH = normH
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragMode == DragMode.PINCH && event.pointerCount >= 2) {
                    val scale = pinchDist(event) / startPinchDist.coerceAtLeast(1f)
                    normW = (startNormW * scale).coerceIn(MIN_BOX_FRAC, MAX_BOX_FRAC)
                    normH = (startNormH * scale).coerceIn(MIN_BOX_FRAC, MAX_BOX_FRAC)
                    clampCenter()
                    invalidate()
                    return true
                }
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                val x = event.getX(idx)
                val y = event.getY(idx)
                val dx = (x - lastTouchX) / vfW
                val dy = (y - lastTouchY) / vfH
                lastTouchX = x
                lastTouchY = y

                if (dragMode == DragMode.RESIZE_CORNER) {
                    val signX = if (x >= boxRect.centerX()) 1f else -1f
                    val signY = if (y >= boxRect.centerY()) 1f else -1f
                    normW = (normW + dx * 2f * signX).coerceIn(MIN_BOX_FRAC, MAX_BOX_FRAC)
                    normH = (normH + dy * 2f * signY).coerceIn(MIN_BOX_FRAC, MAX_BOX_FRAC)
                    clampCenter()
                } else if (dragMode == DragMode.MOVE) {
                    normCx += dx
                    normCy += dy
                    clampCenter()
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount <= 2) {
                    dragMode = DragMode.MOVE
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragMode = DragMode.NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
                scheduleAutoCommit()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun isNearCorner(x: Float, y: Float): Boolean {
        val tol = 28f * density
        val corners = listOf(
            boxRect.left to boxRect.top,
            boxRect.right to boxRect.top,
            boxRect.left to boxRect.bottom,
            boxRect.right to boxRect.bottom
        )
        return corners.any { (cx, cy) -> abs(x - cx) <= tol && abs(y - cy) <= tol }
    }

    private fun pinchDist(event: MotionEvent): Float {
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }

    private fun clampCenter() {
        normCx = normCx.coerceIn(normW * 0.5f, 1f - normW * 0.5f)
        normCy = normCy.coerceIn(normH * 0.5f, 1f - normH * 0.5f)
    }

    private fun suggestedZoom(): Float =
        (1f / max(normW, normH).coerceAtLeast(0.2f)).coerceIn(1.2f, 5.0f)

    private fun scheduleAutoCommit() {
        mainHandler.removeCallbacks(autoCommitRunnable)
        mainHandler.postDelayed(autoCommitRunnable, AUTO_COMMIT_DELAY_MS)
    }

    private fun commitNow() {
        mainHandler.removeCallbacks(autoCommitRunnable)
        triggerHaptic()
        val rot = OrientationMath.normalizeQuarterRotation(orientationProvider())
        val screenBox = NormBox(
            left = (normCx - normW * 0.5f).coerceIn(0f, 1f),
            top = (normCy - normH * 0.5f).coerceIn(0f, 1f),
            right = (normCx + normW * 0.5f).coerceIn(0f, 1f),
            bottom = (normCy + normH * 0.5f).coerceIn(0f, 1f)
        )
        val uprightCenter = OrientationMath.screenToUpright(NormPoint(normCx, normCy), rot)
        val uprightBox = OrientationMath.screenBoxToUpright(screenBox, rot)
        onCommit(
            ManualFrameTarget(
                center = uprightCenter,
                box = uprightBox,
                suggestedZoomRatio = suggestedZoom()
            )
        )
    }

    private fun triggerHaptic() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(25L)
        }
    }

    companion object {
        private val COLOR_YELLOW = Color.parseColor("#FFD60A")
        private const val MIN_BOX_FRAC = 0.18f
        private const val MAX_BOX_FRAC = 0.90f
        private const val AUTO_COMMIT_DELAY_MS = 900L
    }
}
