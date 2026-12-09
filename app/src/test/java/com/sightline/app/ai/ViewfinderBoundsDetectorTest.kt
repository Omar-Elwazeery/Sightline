package com.sightline.app.ai

import com.sightline.app.domain.ViewfinderBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewfinderBoundsDetectorTest {

    private fun buildSyntheticFrame(
        w: Int,
        h: Int,
        topBarFrac: Float,
        bottomBarFrac: Float,
        interiorBaseLuma: Int = 120
    ): ByteArray {
        val buf = ByteArray(w * h)
        val topRows = (h * topBarFrac).toInt()
        val bottomStart = (h * (1f - bottomBarFrac)).toInt()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = if (y < topRows || y >= bottomStart) {
                    // Dark camera chrome bar
                    6
                } else {
                    // Textured brighter viewfinder scene
                    (interiorBaseLuma + ((x * 7 + y * 13) % 60)).coerceIn(0, 255)
                }
                buf[y * w + x] = v.toByte()
            }
        }
        return buf
    }

    @Test
    fun `detects 4_3 camera viewfinder with top and bottom black bars`() {
        val w = 120
        val h = 240
        val frame = buildSyntheticFrame(w, h, topBarFrac = 0.15f, bottomBarFrac = 0.25f)
        val bounds = ViewfinderBoundsDetector.detect(frame, w, h)
        assertNotNull(bounds)
        assertEquals(0.15f, bounds!!.topFraction, 0.02f)
        assertEquals(0.75f, bounds.bottomFraction, 0.02f)
        assertEquals(0f, bounds.leftFraction, 0.02f)
        assertEquals(1f, bounds.rightFraction, 0.02f)
    }

    @Test
    fun `detects full screen viewfinder when no chrome bars exist`() {
        val w = 120
        val h = 240
        val frame = buildSyntheticFrame(w, h, topBarFrac = 0f, bottomBarFrac = 0f)
        val bounds = ViewfinderBoundsDetector.detect(frame, w, h)
        assertNotNull(bounds)
        assertEquals(0f, bounds!!.topFraction, 0.02f)
        assertEquals(1f, bounds.bottomFraction, 0.02f)
    }

    @Test
    fun `returns null on pitch black night frame instead of collapsing bounds`() {
        val w = 120
        val h = 240
        val frame = ByteArray(w * h) { 5 }
        val bounds = ViewfinderBoundsDetector.detect(frame, w, h)
        assertNull(bounds)
    }

    @Test
    fun `bounds smoother damps sudden changes and ignores tiny jitter`() {
        val smoother = ViewfinderBoundsSmoother(alpha = 0.5f, deadband = 0.02f)
        val initial = ViewfinderBounds(0f, 0.14f, 1f, 0.80f)
        assertEquals(initial, smoother.update(initial))

        // Tiny jitter within deadband should keep exact previous bounds
        val jitter = ViewfinderBounds(0f, 0.145f, 1f, 0.795f)
        assertEquals(initial, smoother.update(jitter))

        // Larger aspect switch moves smoothly halfway (alpha = 0.5)
        val target = ViewfinderBounds(0f, 0.24f, 1f, 0.72f)
        val smoothed = smoother.update(target)!!
        assertTrue(smoothed.topFraction in 0.17f..0.21f)
        assertTrue(smoothed.bottomFraction in 0.74f..0.78f)
    }
}
