package com.sightline.app.ai

import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.PoseMatchResult
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin live framing coach with center-aim subject acquisition (never auto-locking random
 * background clutter) + explicit ZNCC patch-pinning support.
 */
class FramingCoachEngine {

    private var smoothedSubjectX: Float? = null
    private var smoothedSubjectY: Float? = null
    private var smoothedBox: NormBox? = null
    private var resolvedAutoMode: CoachMode = CoachMode.OBJECT
    private var pendingAutoMode: CoachMode? = null
    private var pendingAutoCount: Int = 0

    private var lockedBox: NormalizedBox? = null
    private var lockedIsFace: Boolean = false
    private var isUserPinned: Boolean = false
    private var missedFrames: Int = 0
    private var directedMissCount: Int = 0
    private var lockedTargetPoint: NormPoint? = null
    private var lastClearPinNonce: Int = 0
    private var centerOverrideBox: NormalizedBox? = null
    private var centerOverrideCount: Int = 0
    private var activeHuntZoom: Float? = null
    private var activeHuntHeadline: String? = null

    fun reset() {
        smoothedSubjectX = null
        smoothedSubjectY = null
        resolvedAutoMode = CoachMode.OBJECT
        pendingAutoMode = null
        pendingAutoCount = 0
        clearTracking()
    }

    private fun clearTracking() {
        lockedBox = null
        smoothedBox = null
        lockedIsFace = false
        isUserPinned = false
        missedFrames = 0
        directedMissCount = 0
        lockedTargetPoint = null
        centerOverrideBox = null
        centerOverrideCount = 0
        activeHuntZoom = null
        activeHuntHeadline = null
    }

    fun evaluate(
        coachMode: CoachMode,
        scene: SceneFeatures,
        horizonTiltDegrees: Float,
        pendingPinPoint: NormPoint? = null,
        clearPinNonce: Int = 0,
        pinnedPatchBox: NormalizedBox? = null,
        isPatchTrackerActive: Boolean = false,
        activeManualFrame: ManualFrameTarget? = null,
        huntRecommendation: HuntRecommendation? = null,
        poseResult: PoseMatchResult? = null
    ): CoachingInstruction {
        if (clearPinNonce != lastClearPinNonce) {
            clearTracking()
            lastClearPinNonce = clearPinNonce
        }

        val geo = scene.geometry
        if (geo.meanLuma < 18f && scene.faces.isEmpty() && scene.objects.isEmpty() && pinnedPatchBox == null && poseResult == null) {
            smoothedSubjectX = null
            smoothedSubjectY = null
            return CoachingInstruction(
                status = CoachStatus.ADJUST,
                headline = "Too dark",
                modeTag = coachMode.label,
                lockProgress = 0f
            )
        }

        if (huntRecommendation != null) {
            pinFromRecommendation(huntRecommendation)
        } else if (pendingPinPoint != null) {
            activeHuntZoom = null
            activeHuntHeadline = null
            pinFromTap(pendingPinPoint, scene)
        }

        if (activeManualFrame != null) {
            return coachDirectedTarget(
                horizonTiltDegrees = horizonTiltDegrees,
                pinnedPatchBox = pinnedPatchBox,
                isPatchTrackerActive = isPatchTrackerActive,
                modeTag = "Box",
                suggestedZoom = activeManualFrame.suggestedZoomRatio,
                centerHeadline = null
            )
        }

        if (activeHuntZoom != null && isUserPinned && isPatchTrackerActive) {
            return coachDirectedTarget(
                horizonTiltDegrees = horizonTiltDegrees,
                pinnedPatchBox = pinnedPatchBox,
                isPatchTrackerActive = isPatchTrackerActive,
                modeTag = "Hunt",
                suggestedZoom = activeHuntZoom,
                centerHeadline = activeHuntHeadline
            )
        }

        val activeMode = if (coachMode == CoachMode.AUTO) {
            pickAutoMode(scene)
        } else {
            coachMode
        }

        return when (activeMode) {
            CoachMode.PORTRAIT -> coachPortrait(scene, horizonTiltDegrees, pinnedPatchBox, isPatchTrackerActive)
            CoachMode.LANDSCAPE -> coachLandscape(scene, horizonTiltDegrees)
            CoachMode.CENTER -> coachCenter(scene, horizonTiltDegrees, pinnedPatchBox, isPatchTrackerActive)
            CoachMode.POSE -> coachPose(scene, horizonTiltDegrees, poseResult)
            CoachMode.OBJECT, CoachMode.AUTO -> coachObject(scene, horizonTiltDegrees, pinnedPatchBox, isPatchTrackerActive)
        }
    }

