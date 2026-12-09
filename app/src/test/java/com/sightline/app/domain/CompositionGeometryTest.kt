package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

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
}
