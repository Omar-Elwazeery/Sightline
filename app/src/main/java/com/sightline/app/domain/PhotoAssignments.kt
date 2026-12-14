package com.sightline.app.domain

import com.sightline.app.ai.SceneFeatures

data class PhotoAssignment(
    val id: String,
    val title: String,
    val ruleLabel: String,
    val prompt: String,
    val recommendedMode: CoachMode,
    val isSatisfied: (SceneFeatures, CoachingInstruction) -> Boolean
)

/**
 * 10 offline photography composition challenges verified locally from SceneFeatures + Lock status.
 */
object PhotoAssignments {

    val ALL: List<PhotoAssignment> = listOf(
        PhotoAssignment(
            id = "doorway",
            title = "Frame in Frame",
            ruleLabel = "Depth",
            prompt = "Find a doorway, archway, or window framing your subject",
            recommendedMode = CoachMode.CENTER,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.geometry.borderFrameContrast >= 0.25f
            }
        ),
        PhotoAssignment(
            id = "leading_lines",
            title = "Leading Lines",
            ruleLabel = "Perspective",
            prompt = "Align a receding path, street, or hallway toward a focal point",
            recommendedMode = CoachMode.CENTER,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.geometry.convergingLinesScore >= 0.28f
            }
        ),
        PhotoAssignment(
            id = "contrast_shadow",
            title = "Hard Light & Shadow",
            ruleLabel = "Contrast",
            prompt = "Frame a crisp shadow edge or bright subject in directional light",
            recommendedMode = CoachMode.OBJECT,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.geometry.saliencyConcentration >= 0.30f
            }
        ),
        PhotoAssignment(
            id = "symmetry",
            title = "Mirror Symmetry",
            ruleLabel = "Balance",
            prompt = "Center a symmetrical facade, corridor, or reflection (>= 68%)",
            recommendedMode = CoachMode.CENTER,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.geometry.bilateralSymmetry >= 0.68f
            }
        ),
        PhotoAssignment(
            id = "negative_space",
            title = "Negative Space",
            ruleLabel = "Minimalism",
            prompt = "Isolate one clean subject against an uncluttered wall or sky",
            recommendedMode = CoachMode.OBJECT,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED &&
                    (scene.objects.size + scene.faces.size) <= 2 &&
                    scene.geometry.saliencyConcentration >= 0.24f
            }
        ),
        PhotoAssignment(
            id = "diagonals",
            title = "Dynamic Diagonals",
            ruleLabel = "Energy",
            prompt = "Compose stairs, railings, or shadows cutting diagonally across the frame",
            recommendedMode = CoachMode.AUTO,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.geometry.diagonalEnergyRatio >= 0.28f
            }
        ),
        PhotoAssignment(
            id = "portrait_thirds",
            title = "Eye-Line Thirds",
            ruleLabel = "Portrait",
            prompt = "Place a person's eyes on an upper Rule-of-Thirds intersection",
            recommendedMode = CoachMode.PORTRAIT,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.faces.isNotEmpty()
            }
        ),
        PhotoAssignment(
            id = "horizon_landscape",
            title = "True Horizon",
            ruleLabel = "Landscape",
            prompt = "Level the phone and align the horizon on a lower or upper third",
            recommendedMode = CoachMode.LANDSCAPE,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.geometry.horizonStrength >= 0.25f
            }
        ),
        PhotoAssignment(
            id = "close_detail",
            title = "Intimate Detail",
            ruleLabel = "Texture",
            prompt = "Lock onto an everyday object placed cleanly on a power point",
            recommendedMode = CoachMode.OBJECT,
            isSatisfied = { scene, coaching ->
                coaching.status == CoachStatus.LOCKED && scene.objects.isNotEmpty()
            }
        ),
        PhotoAssignment(
            id = "golden_spiral",
            title = "Leading Gaze",
            ruleLabel = "Harmony",
            prompt = "Lock a centered or third-aligned composition with strong visual flow",
            recommendedMode = CoachMode.AUTO,
            isSatisfied = { _, coaching ->
                coaching.status == CoachStatus.LOCKED && coaching.lockProgress >= 0.99f
            }
        )
    )

    fun byId(id: String?): PhotoAssignment? = ALL.firstOrNull { it.id == id }
}
