package com.sightline.app.ai

import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.RuleSuggestion
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin weighted scene-to-rule engine with EMA score smoothing and 2-frame dwell
 * hysteresis so composition suggestions feel steady and intelligent instead of jittering.
 */
class CompositionRuleSuggester(
    private val emaAlpha: Float = 0.45f,
    private val switchMargin: Float = 0.11f,
    private val requiredDwellFrames: Int = 2
) {

    private val smoothedScores = FloatArray(CompositionRule.entries.size) { 0f }
    private var hasHistory = false
    private var activeRule: CompositionRule = CompositionRule.RULE_OF_THIRDS
    private var pendingRule: CompositionRule? = null
    private var pendingCount: Int = 0

    fun reset() {
        smoothedScores.fill(0f)
        hasHistory = false
        activeRule = CompositionRule.RULE_OF_THIRDS
        pendingRule = null
        pendingCount = 0
    }

    fun evaluate(scene: SceneFeatures): RuleSuggestion {
        val raw = FloatArray(CompositionRule.entries.size)
        val reasons = Array(CompositionRule.entries.size) { "" }
        val geo = scene.geometry
        val labelsLower = scene.labels.map { it.text.lowercase() to it.confidence }

        fun labelScore(vararg keywords: String): Float {
            var best = 0f
            for ((text, conf) in labelsLower) {
                if (keywords.any { text.contains(it) } && conf > best) {
                    best = conf
                }
            }
            return best
        }

        // 1. Rule of Thirds: portraits/people, landscapes, or clean balanced multi-subject baseline
        val faceCount = scene.faces.size
        val primaryFace = scene.faces.maxByOrNull { it.area }
        val landscapeLabel = labelScore("sky", "mountain", "beach", "sea", "ocean", "nature", "tree", "sunset", "city")
        var thirdsScore = 0.22f
        var thirdsReason = "Balanced scene · Rule of Thirds"
        if (faceCount >= 1) {
            val isCenteredTightPortrait = faceCount == 1 &&
                primaryFace != null &&
                abs(primaryFace.centerX - 0.5f) < 0.09f &&
                geo.bilateralSymmetry > 0.72f
            thirdsScore += if (isCenteredTightPortrait) 0.28f else 0.56f
            thirdsReason = if (faceCount == 1) "Portrait · Place eyes on upper third" else "Group portrait · Rule of Thirds"
        } else if (landscapeLabel > 0.5f || geo.horizonStrength > 0.38f) {
            thirdsScore += 0.40f * maxOf(landscapeLabel, geo.horizonStrength)
            thirdsReason = "Landscape horizon · Rule of Thirds"
        }
        raw[CompositionRule.RULE_OF_THIRDS.ordinal] = thirdsScore.coerceIn(0f, 1f)
        reasons[CompositionRule.RULE_OF_THIRDS.ordinal] = thirdsReason

        // 2. Center Symmetry: strong bilateral symmetry + architecture/reflection or centered portrait
        val archLabel = labelScore("architecture", "building", "hallway", "corridor", "bridge", "arch", "temple", "church", "reflection", "interior")
        var symScore = (geo.bilateralSymmetry - 0.35f).coerceAtLeast(0f) * 1.15f
        if (archLabel > 0.5f && geo.bilateralSymmetry > 0.60f) symScore += 0.20f
        if (faceCount == 1 && primaryFace != null && abs(primaryFace.centerX - 0.5f) < 0.08f && geo.bilateralSymmetry > 0.68f) {
            symScore += 0.22f
        }
        raw[CompositionRule.CENTER_SYMMETRY.ordinal] = symScore.coerceIn(0f, 1f)
        reasons[CompositionRule.CENTER_SYMMETRY.ordinal] =
            "Strong symmetry (${(geo.bilateralSymmetry * 100).toInt()}%) · Center Symmetry"

        // 3. Golden Spiral: macro/close-up or single concentrated off-center focal mass
        val macroLabel = labelScore("flower", "petal", "plant", "food", "fruit", "insect", "shell", "cat", "dog", "bird", "coffee", "cup")
        val offCenterDist = hypot((geo.saliencyCentroidX - 0.5f).toDouble(), (geo.saliencyCentroidY - 0.5f).toDouble()).toFloat()
        var spiralScore = 0.12f
        if (macroLabel > 0.55f) spiralScore += 0.48f * macroLabel
        if (geo.saliencyConcentration > 0.45f && offCenterDist in 0.08f..0.42f && faceCount == 0) {
            spiralScore += 0.42f * geo.saliencyConcentration
        }
        val spiralTransform = bestSpiralTransformForTarget(geo.saliencyCentroidX, geo.saliencyCentroidY)
        raw[CompositionRule.GOLDEN_SPIRAL.ordinal] = spiralScore.coerceIn(0f, 1f)
        reasons[CompositionRule.GOLDEN_SPIRAL.ordinal] =
            if (macroLabel > 0.55f) "Close-up subject · Golden Spiral" else "Focal subject · Golden Spiral"

        // 4. Dynamic Triangles & Diagonals: strong +-45 deg edge energy
        val actionLabel = labelScore("stairs", "stair", "skate", "sport", "bike", "car", "guitar", "roof", "tower")
        var diagScore = (geo.diagonalEnergyRatio - 0.20f).coerceAtLeast(0f) * 1.45f
        if (actionLabel > 0.55f) diagScore += 0.22f
        val diagTransform = GuideTransform(flipHorizontal = !geo.dominantDiagonalPositive)
        raw[CompositionRule.DIAGONALS_TRIANGLES.ordinal] = diagScore.coerceIn(0f, 1f)
        reasons[CompositionRule.DIAGONALS_TRIANGLES.ordinal] = "Dynamic diagonals · Triangles"

        // 5. Leading Lines: paired opposing diagonals converging toward upper center
        val roadLabel = labelScore("road", "street", "path", "highway", "rail", "bridge", "corridor", "tunnel", "alley", "hall")
        var linesScore = (geo.convergingLinesScore - 0.18f).coerceAtLeast(0f) * 1.50f
        if (roadLabel > 0.55f) linesScore += 0.28f * roadLabel
        raw[CompositionRule.LEADING_LINES.ordinal] = linesScore.coerceIn(0f, 1f)
        reasons[CompositionRule.LEADING_LINES.ordinal] = "Converging perspective · Leading Lines"

        // 6. Frame in Frame: dark natural outer border surrounding brighter interior
        val frameLabel = labelScore("door", "window", "arch", "gate", "mirror", "frame")
        var frameScore = (geo.borderFrameContrast - 0.22f).coerceAtLeast(0f) * 1.35f
        if (frameLabel > 0.55f) frameScore += 0.30f * frameLabel
        raw[CompositionRule.FRAME_IN_FRAME.ordinal] = frameScore.coerceIn(0f, 1f)
        reasons[CompositionRule.FRAME_IN_FRAME.ordinal] = "Natural border · Frame in Frame"

        // 7. Golden Ratio (Phi): calm scenes with phi-aligned horizon (~0.38 or ~0.62)
        val phiDist = minOf(abs(geo.horizonY - 0.382f), abs(geo.horizonY - 0.618f))
        var phiScore = 0.24f
        if (geo.horizonStrength > 0.32f && phiDist < 0.08f) {
            phiScore += 0.48f
        } else if (archLabel > 0.55f && geo.bilateralSymmetry < 0.65f) {
            phiScore += 0.34f
        }
        raw[CompositionRule.GOLDEN_RATIO.ordinal] = phiScore.coerceIn(0f, 1f)
        reasons[CompositionRule.GOLDEN_RATIO.ordinal] = "Harmonic proportions · Phi Grid"

        // EMA smoothing
        if (!hasHistory) {
            for (i in raw.indices) smoothedScores[i] = raw[i]
            hasHistory = true
            activeRule = CompositionRule.entries[raw.indices.maxByOrNull { raw[it] } ?: 0]
        } else {
            for (i in raw.indices) {
                smoothedScores[i] = smoothedScores[i] + emaAlpha * (raw[i] - smoothedScores[i])
            }
            val bestIdx = smoothedScores.indices.maxByOrNull { smoothedScores[it] } ?: 0
            val challenger = CompositionRule.entries[bestIdx]
            val currentScore = smoothedScores[activeRule.ordinal]
            val challengerScore = smoothedScores[bestIdx]

            if (challenger != activeRule && challengerScore >= currentScore + switchMargin) {
                if (pendingRule == challenger) {
                    pendingCount++
                } else {
                    pendingRule = challenger
                    pendingCount = 1
                }
                if (pendingCount >= requiredDwellFrames) {
                    activeRule = challenger
                    pendingRule = null
                    pendingCount = 0
                }
            } else {
                pendingRule = null
                pendingCount = 0
            }
        }

        val chosenTransform = when (activeRule) {
            CompositionRule.GOLDEN_SPIRAL -> spiralTransform
            CompositionRule.DIAGONALS_TRIANGLES -> diagTransform
            else -> GuideTransform()
        }

        return RuleSuggestion(
            rule = activeRule,
            suggestedTransform = chosenTransform,
            vanishingPointX = geo.estimatedVanishingX,
            vanishingPointY = geo.estimatedVanishingY,
            confidence = smoothedScores[activeRule.ordinal].coerceIn(0f, 1f),
            reason = reasons[activeRule.ordinal]
        )
    }

    /**
     * Selects the Golden Spiral rotation/flip whose focal eye sits closest to the detected subject.
     */
    private fun bestSpiralTransformForTarget(targetX: Float, targetY: Float): GuideTransform {
        val candidates = listOf(
            GuideTransform(0, false, false),
            GuideTransform(1, false, false),
            GuideTransform(2, false, false),
            GuideTransform(3, false, false),
            GuideTransform(0, true, false),
            GuideTransform(1, true, false),
            GuideTransform(2, true, false),
            GuideTransform(3, true, false)
        )
        return candidates.minByOrNull { t ->
            val eye = CompositionGeometry.generate(CompositionRule.GOLDEN_SPIRAL, t).powerPoints.first()
            hypot((eye.x - targetX).toDouble(), (eye.y - targetY).toDouble())
        } ?: GuideTransform()
    }
}
