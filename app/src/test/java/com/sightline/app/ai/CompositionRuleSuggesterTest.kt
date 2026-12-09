package com.sightline.app.ai

import com.sightline.app.domain.CompositionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CompositionRuleSuggesterTest {

    @Test
    fun `portrait face suggests rule of thirds`() {
        val suggester = CompositionRuleSuggester()
        val scene = SceneFeatures(
            faces = listOf(NormalizedBox(0.24f, 0.25f, 0.44f, 0.55f)),
            labels = listOf(SceneLabel("Person", 0.9f)),
            geometry = GeometryFeatures(bilateralSymmetry = 0.40f)
        )
        val result = suggester.evaluate(scene)
        assertEquals(CompositionRule.RULE_OF_THIRDS, result.rule)
    }

    @Test
    fun `high symmetry architecture suggests center symmetry`() {
        val suggester = CompositionRuleSuggester()
        val scene = SceneFeatures(
            labels = listOf(SceneLabel("Architecture", 0.88f)),
            geometry = GeometryFeatures(bilateralSymmetry = 0.88f)
        )
        val result = suggester.evaluate(scene)
        assertEquals(CompositionRule.CENTER_SYMMETRY, result.rule)
    }

    @Test
    fun `converging corridor lines suggest leading lines`() {
        val suggester = CompositionRuleSuggester()
        val scene = SceneFeatures(
            labels = listOf(SceneLabel("Corridor", 0.85f)),
            geometry = GeometryFeatures(convergingLinesScore = 0.72f, bilateralSymmetry = 0.45f)
        )
        val result = suggester.evaluate(scene)
        assertEquals(CompositionRule.LEADING_LINES, result.rule)
    }

    @Test
    fun `close up flower off-center suggests golden spiral`() {
        val suggester = CompositionRuleSuggester()
        val scene = SceneFeatures(
            labels = listOf(SceneLabel("Flower", 0.92f)),
            geometry = GeometryFeatures(
                saliencyCentroidX = 0.72f,
                saliencyCentroidY = 0.36f,
                saliencyConcentration = 0.78f,
                bilateralSymmetry = 0.35f
            )
        )
        val result = suggester.evaluate(scene)
        assertEquals(CompositionRule.GOLDEN_SPIRAL, result.rule)
    }

    @Test
    fun `hysteresis prevents switching on a single noisy frame`() {
        val suggester = CompositionRuleSuggester(
            emaAlpha = 0.70f,
            switchMargin = 0.08f,
            requiredDwellFrames = 2
        )
        val portrait = SceneFeatures(
            faces = listOf(NormalizedBox(0.24f, 0.25f, 0.44f, 0.55f)),
            geometry = GeometryFeatures(bilateralSymmetry = 0.35f)
        )
        val symmetry = SceneFeatures(
            labels = listOf(SceneLabel("Architecture", 0.90f)),
            geometry = GeometryFeatures(bilateralSymmetry = 0.92f)
        )

        // Establish Rule of Thirds
        assertEquals(CompositionRule.RULE_OF_THIRDS, suggester.evaluate(portrait).rule)
        // Single noisy symmetry frame must NOT immediately flip active rule
        assertEquals(CompositionRule.RULE_OF_THIRDS, suggester.evaluate(symmetry).rule)
        // Second consecutive symmetry frame confirms and switches
        val confirmed = suggester.evaluate(symmetry)
        assertNotEquals(CompositionRule.RULE_OF_THIRDS, confirmed.rule)
        assertEquals(CompositionRule.CENTER_SYMMETRY, confirmed.rule)
    }
}
