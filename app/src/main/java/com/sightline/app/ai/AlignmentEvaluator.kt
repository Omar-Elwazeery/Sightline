package com.sightline.app.ai

import com.sightline.app.domain.AlignmentFeedback
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.NormPoint
import kotlin.math.abs
import kotlin.math.hypot

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val eyeLineY: Float get() = top + (bottom - top) * 0.36f
    val area: Float get() = (right - left).coerceAtLeast(0f) * (bottom - top).coerceAtLeast(0f)
}

data class SceneLabel(
    val text: String,
    val confidence: Float
)

data class SceneFeatures(
    val faces: List<NormalizedBox> = emptyList(),
    val labels: List<SceneLabel> = emptyList(),
    val geometry: GeometryFeatures = GeometryFeatures()
)

/**
 * Pure-Kotlin evaluator that compares the detected subject/scene against the active
 * composition rule and outputs lock state, nearest target power point, and nudge vector.
 */
object AlignmentEvaluator {

    private const val LOCK_DISTANCE_THRESHOLD = 0.085f
    private const val NUDGE_MAX_DISTANCE = 0.30f

    fun evaluate(
        activeRule: CompositionRule,
        transform: GuideTransform,
        aspectRatio: Float,
        vanishingX: Float,
        vanishingY: Float,
        scene: SceneFeatures
    ): AlignmentFeedback {
        val primaryFace = scene.faces.maxByOrNull { it.area }
        val subjectX = primaryFace?.centerX
            ?: if (scene.geometry.saliencyConcentration >= 0.25f) scene.geometry.saliencyCentroidX else null
        val subjectY = primaryFace?.eyeLineY
            ?: if (scene.geometry.saliencyConcentration >= 0.25f) scene.geometry.saliencyCentroidY else null

        val symPct = (scene.geometry.bilateralSymmetry * 100f).toInt().coerceIn(0, 100)
        val horizon = if (scene.geometry.horizonStrength >= 0.35f) scene.geometry.horizonY else null

        if (activeRule == CompositionRule.CENTER_SYMMETRY) {
            val sym = scene.geometry.bilateralSymmetry
            val centered = if (subjectX != null) abs(subjectX - 0.5f) <= 0.085f else true
            val isLocked = sym >= 0.72f && centered
            val nudgeDx = if (subjectX != null && abs(subjectX - 0.5f) > 0.06f) 0.5f - subjectX else 0f
            return AlignmentFeedback(
                lockScore = sym,
                isLocked = isLocked,
                activeTargetX = 0.5f,
                activeTargetY = 0.5f,
                subjectX = subjectX,
                subjectY = subjectY,
                nudgeDx = nudgeDx,
                nudgeDy = 0f,
                symmetryPercent = symPct,
                detectedHorizonY = horizon
            )
        }

        if (activeRule == CompositionRule.LEADING_LINES) {
            val score = scene.geometry.convergingLinesScore
            val isLocked = score >= 0.38f && abs(scene.geometry.estimatedVanishingX - vanishingX) <= 0.10f
            return AlignmentFeedback(
                lockScore = (score * 2f).coerceIn(0f, 1f),
                isLocked = isLocked,
                activeTargetX = vanishingX,
                activeTargetY = vanishingY,
                subjectX = subjectX,
                subjectY = subjectY,
                symmetryPercent = null,
                detectedHorizonY = horizon
            )
        }

        if (subjectX == null || subjectY == null) {
            return AlignmentFeedback(
                symmetryPercent = null,
                detectedHorizonY = horizon
            )
        }

        val primitives = CompositionGeometry.generate(
            rule = activeRule,
            transform = transform,
            aspectRatio = aspectRatio,
            vanishingX = vanishingX,
            vanishingY = vanishingY
        )

        val target: NormPoint = primitives.powerPoints.minByOrNull { p ->
            hypot((p.x - subjectX).toDouble(), (p.y - subjectY).toDouble())
        } ?: return AlignmentFeedback(detectedHorizonY = horizon)

        val dist = hypot((target.x - subjectX).toDouble(), (target.y - subjectY).toDouble()).toFloat()
        val lockScore = (1f - (dist / NUDGE_MAX_DISTANCE)).coerceIn(0f, 1f)
        val isLocked = dist <= LOCK_DISTANCE_THRESHOLD

        val nudgeDx = if (!isLocked && dist <= NUDGE_MAX_DISTANCE) target.x - subjectX else 0f
        val nudgeDy = if (!isLocked && dist <= NUDGE_MAX_DISTANCE) target.y - subjectY else 0f

        return AlignmentFeedback(
            lockScore = lockScore,
            isLocked = isLocked,
            activeTargetX = target.x,
            activeTargetY = target.y,
            subjectX = subjectX,
            subjectY = subjectY,
            nudgeDx = nudgeDx,
            nudgeDy = nudgeDy,
            symmetryPercent = null,
            detectedHorizonY = horizon
        )
    }
}
