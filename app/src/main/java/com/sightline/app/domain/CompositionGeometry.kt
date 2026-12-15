package com.sightline.app.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class NormPoint(val x: Float, val y: Float)

data class NormLine(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val isSecondary: Boolean = false
)

/**
 * Elliptical arc in normalized [0..1] viewfinder space.
 * Angles follow Android Canvas convention: 0 deg = +X (right), 90 deg = +Y (down), positive sweep = CW.
 */
data class NormArc(
    val cx: Float,
    val cy: Float,
    val radiusX: Float,
    val radiusY: Float,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float
) {
    fun pointAt(fraction: Float): NormPoint {
        val rad = ((startAngleDeg + sweepAngleDeg * fraction) * PI / 180.0)
        return NormPoint(
            x = (cx + radiusX * cos(rad)).toFloat(),
            y = (cy + radiusY * sin(rad)).toFloat()
        )
    }
}

data class NormCircle(
    val cx: Float,
    val cy: Float,
    val radiusNorm: Float,
    val isSecondary: Boolean = true
)

data class GuidePrimitives(
    val lines: List<NormLine> = emptyList(),
    val arcs: List<NormArc> = emptyList(),
    val powerPoints: List<NormPoint> = emptyList(),
    val circles: List<NormCircle> = emptyList()
)

/**
 * Pure-Kotlin geometry engine generating normalized [0..1] x [0..1] composition primitives
 * and exclusion masks for the offline vision pipeline.
 */
object CompositionGeometry {

    const val INV_PHI = 0.61803398875f
    const val INV_PHI_SQ = 0.38196601125f

    fun generate(
        rule: CompositionRule,
        transform: GuideTransform = GuideTransform(),
        aspectRatio: Float = 0.75f,
        vanishingX: Float = 0.5f,
        vanishingY: Float = 0.382f
    ): GuidePrimitives {
        val safeAspect = aspectRatio.coerceIn(0.25f, 4.0f)
        val raw = when (rule) {
            CompositionRule.RULE_OF_THIRDS -> generateThirds()
            CompositionRule.GOLDEN_RATIO -> generateGoldenRatio()
            CompositionRule.GOLDEN_SPIRAL -> generateGoldenSpiral()
            CompositionRule.CENTER_SYMMETRY -> generateCenterSymmetry()
            CompositionRule.DIAGONALS_TRIANGLES -> generateDynamicTriangles(safeAspect)
            CompositionRule.LEADING_LINES -> generateLeadingLines(
                vx = vanishingX.coerceIn(0.15f, 0.85f),
                vy = vanishingY.coerceIn(0.15f, 0.75f)
            )
            CompositionRule.FRAME_IN_FRAME -> generateFrameInFrame()
        }
        return if (rule.supportsTransform) {
            applyTransform(raw, transform)
        } else {
            raw
        }
    }

    private fun generateThirds(): GuidePrimitives {
        val a = 1f / 3f
        val b = 2f / 3f
        val lines = listOf(
            NormLine(a, 0f, a, 1f),
            NormLine(b, 0f, b, 1f),
            NormLine(0f, a, 1f, a),
            NormLine(0f, b, 1f, b)
        )
        val powerPoints = listOf(
            NormPoint(a, a),
            NormPoint(b, a),
            NormPoint(a, b),
            NormPoint(b, b)
        )
        return GuidePrimitives(lines = lines, powerPoints = powerPoints)
    }

    private fun generateGoldenRatio(): GuidePrimitives {
        val a = INV_PHI_SQ
        val b = INV_PHI
        val lines = listOf(
            NormLine(a, 0f, a, 1f),
            NormLine(b, 0f, b, 1f),
            NormLine(0f, a, 1f, a),
            NormLine(0f, b, 1f, b)
        )
        val powerPoints = listOf(
            NormPoint(a, a),
            NormPoint(b, a),
            NormPoint(a, b),
            NormPoint(b, b)
        )
        return GuidePrimitives(lines = lines, powerPoints = powerPoints)
    }

