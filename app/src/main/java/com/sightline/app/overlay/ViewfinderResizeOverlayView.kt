package com.sightline.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.sightline.app.domain.AspectPreset
import com.sightline.app.domain.ViewfinderBounds
import kotlin.math.abs

/**
 * Interactive edge-handle overlay shown only while the user taps "Frame" so they can
 * manually align top/bottom viewfinder edges or pick a quick aspect ratio preset.
 */
@SuppressLint("ClickableViewAccessibility")
class ViewfinderResizeOverlayView(
    context: Context,
    initialBounds: ViewfinderBounds,
    private val onBoundsChanged: (ViewfinderBounds) -> Unit,
    private val onDone: () -> Unit
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private var bounds = initialBounds.clamped()

    private val dimPaint = Paint().apply {
        color = Color.argb(135, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5F5F4")
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5F5F4")
        style = Paint.Style.FILL
    }

    private enum class DragTarget { NONE, TOP, BOTTOM }
    private var dragTarget = DragTarget.NONE

    init {
        setWillNotDraw(false)

        val controlsBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * density
                setColor(Color.parseColor("#E80D0D0D"))
                setStroke((1f * density).toInt(), Color.parseColor("#38FFFFFF"))
            }
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
        }

        for (preset in AspectPreset.entries) {
            val btn = TextView(context).apply {
                text = preset.label
                setTextColor(Color.parseColor("#E5E5E5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    cornerRadius = 10f * density
                    setColor(Color.parseColor("#262626"))
                }
                setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
                setOnClickListener {
                    bounds = preset.bounds.clamped()
                    onBoundsChanged(bounds)
                    invalidate()
                }
            }
            controlsBar.addView(btn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (6 * density).toInt()
            })
        }

        val doneBtn = TextView(context).apply {
            text = "Done"
            setTextColor(Color.parseColor("#0A0A0A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(Color.parseColor("#F5F5F4"))
            }
            setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
            setOnClickListener { onDone() }
        }
        controlsBar.addView(doneBtn)

        addView(
            controlsBar,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = (36 * density).toInt()
            }
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val topY = bounds.topFraction * h
        val bottomY = bounds.bottomFraction * h
        val leftX = bounds.leftFraction * w
        val rightX = bounds.rightFraction * w

        // Dim regions outside active viewfinder
        canvas.drawRect(0f, 0f, w, topY, dimPaint)
        canvas.drawRect(0f, bottomY, w, h, dimPaint)
        canvas.drawRect(leftX, topY, rightX, bottomY, borderPaint)

        val pillW = 56f * density
        val pillH = 6f * density
        val cx = (leftX + rightX) * 0.5f
        canvas.drawRoundRect(cx - pillW * 0.5f, topY - pillH * 0.5f, cx + pillW * 0.5f, topY + pillH * 0.5f, 3f * density, 3f * density, handlePaint)
        canvas.drawRoundRect(cx - pillW * 0.5f, bottomY - pillH * 0.5f, cx + pillW * 0.5f, bottomY + pillH * 0.5f, 3f * density, 3f * density, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val h = height.toFloat().coerceAtLeast(1f)
        val topY = bounds.topFraction * h
        val bottomY = bounds.bottomFraction * h
        val hitSlop = 38f * density

        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val y = event.y
                dragTarget = when {
                    abs(y - topY) <= hitSlop -> DragTarget.TOP
                    abs(y - bottomY) <= hitSlop -> DragTarget.BOTTOM
                    else -> DragTarget.NONE
                }
                dragTarget != DragTarget.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                val frac = (event.y / h).coerceIn(0f, 1f)
                when (dragTarget) {
                    DragTarget.TOP -> {
                        bounds = bounds.copy(topFraction = frac.coerceAtMost(bounds.bottomFraction - 0.30f)).clamped()
                        onBoundsChanged(bounds)
                        invalidate()
                        true
                    }
                    DragTarget.BOTTOM -> {
                        bounds = bounds.copy(bottomFraction = frac.coerceAtLeast(bounds.topFraction + 0.30f)).clamped()
                        onBoundsChanged(bounds)
                        invalidate()
                        true
                    }
                    DragTarget.NONE -> false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragTarget = DragTarget.NONE
                true
            }
            else -> super.onTouchEvent(event)
        }
    }
}
