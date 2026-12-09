package com.sightline.app.data

import android.content.Context
import com.sightline.app.domain.AlignmentFeedback
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideColor
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.RuleSuggestion
import com.sightline.app.domain.ViewfinderBounds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

/**
 * Process-wide singleton keeping MainActivity, CompositionOverlayService, Quick Settings Tile,
 * and floating overlay views synchronized with zero IPC overhead.
 */
object OverlayStateHolder {

    @Volatile
    private var prefs: OverlayPreferences? = null

    private val _state = MutableStateFlow(OverlayState())
    val state: StateFlow<OverlayState> = _state.asStateFlow()

    fun init(context: Context): OverlayPreferences {
        val existing = prefs
        if (existing != null) return existing
        return synchronized(this) {
            prefs ?: OverlayPreferences(context).also { loaded ->
                prefs = loaded
                val initial = loaded.loadInitialState()
                _state.update { current ->
                    initial.copy(
                        isOverlayRunning = current.isOverlayRunning,
                        aiSuggestEnabled = current.aiSuggestEnabled,
                        horizonTiltDegrees = current.horizonTiltDegrees,
                        isHorizonLevel = current.isHorizonLevel
                    )
                }
            }
        }
    }

    fun setOverlayRunning(running: Boolean) {
        _state.update {
            if (running) {
                it.copy(isOverlayRunning = true)
            } else {
                it.copy(
                    isOverlayRunning = false,
                    aiSuggestEnabled = false,
                    isResizeMode = false,
                    currentSuggestion = null,
                    alignmentFeedback = AlignmentFeedback()
                )
            }
        }
    }

    fun setRule(rule: CompositionRule) {
        prefs?.saveRule(rule)
        _state.update { it.copy(activeRule = rule) }
    }

    fun cycleTransform() {
        _state.update { current ->
            val next = current.transform.nextVariant(current.activeRule)
            prefs?.saveTransform(next)
            current.copy(transform = next)
        }
    }

    fun setTransform(transform: GuideTransform) {
        val normalized = transform.normalized()
        prefs?.saveTransform(normalized)
        _state.update { it.copy(transform = normalized) }
    }

    fun setOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.15f, 1.0f)
        prefs?.saveOpacity(clamped)
        _state.update { it.copy(opacity = clamped) }
    }

    fun cycleColor() {
        _state.update { current ->
            val next = current.guideColor.next()
            prefs?.saveColor(next)
            current.copy(guideColor = next)
        }
    }

    fun setColor(color: GuideColor) {
        prefs?.saveColor(color)
        _state.update { it.copy(guideColor = color) }
    }

    fun setViewfinderBounds(bounds: ViewfinderBounds, persist: Boolean = true) {
        val clamped = bounds.clamped()
        if (persist) prefs?.saveViewfinderBounds(clamped)
        _state.update { it.copy(viewfinderBounds = clamped) }
    }

    fun setAutoFitViewfinder(enabled: Boolean) {
        prefs?.saveAutoFit(enabled)
        _state.update { it.copy(autoFitViewfinder = enabled) }
    }

    fun setResizeMode(enabled: Boolean) {
        _state.update { it.copy(isResizeMode = enabled) }
    }

    fun setShowHorizonLevel(enabled: Boolean) {
        prefs?.saveHorizonLevel(enabled)
        _state.update { it.copy(showHorizonLevel = enabled) }
    }

    fun updateHorizonTilt(tiltDegrees: Float) {
        val isLevel = abs(tiltDegrees) <= 1.2f
        _state.update { current ->
            if (abs(current.horizonTiltDegrees - tiltDegrees) < 0.08f && current.isHorizonLevel == isLevel) {
                current
            } else {
                current.copy(horizonTiltDegrees = tiltDegrees, isHorizonLevel = isLevel)
            }
        }
    }

    fun setHapticLockEnabled(enabled: Boolean) {
        prefs?.saveHapticLock(enabled)
        _state.update { it.copy(hapticLockEnabled = enabled) }
    }

    fun setAiSuggestEnabled(enabled: Boolean) {
        _state.update { current ->
            if (enabled) {
                current.copy(aiSuggestEnabled = true)
            } else {
                current.copy(
                    aiSuggestEnabled = false,
                    currentSuggestion = null,
                    alignmentFeedback = AlignmentFeedback()
                )
            }
        }
    }

    fun setAutoApplySuggestions(enabled: Boolean) {
        prefs?.saveAutoApply(enabled)
        _state.update { it.copy(autoApplySuggestions = enabled) }
    }

    fun updateAnalysis(
        suggestion: RuleSuggestion?,
        alignment: AlignmentFeedback,
        vanishingX: Float,
        vanishingY: Float,
        autoDetectedBounds: ViewfinderBounds?
    ) {
        _state.update { current ->
            if (!current.aiSuggestEnabled) return@update current

            val updatedBounds = if (current.autoFitViewfinder && !current.isResizeMode && autoDetectedBounds != null) {
                autoDetectedBounds.clamped()
            } else {
                current.viewfinderBounds
            }

            val shouldAutoApply = current.autoApplySuggestions && suggestion != null
            val nextRule = if (shouldAutoApply) suggestion.rule else current.activeRule
            val nextTransform = if (shouldAutoApply && suggestion.rule.supportsTransform) {
                suggestion.suggestedTransform.normalized()
            } else {
                current.transform
            }

            current.copy(
                activeRule = nextRule,
                transform = nextTransform,
                viewfinderBounds = updatedBounds,
                vanishingPointX = vanishingX.coerceIn(0.15f, 0.85f),
                vanishingPointY = vanishingY.coerceIn(0.15f, 0.75f),
                currentSuggestion = suggestion,
                alignmentFeedback = alignment
            )
        }
    }

    fun applyCurrentSuggestion() {
        _state.update { current ->
            val suggestion = current.currentSuggestion ?: return@update current
            prefs?.saveRule(suggestion.rule)
            val nextTransform = if (suggestion.rule.supportsTransform) {
                suggestion.suggestedTransform.normalized().also { prefs?.saveTransform(it) }
            } else {
                current.transform
            }
            current.copy(
                activeRule = suggestion.rule,
                transform = nextTransform,
                vanishingPointX = suggestion.vanishingPointX,
                vanishingPointY = suggestion.vanishingPointY
            )
        }
    }
}
