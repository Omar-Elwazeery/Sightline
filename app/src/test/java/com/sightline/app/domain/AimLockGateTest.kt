package com.sightline.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AimLockGateTest {

    @Test
    fun engagesOnlyAfterDwell_andFiresOnce() {
        val g = AimLockGate()
        assertEquals(AimLockGate.Phase.SETTLING, g.update(0.05f, 0f, 1000L).phase)
        assertEquals(AimLockGate.Phase.SETTLING, g.update(0.05f, 0f, 1200L).phase)
        val r = g.update(0.05f, 0f, 1260L)
        assertEquals(AimLockGate.Phase.ENGAGED, r.phase)
        assertTrue(r.justEngaged)
        assertFalse(g.update(0.05f, 0f, 1300L).justEngaged)
    }

    @Test
    fun handShakeBetweenRadiiDoesNotUnlock() {
        val g = AimLockGate()
        g.update(0.04f, 0f, 0L)
        g.update(0.04f, 0f, 300L)
        assertTrue(g.isEngaged)
        // Jitter between enter (0.085) and exit (0.15) radius keeps the lock
        listOf(0.10f, 0.13f, 0.09f, 0.14f).forEachIndexed { i, d ->
            assertEquals(AimLockGate.Phase.ENGAGED, g.update(d, 2f, 320L + i * 20).phase)
        }
        assertEquals(AimLockGate.Phase.AIMING, g.update(0.2f, 0f, 500L).phase)
        assertFalse(g.isEngaged)
    }

    @Test
    fun briefExitDuringDwellRestartsTimer() {
        val g = AimLockGate()
        g.update(0.05f, 0f, 0L)
        g.update(0.12f, 0f, 200L) // left enter radius before dwell finished
        assertEquals(AimLockGate.Phase.SETTLING, g.update(0.05f, 0f, 260L).phase)
        assertEquals(AimLockGate.Phase.ENGAGED, g.update(0.05f, 0f, 520L).phase)
    }

    @Test
    fun tiltBlocksEntryButLockToleratesSmallTilt() {
        val g = AimLockGate()
        val blocked = g.update(0.02f, 4.5f, 0L)
        assertEquals(AimLockGate.Phase.AIMING, blocked.phase)
        assertTrue(blocked.levelBlocked)
        g.update(0.02f, 1f, 10L)
        g.update(0.02f, 1f, 300L)
        assertTrue(g.isEngaged)
        assertEquals(AimLockGate.Phase.ENGAGED, g.update(0.02f, 4.5f, 320L).phase)
        assertEquals(AimLockGate.Phase.AIMING, g.update(0.02f, 6f, 340L).phase)
    }
}
