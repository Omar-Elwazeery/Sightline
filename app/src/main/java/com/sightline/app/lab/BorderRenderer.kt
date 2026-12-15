package com.sightline.app.lab

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

data class BorderLayout(
    val canvasWidth: Int,
    val canvasHeight: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun toRectF(): RectF = RectF(left, top, right, bottom)
}

/**
 * Pure Android Canvas border & typography compositor supporting 10 gallery/film finishing styles.
 */
object BorderRenderer {

    fun computeLayout(
        imgW: Int,
        imgH: Int,
        style: BorderStyle,
        borderSize: Float = 1.0f,
        hasCaption: Boolean = false
    ): BorderLayout {
        val w = max(1, imgW)
        val h = max(1, imgH)
        val shortEdge = min(w, h).toFloat()
        val k = borderSize.coerceIn(0.4f, 1.8f)
        val captionExtra = if (hasCaption) (shortEdge * 0.065f).roundToInt().coerceAtLeast(24) else 0

        return when (style) {
            BorderStyle.NONE, BorderStyle.DATE_STAMP -> {
                if (!hasCaption) {
                    BorderLayout(
                        canvasWidth = w,
                        canvasHeight = h,
                        left = 0f,
                        top = 0f,
                        right = w.toFloat(),
                        bottom = h.toFloat()
                    )
                } else {
                    val side = (shortEdge * 0.04f * k).roundToInt().coerceAtLeast(12)
                    val bottom = side + captionExtra
                    BorderLayout(
                        canvasWidth = w + side * 2,
                        canvasHeight = h + side + bottom,
                        left = side.toFloat(),
                        top = side.toFloat(),
                        right = (side + w).toFloat(),
                        bottom = (side + h).toFloat()
                    )
                }
            }
            BorderStyle.PLAIN_WHITE, BorderStyle.PLAIN_BLACK, BorderStyle.PAPER -> {
                val pad = (shortEdge * 0.055f * k).roundToInt().coerceAtLeast(12)
                val bot = pad + captionExtra
                BorderLayout(
                    canvasWidth = w + pad * 2,
                    canvasHeight = h + pad + bot,
                    left = pad.toFloat(),
                    top = pad.toFloat(),
                    right = (pad + w).toFloat(),
                    bottom = (pad + h).toFloat()
                )
            }
            BorderStyle.GALLERY_MAT -> {
                val padSide = (shortEdge * 0.115f * k).roundToInt().coerceAtLeast(20)
                val padTop = (shortEdge * 0.115f * k).roundToInt().coerceAtLeast(20)
                val padBot = (shortEdge * 0.145f * k).roundToInt().coerceAtLeast(28) + captionExtra
                BorderLayout(
                    canvasWidth = w + padSide * 2,
                    canvasHeight = h + padTop + padBot,
                    left = padSide.toFloat(),
                    top = padTop.toFloat(),
                    right = (padSide + w).toFloat(),
                    bottom = (padTop + h).toFloat()
                )
            }
            BorderStyle.SPECS -> {
                val side = (shortEdge * 0.052f * k).roundToInt().coerceAtLeast(12)
                val bottom = (shortEdge * 0.155f * k).roundToInt().coerceAtLeast(48) + if (hasCaption) (captionExtra / 2) else 0
                BorderLayout(
                    canvasWidth = w + side * 2,
                    canvasHeight = h + side + bottom,
                    left = side.toFloat(),
                    top = side.toFloat(),
                    right = (side + w).toFloat(),
                    bottom = (side + h).toFloat()
                )
            }
            BorderStyle.INSTANT -> {
                val side = (shortEdge * 0.068f * k).roundToInt().coerceAtLeast(16)
                val bottom = (shortEdge * 0.23f * k).roundToInt().coerceAtLeast(56)
                BorderLayout(
                    canvasWidth = w + side * 2,
                    canvasHeight = h + side + bottom,
                    left = side.toFloat(),
                    top = side.toFloat(),
                    right = (side + w).toFloat(),
                    bottom = (side + h).toFloat()
                )
            }
            BorderStyle.FILM_STRIP -> {
                val side = (shortEdge * 0.092f * k).roundToInt().coerceAtLeast(18)
                val topBot = (shortEdge * 0.045f * k).roundToInt().coerceAtLeast(10)
                BorderLayout(
                    canvasWidth = w + side * 2,
                    canvasHeight = h + topBot * 2,
                    left = side.toFloat(),
                    top = topBot.toFloat(),
                    right = (side + w).toFloat(),
                    bottom = (topBot + h).toFloat()
                )
            }
            BorderStyle.NEGATIVE -> {
                val side = (shortEdge * 0.048f * k).roundToInt().coerceAtLeast(12)
                val topBot = (shortEdge * 0.105f * k).roundToInt().coerceAtLeast(22)
                BorderLayout(
                    canvasWidth = w + side * 2,
                    canvasHeight = h + topBot * 2,
                    left = side.toFloat(),
                    top = topBot.toFloat(),
                    right = (side + w).toFloat(),
                    bottom = (topBot + h).toFloat()
                )
            }
        }
    }

