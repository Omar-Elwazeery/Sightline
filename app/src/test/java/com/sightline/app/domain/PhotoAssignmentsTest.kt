package com.sightline.app.domain

import com.sightline.app.ai.GeometryFeatures
import com.sightline.app.ai.NormalizedBox
import com.sightline.app.ai.SceneFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoAssignmentsTest {

    @Test
    fun contains10DistinctAssignments() {
        assertEquals(10, PhotoAssignments.ALL.size)
        assertEquals(10, PhotoAssignments.ALL.map { it.id }.toSet().size)
    }

    @Test
    fun symmetryAndLeadingLinesPredicatesRequireLockedAndMetricThreshold() {
        val sym = PhotoAssignments.byId("symmetry")!!
        val locked = CoachingInstruction(status = CoachStatus.LOCKED, lockProgress = 1f)
        val adjust = CoachingInstruction(status = CoachStatus.ADJUST, lockProgress = 0.5f)

        val goodSym = SceneFeatures(geometry = GeometryFeatures(bilateralSymmetry = 0.74f))
        val lowSym = SceneFeatures(geometry = GeometryFeatures(bilateralSymmetry = 0.40f))

        assertTrue(sym.isSatisfied(goodSym, locked))
        assertFalse(sym.isSatisfied(goodSym, adjust))
        assertFalse(sym.isSatisfied(lowSym, locked))

        val portrait = PhotoAssignments.byId("portrait_thirds")!!
        val withFace = SceneFeatures(faces = listOf(NormalizedBox(0.25f, 0.2f, 0.45f, 0.5f)))
        assertTrue(portrait.isSatisfied(withFace, locked))
        assertFalse(portrait.isSatisfied(SceneFeatures(), locked))
    }
}
