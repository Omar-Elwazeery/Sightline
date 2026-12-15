package com.sightline.app.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoZoomPolicyTest {

    private val noTele = listOf(
        ZoomStop(0.5f, "0.5×", true, "2"),
        ZoomStop(1f, "1×", true),
        ZoomStop(2f, "2×", false)
    )
    private val withTele = noTele.dropLast(1) + ZoomStop(3f, "3×", true, "4")

    @Test
    fun maxCropFollowsRealCaptureResolution() {
        assertEquals(2f, AutoZoomPolicy.maxCropRatio(12f), 0.01f)   // "108 MP" phone binned to 12 MP
        assertEquals(4f, AutoZoomPolicy.maxCropRatio(50f), 0.01f)   // full-res 50 MP output, capped
        assertEquals(1f, AutoZoomPolicy.maxCropRatio(2f), 0.01f)
    }

    @Test
    fun noTele_cropDisabled_saysStepCloserWithCropOption() {
        val d = AutoZoomPolicy.decide(2.4f, noTele, 12f, cropZoomEnabled = false)
        assertTrue(d is AutoZoomPolicy.Decision.StepCloser)
        d as AutoZoomPolicy.Decision.StepCloser
        assertEquals(2f, d.cropRatio!!, 0.01f)
        assertEquals("Step closer (≈2.4×) · or tap 2×", AutoZoomPolicy.lockedHeadline(d, zoomApplied = true))
    }

    @Test
    fun noTele_cropEnabled_cropsToQualityLimit() {
        val d = AutoZoomPolicy.decide(2.4f, noTele, 12f, cropZoomEnabled = true)
        assertTrue(d is AutoZoomPolicy.Decision.Crop)
        d as AutoZoomPolicy.Decision.Crop
        assertEquals(2f, d.ratio, 0.01f)
        assertEquals(3f, d.resultMp, 0.01f)
        assertEquals("Zoom 2× · crop", AutoZoomPolicy.lockedHeadline(d, zoomApplied = false))
        assertEquals("Take the shot · 3.0 MP crop", AutoZoomPolicy.lockedHeadline(d, zoomApplied = true))
    }

    @Test
    fun teleLensAlwaysPreferred() {
        val d = AutoZoomPolicy.decide(2.6f, withTele, 12f, cropZoomEnabled = true)
        assertTrue(d is AutoZoomPolicy.Decision.Optical)
        assertEquals(3f, (d as AutoZoomPolicy.Decision.Optical).stop.ratio, 0.01f)
    }

    @Test
    fun smallSuggestionsDoNothing() {
        assertEquals(AutoZoomPolicy.Decision.None, AutoZoomPolicy.decide(1.3f, noTele, 12f, true))
        assertNull(AutoZoomPolicy.decide(null, noTele, 12f, true).targetRatioOrNull())
    }

    @Test
    fun lowResCaptureNeverOffersCrop() {
        val d = AutoZoomPolicy.decide(2f, noTele, 4f, cropZoomEnabled = true)
        assertTrue(d is AutoZoomPolicy.Decision.StepCloser)
        assertNull((d as AutoZoomPolicy.Decision.StepCloser).cropRatio)
    }
}
