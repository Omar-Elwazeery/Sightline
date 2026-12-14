package com.sightline.app.ai

/**
 * Shared normalized vision structures produced by ML Kit / PatchSubjectTracker / GeometryFeatureExtractor
 * and consumed by FramingCoachEngine.
 */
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
    val objects: List<NormalizedBox> = emptyList(),
    val labels: List<SceneLabel> = emptyList(),
    val geometry: GeometryFeatures = GeometryFeatures()
)
