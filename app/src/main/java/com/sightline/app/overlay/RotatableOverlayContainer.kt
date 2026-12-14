package com.sightline.app.overlay

import android.content.Context
import android.view.View
import android.view.ViewGroup
import com.sightline.app.domain.OrientationMath

/**
 * Lightweight ViewGroup that rotates a single child view (FloatingControlPillView) by 0, +90,
 * -90, or 180 degrees while swapping measured dimensions on +/-90 so WindowManager never clips
 * the rotated pill in landscape.
 */
class RotatableOverlayContainer(context: Context) : ViewGroup(context) {

    private var orientationDegrees: Int = 0

    init {
        clipChildren = false
        clipToPadding = false
    }

    fun setOrientationDegrees(rot: Int) {
        val normalized = OrientationMath.normalizeQuarterRotation(rot)
        if (orientationDegrees == normalized) return
        orientationDegrees = normalized
        applyChildRotation()
        requestLayout()
    }

    private fun applyChildRotation() {
        val child = getChildAt(0) ?: return
        child.rotation = OrientationMath.pillViewRotationDegrees(orientationDegrees)
    }

    override fun addView(child: View?) {
        super.addView(child)
        applyChildRotation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val child = getChildAt(0)
        if (child == null) {
            setMeasuredDimension(0, 0)
            return
        }
        val landscape = OrientationMath.isLandscape(orientationDegrees)
        val dm = resources.displayMetrics
        val maxChildW = (minOf(dm.widthPixels, dm.heightPixels) - (24f * dm.density).toInt()).coerceAtLeast(100)
        val clampedWSpec = MeasureSpec.makeMeasureSpec(maxChildW, MeasureSpec.AT_MOST)
        val childWSpec = if (landscape) clampedWSpec else MeasureSpec.makeMeasureSpec(
            minOf(MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: maxChildW, maxChildW),
            MeasureSpec.AT_MOST
        )
        val childHSpec = if (landscape) widthMeasureSpec else heightMeasureSpec
        measureChild(child, childWSpec, childHSpec)

        val outW = if (landscape) child.measuredHeight else child.measuredWidth
        val outH = if (landscape) child.measuredWidth else child.measuredHeight
        setMeasuredDimension(outW, outH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = getChildAt(0) ?: return
        val w = r - l
        val h = b - t
        val cw = child.measuredWidth
        val ch = child.measuredHeight
        val cl = (w - cw) / 2
        val ct = (h - ch) / 2
        child.layout(cl, ct, cl + cw, ct + ch)
        child.pivotX = cw * 0.5f
        child.pivotY = ch * 0.5f
        child.rotation = OrientationMath.pillViewRotationDegrees(orientationDegrees)
    }
}