    private fun pinFromRecommendation(rec: HuntRecommendation) {
        lockedBox = NormalizedBox(rec.box.left, rec.box.top, rec.box.right, rec.box.bottom)
        lockedIsFace = rec.styleTag == "Portrait"
        isUserPinned = true
        missedFrames = 0
        directedMissCount = 0
        lockedTargetPoint = NormPoint(0.5f, 0.5f)
        smoothedSubjectX = rec.subjectPoint.x
        smoothedSubjectY = rec.subjectPoint.y
        smoothedBox = rec.box
        activeHuntZoom = rec.suggestedZoomRatio
        activeHuntHeadline = rec.headline
    }

    private fun coachDirectedTarget(
        horizonTiltDegrees: Float,
        pinnedPatchBox: NormalizedBox?,
        isPatchTrackerActive: Boolean,
        modeTag: String,
        suggestedZoom: Float?,
        centerHeadline: String?
    ): CoachingInstruction {
        val rawTracked = resolveStickyCandidate(
            candidates = emptyList(),
            asFace = lockedIsFace,
            pinnedPatchBox = pinnedPatchBox,
            isPatchTrackerActive = isPatchTrackerActive
        )
        val tracked = if (rawTracked != null) {
            directedMissCount = 0
            rawTracked
        } else {
            val prev = lockedBox
            val insideInterior = prev != null &&
                prev.centerX in 0.12f..0.88f &&
                prev.centerY in 0.12f..0.88f
            if (insideInterior && directedMissCount < 4) {
                directedMissCount++
                prev
            } else {
                null
            }
        }
        if (tracked == null) {
            smoothedSubjectX = null
            smoothedSubjectY = null
            return CoachingInstruction(
                status = CoachStatus.SEARCHING,
                headline = "Subject out of view",
                modeTag = modeTag,
                isSubjectPinned = true,
                suggestedRule = CompositionRule.CENTER_SYMMETRY,
                suggestedZoomRatio = suggestedZoom
            )
        }

        val (sx, sy) = smoothSubject(tracked.centerX, tracked.centerY)
        val target = NormPoint(0.5f, 0.5f)
        val dist = hypot((target.x - sx).toDouble(), (target.y - sy).toDouble()).toFloat()
        val progress = (1f - dist / 0.30f).coerceIn(0f, 1f)
        val zoomLabel = suggestedZoom?.let { "Zoom ~${"%.1f".format(it)}×" }

        val (status, headline) = when {
            abs(horizonTiltDegrees) > 3.5f -> CoachStatus.ADJUST to "Level phone"
            dist <= 0.085f -> CoachStatus.LOCKED to (zoomLabel ?: "Take the shot")
            else -> CoachStatus.ADJUST to (centerHeadline?.takeIf { dist > 0.25f } ?: directionalMove(dx = target.x - sx, dy = target.y - sy))
        }

        return CoachingInstruction(
            status = status,
            headline = headline,
            modeTag = modeTag,
            subjectPoint = NormPoint(sx, sy),
            targetPoint = target,
            trackedBox = smoothBox(tracked),
            isSubjectPinned = true,
            lockProgress = if (status == CoachStatus.LOCKED) 1f else progress,
            suggestedRule = CompositionRule.CENTER_SYMMETRY,
            suggestedZoomRatio = suggestedZoom
        )
    }

    private fun coachPose(
        scene: SceneFeatures,
        horizonTiltDegrees: Float,
        poseResult: PoseMatchResult?
    ): CoachingInstruction {
        if (poseResult == null) {
            return CoachingInstruction(
                status = CoachStatus.SEARCHING,
                headline = "Frame a person",
                modeTag = "Pose",
                suggestedRule = CompositionRule.CENTER_SYMMETRY
            )
        }
        val face = scene.faces.firstOrNull()
        val status = when {
            poseResult.isLocked && abs(horizonTiltDegrees) <= 3.5f -> CoachStatus.LOCKED
            poseResult.score > 0 -> CoachStatus.ADJUST
            else -> CoachStatus.SEARCHING
        }
        val headline = if (poseResult.isLocked && abs(horizonTiltDegrees) > 3.5f) {
            "Level phone"
        } else {
            poseResult.headlineCue
        }
        return CoachingInstruction(
            status = status,
            headline = headline,
            modeTag = "Pose",
            trackedBox = face?.toNormBox(),
            lockProgress = (poseResult.score / 100f).coerceIn(0f, 1f),
            suggestedRule = CompositionRule.CENTER_SYMMETRY
        )
    }

