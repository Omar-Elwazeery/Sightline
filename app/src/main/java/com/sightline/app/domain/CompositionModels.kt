package com.sightline.app.domain

/**
 * Curated photography composition rules supported by Sightline.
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
 * High-visibility overlay stroke palette.
 */
enum class GuideColor(
    val id: String,
    val argb: Int,
    val displayName: String
) {
    WHITE("white", 0xFFFFFFFF.toInt(), "White"),
    GOLD("gold", 0xFFF5B942.toInt(), "Gold"),
    CYAN("cyan", 0xFF38BDF8.toInt(), "Cyan"),
    CORAL("coral", 0xFFFB7185.toInt(), "Coral"),
    EMERALD("emerald", 0xFF34D399.toInt(), "Emerald");

    fun next(): GuideColor {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }

    companion object {
        fun fromId(id: String?): GuideColor =
            entries.firstOrNull { it.id == id } ?: WHITE
    }
}

/**
 * Normalized [0..1] viewfinder crop inside the full screen so grids align with the camera preview
 * rather than covering dark top/bottom OEM camera toolbars.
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

/**
 * Real-time AI rule recommendation emitted by the offline scene pipeline.
 */
data class RuleSuggestion(
    val rule: CompositionRule,
    val suggestedTransform: GuideTransform = GuideTransform(),
    val vanishingPointX: Float = 0.5f,
    val vanishingPointY: Float = 0.382f,
    val confidence: Float,
    val reason: String
)

/**
 * Real-time framing alignment feedback against the currently active rule.
 */
data class AlignmentFeedback(
    val lockScore: Float = 0f,
    val isLocked: Boolean = false,
    val activeTargetX: Float? = null,
    val activeTargetY: Float? = null,
    val subjectX: Float? = null,
    val subjectY: Float? = null,
    val nudgeDx: Float = 0f,
    val nudgeDy: Float = 0f,
    val symmetryPercent: Int? = null,
    val detectedHorizonY: Float? = null
)

/**
 * Single source of truth shared between MainActivity, Overlay Service, GridView, and Floating Pill.
 */
data class OverlayState(
    val isOverlayRunning: Boolean = false,
    val activeRule: CompositionRule = CompositionRule.RULE_OF_THIRDS,
    val transform: GuideTransform = GuideTransform(),
    val opacity: Float = 0.70f,
    val strokeWidthDp: Float = 1.4f,
    val guideColor: GuideColor = GuideColor.WHITE,
    val viewfinderBounds: ViewfinderBounds = ViewfinderBounds.RATIO_4_3,
    val autoFitViewfinder: Boolean = true,
    val isResizeMode: Boolean = false,
    val showHorizonLevel: Boolean = true,
    val horizonTiltDegrees: Float = 0f,
    val isHorizonLevel: Boolean = false,
    val hapticLockEnabled: Boolean = true,
    val aiSuggestEnabled: Boolean = false,
    val autoApplySuggestions: Boolean = false,
    val vanishingPointX: Float = 0.5f,
    val vanishingPointY: Float = 0.382f,
    val currentSuggestion: RuleSuggestion? = null,
    val alignmentFeedback: AlignmentFeedback = AlignmentFeedback()
)
