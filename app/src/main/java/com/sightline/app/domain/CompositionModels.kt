package com.sightline.app.domain

/**
 * Plain-English shooting modes for the live framing coach.
 */
enum class CoachMode(
    val id: String,
    val label: String,
    val hint: String
) {
    AUTO("auto", "Auto", "Detects people, horizons, symmetry, or close-up objects"),
    PORTRAIT("portrait", "Portrait", "Guides eye placement, headroom, and distance"),
    LANDSCAPE("landscape", "Landscape", "Levels the horizon and balances sky vs ground"),
    CENTER("center", "Center", "Aligns symmetry, doorways, and centered subjects"),
    OBJECT("object", "Object", "Places food, pets, or products on natural focal points"),
    POSE("pose", "Pose", "Matches live body posture to a silhouette guide");

    companion object {
        fun fromId(id: String?): CoachMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class CoachStatus {
    SEARCHING,
    ADJUST,
    LOCKED
}

data class NormBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class ManualFrameTarget(
    val center: NormPoint,
    val box: NormBox,
    val suggestedZoomRatio: Float
)

data class HuntRecommendation(
    val subjectPoint: NormPoint,
    val box: NormBox,
    val suggestedZoomRatio: Float,
    val styleTag: String,
    val headline: String,
    val predictedScore: Int? = null
)

data class PoseSegmentFeedback(
    val segmentId: String,
    val aligned: Boolean,
    val angleErrorDeg: Float
)

data class PoseMatchResult(
    val poseId: String,
    val score: Int,
    val segments: List<PoseSegmentFeedback>,
    val headlineCue: String,
    val isLocked: Boolean
)

/**
 * Live directional instruction & optical rangefinder coordinates emitted by FramingCoachEngine.
 */
data class CoachingInstruction(
    val status: CoachStatus = CoachStatus.SEARCHING,
    val headline: String = "Point at your subject",
    val modeTag: String = "Auto",
    val subjectPoint: NormPoint? = null,
    val targetPoint: NormPoint? = null,
    val trackedBox: NormBox? = null,
    val isSubjectPinned: Boolean = false,
    val horizonCurrentY: Float? = null,
    val horizonTargetY: Float? = null,
    val lockProgress: Float = 0f,
    val suggestedRule: CompositionRule = CompositionRule.RULE_OF_THIRDS,
    val suggestedZoomRatio: Float? = null,
    val shotScore: Int? = null,
    val systemOneHint: String? = null
)

enum class DiagnosticKind {
    STRENGTH,
    FIX
}

data class PhotoDiagnostic(
    val kind: DiagnosticKind,
    val title: String,
    val detail: String
)

data class PhotoSubScores(
    val composition: Int,
    val aesthetics: Int,
    val lightAndColor: Int,
    val technical: Int
)

data class AutoDevelopSuggestion(
    val lookId: String,
    val lookLabel: String,
    val lookIntensity: Float = 0.75f,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val sharpen: Float = 0f,
    val summary: String = ""
)

data class PhotoScoreReport(
    val overallScore: Int,
    val tierLabel: String,
    val confidence: Float,
    val subScores: PhotoSubScores,
    val bestRule: CompositionRule,
    val salientBox: NormBox? = null,
    val diagnostics: List<PhotoDiagnostic> = emptyList(),
    val autoDevelop: AutoDevelopSuggestion? = null,
    val isNeuralBacked: Boolean = false
)

/**
 * Curated photography composition rules rendered subtly as optical guides.
 */
enum class CompositionRule(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val supportsTransform: Boolean,
    val description: String
) {
    RULE_OF_THIRDS(
        id = "rule_of_thirds",
        displayName = "Rule of Thirds",
        shortLabel = "3rds",
        supportsTransform = false,
        description = "Balanced 3x3 grid with four power-point intersections for portraits and landscapes."
    ),
    GOLDEN_RATIO(
        id = "golden_ratio",
        displayName = "Golden Ratio (Phi)",
        shortLabel = "Phi",
        supportsTransform = false,
        description = "Harmonic 1 : 0.618 : 1 grid with tighter center intersections for editorial framing."
    ),
    GOLDEN_SPIRAL(
        id = "golden_spiral",
        displayName = "Golden Spiral",
        shortLabel = "Spiral",
        supportsTransform = true,
        description = "Fibonacci curve guiding the viewer's eye toward the focal point; rotatable and flippable."
    ),
    CENTER_SYMMETRY(
        id = "center_symmetry",
        displayName = "Center Symmetry",
        shortLabel = "Sym",
        supportsTransform = false,
        description = "Vertical and horizontal center axes for architecture, reflections, and portraits."
    ),
    DIAGONALS_TRIANGLES(
        id = "diagonals_triangles",
        displayName = "Dynamic Triangles",
        shortLabel = "Tri",
        supportsTransform = true,
        description = "Main diagonal with perpendicular altitudes for action, stairs, and dynamic angles."
    ),
    LEADING_LINES(
        id = "leading_lines",
        displayName = "Leading Lines",
        shortLabel = "Lines",
        supportsTransform = false,
        description = "Perspective rays anchored to a horizon and vanishing point for roads and corridors."
    ),
    FRAME_IN_FRAME(
        id = "frame_in_frame",
        displayName = "Frame in Frame",
        shortLabel = "Frame",
        supportsTransform = false,
        description = "Golden inner frame and headroom guide for doorways, windows, and clean borders."
    );

    companion object {
        fun fromId(id: String?): CompositionRule =
            entries.firstOrNull { it.id == id } ?: RULE_OF_THIRDS
    }
}

/**
 * Orientation transform applied to asymmetric guides (Golden Spiral, Dynamic Triangles).
 */
data class GuideTransform(
    val rotationQuarterTurns: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
) {
    fun normalized(): GuideTransform = copy(
        rotationQuarterTurns = ((rotationQuarterTurns % 4) + 4) % 4
    )

    fun nextVariant(rule: CompositionRule): GuideTransform {
        return when (rule) {
            CompositionRule.GOLDEN_SPIRAL -> {
                val n = normalized()
                val nextTurn = (n.rotationQuarterTurns + 1) % 4
                if (nextTurn == 0) {
                    GuideTransform(0, !n.flipHorizontal, false)
                } else {
                    GuideTransform(nextTurn, n.flipHorizontal, n.flipVertical)
                }
            }
            CompositionRule.DIAGONALS_TRIANGLES -> {
                GuideTransform(0, !flipHorizontal, false)
            }
            else -> this
        }
    }
}

/**
 * Normalized [0..1] viewfinder crop inside the full screen so HUD & guides align with the
 * camera preview rather than covering dark top/bottom OEM camera toolbars.
 */
data class ViewfinderBounds(
    val leftFraction: Float = 0f,
    val topFraction: Float = 0.12f,
    val rightFraction: Float = 1f,
    val bottomFraction: Float = 0.80f
) {
    fun clamped(): ViewfinderBounds {
        val l = leftFraction.coerceIn(0f, 0.45f)
        val t = topFraction.coerceIn(0f, 0.45f)
        val r = rightFraction.coerceIn(l + 0.35f, 1f)
        val b = bottomFraction.coerceIn(t + 0.30f, 1f)
        return ViewfinderBounds(l, t, r, b)
    }

    val widthFraction: Float get() = (rightFraction - leftFraction).coerceAtLeast(0.1f)
    val heightFraction: Float get() = (bottomFraction - topFraction).coerceAtLeast(0.1f)

    companion object {
        val FULL_SCREEN = ViewfinderBounds(0f, 0f, 1f, 1f)
        val RATIO_4_3 = ViewfinderBounds(0f, 0.13f, 1f, 0.79f)
        val RATIO_16_9 = ViewfinderBounds(0f, 0.06f, 1f, 0.88f)
        val SQUARE_1_1 = ViewfinderBounds(0f, 0.22f, 1f, 0.72f)
    }
}

enum class AspectPreset(val label: String, val bounds: ViewfinderBounds) {
    RATIO_4_3("4:3", ViewfinderBounds.RATIO_4_3),
    RATIO_16_9("16:9", ViewfinderBounds.RATIO_16_9),
    SQUARE_1_1("1:1", ViewfinderBounds.SQUARE_1_1),
    FULL("Full", ViewfinderBounds.FULL_SCREEN)
}

data class OverlayState(
    val isOverlayRunning: Boolean = false,
    val coachMode: CoachMode = CoachMode.AUTO,
    val showGuideLines: Boolean = true,
    val activeRule: CompositionRule = CompositionRule.RULE_OF_THIRDS,
    val transform: GuideTransform = GuideTransform(),
    val opacity: Float = 0.32f,
    val strokeWidthDp: Float = 1.0f,
    val viewfinderBounds: ViewfinderBounds = ViewfinderBounds.RATIO_4_3,
    val autoFitViewfinder: Boolean = true,
    val isResizeMode: Boolean = false,
    val isSubjectPickMode: Boolean = false,
    val pendingPinPoint: NormPoint? = null,
    val clearPinNonce: Int = 0,
    val showHorizonLevel: Boolean = true,
    val horizonTiltDegrees: Float = 0f,
    val isHorizonLevel: Boolean = false,
    val deviceOrientationDegrees: Int = 0,
    val hapticLockEnabled: Boolean = true,
    val aiSuggestEnabled: Boolean = false,
    val vanishingPointX: Float = 0.5f,
    val vanishingPointY: Float = 0.382f,
    val coaching: CoachingInstruction = CoachingInstruction(),
    val isManualFrameMode: Boolean = false,
    val activeManualFrame: ManualFrameTarget? = null,
    val pendingHuntNonce: Int = 0,
    val activePoseId: String? = null,
    val poseOpacity: Float = 0.45f,
    val poseTransform: PoseTransform = PoseTransform(),
    val poseResult: PoseMatchResult? = null,
    val beforeScanPath: String? = null,
    /** Chosen scan target box, in the coordinates of the saved before-scan frame. */
    val beforeScanBox: NormBox? = null,
    val isDeviceSteady: Boolean = true,
    val userLockedRule: Boolean = false,
    val ghostMode: Boolean = true,
    val showXPanMatte: Boolean = false,
    val autoZoomEnabled: Boolean = false
)
