package com.sightline.app.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BorderLayoutMathTest {

    @Test
    fun borderLayoutsPreserveValidImagePlacement() {
        assertEquals(10, BorderStyle.entries.size)
        val w = 1200
        val h = 1600
        for (style in BorderStyle.entries) {
            val layout = BorderRenderer.computeLayout(w, h, style)
            assertTrue(layout.canvasWidth >= w)
            assertTrue(layout.canvasHeight >= h)
            assertEquals(w.toFloat(), layout.width, 0.5f)
            assertEquals(h.toFloat(), layout.height, 0.5f)
        }
        val instant = BorderRenderer.computeLayout(w, h, BorderStyle.INSTANT)
        assertTrue(instant.canvasHeight - instant.bottom > instant.top)
        val specs = BorderRenderer.computeLayout(w, h, BorderStyle.SPECS)
        assertTrue(specs.canvasHeight - specs.bottom > specs.top)
        val mat = BorderRenderer.computeLayout(w, h, BorderStyle.GALLERY_MAT)
        assertTrue(mat.left > 16f && mat.canvasHeight - mat.bottom > mat.top)
        val negative = BorderRenderer.computeLayout(w, h, BorderStyle.NEGATIVE)
        assertTrue(negative.top > 20f && negative.canvasHeight > h + 40)
    }

    @Test
    fun toneCurveSamplerIsMonotonicAndBounded() {
        val pts = listOf(CurvePoint(0f, 0.04f), CurvePoint(0.25f, 0.20f), CurvePoint(0.75f, 0.82f), CurvePoint(1f, 0.96f))
        val samples = ToneCurves.sampleChannel(pts, 1024)
        assertEquals(1024, samples.size)
        for (i in 1 until samples.size) {
            assertTrue(samples[i] >= samples[i - 1] - 1e-4f)
            assertTrue(samples[i] in 0f..1f)
        }
    }

    @Test
    fun borderSizeScalingAndCaptionExpansionWorkAsExpected() {
        val thin = BorderRenderer.computeLayout(1000, 1200, BorderStyle.PLAIN_WHITE, borderSize = 0.5f, hasCaption = false)
        val thick = BorderRenderer.computeLayout(1000, 1200, BorderStyle.PLAIN_WHITE, borderSize = 1.6f, hasCaption = false)
        assertTrue(thick.canvasWidth > thin.canvasWidth)
        assertTrue(thick.canvasHeight > thin.canvasHeight)

        val noCap = BorderRenderer.computeLayout(1000, 1200, BorderStyle.PLAIN_WHITE, borderSize = 1.0f, hasCaption = false)
        val withCap = BorderRenderer.computeLayout(1000, 1200, BorderStyle.PLAIN_WHITE, borderSize = 1.0f, hasCaption = true)
        assertEquals(noCap.canvasWidth, withCap.canvasWidth)
        assertTrue(withCap.canvasHeight > noCap.canvasHeight)
    }
}
