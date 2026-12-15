package com.sightline.app.ai

import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.PoseJoint
import com.sightline.app.domain.PoseMatchResult
import com.sightline.app.domain.PoseSegmentFeedback
import com.sightline.app.domain.PoseSkeletonSpec
import com.sightline.app.domain.PoseTemplate
import com.sightline.app.domain.PoseTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-Kotlin torso-scale-invariant pose alignment scorer comparing detected body keypoints
 * against a target PoseTemplate and emitting a single actionable plain-English cue.
 */
object PoseAlignmentScorer {

    private const val ALIGNED_TOLERANCE_DEG = 18f
    private const val MAX_PENALTY_DEG = 55f
    private const val LOCK_SCORE_THRESHOLD = 82
    private const val MIN_JOINT_CONFIDENCE = 0.45f

    fun score(
        detected: Map<PoseJoint, NormPoint>,
        template: PoseTemplate,
        confidenceMap: Map<PoseJoint, Float> = emptyMap(),
        transform: PoseTransform = PoseTransform()
    ): PoseMatchResult {
        if (detected.isEmpty()) {
            return PoseMatchResult(
                poseId = template.id,
                score = 0,
                segments = emptyList(),
                headlineCue = "Frame a person",
                isLocked = false
            )
        }

        val primaryMapped = template.joints.mapValues { (_, pt) -> transform.mapPoint(pt) }
        var best = scoreJointMap(detected, template.id, primaryMapped, confidenceMap)
        val partnerRaw = template.partnerJoints
        if (partnerRaw != null) {
            val partnerMapped = partnerRaw.mapValues { (_, pt) -> transform.mapPoint(pt) }
            val partnerResult = scoreJointMap(detected, template.id, partnerMapped, confidenceMap)
            if (partnerResult.score > best.score) best = partnerResult
        }
        for (extra in template.extraFigures) {
            if (extra.joints.isEmpty()) continue
            val mapped = extra.joints.mapValues { (_, pt) -> transform.mapPoint(pt) }
            val res = scoreJointMap(detected, template.id, mapped, confidenceMap)
            if (res.score > best.score) best = res
        }
        return best
    }

    private fun scoreJointMap(
        detected: Map<PoseJoint, NormPoint>,
        poseId: String,
        targetJoints: Map<PoseJoint, NormPoint>,
        confidenceMap: Map<PoseJoint, Float>
    ): PoseMatchResult {
        fun confident(j: PoseJoint): NormPoint? {
            val pt = detected[j] ?: return null
            val conf = confidenceMap[j] ?: 1f
            return if (conf >= MIN_JOINT_CONFIDENCE) pt else null
        }

        val scaleCue = checkFramingScale(targetJoints, ::confident)

        val feedback = mutableListOf<PoseSegmentFeedback>()
        var weightedScoreSum = 0f
        var visibleCount = 0
        var worstSegmentCue: String? = null
        var worstAngleErr = 0f
        var worstDeltaDeg = 0f

        for (seg in PoseSkeletonSpec.LIMB_SEGMENTS) {
            val ta = targetJoints[seg.a] ?: continue
            val tb = targetJoints[seg.b] ?: continue
            val da = confident(seg.a) ?: continue
            val db = confident(seg.b) ?: continue

            val targetAngle = angleDeg(ta, tb)
            val actualAngle = angleDeg(da, db)
            val signedDiff = shortestAngleDiffDeg(targetAngle, actualAngle)
            val absErr = abs(signedDiff)
            val aligned = absErr <= ALIGNED_TOLERANCE_DEG

            val segScore = when {
                absErr <= ALIGNED_TOLERANCE_DEG -> 1f
                absErr >= MAX_PENALTY_DEG -> 0f
                else -> 1f - (absErr - ALIGNED_TOLERANCE_DEG) / (MAX_PENALTY_DEG - ALIGNED_TOLERANCE_DEG)
            }
            weightedScoreSum += segScore
            visibleCount++

            feedback.add(
                PoseSegmentFeedback(
                    segmentId = seg.id,
                    aligned = aligned,
                    angleErrorDeg = absErr
                )
            )

            if (!aligned && absErr > worstAngleErr) {
                worstAngleErr = absErr
                worstDeltaDeg = signedDiff
                worstSegmentCue = cueForSegment(seg.id, seg.cueName, worstDeltaDeg)
            }
        }

        if (visibleCount < 2) {
            return PoseMatchResult(
                poseId = poseId,
                score = 0,
                segments = feedback,
                headlineCue = "Step back · show torso",
                isLocked = false
            )
        }

        val rawScore = ((weightedScoreSum / visibleCount.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val maxLimbErr = feedback.maxOfOrNull { it.angleErrorDeg } ?: 0f
        val isLocked = rawScore >= LOCK_SCORE_THRESHOLD && scaleCue == null && maxLimbErr <= 28f
        val headline = when {
            isLocked -> "Hold pose · take shot"
            scaleCue != null -> scaleCue
            worstSegmentCue != null -> worstSegmentCue
            else -> "Align to guide ($rawScore%)"
        }

        return PoseMatchResult(
            poseId = poseId,
            score = rawScore,
            segments = feedback,
            headlineCue = headline,
            isLocked = isLocked
        )
    }

    private fun checkFramingScale(
        targetJoints: Map<PoseJoint, NormPoint>,
        confident: (PoseJoint) -> NormPoint?
    ): String? {
        val tSh = midpoint(targetJoints[PoseJoint.LEFT_SHOULDER], targetJoints[PoseJoint.RIGHT_SHOULDER])
        val tHip = midpoint(targetJoints[PoseJoint.LEFT_HIP], targetJoints[PoseJoint.RIGHT_HIP])
        val dSh = midpoint(confident(PoseJoint.LEFT_SHOULDER), confident(PoseJoint.RIGHT_SHOULDER))
        val dHip = midpoint(confident(PoseJoint.LEFT_HIP), confident(PoseJoint.RIGHT_HIP))
        if (tSh == null || tHip == null || dSh == null || dHip == null) return null

        val targetTorso = hypot((tHip.x - tSh.x).toDouble(), (tHip.y - tSh.y).toDouble()).toFloat()
        val actualTorso = hypot((dHip.x - dSh.x).toDouble(), (dHip.y - dSh.y).toDouble()).toFloat()
        if (targetTorso < 0.05f || actualTorso < 0.02f) return null

        val ratio = actualTorso / targetTorso
        return when {
            ratio > 1.38f -> "Step back slightly"
            ratio < 0.65f -> "Move closer"
            else -> null
        }
    }

    private fun cueForSegment(segmentId: String, cueName: String, signedDiffDeg: Float): String {
        return when {
            segmentId.startsWith("arm") || segmentId.startsWith("forearm") -> {
                val side = if (segmentId.endsWith(".l")) "left" else "right"
                if (signedDiffDeg > 0f) "Adjust $side arm" else "Shift $side arm"
            }
            segmentId == "shoulders" -> "Square shoulders"
            segmentId.startsWith("torso") -> "Match torso lean"
            else -> "Adjust $cueName"
        }
    }

    private fun midpoint(a: NormPoint?, b: NormPoint?): NormPoint? = when {
        a != null && b != null -> NormPoint((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
        a != null -> a
        b != null -> b
        else -> null
    }

    private fun angleDeg(a: NormPoint, b: NormPoint): Float =
        (atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble()) * 180.0 / PI).toFloat()

    internal fun shortestAngleDiffDeg(targetDeg: Float, actualDeg: Float): Float {
        var diff = (targetDeg - actualDeg) % 360f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return diff
    }
}