    private fun generateGoldenSpiral(): GuidePrimitives {
        var x0 = 0f
        var y0 = 0f
        var x1 = 1f
        var y1 = 1f

        val lines = mutableListOf<NormLine>()
        val arcs = mutableListOf<NormArc>()

        for (step in 0 until 7) {
            val w = x1 - x0
            val h = y1 - y0
            when (step % 4) {
                0 -> {
                    val sw = w * INV_PHI
                    val splitX = x0 + sw
                    lines.add(NormLine(splitX, y0, splitX, y1, isSecondary = true))
                    arcs.add(
                        NormArc(
                            cx = splitX,
                            cy = y1,
                            radiusX = sw,
                            radiusY = h,
                            startAngleDeg = 180f,
                            sweepAngleDeg = 90f
                        )
                    )
                    x0 = splitX
                }
                1 -> {
                    val sh = h * INV_PHI
                    val splitY = y0 + sh
                    lines.add(NormLine(x0, splitY, x1, splitY, isSecondary = true))
                    arcs.add(
                        NormArc(
                            cx = x0,
                            cy = splitY,
                            radiusX = w,
                            radiusY = sh,
                            startAngleDeg = 270f,
                            sweepAngleDeg = 90f
                        )
                    )
                    y0 = splitY
                }
                2 -> {
                    val sw = w * INV_PHI
                    val splitX = x1 - sw
                    lines.add(NormLine(splitX, y0, splitX, y1, isSecondary = true))
                    arcs.add(
                        NormArc(
                            cx = splitX,
                            cy = y0,
                            radiusX = sw,
                            radiusY = h,
                            startAngleDeg = 0f,
                            sweepAngleDeg = 90f
                        )
                    )
                    x1 = splitX
                }
                3 -> {
                    val sh = h * INV_PHI
                    val splitY = y1 - sh
                    lines.add(NormLine(x0, splitY, x1, splitY, isSecondary = true))
                    arcs.add(
                        NormArc(
                            cx = x1,
                            cy = splitY,
                            radiusX = w,
                            radiusY = sh,
                            startAngleDeg = 90f,
                            sweepAngleDeg = 90f
                        )
                    )
                    y1 = splitY
                }
            }
        }

        val eye = NormPoint((x0 + x1) * 0.5f, (y0 + y1) * 0.5f)
        return GuidePrimitives(
            lines = lines,
            arcs = arcs,
            powerPoints = listOf(eye)
        )
    }

    private fun generateCenterSymmetry(): GuidePrimitives {
        val lines = listOf(
            NormLine(0.5f, 0f, 0.5f, 1f),
            NormLine(0f, 0.5f, 1f, 0.5f),
            NormLine(0.25f, 0.08f, 0.25f, 0.92f, isSecondary = true),
            NormLine(0.75f, 0.08f, 0.75f, 0.92f, isSecondary = true)
        )
        val circles = listOf(
            NormCircle(0.5f, 0.5f, 0.16f, isSecondary = true)
        )
        return GuidePrimitives(
            lines = lines,
            powerPoints = listOf(NormPoint(0.5f, 0.5f)),
            circles = circles
        )
    }

    /**
     * Computes exact orthogonal projection of opposite corners (1,0) and (0,1) onto the
     * main diagonal (0,0)->(1,1) in aspect-corrected metric space so perpendicular angles
     * are visually 90 degrees regardless of viewfinder aspect ratio.
     */
    private fun generateDynamicTriangles(aspectRatio: Float): GuidePrimitives {
        val a2 = aspectRatio * aspectRatio
        val denom = a2 + 1f

        // Orthogonal projection of P1=(1,0) onto vector D=(1,1) in metric (a*x, y)
        // Dot: (a*1)*(a*1) + 0*1 = a^2; |D|^2 = a^2 + 1
        val t1 = a2 / denom
        // Orthogonal projection of P2=(0,1) onto vector D=(1,1)
        val t2 = 1f / denom

        val lines = listOf(
            NormLine(0f, 0f, 1f, 1f),
            NormLine(1f, 0f, t1, t1),
            NormLine(0f, 1f, t2, t2),
            NormLine(1f, 0f, 0f, 1f, isSecondary = true)
        )
        val powerPoints = listOf(
            NormPoint(t1, t1),
            NormPoint(t2, t2)
        )
        return GuidePrimitives(lines = lines, powerPoints = powerPoints)
    }

