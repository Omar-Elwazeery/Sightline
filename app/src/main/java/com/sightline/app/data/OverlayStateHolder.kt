package com.sightline.app.data

import android.content.Context
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseMatchResult
import com.sightline.app.domain.PoseTransform
import com.sightline.app.domain.ViewfinderBounds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

/**
 * Process-wide singleton keeping MainActivity, CompositionOverlayService, Quick Settings Tile,
 * and overlay HUD synchronized with zero IPC overhead.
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
                        isHorizonLevel = current.isHorizonLevel,
                        deviceOrientationDegrees = current.deviceOrientationDegrees,
                        coaching = if (current.aiSuggestEnabled) current.coaching else initial.coaching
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
                    isSubjectPickMode = false,
                    isManualFrameMode = false,
                    activeManualFrame = null,
                    pendingPinPoint = null,
                    poseResult = null,
                    coaching = CoachingInstruction(
                        headline = "Optical · Level",
                        modeTag = it.coachMode.label
                    )
                )
            }
        }
    }

    fun setCoachMode(mode: CoachMode) {
        prefs?.saveCoachMode(mode)
        val defaultRule = if (mode == CoachMode.CENTER) {
            CompositionRule.CENTER_SYMMETRY
        } else {
            CompositionRule.RULE_OF_THIRDS
        }
        val nextPoseId = if (mode == CoachMode.POSE && _state.value.activePoseId == null) {
            PoseCatalog.ALL.first().id
        } else {
            _state.value.activePoseId
        }
        if (nextPoseId != _state.value.activePoseId) {
            prefs?.saveActivePoseId(nextPoseId)
        }
        _state.update {
            it.copy(
                coachMode = mode,
                activeRule = defaultRule,
                userLockedRule = false,
                activePoseId = nextPoseId,
                poseResult = if (mode == CoachMode.POSE) it.poseResult else null,
                coaching = it.coaching.copy(modeTag = mode.label)
            )
        }
    }

    fun cycleCompositionRule() {
        _state.update { current ->
            val rules = CompositionRule.entries
            if (!current.showGuideLines) {
                current.copy(
                    showGuideLines = true,
                    activeRule = CompositionRule.RULE_OF_THIRDS,
                    userLockedRule = true
                )
            } else {
                val idx = rules.indexOf(current.activeRule)
                if (idx == rules.lastIndex) {
                    current.copy(
                        showGuideLines = false,
                        userLockedRule = true
                    )
                } else {
                    current.copy(
                        showGuideLines = true,
                        activeRule = rules[(idx + 1) % rules.size],
                        userLockedRule = true
                    )
                }
            }
        }
    }

    fun updateDeviceSteady(steady: Boolean) {
        _state.update { current ->
            if (current.isDeviceSteady == steady) current else current.copy(isDeviceSteady = steady)
        }
    }

    fun setShowGuideLines(show: Boolean) {
        prefs?.saveShowGuideLines(show)
        _state.update { it.copy(showGuideLines = show) }
    }

    fun setGhostMode(enabled: Boolean) {
        prefs?.saveGhostMode(enabled)
        _state.update { it.copy(ghostMode = enabled) }
    }

    fun setShowXPanMatte(enabled: Boolean) {
        prefs?.saveShowXPanMatte(enabled)
        _state.update { it.copy(showXPanMatte = enabled) }
    }

    fun setAutoZoomEnabled(enabled: Boolean) {
        prefs?.saveAutoZoomEnabled(enabled)
        _state.update { it.copy(autoZoomEnabled = enabled) }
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
        _state.update {
            it.copy(
                isResizeMode = enabled,
                isSubjectPickMode = if (enabled) false else it.isSubjectPickMode,
                isManualFrameMode = if (enabled) false else it.isManualFrameMode
            )
        }
    }

    fun setSubjectPickMode(enabled: Boolean) {
        _state.update {
            it.copy(
                isSubjectPickMode = enabled,
                isResizeMode = if (enabled) false else it.isResizeMode,
                isManualFrameMode = if (enabled) false else it.isManualFrameMode
            )
        }
    }

    fun setManualFrameMode(enabled: Boolean) {
        _state.update {
            it.copy(
                isManualFrameMode = enabled,
                isResizeMode = if (enabled) false else it.isResizeMode,
                isSubjectPickMode = if (enabled) false else it.isSubjectPickMode
            )
        }
    }

    fun commitManualFrame(target: ManualFrameTarget) {
        _state.update {
            it.copy(
                isManualFrameMode = false,
                activeManualFrame = target,
                pendingPinPoint = NormPoint(
                    target.center.x.coerceIn(0f, 1f),
                    target.center.y.coerceIn(0f, 1f)
                )
            )
        }
    }

    fun clearManualFrame() {
        _state.update { current ->
            current.copy(
                isManualFrameMode = false,
                activeManualFrame = null,
                pendingPinPoint = null,
                clearPinNonce = current.clearPinNonce + 1,
                coaching = current.coaching.copy(isSubjectPinned = false, suggestedZoomRatio = null)
            )
        }
    }

    fun triggerWholeFrameHunt() {
        _state.update { current ->
            current.copy(
                activeManualFrame = null,
                isManualFrameMode = false,
                isSubjectPickMode = false,
                pendingHuntNonce = current.pendingHuntNonce + 1
            )
        }
    }

    fun setActivePose(poseId: String?) {
        prefs?.saveActivePoseId(poseId)
        _state.update { it.copy(activePoseId = poseId, poseResult = null, poseTransform = PoseTransform()) }
    }

    fun setPoseTransform(transform: PoseTransform) {
        val clamped = PoseTransform(
            offsetX = transform.offsetX.coerceIn(-0.38f, 0.38f),
            offsetY = transform.offsetY.coerceIn(-0.38f, 0.38f),
            scale = transform.scale.coerceIn(0.55f, 1.65f)
        )
        _state.update { it.copy(poseTransform = clamped) }
    }

    fun cyclePoseTemplate() {
        val next = PoseCatalog.nextAfter(_state.value.activePoseId)
        setActivePose(next.id)
    }

    fun setPoseOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.2f, 0.85f)
        prefs?.savePoseOpacity(clamped)
        _state.update { it.copy(poseOpacity = clamped) }
    }

    fun setBeforeScanPath(path: String?) {
        _state.update { it.copy(beforeScanPath = path, beforeScanBox = null) }
    }

    fun setBeforeScan(path: String?, box: com.sightline.app.domain.NormBox?) {
        _state.update { it.copy(beforeScanPath = path, beforeScanBox = box) }
    }

    fun setBeforeScanBox(box: com.sightline.app.domain.NormBox?) {
        _state.update { it.copy(beforeScanBox = box) }
    }

    fun pinSubjectAt(point: NormPoint) {
        _state.update {
            it.copy(
                isSubjectPickMode = false,
                pendingPinPoint = NormPoint(point.x.coerceIn(0f, 1f), point.y.coerceIn(0f, 1f))
            )
        }
    }

    fun consumePendingPin(): NormPoint? {
        var consumed: NormPoint? = null
        _state.update { current ->
            consumed = current.pendingPinPoint
            if (consumed == null) current else current.copy(pendingPinPoint = null)
        }
        return consumed
    }

    fun clearSubjectPin() {
        _state.update { current ->
            current.copy(
                isSubjectPickMode = false,
                isManualFrameMode = false,
                activeManualFrame = null,
                pendingPinPoint = null,
                clearPinNonce = current.clearPinNonce + 1,
                coaching = current.coaching.copy(isSubjectPinned = false, suggestedZoomRatio = null)
            )
        }
    }

    fun updateHorizonState(tiltDegrees: Float, orientationDegrees: Int) {
        val isLevel = abs(tiltDegrees) <= 1.5f
        _state.update { current ->
            val tiltChanged = abs(current.horizonTiltDegrees - tiltDegrees) >= 0.1f ||
                current.isHorizonLevel != isLevel ||
                current.deviceOrientationDegrees != orientationDegrees
            if (!tiltChanged) return@update current

            // When AI vision isn't active yet, still provide real-time level coaching
            val nextCoaching = if (!current.aiSuggestEnabled) {
                when {
                    abs(tiltDegrees) > 3.0f -> CoachingInstruction(
                        status = CoachStatus.ADJUST,
                        headline = levelHintForTilt(tiltDegrees),
                        modeTag = "Level"
                    )
                    else -> CoachingInstruction(
                        status = CoachStatus.SEARCHING,
                        headline = "Optical · Level",
                        modeTag = current.coachMode.label
                    )
                }
            } else {
                current.coaching
            }

            current.copy(
                horizonTiltDegrees = tiltDegrees,
                isHorizonLevel = isLevel,
                deviceOrientationDegrees = orientationDegrees,
                coaching = nextCoaching
            )
        }
    }

    fun setHapticLockEnabled(enabled: Boolean) {
        prefs?.saveHapticLock(enabled)
        _state.update { it.copy(hapticLockEnabled = enabled) }
    }

    fun setAiSuggestEnabled(enabled: Boolean) {
        _state.update { current ->
            if (enabled) {
                current.copy(
                    aiSuggestEnabled = true,
                    coaching = CoachingInstruction(
                        status = CoachStatus.SEARCHING,
                        headline = "Point at your subject",
                        modeTag = current.coachMode.label
                    )
                )
            } else {
                current.copy(
                    aiSuggestEnabled = false,
                    isSubjectPickMode = false,
                    isManualFrameMode = false,
                    activeManualFrame = null,
                    pendingPinPoint = null,
                    poseResult = null,
                    coaching = CoachingInstruction(
                        status = CoachStatus.SEARCHING,
                        headline = "Optical · Level",
                        modeTag = current.coachMode.label
                    )
                )
            }
        }
    }

    fun updateCoachAnalysis(
        coaching: CoachingInstruction,
        vanishingX: Float,
        vanishingY: Float,
        autoDetectedBounds: ViewfinderBounds?,
        poseResult: PoseMatchResult? = null
    ) {
        _state.update { current ->
            if (!current.aiSuggestEnabled) return@update current

            val updatedBounds = if (current.autoFitViewfinder && !current.isResizeMode && autoDetectedBounds != null) {
                autoDetectedBounds.clamped()
            } else {
                current.viewfinderBounds
            }

            current.copy(
                activeRule = if (current.userLockedRule) current.activeRule else coaching.suggestedRule,
                viewfinderBounds = updatedBounds,
                vanishingPointX = vanishingX.coerceIn(0.15f, 0.85f),
                vanishingPointY = vanishingY.coerceIn(0.15f, 0.75f),
                coaching = coaching,
                poseResult = poseResult
            )
        }
    }

    /**
     * Positive tilt means the phone is rolled counter-clockwise, so rotating clockwise (right)
     * levels the horizon.
     */
    internal fun levelHintForTilt(tiltDegrees: Float): String =
        if (tiltDegrees > 0f) "Rotate right slightly" else "Rotate left slightly"
}
