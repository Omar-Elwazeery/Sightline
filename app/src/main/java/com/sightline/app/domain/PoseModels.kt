package com.sightline.app.domain

/**
 * Canonical 13-joint skeleton model for offline pose guidance and sculpted silhouette rendering.
 */
enum class PoseJoint {
    NOSE,
    LEFT_SHOULDER,
    RIGHT_SHOULDER,
    LEFT_ELBOW,
    RIGHT_ELBOW,
    LEFT_WRIST,
    RIGHT_WRIST,
    LEFT_HIP,
    RIGHT_HIP,
    LEFT_KNEE,
    RIGHT_KNEE,
    LEFT_ANKLE,
    RIGHT_ANKLE
}

data class LimbSegment(
    val id: String,
    val a: PoseJoint,
    val b: PoseJoint,
    val cueName: String
)

enum class PoseCategory(val label: String) {
    COUPLES("Couples"),
    GROUPS("Groups"),
    PORTRAIT("Portrait"),
    STANDING("Standing"),
    SEATED("Seated"),
    CASUAL("Casual")
}

/**
 * Interactive drag + pinch transform applied to pose templates in normalized viewfinder coordinates.
 */
data class PoseTransform(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f
) {
    fun mapPoint(p: NormPoint): NormPoint = NormPoint(
        x = ((p.x - 0.5f) * scale + 0.5f + offsetX).coerceIn(0.02f, 0.98f),
        y = ((p.y - 0.5f) * scale + 0.5f + offsetY).coerceIn(0.02f, 0.98f)
    )
}

data class PoseFigure(
    val joints: Map<PoseJoint, NormPoint>,
    val silhouetteSegments: List<Pair<PoseJoint, PoseJoint>>,
    val headRadius: Float = 0.050f
)

data class PoseTemplate(
    val id: String,
    val name: String,
    val category: PoseCategory,
    val joints: Map<PoseJoint, NormPoint>,
    val silhouetteSegments: List<Pair<PoseJoint, PoseJoint>>,
    val headRadius: Float = 0.055f,
    val partnerJoints: Map<PoseJoint, NormPoint>? = null,
    val partnerSilhouetteSegments: List<Pair<PoseJoint, PoseJoint>> = emptyList(),
    val partnerHeadRadius: Float = 0.052f,
    val extraFigures: List<PoseFigure> = emptyList()
)

object PoseSkeletonSpec {
    val LIMB_SEGMENTS: List<LimbSegment> = listOf(
        LimbSegment("shoulders", PoseJoint.LEFT_SHOULDER, PoseJoint.RIGHT_SHOULDER, "shoulders"),
        LimbSegment("arm.l", PoseJoint.LEFT_SHOULDER, PoseJoint.LEFT_ELBOW, "left upper arm"),
        LimbSegment("forearm.l", PoseJoint.LEFT_ELBOW, PoseJoint.LEFT_WRIST, "left forearm"),
        LimbSegment("arm.r", PoseJoint.RIGHT_SHOULDER, PoseJoint.RIGHT_ELBOW, "right upper arm"),
        LimbSegment("forearm.r", PoseJoint.RIGHT_ELBOW, PoseJoint.RIGHT_WRIST, "right forearm"),
        LimbSegment("torso.l", PoseJoint.LEFT_SHOULDER, PoseJoint.LEFT_HIP, "torso"),
        LimbSegment("torso.r", PoseJoint.RIGHT_SHOULDER, PoseJoint.RIGHT_HIP, "torso"),
        LimbSegment("thigh.l", PoseJoint.LEFT_HIP, PoseJoint.LEFT_KNEE, "left leg"),
        LimbSegment("shin.l", PoseJoint.LEFT_KNEE, PoseJoint.LEFT_ANKLE, "left shin"),
        LimbSegment("thigh.r", PoseJoint.RIGHT_HIP, PoseJoint.RIGHT_KNEE, "right leg"),
        LimbSegment("shin.r", PoseJoint.RIGHT_KNEE, PoseJoint.RIGHT_ANKLE, "right shin")
    )
}