    private fun generateLeadingLines(vx: Float, vy: Float): GuidePrimitives {
        val lines = listOf(
            // Horizon line through vanishing point
            NormLine(0f, vy, 1f, vy, isSecondary = true),
            // Primary converging rays from edges toward (vx, vy)
            NormLine(0f, 1f, vx, vy),
            NormLine(1f, 1f, vx, vy),
            NormLine(0.28f, 1f, vx, vy, isSecondary = true),
            NormLine(0.72f, 1f, vx, vy, isSecondary = true),
            NormLine(0f, 0.72f, vx, vy, isSecondary = true),
            NormLine(1f, 0.72f, vx, vy, isSecondary = true),
            NormLine(0f, 0f, vx, vy, isSecondary = true),
            NormLine(1f, 0f, vx, vy, isSecondary = true)
        )
        return GuidePrimitives(
            lines = lines,
            powerPoints = listOf(NormPoint(vx, vy))
        )
    }

    private fun generateFrameInFrame(): GuidePrimitives {
        val m = 0.12f
        val r = 1f - m
        val lines = listOf(
            NormLine(m, m, r, m),
            NormLine(r, m, r, r),
            NormLine(r, r, m, r),
            NormLine(m, r, m, m),
            // Subtle eye-line / headroom bar and center tick
            NormLine(m, 1f / 3f, r, 1f / 3f, isSecondary = true),
            NormLine(0.5f, m, 0.5f, m + 0.05f, isSecondary = true),
            NormLine(0.5f, r - 0.05f, 0.5f, r, isSecondary = true)
        )
        return GuidePrimitives(
            lines = lines,
            powerPoints = listOf(
                NormPoint(0.5f, 1f / 3f),
                NormPoint(0.5f, 0.5f)
            )
        )
    }

    fun applyTransform(primitives: GuidePrimitives, transform: GuideTransform): GuidePrimitives {
        val t = transform.normalized()
        if (t.rotationQuarterTurns == 0 && !t.flipHorizontal && !t.flipVertical) {
            return primitives
        }

        fun transformPoint(p: NormPoint): NormPoint {
            var x = p.x
            var y = p.y
            repeat(t.rotationQuarterTurns) {
                val nx = 1f - y
                val ny = x
                x = nx
                y = ny
            }
            if (t.flipHorizontal) x = 1f - x
            if (t.flipVertical) y = 1f - y
            return NormPoint(x, y)
        }

        fun transformArc(arc: NormArc): NormArc {
            var cx = arc.cx
            var cy = arc.cy
            var rx = arc.radiusX
            var ry = arc.radiusY
            var start = arc.startAngleDeg
            var sweep = arc.sweepAngleDeg

            repeat(t.rotationQuarterTurns) {
                val ncx = 1f - cy
                val ncy = cx
                cx = ncx
                cy = ncy
                val tmp = rx
                rx = ry
                ry = tmp
                start += 90f
            }
            if (t.flipHorizontal) {
                cx = 1f - cx
                start = 180f - start
                sweep = -sweep
            }
            if (t.flipVertical) {
                cy = 1f - cy
                start = -start
                sweep = -sweep
            }
            return NormArc(cx, cy, rx, ry, normalizeDeg(start), sweep)
        }

        return GuidePrimitives(
            lines = primitives.lines.map { l ->
                val p1 = transformPoint(NormPoint(l.x1, l.y1))
                val p2 = transformPoint(NormPoint(l.x2, l.y2))
                NormLine(p1.x, p1.y, p2.x, p2.y, l.isSecondary)
            },
            arcs = primitives.arcs.map(::transformArc),
            powerPoints = primitives.powerPoints.map(::transformPoint),
            circles = primitives.circles.map { c ->
                val center = transformPoint(NormPoint(c.cx, c.cy))
                c.copy(cx = center.x, cy = center.y)
            }
        )
    }

    private fun normalizeDeg(deg: Float): Float {
        val mod = deg % 360f
        return if (mod < 0f) mod + 360f else mod
    }

