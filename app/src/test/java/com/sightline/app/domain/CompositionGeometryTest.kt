package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.roundToInt

class CompositionGeometryTest {

    @Test
    fun `rule of thirds produces exact 1_3 and 2_3 lines and 4 power points`() {
        val prim = CompositionGeometry.generate(CompositionRule.RULE_OF_THIRDS)
        assertEquals(4, prim.lines.size)
        assertEquals(4, prim.powerPoints.size)

        val expected = 1f / 3f
        assertEquals(expected, prim.powerPoints[0].x, 1e-4f)
        assertEquals(expected, prim.powerPoints[0].y, 1e-4f)
        assertEquals(2f / 3f, prim.powerPoints[3].x, 1e-4f)
        assertEquals(2f / 3f, prim.powerPoints[3].y, 1e-4f)
    }

    @Test
    fun `golden ratio phi grid uses exact phi complements`() {
        val prim = CompositionGeometry.generate(CompositionRule.GOLDEN_RATIO)
        assertEquals(4, prim.lines.size)
        assertEquals(4, prim.powerPoints.size)
        assertEquals(0.381966f, prim.powerPoints[0].x, 1e-4f)
        assertEquals(0.618034f, prim.powerPoints[3].x, 1e-4f)
    }

    @Test
    fun `golden spiral arcs stay continuous across all 8 transforms`() {
        val transforms = listOf(
            GuideTransform(0, false, false),
            GuideTransform(1, false, false),
            GuideTransform(2, false, false),
            GuideTransform(3, false, false),
            GuideTransform(0, true, false),
            GuideTransform(1, true, false),
            GuideTransform(2, true, false),
            GuideTransform(3, true, false)
        )

        for (t in transforms) {
            val prim = CompositionGeometry.generate(CompositionRule.GOLDEN_SPIRAL, t)
            assertEquals(7, prim.arcs.size)
            assertEquals(1, prim.powerPoints.size)

            for (i in 0 until prim.arcs.size - 1) {
                val endPt = prim.arcs[i].pointAt(1f)
                val nextStartPt = prim.arcs[i + 1].pointAt(0f)
                val gap = hypot((endPt.x - nextStartPt.x).toDouble(), (endPt.y - nextStartPt.y).toDouble())
                assertTrue("Arc $i->$i+1 discontinuous for transform $t: gap=$gap", gap < 1e-3)
            }
        }
    }

    @Test
    fun `dynamic triangles altitudes are orthogonal to main diagonal on non-square aspects`() {
        val aspects = listOf(0.75f, 1.0f, 1.7777f)
        for (a in aspects) {
            val prim = CompositionGeometry.generate(CompositionRule.DIAGONALS_TRIANGLES, aspectRatio = a)
            assertEquals(2, prim.powerPoints.size)
            val p1 = prim.powerPoints[0] // Foot from (1, 0) onto (0,0)->(1,1)
            // Vector along diagonal in metric space: (a, 1)
            // Vector from (1,0) to (p1.x, p1.y) in metric space: (a*(p1.x - 1), p1.y)
            val dot1 = a * a * (p1.x - 1f) + p1.y
            assertEquals(0f, dot1, 1e-4f)

            val p2 = prim.powerPoints[1] // Foot from (0, 1) onto (0,0)->(1,1)
            val dot2 = a * a * p2.x + (p2.y - 1f)
            assertEquals(0f, dot2, 1e-4f)
        }
    }

    @Test
    fun `leading lines places power point at vanishing point`() {
        val prim = CompositionGeometry.generate(
            rule = CompositionRule.LEADING_LINES,
            vanishingX = 0.42f,
            vanishingY = 0.35f
        )
        assertEquals(1, prim.powerPoints.size)
        assertEquals(0.42f, prim.powerPoints[0].x, 1e-4f)
        assertEquals(0.35f, prim.powerPoints[0].y, 1e-4f)
    }

    @Test
    fun `exclusion mask marks guide line pixels`() {
        val prim = CompositionGeometry.generate(CompositionRule.CENTER_SYMMETRY)
        val w = 100
        val h = 100
        val mask = CompositionGeometry.buildOverlayExclusionMask(prim, w, h, marginPx = 2)
        assertEquals(w * h, mask.size)
        // Center intersection (50, 50) must be masked
        assertTrue(mask[50 * w + 50])
        // Far off-line corner pixel (10, 10) should not be masked
        assertTrue(!mask[10 * w + 10])
    }

