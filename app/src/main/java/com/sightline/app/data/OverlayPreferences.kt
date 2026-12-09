package com.sightline.app.data

import android.content.Context
import android.content.SharedPreferences
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideColor
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.ViewfinderBounds

/**
 * Lightweight SharedPreferences persistence for user composition defaults and pill dock position.
 */
class OverlayPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadInitialState(): OverlayState {
        val rule = CompositionRule.fromId(prefs.getString(KEY_RULE, CompositionRule.RULE_OF_THIRDS.id))
        val transform = GuideTransform(
            rotationQuarterTurns = prefs.getInt(KEY_ROTATION, 0),
            flipHorizontal = prefs.getBoolean(KEY_FLIP_H, false),
            flipVertical = prefs.getBoolean(KEY_FLIP_V, false)
        ).normalized()
        val opacity = prefs.getFloat(KEY_OPACITY, 0.70f).coerceIn(0.15f, 1.0f)
        val color = GuideColor.fromId(prefs.getString(KEY_COLOR, GuideColor.WHITE.id))
        val bounds = ViewfinderBounds(
            leftFraction = prefs.getFloat(KEY_BOUNDS_LEFT, ViewfinderBounds.RATIO_4_3.leftFraction),
            topFraction = prefs.getFloat(KEY_BOUNDS_TOP, ViewfinderBounds.RATIO_4_3.topFraction),
            rightFraction = prefs.getFloat(KEY_BOUNDS_RIGHT, ViewfinderBounds.RATIO_4_3.rightFraction),
            bottomFraction = prefs.getFloat(KEY_BOUNDS_BOTTOM, ViewfinderBounds.RATIO_4_3.bottomFraction)
        ).clamped()

        return OverlayState(
            activeRule = rule,
            transform = transform,
            opacity = opacity,
            guideColor = color,
            viewfinderBounds = bounds,
            autoFitViewfinder = prefs.getBoolean(KEY_AUTO_FIT, true),
            showHorizonLevel = prefs.getBoolean(KEY_HORIZON_LEVEL, true),
            hapticLockEnabled = prefs.getBoolean(KEY_HAPTIC_LOCK, true),
            autoApplySuggestions = prefs.getBoolean(KEY_AUTO_APPLY, false)
        )
    }

    fun saveRule(rule: CompositionRule) {
        prefs.edit().putString(KEY_RULE, rule.id).apply()
    }

    fun saveTransform(transform: GuideTransform) {
        prefs.edit()
            .putInt(KEY_ROTATION, transform.rotationQuarterTurns)
            .putBoolean(KEY_FLIP_H, transform.flipHorizontal)
            .putBoolean(KEY_FLIP_V, transform.flipVertical)
            .apply()
    }

    fun saveOpacity(opacity: Float) {
        prefs.edit().putFloat(KEY_OPACITY, opacity.coerceIn(0.15f, 1.0f)).apply()
    }

    fun saveColor(color: GuideColor) {
        prefs.edit().putString(KEY_COLOR, color.id).apply()
    }

    fun saveViewfinderBounds(bounds: ViewfinderBounds) {
        val c = bounds.clamped()
        prefs.edit()
            .putFloat(KEY_BOUNDS_LEFT, c.leftFraction)
            .putFloat(KEY_BOUNDS_TOP, c.topFraction)
            .putFloat(KEY_BOUNDS_RIGHT, c.rightFraction)
            .putFloat(KEY_BOUNDS_BOTTOM, c.bottomFraction)
            .apply()
    }

    fun saveAutoFit(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_FIT, enabled).apply()
    }

    fun saveHorizonLevel(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HORIZON_LEVEL, enabled).apply()
    }

    fun saveHapticLock(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTIC_LOCK, enabled).apply()
    }

    fun saveAutoApply(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_APPLY, enabled).apply()
    }

    fun loadPillDockYFraction(): Float = prefs.getFloat(KEY_PILL_Y, 0.34f).coerceIn(0.08f, 0.85f)
    fun loadPillDockRight(): Boolean = prefs.getBoolean(KEY_PILL_RIGHT, true)
    fun loadPillCollapsed(): Boolean = prefs.getBoolean(KEY_PILL_COLLAPSED, false)

    fun savePillDock(yFraction: Float, dockRight: Boolean) {
        prefs.edit()
            .putFloat(KEY_PILL_Y, yFraction.coerceIn(0.08f, 0.85f))
            .putBoolean(KEY_PILL_RIGHT, dockRight)
            .apply()
    }

    fun savePillCollapsed(collapsed: Boolean) {
        prefs.edit().putBoolean(KEY_PILL_COLLAPSED, collapsed).apply()
    }

    companion object {
        private const val PREFS_NAME = "sightline_prefs"
        private const val KEY_RULE = "active_rule"
        private const val KEY_ROTATION = "transform_rotation"
        private const val KEY_FLIP_H = "transform_flip_h"
        private const val KEY_FLIP_V = "transform_flip_v"
        private const val KEY_OPACITY = "opacity"
        private const val KEY_COLOR = "guide_color"
        private const val KEY_BOUNDS_LEFT = "bounds_left"
        private const val KEY_BOUNDS_TOP = "bounds_top"
        private const val KEY_BOUNDS_RIGHT = "bounds_right"
        private const val KEY_BOUNDS_BOTTOM = "bounds_bottom"
        private const val KEY_AUTO_FIT = "auto_fit_viewfinder"
        private const val KEY_HORIZON_LEVEL = "show_horizon_level"
        private const val KEY_HAPTIC_LOCK = "haptic_lock_enabled"
        private const val KEY_AUTO_APPLY = "auto_apply_suggestions"
        private const val KEY_PILL_Y = "pill_y_fraction"
        private const val KEY_PILL_RIGHT = "pill_dock_right"
        private const val KEY_PILL_COLLAPSED = "pill_collapsed"
    }
}