    /**
     * Builds a boolean exclusion mask over a [width] x [height] viewer-upright buffer marking
     * pixels near any active guide line, arc, or circle so the offline vision pipeline ignores
     * Sightline's own drawn composition guides.
     */
    fun buildOverlayExclusionMask(
        primitives: GuidePrimitives,
        width: Int,
        height: Int,
        marginPx: Int = 2
    ): BooleanArray {
        val mask = BooleanArray(width * height)
        if (width <= 0 || height <= 0) return mask

        val minDim = min(width, height).toFloat()

        fun rasterizeNormSegment(x1: Float, y1: Float, x2: Float, y2: Float) {
            rasterizePixelSegment(
                mask = mask,
                width = width,
                height = height,
                sx1 = x1 * (width - 1),
                sy1 = y1 * (height - 1),
                sx2 = x2 * (width - 1),
                sy2 = y2 * (height - 1),
                marginPx = marginPx
            )
        }

        for (line in primitives.lines) {
            rasterizeNormSegment(line.x1, line.y1, line.x2, line.y2)
        }
        for (arc in primitives.arcs) {
            val samples = 24
            var prev = arc.pointAt(0f)
            for (i in 1..samples) {
                val next = arc.pointAt(i.toFloat() / samples)
                rasterizeNormSegment(prev.x, prev.y, next.x, next.y)
                prev = next
            }
        }
        for (circle in primitives.circles) {
            val samples = 32
            val cxPx = circle.cx * (width - 1)
            val cyPx = circle.cy * (height - 1)
            val radPx = circle.radiusNorm * minDim
            for (i in 0 until samples) {
                val a0 = (2.0 * PI * i) / samples
                val a1 = (2.0 * PI * (i + 1)) / samples
                rasterizePixelSegment(
                    mask = mask,
                    width = width,
                    height = height,
                    sx1 = cxPx + radPx * cos(a0).toFloat(),
                    sy1 = cyPx + radPx * sin(a0).toFloat(),
                    sx2 = cxPx + radPx * cos(a1).toFloat(),
                    sy2 = cyPx + radPx * sin(a1).toFloat(),
                    marginPx = marginPx
                )
            }
        }
        return mask
    }

