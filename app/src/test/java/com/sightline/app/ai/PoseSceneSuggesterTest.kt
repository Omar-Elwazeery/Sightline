package com.sightline.app.ai

import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.PoseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseSceneSuggesterTest {

    @Test
    fun twoFaces_recommendsCouplesPosesFirst() {
        val scene = SceneFeatures(
            faces = listOf(
                NormalizedBox(0.25f, 0.20f, 0.42f, 0.38f),
                NormalizedBox(0.55f, 0.22f, 0.72f, 0.40f)
            )
        )
        val suggestions = PoseSceneSuggester.suggest(scene)
        assertEquals(3, suggestions.size)
        val topTemplate = PoseCatalog.byId(suggestions.first().poseId)!!
        assertEquals(PoseCategory.COUPLES, topTemplate.category)
        assertTrue(suggestions.all { PoseCatalog.byId(it.poseId)?.category == PoseCategory.COUPLES })
    }

    @Test
    fun convergingLines_recommendsDynamicStridePoses() {
        val scene = SceneFeatures(
            geometry = GeometryFeatures(convergingLinesScore = 0.42f)
        )
        val suggestions = PoseSceneSuggester.suggest(scene)
        assertEquals(3, suggestions.size)
        assertEquals("stand_confident_stride", suggestions.first().poseId)
    }

    @Test
    fun closeUpFace_recommendsPortraitPoses() {
        val scene = SceneFeatures(
            faces = listOf(NormalizedBox(0.30f, 0.15f, 0.66f, 0.50f)) // area = 0.126
        )
        val suggestions = PoseSceneSuggester.suggest(scene)
        assertEquals(3, suggestions.size)
        val topTemplate = PoseCatalog.byId(suggestions.first().poseId)!!
        assertEquals(PoseCategory.PORTRAIT, topTemplate.category)
    }
}