    private fun pinFromTap(tap: NormPoint, scene: SceneFeatures) {
        val tagged = buildList {
            scene.faces.forEach { add(it to true) }
            scene.objects.forEach { add(it to false) }
        }

        val containing = tagged.filter { (b, _) ->
            tap.x in b.left..b.right && tap.y in b.top..b.bottom
        }.minByOrNull { (b, isFace) -> if (isFace) b.area * 0.8f else b.area }

        val match = containing ?: tagged.minByOrNull { (b, _) ->
            hypot((b.centerX - tap.x).toDouble(), (b.centerY - tap.y).toDouble())
        }?.takeIf { (b, _) ->
            hypot((b.centerX - tap.x).toDouble(), (b.centerY - tap.y).toDouble()) <= 0.22
        }

        if (match != null) {
            lockedBox = match.first
            lockedIsFace = match.second
        } else {
            lockedBox = NormalizedBox(
                left = (tap.x - 0.085f).coerceIn(0f, 0.83f),
                top = (tap.y - 0.075f).coerceIn(0f, 0.85f),
                right = (tap.x + 0.085f).coerceIn(0.17f, 1f),
                bottom = (tap.y + 0.075f).coerceIn(0.15f, 1f)
            )
            lockedIsFace = false
        }
        isUserPinned = true
        missedFrames = 0
        directedMissCount = 0
        lockedTargetPoint = null
        smoothedSubjectX = lockedBox!!.centerX
        smoothedSubjectY = lockedBox!!.centerY
        smoothedBox = lockedBox!!.toNormBox()
    }

    private fun resolveStickyCandidate(
        candidates: List<NormalizedBox>,
        asFace: Boolean,
        pinnedPatchBox: NormalizedBox?,
        isPatchTrackerActive: Boolean
    ): NormalizedBox? {
        // Explicit ZNCC visual patch tracker takes top priority while active
        if (isUserPinned && isPatchTrackerActive) {
            if (pinnedPatchBox != null) {
                lockedBox = pinnedPatchBox
                missedFrames = 0
                return pinnedPatchBox
            }
            // Pinned object is temporarily out of view: do NOT fall back to random clutter!
            return null
        }

        val current = lockedBox
        if (current != null) {
            // Check if user intentionally swung away from old unpinned object to center a new subject
            if (!isUserPinned && !asFace) {
                val oldCenterDist = hypot((current.centerX - 0.5f).toDouble(), (current.centerY - 0.5f).toDouble()).toFloat()
                val deadCenterCand = candidates.minByOrNull {
                    hypot((it.centerX - 0.5f).toDouble(), (it.centerY - 0.5f).toDouble())
                }
                if (oldCenterDist > 0.34f && deadCenterCand != null) {
                    val newDist = hypot((deadCenterCand.centerX - 0.5f).toDouble(), (deadCenterCand.centerY - 0.5f).toDouble()).toFloat()
                    if (newDist <= 0.11f) {
                        centerOverrideCount++
                        centerOverrideBox = deadCenterCand
                        if (centerOverrideCount >= 3) {
                            lockedBox = deadCenterCand
                            lockedTargetPoint = null
                            centerOverrideCount = 0
                            centerOverrideBox = null
                            missedFrames = 0
                            return deadCenterCand
                        }
                    } else {
                        centerOverrideCount = 0
                    }
                } else {
                    centerOverrideCount = 0
                }
            }

            val match = candidates.mapNotNull { cand ->
                val dist = hypot((cand.centerX - current.centerX).toDouble(), (cand.centerY - current.centerY).toDouble()).toFloat()
                val curArea = max(1e-4f, current.area)
                val candArea = max(1e-4f, cand.area)
                val areaRatio = max(curArea, candArea) / min(curArea, candArea)
                if (dist <= 0.24f && areaRatio <= 3.2f) {
                    val score = dist - 0.15f * iou(current, cand)
                    cand to score
                } else {
                    null
                }
            }.minByOrNull { it.second }?.first

            if (match != null) {
                lockedBox = match
                lockedIsFace = asFace
                missedFrames = 0
                return match
            }

            missedFrames++
            val grace = if (isUserPinned) 5 else 2
            if (missedFrames <= grace) {
                return current
            }
            clearTracking()
        }

        if (candidates.isEmpty()) return null

        // Faces are unambiguous: acquire best prominent face directly.
        // Objects in busy scenes: ONLY auto-acquire if centered in the aiming zone (never random clutter!).
        val initial = if (asFace) {
            candidates.maxByOrNull { box ->
                val distFromCenter = hypot((box.centerX - 0.5f).toDouble(), (box.centerY - 0.5f).toDouble()).toFloat()
                val centerWeight = (1f - 1.2f * distFromCenter).coerceIn(0.25f, 1f)
                centerWeight * sqrt(max(1e-4f, box.area))
            }
        } else {
            val aimCandidates = candidates.filter { box ->
                val distFromCenter = hypot((box.centerX - 0.5f).toDouble(), (box.centerY - 0.5f).toDouble()).toFloat()
                val maxAimRadius = if (candidates.size == 1) 0.28f else 0.18f
                distFromCenter <= maxAimRadius && box.area in 0.025f..0.52f
            }
            aimCandidates.minByOrNull { box ->
                hypot((box.centerX - 0.5f).toDouble(), (box.centerY - 0.5f).toDouble())
            }
        } ?: return null

        lockedBox = initial
        lockedIsFace = asFace
        missedFrames = 0
        lockedTargetPoint = null
        return initial
    }

