package com.sightline.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.ViewfinderBounds

/**
 * Ephemeral full-screen tap catcher shown ONLY while the user taps "◎" (Pick Subject).
 * Maps the user's single tap into normalized [0..1] viewfinder coordinates and immediately
 * hands touch pass-through back to the stock Camera app.
 */
@SuppressLint("ClickableViewAccessibility")
class SubjectPickerOverlayView(
    context: Context,
    private val boundsProvider: () -> ViewfinderBounds,
    private val onSubjectTapped: (NormPoint) -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private val dimPaint = Paint().apply {
        color = Color.argb(40, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 245, 245, 244)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val b = boundsProvider().clamped()
        canvas.drawRect(0f, 0f, w, h, dimPaint)
        canvas.drawRect(
            b.leftFraction * w,
            b.topFraction * h,
            b.rightFraction * w,
            b.bottomFraction * h,
            borderPaint
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            val b = boundsProvider().clamped()
            val frameW = (b.widthFraction * w).coerceAtLeast(1f)
            val frameH = (b.heightFraction * h).coerceAtLeast(1f)
            val nx = ((event.x - b.leftFraction * w) / frameW).coerceIn(0f, 1f)
            val ny = ((event.y - b.topFraction * h) / frameH).coerceIn(0f, 1f)
            onSubjectTapped(NormPoint(nx, ny))
            return true
        }
        return event.actionMasked == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }
}
