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
     * Builds a boolean exclusion mask over a [width] x [height] pixel buffer marking pixels near
     * any active guide line or arc so the offline vision pipeline ignores Sightline's own overlay.
     */
    fun buildOverlayExclusionMask(
        primitives: GuidePrimitives,
        width: Int,
        height: Int,
        marginPx: Int = 2
    ): BooleanArray {
        val mask = BooleanArray(width * height)
        if (width <= 0 || height <= 0) return mask

        fun markStamp(px: Int, py: Int) {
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

        fun rasterizeSegment(x1: Float, y1: Float, x2: Float, y2: Float) {
            val sx1 = x1 * (width - 1)
            val sy1 = y1 * (height - 1)
            val sx2 = x2 * (width - 1)
            val sy2 = y2 * (height - 1)
            val steps = max(1, hypot((sx2 - sx1).toDouble(), (sy2 - sy1).toDouble()).roundToInt())
            for (i in 0..steps) {
                val f = i.toFloat() / steps
                val px = (sx1 + (sx2 - sx1) * f).roundToInt()
                val py = (sy1 + (sy2 - sy1) * f).roundToInt()
                markStamp(px, py)
            }
        }

        for (line in primitives.lines) {
            rasterizeSegment(line.x1, line.y1, line.x2, line.y2)
        }
        for (arc in primitives.arcs) {
            val samples = 24
            var prev = arc.pointAt(0f)
            for (i in 1..samples) {
                val next = arc.pointAt(i.toFloat() / samples)
                rasterizeSegment(prev.x, prev.y, next.x, next.y)
                prev = next
            }
        }
        for (circle in primitives.circles) {
            val samples = 32
            for (i in 0 until samples) {
                val a0 = (2.0 * PI * i) / samples
                val a1 = (2.0 * PI * (i + 1)) / samples
                val p0x = circle.cx + circle.radiusNorm * cos(a0).toFloat()
                val p0y = circle.cy + circle.radiusNorm * sin(a0).toFloat()
                val p1x = circle.cx + circle.radiusNorm * cos(a1).toFloat()
                val p1y = circle.cy + circle.radiusNorm * sin(a1).toFloat()
                rasterizeSegment(p0x, p0y, p1x, p1y)
            }
        }
        return mask
    }
}