    private fun pickAutoMode(scene: SceneFeatures): CoachMode {
        if (isUserPinned) {
            return if (lockedIsFace) CoachMode.PORTRAIT else CoachMode.OBJECT
        }

        val geo = scene.geometry
        val labels = scene.labels.map { it.text.lowercase() to it.confidence }
        fun hasLabel(vararg keys: String): Boolean =
            labels.any { (t, c) -> c >= 0.55f && keys.any { t.contains(it) } }

        val hasCenteredSubject = scene.objects.any { box ->
            val dist = hypot((box.centerX - 0.5f).toDouble(), (box.centerY - 0.5f).toDouble()).toFloat()
            dist <= 0.24f && box.area in 0.025f..0.46f
        }

        val candidate = when {
            scene.faces.isNotEmpty() -> CoachMode.PORTRAIT
            hasCenteredSubject -> CoachMode.OBJECT
            geo.bilateralSymmetry >= 0.72f || hasLabel("architecture", "corridor", "hallway", "door", "arch", "symmetry") ->
                CoachMode.CENTER
            geo.horizonStrength >= 0.34f || hasLabel("sky", "mountain", "beach", "sea", "sunset", "landscape", "nature") ->
                CoachMode.LANDSCAPE
            else -> CoachMode.OBJECT
        }

        if (candidate == resolvedAutoMode) {
            pendingAutoMode = null
            pendingAutoCount = 0
        } else {
            if (pendingAutoMode == candidate) pendingAutoCount++ else {
                pendingAutoMode = candidate
                pendingAutoCount = 1
            }
            val needed = if (candidate == CoachMode.PORTRAIT || candidate == CoachMode.OBJECT) 1 else 2
            if (pendingAutoCount >= needed) {
                resolvedAutoMode = candidate
                pendingAutoMode = null
                pendingAutoCount = 0
            }
        }
        return resolvedAutoMode
    }

