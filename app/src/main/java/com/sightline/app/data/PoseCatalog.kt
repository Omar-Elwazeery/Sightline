package com.sightline.app.data

import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.PoseCategory
import com.sightline.app.domain.PoseFigure
import com.sightline.app.domain.PoseJoint
import com.sightline.app.domain.PoseTemplate

/**
 * Clean-room library of 22 original vector silhouette poses across 6 categories (incl. Couples & Groups).
 */
object PoseCatalog {

    private val FULL_BODY_EDGES: List<Pair<PoseJoint, PoseJoint>> = listOf(
        PoseJoint.LEFT_SHOULDER to PoseJoint.RIGHT_SHOULDER,
        PoseJoint.LEFT_SHOULDER to PoseJoint.LEFT_ELBOW,
        PoseJoint.LEFT_ELBOW to PoseJoint.LEFT_WRIST,
        PoseJoint.RIGHT_SHOULDER to PoseJoint.RIGHT_ELBOW,
        PoseJoint.RIGHT_ELBOW to PoseJoint.RIGHT_WRIST,
        PoseJoint.LEFT_SHOULDER to PoseJoint.LEFT_HIP,
        PoseJoint.RIGHT_SHOULDER to PoseJoint.RIGHT_HIP,
        PoseJoint.LEFT_HIP to PoseJoint.RIGHT_HIP,
        PoseJoint.LEFT_HIP to PoseJoint.LEFT_KNEE,
        PoseJoint.LEFT_KNEE to PoseJoint.LEFT_ANKLE,
        PoseJoint.RIGHT_HIP to PoseJoint.RIGHT_KNEE,
        PoseJoint.RIGHT_KNEE to PoseJoint.RIGHT_ANKLE
    )

    private val UPPER_BODY_EDGES: List<Pair<PoseJoint, PoseJoint>> = listOf(
        PoseJoint.LEFT_SHOULDER to PoseJoint.RIGHT_SHOULDER,
        PoseJoint.LEFT_SHOULDER to PoseJoint.LEFT_ELBOW,
        PoseJoint.LEFT_ELBOW to PoseJoint.LEFT_WRIST,
        PoseJoint.RIGHT_SHOULDER to PoseJoint.RIGHT_ELBOW,
        PoseJoint.RIGHT_ELBOW to PoseJoint.RIGHT_WRIST,
        PoseJoint.LEFT_SHOULDER to PoseJoint.LEFT_HIP,
        PoseJoint.RIGHT_SHOULDER to PoseJoint.RIGHT_HIP,
        PoseJoint.LEFT_HIP to PoseJoint.RIGHT_HIP
    )