    fun render(
        photo: Bitmap,
        style: BorderStyle,
        exif: ExifSummary,
        seed: Int = 1337,
        borderSize: Float = 1.0f,
        captionText: String = "",
        captionFont: CaptionFont = CaptionFont.NONE
    ): Bitmap {
        val cleanCaption = captionText.trim()
        val hasCaption = cleanCaption.isNotEmpty()
        if (style == BorderStyle.NONE && !hasCaption) return photo
        val layout = computeLayout(photo.width, photo.height, style, borderSize, hasCaption)
        val out = Bitmap.createBitmap(layout.canvasWidth, layout.canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val shortEdge = min(photo.width, photo.height).toFloat()

        val imgRect = layout.toRectF()

        when (style) {
            BorderStyle.NONE -> {
                canvas.drawColor(Color.parseColor("#FAF8F2"))
                canvas.drawBitmap(photo, null, imgRect, null)
                drawEditorialCaption(canvas, layout, cleanCaption, captionFont, shortEdge, isDarkFrame = false)
            }
            BorderStyle.PLAIN_WHITE -> {
                canvas.drawColor(Color.parseColor("#FAF8F2"))
                canvas.drawBitmap(photo, null, imgRect, null)
                if (hasCaption) drawEditorialCaption(canvas, layout, cleanCaption, captionFont, shortEdge, isDarkFrame = false)
            }
            BorderStyle.PLAIN_BLACK -> {
                canvas.drawColor(Color.parseColor("#0A0A09"))
                canvas.drawBitmap(photo, null, imgRect, null)
                if (hasCaption) drawEditorialCaption(canvas, layout, cleanCaption, captionFont, shortEdge, isDarkFrame = true)
            }
            BorderStyle.PAPER -> {
                canvas.drawColor(Color.parseColor("#F2EDE2"))
                drawPaperFibers(canvas, layout, shortEdge, seed)
                canvas.drawBitmap(photo, null, imgRect, null)
                drawPaperDeckleAndDust(canvas, layout, shortEdge, seed)
                if (hasCaption) drawEditorialCaption(canvas, layout, cleanCaption, captionFont, shortEdge, isDarkFrame = false)
            }
            BorderStyle.GALLERY_MAT -> {
                canvas.drawColor(Color.parseColor("#F5F2EA"))
                drawMuseumMatBevel(canvas, layout, shortEdge)
                canvas.drawBitmap(photo, null, imgRect, null)
                if (hasCaption) drawEditorialCaption(canvas, layout, cleanCaption, captionFont, shortEdge, isDarkFrame = false)
            }
            BorderStyle.SPECS -> {
                canvas.drawColor(Color.parseColor("#FAF8F2"))
                canvas.drawBitmap(photo, null, imgRect, null)
                drawSpecsFooter(canvas, layout, exif, shortEdge, cleanCaption, captionFont)
            }
            BorderStyle.INSTANT -> {
                canvas.drawColor(Color.parseColor("#F4F0E6"))
                canvas.drawBitmap(photo, null, imgRect, null)
                val innerBevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    setStyle(Paint.Style.STROKE)
                    color = Color.argb(26, 20, 18, 15)
                    strokeWidth = max(1f, shortEdge * 0.0018f)
                }
                canvas.drawRect(imgRect, innerBevel)
                val footerText = if (hasCaption) cleanCaption else exif.formatRetroDate()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#2A2824")
                    textSize = shortEdge * 0.032f
                    typeface = resolveCaptionTypeface(
                        if (captionFont == CaptionFont.NONE) CaptionFont.EDITORIAL_ITALIC else captionFont
                    )
                    textAlign = Paint.Align.CENTER
                }
                val footerY = layout.bottom + (layout.canvasHeight - layout.bottom) * 0.56f
                canvas.drawText(footerText, layout.canvasWidth * 0.5f, footerY, paint)
            }
            BorderStyle.FILM_STRIP -> {
                canvas.drawColor(Color.parseColor("#11100E"))
                canvas.drawBitmap(photo, null, imgRect, null)
                drawVerticalSprockets(canvas, layout, shortEdge, seed)
            }
            BorderStyle.NEGATIVE -> {
                canvas.drawColor(Color.parseColor("#141210"))
                canvas.drawBitmap(photo, null, imgRect, null)
                drawHorizontalNegativeSprockets(canvas, layout, shortEdge, seed)
            }
            BorderStyle.DATE_STAMP -> {
                if (hasCaption) {
                    canvas.drawColor(Color.parseColor("#FAF8F2"))
                }
                canvas.drawBitmap(photo, null, imgRect, null)
                drawSevenSegmentDate(canvas, layout, exif, shortEdge)
                if (hasCaption) drawEditorialCaption(canvas, layout, cleanCaption, captionFont, shortEdge, isDarkFrame = false)
            }
        }
        return out
    }

    private fun resolveCaptionTypeface(font: CaptionFont): Typeface = when (font) {
        CaptionFont.NONE, CaptionFont.SERIF_CLASSIC -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        CaptionFont.EDITORIAL_ITALIC -> Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        CaptionFont.TYPEWRITER_MONO -> Typeface.MONOSPACE
        CaptionFont.MINIMAL_SANS -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        CaptionFont.HANDWRITTEN_SCRIPT -> Typeface.create("cursive", Typeface.ITALIC)
    }

    private fun drawEditorialCaption(
        canvas: Canvas,
        layout: BorderLayout,
        caption: String,
        font: CaptionFont,
        shortEdge: Float,
        isDarkFrame: Boolean
    ) {
        val footerTop = layout.bottom
        val footerH = (layout.canvasHeight - footerTop).coerceAtLeast(16f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkFrame) Color.parseColor("#EAE6DC") else Color.parseColor("#24221F")
            textSize = (shortEdge * 0.029f).coerceAtMost(footerH * 0.52f)
            typeface = resolveCaptionTypeface(font)
            textAlign = Paint.Align.CENTER
            letterSpacing = if (font == CaptionFont.MINIMAL_SANS || font == CaptionFont.TYPEWRITER_MONO) 0.08f else 0.02f
        }
        val textY = footerTop + footerH * 0.58f
        canvas.drawText(caption, layout.canvasWidth * 0.5f, textY, paint)
    }

    private fun drawPaperFibers(canvas: Canvas, layout: BorderLayout, shortEdge: Float, seed: Int) {
        val rng = Random(seed + 19)
        val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(14, 100, 88, 70)
            strokeWidth = max(0.8f, shortEdge * 0.001f)
            strokeCap = Paint.Cap.ROUND
        }
        repeat(160) {
            val x = rng.nextFloat() * layout.canvasWidth
            val y = rng.nextFloat() * layout.canvasHeight
            val len = shortEdge * (0.006f + rng.nextFloat() * 0.015f)
            val ang = rng.nextFloat() * 6.28f
            canvas.drawLine(
                x,
                y,
                x + kotlin.math.cos(ang) * len,
                y + kotlin.math.sin(ang) * len,
                fiberPaint
            )
        }
    }

    private fun drawMuseumMatBevel(canvas: Canvas, layout: BorderLayout, shortEdge: Float) {
        val r = layout.toRectF()
        val bevelPad = max(4f, shortEdge * 0.007f)
        val bevelRect = RectF(r.left - bevelPad, r.top - bevelPad, r.right + bevelPad, r.bottom + bevelPad)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(38, 25, 22, 18)
            strokeWidth = max(1.5f, shortEdge * 0.0028f)
        }
        canvas.drawRect(bevelRect, shadowPaint)
        val innerEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(46, 15, 13, 10)
            strokeWidth = max(1f, shortEdge * 0.0018f)
        }
        canvas.drawRect(r, innerEdge)
    }

    private fun drawPaperDeckleAndDust(canvas: Canvas, layout: BorderLayout, shortEdge: Float, seed: Int) {
        val rng = Random(seed)
        val r = layout.toRectF()
        val decklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(44, 60, 52, 42)
            strokeWidth = max(1.5f, shortEdge * 0.002f)
        }
        val path = Path()
        val jitter = max(1.2f, shortEdge * 0.002f)
        val steps = 40
        path.moveTo(r.left, r.top)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            path.lineTo(r.left + r.width() * t, r.top + (rng.nextFloat() - 0.5f) * jitter)
        }
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            path.lineTo(r.right + (rng.nextFloat() - 0.5f) * jitter, r.top + r.height() * t)
        }
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            path.lineTo(r.right - r.width() * t, r.bottom + (rng.nextFloat() - 0.5f) * jitter)
        }
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            path.lineTo(r.left + (rng.nextFloat() - 0.5f) * jitter, r.bottom - r.height() * t)
        }
        path.close()
        canvas.drawPath(path, decklePaint)

        val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 90, 82, 70)
        }
        repeat(60) {
            val dx = rng.nextFloat() * layout.canvasWidth
            val dy = rng.nextFloat() * layout.canvasHeight
            val rad = max(0.8f, shortEdge * (0.0008f + rng.nextFloat() * 0.0014f))
            canvas.drawCircle(dx, dy, rad, dustPaint)
        }
    }

    private fun drawSpecsFooter(
        canvas: Canvas,
        layout: BorderLayout,
        exif: ExifSummary,
        shortEdge: Float,
        caption: String = "",
        captionFont: CaptionFont = CaptionFont.NONE
    ) {
        val footerTop = layout.bottom
        val footerH = layout.canvasHeight - footerTop
        val titleText = if (caption.isNotBlank()) caption else exif.formatCameraLine().uppercase()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#181715")
            textSize = shortEdge * 0.030f
            typeface = if (caption.isNotBlank() && captionFont != CaptionFont.NONE) {
                resolveCaptionTypeface(captionFont)
            } else {
                Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
        }
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D6D1C6")
            strokeWidth = max(1f, shortEdge * 0.0014f)
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D93829")
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6B675E")
            textSize = shortEdge * 0.021f
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.05f
        }
        val cx = layout.canvasWidth * 0.5f
        canvas.drawText(titleText, cx, footerTop + footerH * 0.40f, titlePaint)
        val ruleY = footerTop + footerH * 0.53f
        val halfSpan = shortEdge * 0.14f
        canvas.drawLine(cx - halfSpan, ruleY, cx - halfSpan * 0.14f, ruleY, rulePaint)
        canvas.drawLine(cx + halfSpan * 0.14f, ruleY, cx + halfSpan, ruleY, rulePaint)
        canvas.drawCircle(cx, ruleY, max(2.2f, shortEdge * 0.0038f), dotPaint)
        canvas.drawText(exif.formatSpecsLine(), cx, footerTop + footerH * 0.76f, subPaint)
    }

    private fun drawVerticalSprockets(canvas: Canvas, layout: BorderLayout, shortEdge: Float, seed: Int) {
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EAE6DC")
            style = Paint.Style.FILL
        }
        val sideW = layout.left
        val holeW = sideW * 0.42f
        val holeH = holeW * 1.45f
        val pitch = holeH * 1.85f
        val leftX = (sideW - holeW) * 0.5f
        val rightX = layout.right + leftX
        val rect = RectF()
        var y = pitch * 0.4f
        while (y + holeH < layout.canvasHeight - pitch * 0.2f) {
            rect.set(leftX, y, leftX + holeW, y + holeH)
            canvas.drawRoundRect(rect, holeW * 0.18f, holeW * 0.18f, holePaint)
            rect.set(rightX, y, rightX + holeW, y + holeH)
            canvas.drawRoundRect(rect, holeW * 0.18f, holeW * 0.18f, holePaint)
            y += pitch
        }

        val frameLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E8A838")
            textSize = max(10f, shortEdge * 0.018f)
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
        val num = (seed % 36) + 1
        canvas.drawText("${num}A", leftX + holeW * 0.5f, layout.canvasHeight * 0.5f, frameLabel)
    }

    private fun drawHorizontalNegativeSprockets(canvas: Canvas, layout: BorderLayout, shortEdge: Float, seed: Int) {
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#ECE8DE")
            style = Paint.Style.FILL
        }
        val stripH = layout.top
        val holeH = stripH * 0.42f
        val holeW = holeH * 0.72f
        val pitch = holeW * 2.15f
        val topY = stripH * 0.18f
        val botY = layout.bottom + stripH * 0.40f
        val rect = RectF()
        var x = layout.left + pitch * 0.2f
        while (x + holeW < layout.right - pitch * 0.2f) {
            rect.set(x, topY, x + holeW, topY + holeH)
            canvas.drawRoundRect(rect, holeW * 0.18f, holeW * 0.18f, holePaint)
            rect.set(x, botY, x + holeW, botY + holeH)
            canvas.drawRoundRect(rect, holeW * 0.18f, holeW * 0.18f, holePaint)
            x += pitch
        }

        val rebatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E8A838")
            textSize = max(10f, shortEdge * 0.020f)
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.10f
        }
        val frameNo = (seed % 36) + 1
        rebatePaint.textAlign = Paint.Align.LEFT
        canvas.drawText("SIGHTLINE 400", layout.left, layout.bottom + stripH * 0.27f, rebatePaint)
        rebatePaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("-> ${frameNo}A", layout.right, layout.bottom + stripH * 0.27f, rebatePaint)
    }

    /**
     * Authentic analog quartz-back 7-segment LED date stamp with phosphor glow.
     */
    private fun drawSevenSegmentDate(canvas: Canvas, layout: BorderLayout, exif: ExifSummary, shortEdge: Float) {
        val text = exif.formatRetroDate()
        val digitH = max(16f, shortEdge * 0.036f)
        val digitW = digitH * 0.56f
        val gap = digitW * 0.28f
        val thick = max(1.8f, digitH * 0.135f)

        val totalW = text.sumOf { ch ->
            when {
                ch == '\'' || ch == ' ' -> (digitW * 0.42f).toDouble()
                else -> (digitW + gap).toDouble()
            }
        }.toFloat()

        var cursorX = layout.right - shortEdge * 0.045f - totalW
        val topY = layout.bottom - shortEdge * 0.045f - digitH

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(120, 255, 92, 16)
            strokeWidth = thick * 2.4f
            strokeCap = Paint.Cap.ROUND
        }
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#FF7A1A")
            strokeWidth = thick
            strokeCap = Paint.Cap.ROUND
        }

        fun drawPass(paint: Paint) {
            var x = cursorX
            for (ch in text) {
                when (ch) {
                    ' ' -> x += digitW * 0.45f
                    '\'' -> {
                        canvas.drawLine(x + digitW * 0.16f, topY, x + digitW * 0.08f, topY + digitH * 0.24f, paint)
                        x += digitW * 0.40f
                    }
                    in '0'..'9' -> {
                        val mask = SEVEN_SEG_MASKS[ch - '0']
                        val l = x
                        val r = x + digitW
                        val t = topY
                        val m = topY + digitH * 0.5f
                        val b = topY + digitH
                        if ((mask and 0b0000001) != 0) canvas.drawLine(l, t, r, t, paint) // a
                        if ((mask and 0b0000010) != 0) canvas.drawLine(r, t, r, m, paint) // b
                        if ((mask and 0b0000100) != 0) canvas.drawLine(r, m, r, b, paint) // c
                        if ((mask and 0b0001000) != 0) canvas.drawLine(l, b, r, b, paint) // d
                        if ((mask and 0b0010000) != 0) canvas.drawLine(l, m, l, b, paint) // e
                        if ((mask and 0b0100000) != 0) canvas.drawLine(l, t, l, m, paint) // f
                        if ((mask and 0b1000000) != 0) canvas.drawLine(l, m, r, m, paint) // g
                        x += digitW + gap
                    }
                    else -> x += digitW * 0.5f
                }
            }
        }

        drawPass(glowPaint)
        drawPass(corePaint)
    }

    private val SEVEN_SEG_MASKS = intArrayOf(
        0b0111111, // 0
        0b0000110, // 1
        0b1011011, // 2
        0b1001111, // 3
        0b1100110, // 4
        0b1101101, // 5
        0b1111101, // 6
        0b0000111, // 7
        0b1111111, // 8
        0b1101111  // 9
    )
}