    private fun coachPortrait(
        scene: SceneFeatures,
        tilt: Float,
        pinnedPatchBox: NormalizedBox?,
        isPatchTrackerActive: Boolean
    ): CoachingInstruction {
        val face = resolveStickyCandidate(scene.faces, asFace = true, pinnedPatchBox = pinnedPatchBox, isPatchTrackerActive = isPatchTrackerActive)
        if (face == null) {
            smoothedSubjectX = null
            smoothedSubjectY = null
            return CoachingInstruction(
                status = CoachStatus.SEARCHING,
                headline = if (isUserPinned && isPatchTrackerActive) "Subject out of view" else "Point at a face",
                modeTag = "Portrait",
                isSubjectPinned = isUserPinned,
                suggestedRule = CompositionRule.RULE_OF_THIRDS
            )
        }

        val (sx, sy) = smoothSubject(face.centerX, face.eyeLineY)
        val faceHeight = (face.bottom - face.top).coerceIn(0.01f, 1f)

        val targets = listOf(
            NormPoint(1f / 3f, 1f / 3f),
            NormPoint(2f / 3f, 1f / 3f)
        )
        val target = selectStickyTarget(sx, sy, targets)

        val dist = hypot((target.x - sx).toDouble(), (target.y - sy).toDouble()).toFloat()
        val progress = (1f - dist / 0.28f).coerceIn(0f, 1f)

        val headline: String
        val status: CoachStatus
        when {
            faceHeight > 0.56f -> {
                status = CoachStatus.ADJUST
                headline = "Step back"
            }
            faceHeight < 0.11f -> {
                status = CoachStatus.ADJUST
                headline = "Move closer"
            }
            face.top < 0.05f -> {
                status = CoachStatus.ADJUST
                headline = "Tilt up · headroom"
            }
            abs(tilt) > 3.2f -> {
                status = CoachStatus.ADJUST
                headline = "Level phone"
            }
            dist <= 0.088f -> {
                status = CoachStatus.LOCKED
                headline = "Take the shot"
            }
            else -> {
                status = CoachStatus.ADJUST
                headline = directionalMove(dx = target.x - sx, dy = target.y - sy)
            }
        }

        return CoachingInstruction(
            status = status,
            headline = headline,
            modeTag = "Portrait",
            subjectPoint = NormPoint(sx, sy),
            targetPoint = target,
            trackedBox = smoothBox(face),
            isSubjectPinned = isUserPinned,
            lockProgress = if (status == CoachStatus.LOCKED) 1f else progress,
            suggestedRule = CompositionRule.RULE_OF_THIRDS
        )
    }

    private fun coachLandscape(scene: SceneFeatures, tilt: Float): CoachingInstruction {
        val geo = scene.geometry
        if (abs(tilt) > 2.0f) {
            return CoachingInstruction(
                status = CoachStatus.ADJUST,
                headline = "Level the horizon",
                modeTag = "Landscape",
                horizonCurrentY = if (geo.horizonStrength >= 0.25f) geo.horizonY else null,
                horizonTargetY = 1f / 3f,
                lockProgress = (1f - abs(tilt) / 10f).coerceIn(0f, 0.7f),
                suggestedRule = CompositionRule.RULE_OF_THIRDS
            )
        }

        if (geo.horizonStrength < 0.22f) {
            return CoachingInstruction(
                status = CoachStatus.SEARCHING,
                headline = "Level · Frame the horizon",
                modeTag = "Landscape",
                horizonTargetY = 1f / 3f,
                lockProgress = 0.3f,
                suggestedRule = CompositionRule.RULE_OF_THIRDS
            )
        }

        val curY = geo.horizonY
        val interestDelta = geo.upperRegionInterest - geo.lowerRegionInterest
        val targetY = when {
            interestDelta > 0.08f -> 2f / 3f
            interestDelta < -0.08f -> 1f / 3f
            else -> if (curY <= 0.5f) 1f / 3f else 2f / 3f
        }
        val dy = abs(curY - targetY)
        val inDeadCenter = curY in 0.44f..0.56f

        val (status, headline) = when {
            inDeadCenter -> CoachStatus.ADJUST to if (targetY > 0.5f) "Tilt up · off center" else "Tilt down · off center"
            dy <= 0.075f -> CoachStatus.LOCKED to "Great horizon"
            curY < targetY -> CoachStatus.ADJUST to "Tilt up · favor upper"
            else -> CoachStatus.ADJUST to "Tilt down · favor lower"
        }

        return CoachingInstruction(
            status = status,
            headline = headline,
            modeTag = "Landscape",
            horizonCurrentY = curY,
            horizonTargetY = targetY,
            lockProgress = if (status == CoachStatus.LOCKED) 1f else (1f - dy / 0.25f).coerceIn(0f, 0.9f),
            suggestedRule = CompositionRule.RULE_OF_THIRDS
        )
    }