    val ALL: List<PoseTemplate> = listOf(
        // Portrait (3)
        PoseTemplate(
            id = "portrait_classic_turn",
            name = "Editorial Turn",
            category = PoseCategory.PORTRAIT,
            headRadius = 0.068f,
            silhouetteSegments = UPPER_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.48f, 0.25f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.36f, 0.40f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.62f, 0.43f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.32f, 0.58f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.66f, 0.60f),
                PoseJoint.LEFT_WRIST to NormPoint(0.42f, 0.72f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.55f, 0.72f),
                PoseJoint.LEFT_HIP to NormPoint(0.41f, 0.78f),
                PoseJoint.RIGHT_HIP to NormPoint(0.59f, 0.78f)
            )
        ),
        PoseTemplate(
            id = "portrait_chin_rest",
            name = "Hand at Chin",
            category = PoseCategory.PORTRAIT,
            headRadius = 0.072f,
            silhouetteSegments = UPPER_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.52f, 0.27f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.35f, 0.43f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.65f, 0.44f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.31f, 0.62f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.66f, 0.60f),
                PoseJoint.LEFT_WRIST to NormPoint(0.48f, 0.36f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.56f, 0.74f),
                PoseJoint.LEFT_HIP to NormPoint(0.40f, 0.80f),
                PoseJoint.RIGHT_HIP to NormPoint(0.60f, 0.80f)
            )
        ),
        PoseTemplate(
            id = "portrait_over_shoulder",
            name = "Over Shoulder",
            category = PoseCategory.PORTRAIT,
            headRadius = 0.068f,
            silhouetteSegments = UPPER_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.44f, 0.26f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.39f, 0.41f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.64f, 0.45f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.35f, 0.60f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.67f, 0.63f),
                PoseJoint.LEFT_WRIST to NormPoint(0.38f, 0.75f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.62f, 0.76f),
                PoseJoint.LEFT_HIP to NormPoint(0.42f, 0.79f),
                PoseJoint.RIGHT_HIP to NormPoint(0.60f, 0.79f)
            )
        ),

        // Standing (4)
        PoseTemplate(
            id = "stand_confident_stride",
            name = "Natural Stride",
            category = PoseCategory.STANDING,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.16f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.41f, 0.26f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.59f, 0.27f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.37f, 0.40f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.63f, 0.40f),
                PoseJoint.LEFT_WRIST to NormPoint(0.35f, 0.52f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.61f, 0.51f),
                PoseJoint.LEFT_HIP to NormPoint(0.44f, 0.50f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.50f),
                PoseJoint.LEFT_KNEE to NormPoint(0.41f, 0.68f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.58f, 0.68f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.37f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.62f, 0.85f)
            )
        ),
        PoseTemplate(
            id = "stand_wall_lean",
            name = "Wall Lean",
            category = PoseCategory.STANDING,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.47f, 0.17f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.38f, 0.27f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.56f, 0.28f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.34f, 0.41f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.61f, 0.40f),
                PoseJoint.LEFT_WRIST to NormPoint(0.44f, 0.48f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.54f, 0.49f),
                PoseJoint.LEFT_HIP to NormPoint(0.41f, 0.51f),
                PoseJoint.RIGHT_HIP to NormPoint(0.54f, 0.51f),
                PoseJoint.LEFT_KNEE to NormPoint(0.44f, 0.69f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.58f, 0.68f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.44f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.51f, 0.86f)
            )
        ),
        PoseTemplate(
            id = "stand_hands_pocket",
            name = "Hands in Pockets",
            category = PoseCategory.STANDING,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.51f, 0.16f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.40f, 0.26f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.60f, 0.26f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.34f, 0.39f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.66f, 0.39f),
                PoseJoint.LEFT_WRIST to NormPoint(0.42f, 0.51f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.58f, 0.51f),
                PoseJoint.LEFT_HIP to NormPoint(0.43f, 0.50f),
                PoseJoint.RIGHT_HIP to NormPoint(0.57f, 0.50f),
                PoseJoint.LEFT_KNEE to NormPoint(0.43f, 0.68f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.57f, 0.68f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.44f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.57f, 0.86f)
            )
        ),
        PoseTemplate(
            id = "stand_sunglasses_reach",
            name = "Frame Sunglasses",
            category = PoseCategory.STANDING,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.17f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.40f, 0.27f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.60f, 0.27f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.33f, 0.38f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.65f, 0.40f),
                PoseJoint.LEFT_WRIST to NormPoint(0.46f, 0.19f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.62f, 0.52f),
                PoseJoint.LEFT_HIP to NormPoint(0.43f, 0.51f),
                PoseJoint.RIGHT_HIP to NormPoint(0.57f, 0.51f),
                PoseJoint.LEFT_KNEE to NormPoint(0.42f, 0.69f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.58f, 0.69f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.41f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.59f, 0.86f)
            )
        ),

        // Seated (3)
        PoseTemplate(
            id = "seat_curb_relaxed",
            name = "Curb Sit",
            category = PoseCategory.SEATED,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.49f, 0.22f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.40f, 0.33f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.58f, 0.33f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.36f, 0.46f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.62f, 0.46f),
                PoseJoint.LEFT_WRIST to NormPoint(0.43f, 0.57f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.55f, 0.57f),
                PoseJoint.LEFT_HIP to NormPoint(0.42f, 0.58f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.58f),
                PoseJoint.LEFT_KNEE to NormPoint(0.39f, 0.67f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.61f, 0.64f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.41f, 0.84f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.59f, 0.82f)
            )
        ),
        PoseTemplate(
            id = "seat_cafe_lean",
            name = "Cafe Forward Lean",
            category = PoseCategory.SEATED,
            silhouetteSegments = UPPER_BODY_EDGES,
            headRadius = 0.062f,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.25f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.38f, 0.38f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.62f, 0.38f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.35f, 0.56f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.65f, 0.56f),
                PoseJoint.LEFT_WRIST to NormPoint(0.45f, 0.61f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.55f, 0.61f),
                PoseJoint.LEFT_HIP to NormPoint(0.41f, 0.73f),
                PoseJoint.RIGHT_HIP to NormPoint(0.59f, 0.73f)
            )
        ),
        PoseTemplate(
            id = "seat_steps_side",
            name = "Steps Profile",
            category = PoseCategory.SEATED,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.44f, 0.23f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.40f, 0.34f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.54f, 0.35f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.38f, 0.48f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.58f, 0.47f),
                PoseJoint.LEFT_WRIST to NormPoint(0.47f, 0.55f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.56f, 0.56f),
                PoseJoint.LEFT_HIP to NormPoint(0.43f, 0.59f),
                PoseJoint.RIGHT_HIP to NormPoint(0.55f, 0.59f),
                PoseJoint.LEFT_KNEE to NormPoint(0.53f, 0.68f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.64f, 0.66f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.54f, 0.84f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.66f, 0.83f)
            )
        ),

        // Casual (2)
        PoseTemplate(
            id = "casual_crouch_low",
            name = "Low Crouch",
            category = PoseCategory.CASUAL,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.29f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.41f, 0.40f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.59f, 0.40f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.36f, 0.52f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.64f, 0.52f),
                PoseJoint.LEFT_WRIST to NormPoint(0.43f, 0.62f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.57f, 0.62f),
                PoseJoint.LEFT_HIP to NormPoint(0.44f, 0.63f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.63f),
                PoseJoint.LEFT_KNEE to NormPoint(0.37f, 0.68f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.63f, 0.68f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.42f, 0.84f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.58f, 0.84f)
            )
        ),
        PoseTemplate(
            id = "casual_walk_back",
            name = "Look Back Walk",
            category = PoseCategory.CASUAL,
            silhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.45f, 0.17f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.41f, 0.27f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.58f, 0.28f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.36f, 0.41f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.63f, 0.40f),
                PoseJoint.LEFT_WRIST to NormPoint(0.33f, 0.53f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.64f, 0.52f),
                PoseJoint.LEFT_HIP to NormPoint(0.44f, 0.51f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.51f),
                PoseJoint.LEFT_KNEE to NormPoint(0.41f, 0.69f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.59f, 0.68f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.39f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.63f, 0.84f)
            )
        ),

        // Couples (6)
        PoseTemplate(
            id = "couple_back_hug",
            name = "Back Embrace",
            category = PoseCategory.COUPLES,
            headRadius = 0.054f,
            partnerHeadRadius = 0.057f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.54f, 0.21f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.45f, 0.31f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.62f, 0.31f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.42f, 0.43f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.65f, 0.43f),
                PoseJoint.LEFT_WRIST to NormPoint(0.48f, 0.50f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.57f, 0.50f),
                PoseJoint.LEFT_HIP to NormPoint(0.48f, 0.54f),
                PoseJoint.RIGHT_HIP to NormPoint(0.60f, 0.54f),
                PoseJoint.LEFT_KNEE to NormPoint(0.48f, 0.71f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.59f, 0.71f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.48f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.59f, 0.87f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.44f, 0.16f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.34f, 0.27f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.54f, 0.27f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.32f, 0.41f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.58f, 0.40f),
                PoseJoint.LEFT_WRIST to NormPoint(0.47f, 0.48f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.55f, 0.48f),
                PoseJoint.LEFT_HIP to NormPoint(0.38f, 0.52f),
                PoseJoint.RIGHT_HIP to NormPoint(0.50f, 0.52f),
                PoseJoint.LEFT_KNEE to NormPoint(0.38f, 0.70f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.50f, 0.70f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.38f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.49f, 0.87f)
            )
        ),
        PoseTemplate(
            id = "couple_forehead_touch",
            name = "Forehead Close",
            category = PoseCategory.COUPLES,
            headRadius = 0.068f,
            partnerHeadRadius = 0.070f,
            silhouetteSegments = UPPER_BODY_EDGES,
            partnerSilhouetteSegments = UPPER_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.56f, 0.29f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.55f, 0.44f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.76f, 0.46f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.50f, 0.62f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.77f, 0.64f),
                PoseJoint.LEFT_WRIST to NormPoint(0.46f, 0.46f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.68f, 0.76f),
                PoseJoint.LEFT_HIP to NormPoint(0.58f, 0.80f),
                PoseJoint.RIGHT_HIP to NormPoint(0.74f, 0.80f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.44f, 0.27f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.24f, 0.45f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.45f, 0.43f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.23f, 0.63f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.49f, 0.61f),
                PoseJoint.LEFT_WRIST to NormPoint(0.32f, 0.75f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.54f, 0.45f),
                PoseJoint.LEFT_HIP to NormPoint(0.26f, 0.80f),
                PoseJoint.RIGHT_HIP to NormPoint(0.42f, 0.80f)
            )
        ),
        PoseTemplate(
            id = "couple_follow_me",
            name = "Lead the Way",
            category = PoseCategory.COUPLES,
            headRadius = 0.056f,
            partnerHeadRadius = 0.050f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.60f, 0.19f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.51f, 0.29f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.69f, 0.30f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.44f, 0.41f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.73f, 0.43f),
                PoseJoint.LEFT_WRIST to NormPoint(0.43f, 0.49f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.71f, 0.55f),
                PoseJoint.LEFT_HIP to NormPoint(0.54f, 0.53f),
                PoseJoint.RIGHT_HIP to NormPoint(0.66f, 0.53f),
                PoseJoint.LEFT_KNEE to NormPoint(0.52f, 0.70f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.68f, 0.69f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.50f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.70f, 0.85f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.32f, 0.23f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.24f, 0.33f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.40f, 0.33f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.22f, 0.45f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.42f, 0.44f),
                PoseJoint.LEFT_WRIST to NormPoint(0.23f, 0.56f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.43f, 0.49f),
                PoseJoint.LEFT_HIP to NormPoint(0.27f, 0.55f),
                PoseJoint.RIGHT_HIP to NormPoint(0.38f, 0.55f),
                PoseJoint.LEFT_KNEE to NormPoint(0.26f, 0.71f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.39f, 0.71f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.25f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.40f, 0.86f)
            )
        ),
        PoseTemplate(
            id = "couple_side_lean",
            name = "Shoulder Lean",
            category = PoseCategory.COUPLES,
            headRadius = 0.056f,
            partnerHeadRadius = 0.056f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.58f, 0.20f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.51f, 0.30f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.68f, 0.31f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.48f, 0.44f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.71f, 0.44f),
                PoseJoint.LEFT_WRIST to NormPoint(0.48f, 0.54f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.66f, 0.55f),
                PoseJoint.LEFT_HIP to NormPoint(0.53f, 0.54f),
                PoseJoint.RIGHT_HIP to NormPoint(0.66f, 0.54f),
                PoseJoint.LEFT_KNEE to NormPoint(0.53f, 0.71f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.66f, 0.71f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.53f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.65f, 0.87f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.40f, 0.17f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.30f, 0.28f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.50f, 0.28f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.27f, 0.42f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.52f, 0.42f),
                PoseJoint.LEFT_WRIST to NormPoint(0.33f, 0.53f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.54f, 0.49f),
                PoseJoint.LEFT_HIP to NormPoint(0.33f, 0.53f),
                PoseJoint.RIGHT_HIP to NormPoint(0.47f, 0.53f),
                PoseJoint.LEFT_KNEE to NormPoint(0.34f, 0.70f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.46f, 0.70f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.34f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.46f, 0.87f)
            )
        ),
        PoseTemplate(
            id = "couple_walk_together",
            name = "Side-by-Side Walk",
            category = PoseCategory.COUPLES,
            headRadius = 0.054f,
            partnerHeadRadius = 0.056f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.63f, 0.19f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.55f, 0.29f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.72f, 0.30f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.51f, 0.42f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.76f, 0.42f),
                PoseJoint.LEFT_WRIST to NormPoint(0.50f, 0.52f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.75f, 0.53f),
                PoseJoint.LEFT_HIP to NormPoint(0.58f, 0.52f),
                PoseJoint.RIGHT_HIP to NormPoint(0.69f, 0.52f),
                PoseJoint.LEFT_KNEE to NormPoint(0.55f, 0.70f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.71f, 0.69f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.53f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.74f, 0.85f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.36f, 0.16f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.26f, 0.27f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.46f, 0.27f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.23f, 0.41f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.49f, 0.41f),
                PoseJoint.LEFT_WRIST to NormPoint(0.24f, 0.53f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.50f, 0.52f),
                PoseJoint.LEFT_HIP to NormPoint(0.30f, 0.51f),
                PoseJoint.RIGHT_HIP to NormPoint(0.43f, 0.51f),
                PoseJoint.LEFT_KNEE to NormPoint(0.27f, 0.69f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.45f, 0.69f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.25f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.47f, 0.85f)
            )
        ),
        PoseTemplate(
            id = "couple_twirl_look",
            name = "Candid Spin",
            category = PoseCategory.COUPLES,
            headRadius = 0.055f,
            partnerHeadRadius = 0.056f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.61f, 0.20f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.53f, 0.30f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.70f, 0.31f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.47f, 0.24f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.76f, 0.41f),
                PoseJoint.LEFT_WRIST to NormPoint(0.46f, 0.16f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.80f, 0.50f),
                PoseJoint.LEFT_HIP to NormPoint(0.55f, 0.53f),
                PoseJoint.RIGHT_HIP to NormPoint(0.67f, 0.53f),
                PoseJoint.LEFT_KNEE to NormPoint(0.54f, 0.70f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.70f, 0.68f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.54f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.74f, 0.84f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.35f, 0.17f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.25f, 0.28f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.44f, 0.28f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.22f, 0.42f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.45f, 0.22f),
                PoseJoint.LEFT_WRIST to NormPoint(0.28f, 0.52f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.46f, 0.16f),
                PoseJoint.LEFT_HIP to NormPoint(0.29f, 0.52f),
                PoseJoint.RIGHT_HIP to NormPoint(0.41f, 0.52f),
                PoseJoint.LEFT_KNEE to NormPoint(0.28f, 0.70f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.42f, 0.70f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.28f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.43f, 0.87f)
            )
        ),

        // Groups (4 clean-room 3-person silhouettes)
        PoseTemplate(
            id = "group_trio_huddle",
            name = "Trio Huddle",
            category = PoseCategory.GROUPS,
            headRadius = 0.050f,
            partnerHeadRadius = 0.048f,
            silhouetteSegments = UPPER_BODY_EDGES,
            partnerSilhouetteSegments = UPPER_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.25f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.41f, 0.37f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.59f, 0.37f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.35f, 0.50f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.65f, 0.50f),
                PoseJoint.LEFT_WRIST to NormPoint(0.29f, 0.43f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.71f, 0.43f),
                PoseJoint.LEFT_HIP to NormPoint(0.44f, 0.67f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.67f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.28f, 0.31f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.18f, 0.43f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.37f, 0.41f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.16f, 0.57f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.40f, 0.54f),
                PoseJoint.LEFT_WRIST to NormPoint(0.22f, 0.66f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.45f, 0.50f),
                PoseJoint.LEFT_HIP to NormPoint(0.22f, 0.72f),
                PoseJoint.RIGHT_HIP to NormPoint(0.35f, 0.71f)
            ),
            extraFigures = listOf(
                PoseFigure(
                    headRadius = 0.048f,
                    silhouetteSegments = UPPER_BODY_EDGES,
                    joints = mapOf(
                        PoseJoint.NOSE to NormPoint(0.72f, 0.31f),
                        PoseJoint.LEFT_SHOULDER to NormPoint(0.63f, 0.41f),
                        PoseJoint.RIGHT_SHOULDER to NormPoint(0.82f, 0.43f),
                        PoseJoint.LEFT_ELBOW to NormPoint(0.60f, 0.54f),
                        PoseJoint.RIGHT_ELBOW to NormPoint(0.84f, 0.57f),
                        PoseJoint.LEFT_WRIST to NormPoint(0.55f, 0.50f),
                        PoseJoint.RIGHT_WRIST to NormPoint(0.78f, 0.66f),
                        PoseJoint.LEFT_HIP to NormPoint(0.65f, 0.71f),
                        PoseJoint.RIGHT_HIP to NormPoint(0.78f, 0.72f)
                    )
                )
            )
        ),
        PoseTemplate(
            id = "group_street_crew",
            name = "Street Crew",
            category = PoseCategory.GROUPS,
            headRadius = 0.046f,
            partnerHeadRadius = 0.044f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.19f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.42f, 0.29f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.58f, 0.29f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.39f, 0.43f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.61f, 0.43f),
                PoseJoint.LEFT_WRIST to NormPoint(0.44f, 0.53f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.56f, 0.53f),
                PoseJoint.LEFT_HIP to NormPoint(0.44f, 0.52f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.52f),
                PoseJoint.LEFT_KNEE to NormPoint(0.42f, 0.69f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.58f, 0.69f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.41f, 0.86f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.59f, 0.86f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.24f, 0.23f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.16f, 0.33f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.31f, 0.34f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.14f, 0.46f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.33f, 0.46f),
                PoseJoint.LEFT_WRIST to NormPoint(0.19f, 0.55f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.30f, 0.56f),
                PoseJoint.LEFT_HIP to NormPoint(0.19f, 0.55f),
                PoseJoint.RIGHT_HIP to NormPoint(0.29f, 0.55f),
                PoseJoint.LEFT_KNEE to NormPoint(0.18f, 0.71f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.30f, 0.71f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.17f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.31f, 0.87f)
            ),
            extraFigures = listOf(
                PoseFigure(
                    headRadius = 0.044f,
                    silhouetteSegments = FULL_BODY_EDGES,
                    joints = mapOf(
                        PoseJoint.NOSE to NormPoint(0.76f, 0.23f),
                        PoseJoint.LEFT_SHOULDER to NormPoint(0.69f, 0.34f),
                        PoseJoint.RIGHT_SHOULDER to NormPoint(0.84f, 0.33f),
                        PoseJoint.LEFT_ELBOW to NormPoint(0.67f, 0.46f),
                        PoseJoint.RIGHT_ELBOW to NormPoint(0.86f, 0.46f),
                        PoseJoint.LEFT_WRIST to NormPoint(0.70f, 0.56f),
                        PoseJoint.RIGHT_WRIST to NormPoint(0.81f, 0.55f),
                        PoseJoint.LEFT_HIP to NormPoint(0.71f, 0.55f),
                        PoseJoint.RIGHT_HIP to NormPoint(0.81f, 0.55f),
                        PoseJoint.LEFT_KNEE to NormPoint(0.70f, 0.71f),
                        PoseJoint.RIGHT_KNEE to NormPoint(0.82f, 0.71f),
                        PoseJoint.LEFT_ANKLE to NormPoint(0.69f, 0.87f),
                        PoseJoint.RIGHT_ANKLE to NormPoint(0.83f, 0.87f)
                    )
                )
            )
        ),
        PoseTemplate(
            id = "group_friends_laugh",
            name = "Candid Trio",
            category = PoseCategory.GROUPS,
            headRadius = 0.048f,
            partnerHeadRadius = 0.047f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.51f, 0.21f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.43f, 0.31f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.59f, 0.32f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.38f, 0.40f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.64f, 0.42f),
                PoseJoint.LEFT_WRIST to NormPoint(0.32f, 0.34f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.70f, 0.36f),
                PoseJoint.LEFT_HIP to NormPoint(0.45f, 0.54f),
                PoseJoint.RIGHT_HIP to NormPoint(0.57f, 0.54f),
                PoseJoint.LEFT_KNEE to NormPoint(0.44f, 0.71f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.58f, 0.70f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.43f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.60f, 0.86f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.28f, 0.24f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.19f, 0.34f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.35f, 0.34f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.16f, 0.47f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.38f, 0.46f),
                PoseJoint.LEFT_WRIST to NormPoint(0.20f, 0.57f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.43f, 0.44f),
                PoseJoint.LEFT_HIP to NormPoint(0.22f, 0.56f),
                PoseJoint.RIGHT_HIP to NormPoint(0.33f, 0.56f),
                PoseJoint.LEFT_KNEE to NormPoint(0.21f, 0.72f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.34f, 0.72f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.20f, 0.87f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.35f, 0.87f)
            ),
            extraFigures = listOf(
                PoseFigure(
                    headRadius = 0.047f,
                    silhouetteSegments = FULL_BODY_EDGES,
                    joints = mapOf(
                        PoseJoint.NOSE to NormPoint(0.74f, 0.25f),
                        PoseJoint.LEFT_SHOULDER to NormPoint(0.66f, 0.35f),
                        PoseJoint.RIGHT_SHOULDER to NormPoint(0.82f, 0.34f),
                        PoseJoint.LEFT_ELBOW to NormPoint(0.63f, 0.47f),
                        PoseJoint.RIGHT_ELBOW to NormPoint(0.85f, 0.47f),
                        PoseJoint.LEFT_WRIST to NormPoint(0.58f, 0.45f),
                        PoseJoint.RIGHT_WRIST to NormPoint(0.81f, 0.57f),
                        PoseJoint.LEFT_HIP to NormPoint(0.68f, 0.56f),
                        PoseJoint.RIGHT_HIP to NormPoint(0.79f, 0.56f),
                        PoseJoint.LEFT_KNEE to NormPoint(0.67f, 0.72f),
                        PoseJoint.RIGHT_KNEE to NormPoint(0.80f, 0.72f),
                        PoseJoint.LEFT_ANKLE to NormPoint(0.66f, 0.87f),
                        PoseJoint.RIGHT_ANKLE to NormPoint(0.81f, 0.87f)
                    )
                )
            )
        ),
        PoseTemplate(
            id = "group_stair_tier",
            name = "Tiered Group",
            category = PoseCategory.GROUPS,
            headRadius = 0.047f,
            partnerHeadRadius = 0.046f,
            silhouetteSegments = FULL_BODY_EDGES,
            partnerSilhouetteSegments = FULL_BODY_EDGES,
            joints = mapOf(
                PoseJoint.NOSE to NormPoint(0.50f, 0.16f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.42f, 0.26f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.58f, 0.26f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.39f, 0.39f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.61f, 0.39f),
                PoseJoint.LEFT_WRIST to NormPoint(0.43f, 0.49f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.57f, 0.49f),
                PoseJoint.LEFT_HIP to NormPoint(0.44f, 0.49f),
                PoseJoint.RIGHT_HIP to NormPoint(0.56f, 0.49f),
                PoseJoint.LEFT_KNEE to NormPoint(0.43f, 0.65f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.57f, 0.65f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.43f, 0.80f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.57f, 0.80f)
            ),
            partnerJoints = mapOf(
                PoseJoint.NOSE to NormPoint(0.27f, 0.33f),
                PoseJoint.LEFT_SHOULDER to NormPoint(0.19f, 0.43f),
                PoseJoint.RIGHT_SHOULDER to NormPoint(0.35f, 0.44f),
                PoseJoint.LEFT_ELBOW to NormPoint(0.16f, 0.56f),
                PoseJoint.RIGHT_ELBOW to NormPoint(0.37f, 0.56f),
                PoseJoint.LEFT_WRIST to NormPoint(0.21f, 0.65f),
                PoseJoint.RIGHT_WRIST to NormPoint(0.34f, 0.64f),
                PoseJoint.LEFT_HIP to NormPoint(0.22f, 0.64f),
                PoseJoint.RIGHT_HIP to NormPoint(0.33f, 0.64f),
                PoseJoint.LEFT_KNEE to NormPoint(0.20f, 0.77f),
                PoseJoint.RIGHT_KNEE to NormPoint(0.35f, 0.77f),
                PoseJoint.LEFT_ANKLE to NormPoint(0.21f, 0.90f),
                PoseJoint.RIGHT_ANKLE to NormPoint(0.34f, 0.90f)
            ),
            extraFigures = listOf(
                PoseFigure(
                    headRadius = 0.046f,
                    silhouetteSegments = FULL_BODY_EDGES,
                    joints = mapOf(
                        PoseJoint.NOSE to NormPoint(0.73f, 0.33f),
                        PoseJoint.LEFT_SHOULDER to NormPoint(0.65f, 0.44f),
                        PoseJoint.RIGHT_SHOULDER to NormPoint(0.81f, 0.43f),
                        PoseJoint.LEFT_ELBOW to NormPoint(0.63f, 0.56f),
                        PoseJoint.RIGHT_ELBOW to NormPoint(0.84f, 0.56f),
                        PoseJoint.LEFT_WRIST to NormPoint(0.66f, 0.64f),
                        PoseJoint.RIGHT_WRIST to NormPoint(0.79f, 0.65f),
                        PoseJoint.LEFT_HIP to NormPoint(0.67f, 0.64f),
                        PoseJoint.RIGHT_HIP to NormPoint(0.78f, 0.64f),
                        PoseJoint.LEFT_KNEE to NormPoint(0.65f, 0.77f),
                        PoseJoint.RIGHT_KNEE to NormPoint(0.80f, 0.77f),
                        PoseJoint.LEFT_ANKLE to NormPoint(0.66f, 0.90f),
                        PoseJoint.RIGHT_ANKLE to NormPoint(0.79f, 0.90f)
                    )
                )
            )
        )
    )

    fun byId(id: String?): PoseTemplate? = ALL.firstOrNull { it.id == id }

    fun nextAfter(currentId: String?): PoseTemplate {
        val idx = ALL.indexOfFirst { it.id == currentId }
        return ALL[(idx + 1) % ALL.size]
    }

    fun previousBefore(currentId: String?): PoseTemplate {
        val idx = ALL.indexOfFirst { it.id == currentId }
        val prev = if (idx <= 0) ALL.lastIndex else idx - 1
        return ALL[prev]
    }
}