    /**
     * Masks dynamic HUD strokes (horizon level bar, target ring, guiding vector, tracked corner
     * brackets, horizon ticks, and center aim reticle) in viewer-upright coordinates on top of an
     * optional cached guide mask without mutating [baseMask].
     */
    fun applyHudExclusionMask(
        baseMask: BooleanArray?,
        width: Int,
        height: Int,
        showHorizonLevel: Boolean,
        horizonTiltDegrees: Float,
        coaching: CoachingInstruction?,
        aiSuggestEnabled: Boolean,
        capturePxPerDp: Float? = null,
        marginPx: Int = 3
    ): BooleanArray {
        val total = max(0, width * height)
        val mask = if (baseMask != null && baseMask.size >= total) {
            baseMask.copyOf(total)
        } else {
            BooleanArray(total)
        }
        if (width <= 0 || height <= 0) return mask

        val cx = (width - 1) * 0.5f
        val cy = (height - 1) * 0.5f
        val minDim = min(width, height).toFloat()
        val pxPerDp = if (capturePxPerDp != null && capturePxPerDp > 0f) {
            capturePxPerDp
        } else {
            minDim / 360f
        }
        val effMargin = max(marginPx, (2f * pxPerDp).roundToInt())

        if (showHorizonLevel) {
            val anchorInner = 16f * pxPerDp
            val anchorOuter = 24f * pxPerDp
            rasterizePixelSegment(mask, width, height, cx - anchorOuter, cy, cx - anchorInner, cy, effMargin)
            rasterizePixelSegment(mask, width, height, cx + anchorInner, cy, cx + anchorOuter, cy, effMargin)

            val tiltRad = Math.toRadians(horizonTiltDegrees.toDouble())
            val halfLen = 12f * pxPerDp
            val dx = (halfLen * cos(tiltRad)).toFloat()
            val dy = (halfLen * sin(tiltRad)).toFloat()
            rasterizePixelSegment(mask, width, height, cx - dx, cy - dy, cx + dx, cy + dy, effMargin)
        }

        if (!aiSuggestEnabled || coaching == null) return mask

        // Tracked box outward-padded corner brackets (interior kept unmasked)
        val box = coaching.trackedBox
        var hasBox = false
        var bx0 = 0f
        var by0 = 0f
        var bx1 = 0f
        var by1 = 0f
        if (box != null) {
            hasBox = true
            val pad = 6f * pxPerDp
            bx0 = (box.left * (width - 1) - pad).coerceIn(0f, (width - 1).toFloat())
            by0 = (box.top * (height - 1) - pad).coerceIn(0f, (height - 1).toFloat())
            bx1 = (box.right * (width - 1) + pad).coerceIn(0f, (width - 1).toFloat())
            by1 = (box.bottom * (height - 1) + pad).coerceIn(0f, (height - 1).toFloat())
            val arm = minOf(14f * pxPerDp, (bx1 - bx0) * 0.25f, (by1 - by0) * 0.25f)
                .coerceAtLeast(6f * pxPerDp)

            rasterizePixelSegment(mask, width, height, bx0, by0 + arm, bx0, by0, effMargin)
            rasterizePixelSegment(mask, width, height, bx0, by0, bx0 + arm, by0, effMargin)
            rasterizePixelSegment(mask, width, height, bx1 - arm, by0, bx1, by0, effMargin)
            rasterizePixelSegment(mask, width, height, bx1, by0, bx1, by0 + arm, effMargin)
            rasterizePixelSegment(mask, width, height, bx0, by1 - arm, bx0, by1, effMargin)
            rasterizePixelSegment(mask, width, height, bx0, by1, bx0 + arm, by1, effMargin)
            rasterizePixelSegment(mask, width, height, bx1 - arm, by1, bx1, by1, effMargin)
            rasterizePixelSegment(mask, width, height, bx1, by1 - arm, bx1, by1, effMargin)
        }

        val subject = coaching.subjectPoint
        if (subject != null && (coaching.isSubjectPinned || coaching.modeTag == "Hunt" || coaching.modeTag == "Box")) {
            val zoom = (coaching.suggestedZoomRatio ?: 1.8f).coerceIn(1.15f, 3.5f)
            val span = (1f / zoom).coerceIn(0.28f, 0.78f)
            val fw = (width - 1).toFloat()
            val fh = (height - 1).toFloat()
            val boxW = fw * span
            val boxH = fh * span
            val minL = 8f * pxPerDp
            val maxL = (fw - minL - boxW).coerceAtLeast(minL)
            val minT = 8f * pxPerDp
            val maxT = (fh - minT - boxH).coerceAtLeast(minT)
            val x0 = (subject.x * fw - boxW * 0.5f).coerceIn(minL, maxL)
            val y0 = (subject.y * fh - boxH * 0.5f).coerceIn(minT, maxT)
            val x1 = x0 + boxW
            val y1 = y0 + boxH
            rasterizePixelSegment(mask, width, height, x0, y0, x1, y0, effMargin)
            rasterizePixelSegment(mask, width, height, x1, y0, x1, y1, effMargin)
            rasterizePixelSegment(mask, width, height, x1, y1, x0, y1, effMargin)
            rasterizePixelSegment(mask, width, height, x0, y1, x0, y0, effMargin)
        }

        val target = coaching.targetPoint
        if (target != null) {
            val tx = target.x * (width - 1)
            val ty = target.y * (height - 1)
            val ringRad = 18f * pxPerDp
            rasterizePixelCircle(mask, width, height, tx, ty, ringRad, effMargin)
            if (coaching.status == CoachStatus.LOCKED) {
                rasterizePixelDisc(mask, width, height, tx, ty, 24f * pxPerDp + effMargin)
            }

            val subject = coaching.subjectPoint
            if (subject != null) {
                val sx = subject.x * (width - 1)
                val sy = subject.y * (height - 1)
                if (coaching.status != CoachStatus.LOCKED) {
                    val startX = if (hasBox) tx.coerceIn(bx0, bx1) else sx
                    val startY = if (hasBox) ty.coerceIn(by0, by1) else sy
                    val vecDx = tx - startX
                    val vecDy = ty - startY
                    val dist = hypot(vecDx.toDouble(), vecDy.toDouble()).toFloat()
                    if (dist > ringRad + 4f * pxPerDp) {
                        val scale = (dist - ringRad) / dist
                        rasterizePixelSegment(
                            mask,
                            width,
                            height,
                            startX,
                            startY,
                            startX + vecDx * scale,
                            startY + vecDy * scale,
                            effMargin
                        )
                    }
                }
                if (!hasBox) {
                    rasterizePixelDisc(mask, width, height, sx, sy, 6.8f * pxPerDp + effMargin)
                }
            }
        } else if (coaching.status == CoachStatus.SEARCHING) {
            val gap = 14f * pxPerDp
            val outer = 20f * pxPerDp
            rasterizePixelSegment(mask, width, height, cx - outer, cy, cx - gap, cy, effMargin)
            rasterizePixelSegment(mask, width, height, cx + gap, cy, cx + outer, cy, effMargin)
            rasterizePixelSegment(mask, width, height, cx, cy - outer, cx, cy - gap, effMargin)
            rasterizePixelSegment(mask, width, height, cx, cy + gap, cx, cy + outer, effMargin)
        }

        val horizonTargetY = coaching.horizonTargetY
        if (horizonTargetY != null) {
            val hy = horizonTargetY * (height - 1)
            rasterizePixelSegment(
                mask,
                width,
                height,
                0.02f * (width - 1),
                hy,
                0.07f * (width - 1),
                hy,
                effMargin
            )
            rasterizePixelSegment(
                mask,
                width,
                height,
                0.93f * (width - 1),
                hy,
                0.98f * (width - 1),
                hy,
                effMargin
            )
        }

        return mask
    }

