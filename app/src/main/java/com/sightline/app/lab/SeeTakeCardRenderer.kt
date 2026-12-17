package com.sightline.app.lab

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.sightline.app.domain.NormBox
import kotlin.math.max
import kotlin.math.min

/**
 * Generates a side-by-side "See vs. Take" shareable comparison card pairing the wide
 * pre-framing capture (with target crop box) next to the final finished shot.
 */
object SeeTakeCardRenderer {

    fun renderCard(
        beforeWide: Bitmap,
        afterShot: Bitmap,
        targetBox: NormBox? = null,
        seeLabel: String = "SEE",
        takeLabel: String = "TAKE",
        seeScore: Int? = null,
        takeScore: Int? = null
    ): Bitmap {
        val cardW = 1440
        val cardH = 1080
        val out = Bitmap.createBitmap(cardW, cardH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // Subtle matte dark backdrop
        canvas.drawColor(Color.parseColor("#0A0A0A"))
        val tintPaint = Paint().apply { alpha = 36 }
        canvas.drawBitmap(afterShot, null, RectF(0f, 0f, cardW.toFloat(), cardH.toFloat()), tintPaint)
        canvas.drawColor(Color.argb(185, 10, 10, 10))

        val pad = 48f
        val gap = 28f
        val topPad = 110f
        val botPad = 72f
        val panelW = (cardW - pad * 2f - gap) * 0.5f
        val panelH = cardH - topPad - botPad

        val leftPanel = RectF(pad, topPad, pad + panelW, topPad + panelH)
        val rightPanel = RectF(pad + panelW + gap, topPad, cardW - pad, topPad + panelH)

        val leftImgRect = fitCenterRect(beforeWide.width, beforeWide.height, leftPanel)
        val rightImgRect = fitCenterRect(afterShot.width, afterShot.height, rightPanel)

        canvas.drawBitmap(beforeWide, null, leftImgRect, null)
        canvas.drawBitmap(afterShot, null, rightImgRect, null)

        // Target box overlay on the wide "SEE" frame
        if (targetBox != null) {
            val bx0 = leftImgRect.left + targetBox.left * leftImgRect.width()
            val by0 = leftImgRect.top + targetBox.top * leftImgRect.height()
            val bx1 = leftImgRect.left + targetBox.right * leftImgRect.width()
            val by1 = leftImgRect.top + targetBox.bottom * leftImgRect.height()
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFD60A")
                style = Paint.Style.STROKE
                strokeWidth = 4f
            }
            canvas.drawRoundRect(RectF(bx0, by0, bx1, by1), 8f, 8f, boxPaint)
        }

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F5F4")
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
        }
        val seeTitle = if (seeScore != null) "$seeLabel · $seeScore" else seeLabel
        val takeTitle = if (takeScore != null) "$takeLabel · $takeScore" else takeLabel
        canvas.drawText(seeTitle, leftPanel.left, topPad - 24f, headerPaint)
        canvas.drawText(takeTitle, rightPanel.left, topPad - 24f, headerPaint)

        if (seeScore != null && takeScore != null && takeScore > seeScore) {
            val deltaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#34C759")
                textSize = 26f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("+${takeScore - seeScore}", rightPanel.right, topPad - 24f, deltaPaint)
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8E8E93")
            textSize = 22f
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("SIGHTLINE · OFFLINE FILM LAB", cardW * 0.5f, cardH - 28f, footerPaint)

        return out
    }

    private fun fitCenterRect(srcW: Int, srcH: Int, bounds: RectF): RectF {
        val sAsp = max(1, srcW).toFloat() / max(1, srcH).toFloat()
        val bAsp = bounds.width() / bounds.height()
        return if (sAsp > bAsp) {
            val h = bounds.width() / sAsp
            val top = bounds.centerY() - h * 0.5f
            RectF(bounds.left, top, bounds.right, top + h)
        } else {
            val w = bounds.height() * sAsp
            val left = bounds.centerX() - w * 0.5f
            RectF(left, bounds.top, left + w, bounds.bottom)
        }
    }
}
