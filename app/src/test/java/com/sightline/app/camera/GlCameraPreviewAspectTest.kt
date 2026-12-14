package com.sightline.app.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class GlCameraPreviewAspectTest {

    @Test
    fun portraitThreeFourViewWithRotatedFourThreeBufferNeedsZeroCrop() {
        // Simulated 90-degree rotated SurfaceTexture transform matrix:
        // x_screen -> +v_buf, y_screen -> -u_buf
        val rot90 = floatArrayOf(
            0f, 1f, 0f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            1f, 0f, 0f, 1f
        )
        val (sx, sy) = GlCameraPreviewView.computeCenterCropScale(
            bufW = 1440,
            bufH = 1080,
            viewW = 1080,
            viewH = 1440,
            texMatrix = rot90
        )
        assertEquals(1.0f, sx, 1e-4f)
        assertEquals(1.0f, sy, 1e-4f)
    }

    @Test
    fun tallScreenWithRotatedFourThreeBufferCropsHorizontallyToPreserveAspect() {
        val rot90 = floatArrayOf(
            0f, 1f, 0f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            1f, 0f, 0f, 1f
        )
        val (sx, sy) = GlCameraPreviewView.computeCenterCropScale(
            bufW = 1440,
            bufH = 1080,
            viewW = 1080,
            viewH = 2400,
            texMatrix = rot90
        )
        assertEquals(0.6f, sx, 1e-4f)
        assertEquals(1.0f, sy, 1e-4f)
    }

    @Test
    fun threeFourViewWithRotatedSixteenNineBufferCropsVerticallyToPreserveAspect() {
        val rot270 = floatArrayOf(
            0f, -1f, 0f, 0f,
            1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 1f, 0f, 1f
        )
        val (sx, sy) = GlCameraPreviewView.computeCenterCropScale(
            bufW = 1920,
            bufH = 1080,
            viewW = 1080,
            viewH = 1440,
            texMatrix = rot270
        )
        assertEquals(1.0f, sx, 1e-4f)
        assertEquals(0.75f, sy, 1e-4f)
    }

    @Test
    fun landscapeUnrotatedFourThreeMatchesIdentityCrop() {
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        val (sx, sy) = GlCameraPreviewView.computeCenterCropScale(
            bufW = 1440,
            bufH = 1080,
            viewW = 1600,
            viewH = 1200,
            texMatrix = identity
        )
        assertEquals(1.0f, sx, 1e-4f)
        assertEquals(1.0f, sy, 1e-4f)
    }
}
