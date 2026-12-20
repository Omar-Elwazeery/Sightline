package com.sightline.app.data

import android.content.Context
import android.content.SharedPreferences
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.OrientationMath
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.ViewfinderBounds

/**
 * Lightweight SharedPreferences persistence for coach mode, guide visibility, bounds,
 * and per-orientation pill positions.
 */
class OverlayPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadInitialState(): OverlayState {
        val coachMode = CoachMode.fromId(prefs.getString(KEY_COACH_MODE, CoachMode.AUTO.id))
        val showGuides = prefs.getBoolean(KEY_SHOW_GUIDES, true)
        val initialRule = if (coachMode == CoachMode.CENTER) {
            CompositionRule.CENTER_SYMMETRY
        } else {
            CompositionRule.RULE_OF_THIRDS
        }
        val bounds = ViewfinderBounds(
            leftFraction = prefs.getFloat(KEY_BOUNDS_LEFT, ViewfinderBounds.RATIO_4_3.leftFraction),
            topFraction = prefs.getFloat(KEY_BOUNDS_TOP, ViewfinderBounds.RATIO_4_3.topFraction),
            rightFraction = prefs.getFloat(KEY_BOUNDS_RIGHT, ViewfinderBounds.RATIO_4_3.rightFraction),
            bottomFraction = prefs.getFloat(KEY_BOUNDS_BOTTOM, ViewfinderBounds.RATIO_4_3.bottomFraction)
        ).clamped()

        return OverlayState(
            coachMode = coachMode,
            showGuideLines = showGuides,
            activeRule = initialRule,
            viewfinderBounds = bounds,
            autoFitViewfinder = prefs.getBoolean(KEY_AUTO_FIT, true),
            showHorizonLevel = prefs.getBoolean(KEY_HORIZON_LEVEL, true),
            hapticLockEnabled = prefs.getBoolean(KEY_HAPTIC_LOCK, true),
            activePoseId = prefs.getString(KEY_ACTIVE_POSE_ID, null),
            poseOpacity = prefs.getFloat(KEY_POSE_OPACITY, 0.45f).coerceIn(0.2f, 0.85f),
            ghostMode = prefs.getBoolean(KEY_GHOST_MODE, true),
            showXPanMatte = prefs.getBoolean(KEY_XPAN_MATTE, false),
            autoZoomEnabled = loadAutoZoomEnabled(),
            coaching = CoachingInstruction(
                headline = "Optical · Level",
                modeTag = coachMode.label
            )
        )
    }

    fun saveCoachMode(mode: CoachMode) {
        prefs.edit().putString(KEY_COACH_MODE, mode.id).apply()
    }

    fun saveShowGuideLines(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_GUIDES, show).apply()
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

    fun saveHapticLock(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTIC_LOCK, enabled).apply()
    }

    fun saveActivePoseId(poseId: String?) {
        prefs.edit().putString(KEY_ACTIVE_POSE_ID, poseId).apply()
    }

    fun savePoseOpacity(opacity: Float) {
        prefs.edit().putFloat(KEY_POSE_OPACITY, opacity.coerceIn(0.2f, 0.85f)).apply()
    }

    fun loadAutoZoomEnabled(): Boolean = if (prefs.contains(KEY_AUTO_ZOOM)) {
        prefs.getBoolean(KEY_AUTO_ZOOM, false)
    } else {
        prefs.getBoolean(KEY_CROP_ZOOM, false)
    }

    fun saveAutoZoomEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ZOOM, enabled).apply()
    }

    fun saveGhostMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GHOST_MODE, enabled).apply()
    }

    fun saveShowXPanMatte(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_XPAN_MATTE, enabled).apply()
    }

    fun hasSeenOnboarding(): Boolean = prefs.getBoolean(KEY_ONBOARDING_SEEN, false)

    fun setHasSeenOnboarding(seen: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_SEEN, seen).apply()
    }

    fun loadPillPosition(rot: Int): Pair<Float, Float>? {
        val norm = OrientationMath.normalizeQuarterRotation(rot)
        val x = prefs.getFloat(pillXKey(norm), -1f)
        val y = prefs.getFloat(pillYKey(norm), -1f)
        if (x !in 0f..1f || y !in 0f..1f) return null
        return x to y
    }

    fun savePillPosition(rot: Int, xFraction: Float, yFraction: Float) {
        val norm = OrientationMath.normalizeQuarterRotation(rot)
        prefs.edit()
            .putFloat(pillXKey(norm), xFraction.coerceIn(0f, 1f))
            .putFloat(pillYKey(norm), yFraction.coerceIn(0.02f, 0.95f))
            .apply()
    }

    private fun pillXKey(rot: Int): String = "pill_x_$rot"
    private fun pillYKey(rot: Int): String = "pill_y_$rot"

    companion object {
        private const val PREFS_NAME = "sightline_prefs_v2"
        private const val KEY_COACH_MODE = "coach_mode"
        private const val KEY_SHOW_GUIDES = "show_guides"
        private const val KEY_BOUNDS_LEFT = "bounds_left"
        private const val KEY_BOUNDS_TOP = "bounds_top"
        private const val KEY_BOUNDS_RIGHT = "bounds_right"
        private const val KEY_BOUNDS_BOTTOM = "bounds_bottom"
        private const val KEY_AUTO_FIT = "auto_fit_viewfinder"
        private const val KEY_HORIZON_LEVEL = "show_horizon_level"
        private const val KEY_HAPTIC_LOCK = "haptic_lock_enabled"
        private const val KEY_ACTIVE_POSE_ID = "active_pose_id"
        private const val KEY_POSE_OPACITY = "pose_opacity"
        private const val KEY_GHOST_MODE = "ghost_mode"
        private const val KEY_CROP_ZOOM = "pro_cam_crop_zoom"
        private const val KEY_AUTO_ZOOM = "pro_cam_auto_zoom"
        private const val KEY_XPAN_MATTE = "show_xpan_matte"
        private const val KEY_ONBOARDING_SEEN = "has_seen_onboarding_v22"
    }
}
