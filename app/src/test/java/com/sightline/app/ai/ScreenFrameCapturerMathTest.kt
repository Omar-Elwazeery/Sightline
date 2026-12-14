package com.sightline.app.ai

import com.sightline.app.data.OverlayStateHolder
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenFrameCapturerMathTest {

    @Test
    fun `computeCaptureSize preserves portrait, landscape, and foldable aspect ratios`() {
        assertEquals(360 to 800, ScreenFrameCapturer.computeCaptureSize(1080, 2400))
        assertEquals(800 to 360, ScreenFrameCapturer.computeCaptureSize(2400, 1080))
        assertEquals(360 to 432, ScreenFrameCapturer.computeCaptureSize(1812, 2176))
        assertEquals(432 to 360, ScreenFrameCapturer.computeCaptureSize(2176, 1812))
        assertEquals(360 to 360, ScreenFrameCapturer.computeCaptureSize(1080, 1080))
    }

    @Test
    fun `levelHintForTilt tells user to rotate clockwise for positive CCW roll`() {
        assertEquals("Rotate right slightly", OverlayStateHolder.levelHintForTilt(5.0f))
        assertEquals("Rotate left slightly", OverlayStateHolder.levelHintForTilt(-5.0f))
    }

    @Test
    fun `computeCapturePxPerDp scales dp ratio accurately across phone and tablet screens`() {
        assertEquals(2.75f * (360f / 1080f), ScreenFrameCapturer.computeCapturePxPerDp(1080, 360, 2.75f)!!, 1e-4f)
        assertEquals(0.45f, ScreenFrameCapturer.computeCapturePxPerDp(1600, 360, 2.0f)!!, 1e-4f)
        assertEquals(null, ScreenFrameCapturer.computeCapturePxPerDp(1080, 360, 0f))
    }
}