    private fun coachCenter(
        scene: SceneFeatures,
        tilt: Float,
        pinnedPatchBox: NormalizedBox?,
        isPatchTrackerActive: Boolean
    ): CoachingInstruction {
        val geo = scene.geometry
        val box = if (scene.faces.isNotEmpty() && !(isUserPinned && !lockedIsFace)) {
            resolveStickyCandidate(scene.faces, asFace = true, pinnedPatchBox = pinnedPatchBox, isPatchTrackerActive = isPatchTrackerActive)
        } else if (scene.objects.isNotEmpty() || isPatchTrackerActive) {
            resolveStickyCandidate(scene.objects, asFace = false, pinnedPatchBox = pinnedPatchBox, isPatchTrackerActive = isPatchTrackerActive)
        } else {
            lockedBox
        }

        val rawX = box?.centerX
            ?: if (geo.saliencyConcentration >= 0.24f) geo.saliencyCentroidX else 0.5f
        val rawY = box?.centerY
            ?: if (geo.saliencyConcentration >= 0.24f) geo.saliencyCentroidY else 0.5f
        val (sx, sy) = smoothSubject(rawX, rawY)

        val target = NormPoint(0.5f, 0.5f)
        val dx = target.x - sx
        val symPct = (geo.bilateralSymmetry * 100f).toInt().coerceIn(0, 100)

        val (status, headline) = when {
            abs(tilt) > 2.5f -> CoachStatus.ADJUST to "Level phone"
            abs(dx) > 0.075f -> CoachStatus.ADJUST to if (dx > 0f) "Pan left · center" else "Pan right · center"
            geo.bilateralSymmetry >= 0.68f || (box != null && abs(dx) <= 0.075f) ->
                CoachStatus.LOCKED to "Centered ($symPct%)"
            else -> CoachStatus.ADJUST to "Aim straight"
        }

        return CoachingInstruction(
            status = status,
            headline = headline,
            modeTag = "Center",
            subjectPoint = NormPoint(sx, sy),
            targetPoint = target,
            trackedBox = box?.let { smoothBox(it) },
            isSubjectPinned = isUserPinned,
            lockProgress = if (status == CoachStatus.LOCKED) 1f else geo.bilateralSymmetry.coerceIn(0f, 0.9f),
            suggestedRule = CompositionRule.CENTER_SYMMETRY
        )
    }

    private fun coachObject(
        scene: SceneFeatures,
        tilt: Float,
        pinnedPatchBox: NormalizedBox?,
        isPatchTrackerActive: Boolean
    ): CoachingInstruction {
        val pool = if (isUserPinned && lockedIsFace && scene.faces.isNotEmpty()) {
            scene.faces
        } else {
            scene.objects.ifEmpty { scene.faces }
        }
        val obj = resolveStickyCandidate(pool, asFace = isUserPinned && lockedIsFace, pinnedPatchBox = pinnedPatchBox, isPatchTrackerActive = isPatchTrackerActive)

        if (obj == null) {
            smoothedSubjectX = null
            smoothedSubjectY = null
            val prompt = when {
                isUserPinned && isPatchTrackerActive -> "Subject out of view"
                abs(tilt) > 3.2f -> "Level phone"
                scene.objects.size > 1 -> "Center subject or ◎"
                else -> "Point at subject"
            }
            return CoachingInstruction(
                status = CoachStatus.SEARCHING,
                headline = prompt,
                modeTag = "Object",
                isSubjectPinned = isUserPinned,
                suggestedRule = CompositionRule.RULE_OF_THIRDS
            )
        }

        val (sx, sy) = smoothSubject(obj.centerX, obj.centerY)
        val targets = CompositionGeometry.generate(CompositionRule.RULE_OF_THIRDS).powerPoints
        val target = selectStickyTarget(sx, sy, targets)

        val dist = hypot((target.x - sx).toDouble(), (target.y - sy).toDouble()).toFloat()
        val (status, headline) = when {
            !isUserPinned && obj.area > 0.65f -> CoachStatus.ADJUST to "Step back"
            !isUserPinned && obj.area < 0.020f -> CoachStatus.ADJUST to "Move closer"
            abs(tilt) > 3.5f -> CoachStatus.ADJUST to "Level phone"
            dist <= 0.095f -> CoachStatus.LOCKED to "Take the shot"
            else -> CoachStatus.ADJUST to directionalMove(dx = target.x - sx, dy = target.y - sy)
        }

        return CoachingInstruction(
            status = status,
            headline = headline,
            modeTag = "Object",
            subjectPoint = NormPoint(sx, sy),
            targetPoint = target,
            trackedBox = smoothBox(obj),
            isSubjectPinned = isUserPinned,
            lockProgress = if (status == CoachStatus.LOCKED) 1f else (1f - dist / 0.28f).coerceIn(0f, 0.9f),
            suggestedRule = CompositionRule.RULE_OF_THIRDS
        )
    }

