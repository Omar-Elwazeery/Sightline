package com.sightline.app.ai

import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.PoseCategory
import com.sightline.app.domain.PoseTemplate

data class PoseSuggestion(
    val poseId: String,
    val name: String,
    val reason: String
)

/**
 * Pure-Kotlin offline scene-to-pose recommender ranking the top 3 matching silhouettes
 * from face count, face scale, leading lines, bilateral symmetry, and horizon structure.
 */
object PoseSceneSuggester {

    fun suggest(
        scene: SceneFeatures,
        templates: List<PoseTemplate> = PoseCatalog.ALL
    ): List<PoseSuggestion> {
        if (templates.isEmpty()) return emptyList()
        val geo = scene.geometry
        val byId = templates.associateBy { it.id }

        val picked = mutableListOf<PoseSuggestion>()
        fun addPose(id: String, reason: String) {
            val tpl = byId[id] ?: return
            if (picked.none { it.poseId == tpl.id }) {
                picked.add(PoseSuggestion(tpl.id, tpl.name, reason))
            }
        }

        // 1. Three or more faces -> Group poses first; two faces -> Couples poses first
        if (scene.faces.size >= 3) {
            addPose("group_trio_huddle", "3+ people detected · tight group")
            addPose("group_street_crew", "3+ people detected · editorial stance")
            addPose("group_stair_tier", "3+ people detected · layered levels")
        } else if (scene.faces.size == 2) {
            addPose("couple_side_lean", "2 people detected · natural pairing")
            addPose("couple_back_hug", "2 people detected · warm embrace")
            addPose("couple_walk_together", "2 people detected · candid motion")
        }

        // 2. Strong converging leading lines -> dynamic stride / steps
        if (geo.convergingLinesScore >= 0.25f) {
            addPose("stand_confident_stride", "Matches leading lines")
            addPose("casual_walk_back", "Stride into perspective")
            addPose("seat_steps_side", "Fits architectural steps")
        }

        // 3. Strong bilateral symmetry -> balanced architectural stance
        if (geo.bilateralSymmetry >= 0.68f) {
            addPose("stand_wall_lean", "Balances symmetry")
            addPose("stand_hands_pocket", "Centered editorial stance")
            addPose("portrait_classic_turn", "Clean symmetrical portrait")
        }

        // 4. Close-up single face -> upper-body portrait poses
        val mainFace = scene.faces.maxByOrNull { it.area }
        if (mainFace != null && mainFace.area >= 0.08f) {
            addPose("portrait_classic_turn", "Ideal close-up framing")
            addPose("portrait_chin_rest", "Editorial head & hands")
            addPose("seat_cafe_lean", "Relaxed table portrait")
        }

        // 5. Outdoor / open horizon -> casual standing & curb
        if (geo.horizonStrength >= 0.30f) {
            addPose("stand_sunglasses_reach", "Open horizon · candid look")
            addPose("seat_curb_relaxed", "Low relaxed silhouette")
            addPose("casual_crouch_low", "Dynamic low angle")
        }

        // 6. Balanced defaults to guarantee 3 suggestions
        addPose("stand_confident_stride", "Versatile full-body frame")
        addPose("portrait_classic_turn", "Classic upper-body turn")
        addPose("seat_curb_relaxed", "Natural seated posture")

        // Fallback if custom template list was passed
        for (tpl in templates) {
            if (picked.size >= 3) break
            if (picked.none { it.poseId == tpl.id }) {
                val reason = if (tpl.category == PoseCategory.COUPLES) "Couple framing" else "Suggested pose"
                picked.add(PoseSuggestion(tpl.id, tpl.name, reason))
            }
        }

        return picked.take(3)
    }
}
