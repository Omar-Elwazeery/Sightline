package com.sightline.app.ai

/**
 * Person-evidence check from whole-frame ML Kit labels (ML Kit has no plain "Person" label).
 * Used to stop the selfie segmenter's foreground mask from turning any near object into "Portrait".
 */
object SubjectLabelJudge {

    val PERSON = setOf("person", "people", "selfie", "smile", "beard", "child", "baby", "eyelash", "team")

    fun tokens(label: String): List<String> =
        label.lowercase().split(' ', '-', '_', ',', '/').filter { it.isNotBlank() }.flatMap { t ->
            if (t.length > 3 && t.endsWith('s')) listOf(t, t.dropLast(1)) else listOf(t)
        }

    fun hasPersonEvidence(labels: List<SceneLabel>, minConfidence: Float = 0.6f): Boolean =
        labels.any { l -> l.confidence >= minConfidence && tokens(l.text).any { it in PERSON } }
}