    private fun selectStickyTarget(sx: Float, sy: Float, candidates: List<NormPoint>): NormPoint {
        val best = candidates.minByOrNull { hypot((it.x - sx).toDouble(), (it.y - sy).toDouble()) }
            ?: return NormPoint(1f / 3f, 1f / 3f)
        val current = lockedTargetPoint
        if (current == null || current !in candidates) {
            lockedTargetPoint = best
            return best
        }
        val currentDist = hypot((current.x - sx).toDouble(), (current.y - sy).toDouble()).toFloat()
        val bestDist = hypot((best.x - sx).toDouble(), (best.y - sy).toDouble()).toFloat()
        return if (best != current && bestDist + 0.12f < currentDist) {
            lockedTargetPoint = best
            best
        } else {
            current
        }
    }

    private fun smoothSubject(rawX: Float, rawY: Float): Pair<Float, Float> {
        val prevX = smoothedSubjectX
        val prevY = smoothedSubjectY
        if (prevX == null || prevY == null) {
            smoothedSubjectX = rawX
            smoothedSubjectY = rawY
            return rawX to rawY
        }
        val dist = hypot((rawX - prevX).toDouble(), (rawY - prevY).toDouble()).toFloat()
        if (dist <= 0.012f) {
            return prevX to prevY
        }
        val alpha = if (dist >= 0.12f) 0.65f else 0.35f
        val nx = prevX + alpha * (rawX - prevX)
        val ny = prevY + alpha * (rawY - prevY)
        smoothedSubjectX = nx
        smoothedSubjectY = ny
        return nx to ny
    }

    private fun smoothBox(raw: NormalizedBox): NormBox {
        val prev = smoothedBox
        if (prev == null) {
            return raw.toNormBox().also { smoothedBox = it }
        }
        val maxEdgeDelta = maxOf(
            abs(raw.left - prev.left),
            abs(raw.top - prev.top),
            abs(raw.right - prev.right),
            abs(raw.bottom - prev.bottom)
        )
        if (maxEdgeDelta <= 0.016f) {
            return prev
        }
        val prevCx = (prev.left + prev.right) * 0.5f
        val prevCy = (prev.top + prev.bottom) * 0.5f
        val centerJump = hypot((raw.centerX - prevCx).toDouble(), (raw.centerY - prevCy).toDouble()).toFloat()
        val alpha = if (centerJump >= 0.12f) 0.65f else 0.30f
        return NormBox(
            left = (prev.left + alpha * (raw.left - prev.left)).coerceIn(0f, 1f),
            top = (prev.top + alpha * (raw.top - prev.top)).coerceIn(0f, 1f),
            right = (prev.right + alpha * (raw.right - prev.right)).coerceIn(0f, 1f),
            bottom = (prev.bottom + alpha * (raw.bottom - prev.bottom)).coerceIn(0f, 1f)
        ).also { smoothedBox = it }
    }

    private fun iou(a: NormalizedBox, b: NormalizedBox): Float {
        val ix0 = max(a.left, b.left)
        val iy0 = max(a.top, b.top)
        val ix1 = min(a.right, b.right)
        val iy1 = min(a.bottom, b.bottom)
        val iw = (ix1 - ix0).coerceAtLeast(0f)
        val ih = (iy1 - iy0).coerceAtLeast(0f)
        val inter = iw * ih
        val union = a.area + b.area - inter
        return if (union > 1e-5f) inter / union else 0f
    }

    private fun NormalizedBox.toNormBox(): NormBox = NormBox(left, top, right, bottom)

    companion object {
        fun directionalMove(dx: Float, dy: Float): String {
            val horiz = when {
                dx > 0.055f -> "Pan left"
                dx < -0.055f -> "Pan right"
                else -> null
            }
            val vert = when {
                dy > 0.055f -> "tilt up"
                dy < -0.055f -> "tilt down"
                else -> null
            }
            return when {
                horiz != null && vert != null -> "$horiz · $vert"
                horiz != null -> horiz
                vert != null -> vert.replaceFirstChar { it.uppercase() }
                else -> "Hold steady"
            }
        }
    }
}