    @Test
    fun `circle exclusion mask uses min dimension on non-square canvases`() {
        val prim = GuidePrimitives(circles = listOf(NormCircle(0.5f, 0.5f, 0.16f)))
        val w = 120
        val h = 240
        val mask = CompositionGeometry.buildOverlayExclusionMask(prim, w, h, marginPx = 2)
        val cx = ((w - 1) * 0.5f).roundToInt()
        val cy = ((h - 1) * 0.5f).roundToInt()
        val rMinPx = (0.16f * w).roundToInt() // 19 px
        val rOldEllipseY = (0.16f * (h - 1)).roundToInt() // 38 px

        assertTrue("Expected true circle top edge masked", mask[(cy - rMinPx) * w + cx])
        assertTrue("Expected true circle right edge masked", mask[cy * w + (cx + rMinPx)])
        assertFalse("Old ellipse top edge should NOT be masked", mask[(cy - rOldEllipseY) * w + cx])
        assertFalse("Old ellipse bottom edge should NOT be masked", mask[(cy + rOldEllipseY) * w + cx])
    }

    @Test
    fun `applyHudExclusionMask masks level bar without mutating baseMask`() {
        val w = 120
        val h = 200
        val base = BooleanArray(w * h)
        val combined = CompositionGeometry.applyHudExclusionMask(
            baseMask = base,
            width = w,
            height = h,
            showHorizonLevel = true,
            horizonTiltDegrees = 0f,
            coaching = null,
            aiSuggestEnabled = false
        )
        val cx = ((w - 1) * 0.5f).roundToInt()
        val cy = ((h - 1) * 0.5f).roundToInt()
        assertTrue("Center level bar pixel should be masked", combined[cy * w + cx])
        assertFalse("Original baseMask must remain unmodified", base[cy * w + cx])
    }

    @Test
    fun `applyHudExclusionMask masks entire green lock halo disc when locked`() {
        val w = 360
        val h = 480
        val mask = CompositionGeometry.applyHudExclusionMask(
            baseMask = null,
            width = w,
            height = h,
            showHorizonLevel = false,
            horizonTiltDegrees = 0f,
            coaching = CoachingInstruction(
                status = CoachStatus.LOCKED,
                targetPoint = NormPoint(0.25f, 0.25f)
            ),
            aiSuggestEnabled = true,
            capturePxPerDp = 1.0f
        )
        val tx = (0.25f * (w - 1)).roundToInt()
        val ty = (0.25f * (h - 1)).roundToInt()
        assertTrue("Lock halo disc center should be masked", mask[ty * w + tx])
        assertTrue("Lock halo disc interior should be masked", mask[ty * w + (tx + 12)])
        assertTrue("Lock halo disc edge should be masked", mask[ty * w + (tx + 24)])
        assertFalse("Pixels well outside lock halo should not be masked", mask[ty * w + (tx + 35)])
    }

    @Test
    fun `applyHudExclusionMask scales target ring accurately on tablets using capturePxPerDp`() {
        val w = 360
        val h = 480
        val mask = CompositionGeometry.applyHudExclusionMask(
            baseMask = null,
            width = w,
            height = h,
            showHorizonLevel = false,
            horizonTiltDegrees = 0f,
            coaching = CoachingInstruction(
                status = CoachStatus.ADJUST,
                targetPoint = NormPoint(0.3f, 0.3f)
            ),
            aiSuggestEnabled = true,
            capturePxPerDp = 0.45f
        )
        val tx = (0.3f * (w - 1)).roundToInt()
        val ty = (0.3f * (h - 1)).roundToInt()
        // 18dp * 0.45 = 8.1px radius
        assertTrue("Tablet-scaled ring radius (~8px) should be masked", mask[ty * w + (tx + 8)])
        assertFalse("Unscaled phone fraction (19px) should NOT be masked on tablet", mask[ty * w + (tx + 19)])
    }
}
