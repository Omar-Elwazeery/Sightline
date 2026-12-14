package com.sightline.app.ai

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PatchSubjectTrackerTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun buildRgbScene(
        w: Int,
        h: Int,
        targetCx: Int,
        targetCy: Int,
        includeWhiteDistractorAt: Pair<Int, Int>? = null
    ): IntArray {
        val bg = argb(185, 185, 190)
        val buf = IntArray(w * h) { bg }

        if (includeWhiteDistractorAt != null) {
            val (dx0, dy0) = includeWhiteDistractorAt
            for (dy in -24..24) {
                for (dx in -24..24) {
                    val x = dx0 + dx
                    val y = dy0 + dy
                    if (x in 0 until w && y in 0 until h) {
                        val c = if (((dx + 24) / 6 + (dy + 24) / 6) % 2 == 0) {
                            argb(245, 245, 245)
                        } else {
                            argb(30, 30, 35)
                        }
                        buf[y * w + x] = c
                    }
                }
            }
        }

        if (targetCx in 0 until w && targetCy in 0 until h) {
            for (dy in -22..22) {
                for (dx in -22..22) {
                    val x = targetCx + dx
                    val y = targetCy + dy
                    if (x in 0 until w && y in 0 until h) {
                        val checker = ((dx + 22) / 5 + (dy + 22) / 5) % 2 == 0
                        buf[y * w + x] = if (checker) {
                            argb(25, 110, 55)
                        } else {
                            argb(12, 48, 26)
                        }
                    }
                }
            }
        }
        return buf
    }

    @Test
    fun `full-viewfinder rgb zncc refinds target after fast cross-screen pan`() {
        val w = 360
        val h = 540
        val frame1 = buildRgbScene(w, h, targetCx = 80, targetCy = 180)
        val tracker = PatchSubjectTracker()
        assertTrue(tracker.pinAt(frame1, w, h, normX = 80f / w, normY = 180f / h))

        val frame2 = buildRgbScene(
            w,
            h,
            targetCx = 280,
            targetCy = 350,
            includeWhiteDistractorAt = 80 to 180
        )
        val tracked = tracker.track(frame2, w, h)
        assertNotNull(tracked)

        val trackedPxX = tracked!!.centerX * (w - 1)
        val trackedPxY = tracked.centerY * (h - 1)
        assertTrue("Expected fast-pan X near 280, got $trackedPxX", abs(trackedPxX - 280f) <= 12f)
        assertTrue("Expected fast-pan Y near 350, got $trackedPxY", abs(trackedPxY - 350f) <= 12f)
    }

    @Test
    fun `persists pinned template while object leaves frame for 10 frames and re-acquires on return`() {
        val w = 360
        val h = 540
        val frame1 = buildRgbScene(w, h, targetCx = 140, targetCy = 220)
        val blankFrame = IntArray(w * h) { argb(185, 185, 190) }

        val tracker = PatchSubjectTracker()
        assertTrue(tracker.pinAt(frame1, w, h, 140f / w, 220f / h))

        // 1st missed frame bridges; frames 2..10 return null while keeping template alive
        assertNotNull(tracker.track(blankFrame, w, h))
        repeat(9) {
            assertNull(tracker.track(blankFrame, w, h))
            assertTrue(tracker.isActive)
        }

        // Object re-enters on opposite side -> immediately re-acquired!
        val returnFrame = buildRgbScene(w, h, targetCx = 270, targetCy = 380)
        val reacquired = tracker.track(returnFrame, w, h)
        assertNotNull(reacquired)
        assertTrue(abs(reacquired!!.centerX * (w - 1) - 270f) <= 12f)
        assertTrue(abs(reacquired.centerY * (h - 1) - 380f) <= 12f)
    }

    @Test
    fun `re-acquires pinned object when phone rotates 90 degrees into upright landscape`() {
        val portraitW = 360
        val portraitH = 540
        val portraitFrame = buildRgbScene(portraitW, portraitH, targetCx = 160, targetCy = 260)

        val tracker = PatchSubjectTracker()
        assertTrue(tracker.pinAt(portraitFrame, portraitW, portraitH, 160f / portraitW, 260f / portraitH))

        // After phone rotates 90 deg, upright frame dimensions swap (540 x 360) and physical scale stays 1:1
        val landscapeW = 540
        val landscapeH = 360
        val landscapeFrame = buildRgbScene(landscapeW, landscapeH, targetCx = 360, targetCy = 180)
        val tracked = tracker.track(landscapeFrame, landscapeW, landscapeH)
        assertNotNull(tracked)
        assertTrue(abs(tracked!!.centerX * (landscapeW - 1) - 360f) <= 12f)
        assertTrue(abs(tracked.centerY * (landscapeH - 1) - 180f) <= 12f)
    }

    @Test
    fun `rejects dark low-luma false positives instead of teleporting`() {
        val w = 360
        val h = 540
        val litScene = buildRgbScene(w, h, targetCx = 160, targetCy = 240)
        val tracker = PatchSubjectTracker()
        assertTrue(tracker.pinAt(litScene, w, h, 160f / w, 240f / h))

        // Dark textured shadow scene (luma ~30..45)
        val darkScene = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val shade = if (((x / 12) + (y / 12)) % 2 == 0) 42 else 22
            argb(shade, shade, shade)
        }
        // Frame 1 bridges; Frame 2+ must return null and stay active (not false-lock shadows!)
        assertNotNull(tracker.track(darkScene, w, h))
        assertNull(tracker.track(darkScene, w, h))
        assertTrue(tracker.isActive)
    }

    @Test
    fun `rejects ambiguous duplicate clutter during global re-acquire via uniqueness margin`() {
        val w = 360
        val h = 540
        val frame1 = buildRgbScene(w, h, targetCx = 160, targetCy = 240)
        val tracker = PatchSubjectTracker()
        assertTrue(tracker.pinAt(frame1, w, h, 160f / w, 240f / h))

        // Target vanishes and TWO identical matching objects appear far apart -> margin is ~0 -> reject
        val bg = argb(185, 185, 190)
        val twoIdentical = IntArray(w * h) { bg }
        for ((cx, cy) in listOf(90 to 150, 270 to 390)) {
            for (dy in -22..22) {
                for (dx in -22..22) {
                    val checker = ((dx + 22) / 5 + (dy + 22) / 5) % 2 == 0
                    twoIdentical[(cy + dy) * w + (cx + dx)] = if (checker) argb(25, 110, 55) else argb(12, 48, 26)
                }
            }
        }
        // Target vanishes for 2 frames so tracker enters Tier 2 global re-acquire
        val blankFrame = IntArray(w * h) { bg }
        assertNotNull(tracker.track(blankFrame, w, h))
        assertNull(tracker.track(blankFrame, w, h))

        // Now TWO identical matching objects appear anywhere -> Tier 2 margin < 0.055 -> must reject!
        assertNull(tracker.track(twoIdentical, w, h))
        assertTrue(tracker.isActive)
    }
}