    private fun rasterizePixelDisc(
        mask: BooleanArray,
        width: Int,
        height: Int,
        cxPx: Float,
        cyPx: Float,
        radPx: Float
    ) {
        if (radPx <= 0f) return
        val rSq = radPx * radPx
        val minY = max(0, kotlin.math.floor((cyPx - radPx).toDouble()).toInt())
        val maxY = min(height - 1, kotlin.math.ceil((cyPx + radPx).toDouble()).toInt())
        val minX = max(0, kotlin.math.floor((cxPx - radPx).toDouble()).toInt())
        val maxX = min(width - 1, kotlin.math.ceil((cxPx + radPx).toDouble()).toInt())
        for (y in minY..maxY) {
            val dy = y - cyPx
            val dySq = dy * dy
            val rowOffset = y * width
            for (x in minX..maxX) {
                val dx = x - cxPx
                if (dx * dx + dySq <= rSq) {
                    mask[rowOffset + x] = true
                }
            }
        }
    }

    private fun rasterizePixelCircle(
        mask: BooleanArray,
        width: Int,
        height: Int,
        cxPx: Float,
        cyPx: Float,
        radPx: Float,
        marginPx: Int
    ) {
        val samples = 24
        for (i in 0 until samples) {
            val a0 = (2.0 * PI * i) / samples
            val a1 = (2.0 * PI * (i + 1)) / samples
            rasterizePixelSegment(
                mask = mask,
                width = width,
                height = height,
                sx1 = cxPx + radPx * cos(a0).toFloat(),
                sy1 = cyPx + radPx * sin(a0).toFloat(),
                sx2 = cxPx + radPx * cos(a1).toFloat(),
                sy2 = cyPx + radPx * sin(a1).toFloat(),
                marginPx = marginPx
            )
        }
    }

    private fun rasterizePixelSegment(
        mask: BooleanArray,
        width: Int,
        height: Int,
        sx1: Float,
        sy1: Float,
        sx2: Float,
        sy2: Float,
        marginPx: Int
    ) {
        val steps = max(1, hypot((sx2 - sx1).toDouble(), (sy2 - sy1).toDouble()).roundToInt())
        for (i in 0..steps) {
            val f = i.toFloat() / steps
            val px = (sx1 + (sx2 - sx1) * f).roundToInt()
            val py = (sy1 + (sy2 - sy1) * f).roundToInt()
            val minY = max(0, py - marginPx)
            val maxY = min(height - 1, py + marginPx)
            val minX = max(0, px - marginPx)
            val maxX = min(width - 1, px + marginPx)
            for (y in minY..maxY) {
                val rowOffset = y * width
                for (x in minX..maxX) {
                    mask[rowOffset + x] = true
                }
            }
        }
    }
}
