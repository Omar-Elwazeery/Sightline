package com.sightline.app.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sightline.app.ai.FramingCoachEngine
import com.sightline.app.ai.PoseSuggestion
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.AimLockGate
import com.sightline.app.domain.AttitudeRayProjector
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.HybridSubjectPredictor
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseCategory
import com.sightline.app.domain.PoseMatchResult
import com.sightline.app.domain.PoseTransform
import com.sightline.app.domain.ViewfinderBounds
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.lab.LutGenerator
import com.sightline.app.overlay.CompositionGridView
import com.sightline.app.sensor.AttitudeTracker
import com.sightline.app.sensor.GyroMotionTracker
import com.sightline.app.sensor.HorizonLevelTracker
import com.sightline.app.ui.theme.SightlineColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class AimLockState {
    IDLE,
    SCANNING,
    LOCKED
}

@Composable
fun ProCameraScreen(
    onOpenDarkroom: () -> Unit = {},
    onOpenOverlayHub: () -> Unit = {},
    onCapturedPhoto: (Uri, FilmLookPreset, String?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPerm = granted
    }

    if (!hasCameraPerm) {
        ProCameraPermissionGate(
            onOpenDarkroom = onOpenDarkroom,
            onOpenOverlayHub = onOpenOverlayHub,
            onAllowCamera = { permLauncher.launch(Manifest.permission.CAMERA) }
        )
        return
    }

    var capabilities by remember { mutableStateOf(ProCameraCapabilities()) }
    var telemetry by remember { mutableStateOf(LiveCameraTelemetry()) }
    var activeBaseRatio by remember { mutableFloatStateOf(1.0f) }
    var hardwareZoom by remember { mutableFloatStateOf(1.0f) }
    var isScrubbingZoom by remember { mutableStateOf(false) }

    var captureAspect by remember { mutableStateOf(CaptureAspect.RATIO_3_4) }
    var activeRule by remember { mutableStateOf(CompositionRule.RULE_OF_THIRDS) }
    var showGuideLines by remember { mutableStateOf(true) }

    var showExposurePanel by remember { mutableStateOf(false) }
    var exposureTab by remember { mutableStateOf(ExposureTab.AUTO) }
    var evIndex by remember { mutableIntStateOf(0) }
    var manualShutterNs by remember { mutableStateOf<Long?>(null) }
    var manualIso by remember { mutableStateOf<Int?>(null) }

    var flashOn by remember { mutableStateOf(false) }
    var timerSeconds by remember { mutableIntStateOf(0) } // 0, 3, 10
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var timerJob by remember { mutableStateOf<Job?>(null) }
    var shutterFlash by remember { mutableStateOf(false) }

    var selectedLook by remember { mutableStateOf(FilmLookPreset.NONE) }
    var coachMode by remember { mutableStateOf(CoachMode.AUTO) }
    var showBoxOverlay by remember { mutableStateOf(false) }
    var activeManualFrame by remember { mutableStateOf<ManualFrameTarget?>(null) }
    var activePoseId by remember { mutableStateOf<String?>(null) }
    var poseTransform by remember { mutableStateOf(PoseTransform()) }
    var poseSuggestions by remember { mutableStateOf<List<PoseSuggestion>>(emptyList()) }
    var selectedPoseCategory by remember { mutableStateOf<PoseCategory?>(null) } // null = Suggested

    var huntNonce by remember { mutableIntStateOf(0) }
    var clearPinNonce by remember { mutableIntStateOf(0) }
    var isHuntActive by remember { mutableStateOf(false) }
    var huntCandidates by remember { mutableStateOf<List<HuntRecommendation>>(emptyList()) }
    var activeHuntIndex by remember { mutableIntStateOf(0) }
    var pendingAutoZoom by remember { mutableStateOf(false) }
    var didAutoZoomInSession by remember { mutableStateOf(false) }
    var lastZoomAtPin by remember { mutableFloatStateOf(1.0f) }
    var repinRequest by remember { mutableStateOf<Pair<Int, NormPoint>?>(null) }
    var pendingLensStopSwitch by remember { mutableStateOf<ZoomStop?>(null) }
    var tiltDeg by remember { mutableFloatStateOf(0f) }
    var orientationDeg by remember { mutableIntStateOf(0) }
    var isGyroSteady by remember { mutableStateOf(true) }
    var coaching by remember { mutableStateOf(CoachingInstruction(headline = "Point at subject")) }
    var poseResult by remember { mutableStateOf<PoseMatchResult?>(null) }
    val subjectPredictor = remember { HybridSubjectPredictor() }
    val attitudeProjector = remember { AttitudeRayProjector() }
    var hasAttitudeSensor by remember { mutableStateOf(false) }
    // Written at sensor rate: plain holder, not Compose state (avoids recomposition churn).
    val latestQuatRef = remember { arrayOf(AttitudeRayProjector.Quaternion.IDENTITY) }
    val aimLockGate = remember { AimLockGate() }
    var aimLockState by remember { mutableStateOf(AimLockState.IDLE) }
    var lockIsMovingSubject by remember { mutableStateOf(false) }
    var lockTargetPoint by remember { mutableStateOf(NormPoint(0.5f, 0.5f)) }
    var lockSuggestedZoom by remember { mutableStateOf<Float?>(null) }
    var lockModeTag by remember { mutableStateOf("Hunt") }

    fun currentFovPair(): Pair<Float, Float> = AttitudeRayProjector.computePortraitFovPair(
        sensorWidthMm = capabilities.sensorWidthMm,
        sensorHeightMm = capabilities.sensorHeightMm,
        focalMm = capabilities.activeFocalMm,
        zoomRatio = hardwareZoom
    )

    fun anchorAttitudeTarget(
        pt: NormPoint,
        box: NormBox?,
        movingSubject: Boolean,
        targetPt: NormPoint,
        suggestedZoom: Float?,
        modeTag: String
    ) {
        if (!hasAttitudeSensor) return
        val (hFov, vFov) = currentFovPair()
        attitudeProjector.anchor(pt, box, latestQuatRef[0], hFov, vFov, orientationDeg)
        aimLockGate.reset()
        lockIsMovingSubject = movingSubject
        lockTargetPoint = targetPt
        lockSuggestedZoom = suggestedZoom
        lockModeTag = modeTag
        aimLockState = AimLockState.LOCKED
    }

    val overlayState by OverlayStateHolder.state.collectAsState()
    val autoZoomEnabled = overlayState.autoZoomEnabled

    fun zoomDecisionFor(suggested: Float?): AutoZoomPolicy.Decision = AutoZoomPolicy.decide(
        suggestedRatio = suggested,
        stops = capabilities.zoomStops,
        captureMp = capabilities.mainCaptureMegapixels,
        autoZoomEnabled = OverlayStateHolder.state.value.autoZoomEnabled,
        maxZoomRatio = capabilities.mainMaxZoom
    )

    fun isCurrentZoomReached(decision: AutoZoomPolicy.Decision): Boolean =
        AutoZoomPolicy.isZoomReached(
            decision = decision,
            displayZoom = activeBaseRatio * hardwareZoom,
            activeBaseRatio = activeBaseRatio
        )

    fun lockedZoomHeadline(decision: AutoZoomPolicy.Decision): String {
        val display = activeBaseRatio * hardwareZoom
        val reached = isCurrentZoomReached(decision)
        if (decision is AutoZoomPolicy.Decision.StepCloser && reached) {
            val mp = capabilities.mainCaptureMegapixels / (display * display)
            return "Take the shot · ${AutoZoomPolicy.formatMp(mp)} crop"
        }
        return AutoZoomPolicy.lockedHeadline(decision, zoomApplied = reached)
    }

    fun applyAutoZoom(decision: AutoZoomPolicy.Decision): Boolean {
        if (!OverlayStateHolder.state.value.autoZoomEnabled) return false
        val curDisplay = activeBaseRatio * hardwareZoom
        return when (decision) {
            is AutoZoomPolicy.Decision.Optical -> {
                val stop = decision.stop
                if (abs(stop.ratio - curDisplay) < 0.14f) return false
                pendingLensStopSwitch = stop
                activeBaseRatio = if (stop.standaloneCameraId != null) stop.ratio else 1.0f
                hardwareZoom = if (stop.standaloneCameraId != null) 1.0f else stop.ratio
                lastZoomAtPin = activeBaseRatio * hardwareZoom
                didAutoZoomInSession = true
                true
            }
            is AutoZoomPolicy.Decision.Crop -> {
                if (activeBaseRatio > 1.01f || abs(decision.ratio - curDisplay) < 0.14f) return false
                if (capabilities.activeStandaloneCameraId != null || activeBaseRatio < 0.99f) {
                    val targetRatio = decision.ratio.coerceIn(1.0f, capabilities.mainMaxZoom.coerceAtLeast(1.0f))
                    if (abs(targetRatio - curDisplay) < 0.14f) return false
                    pendingLensStopSwitch = ZoomStop(targetRatio, "1×", true, standaloneCameraId = null)
                    activeBaseRatio = 1.0f
                    hardwareZoom = targetRatio
                    lastZoomAtPin = targetRatio
                    didAutoZoomInSession = true
                    return true
                }
                val clamped = decision.ratio.coerceIn(capabilities.minZoom, capabilities.maxZoom)
                if (abs(clamped - curDisplay) < 0.14f) return false
                hardwareZoom = clamped
                lastZoomAtPin = activeBaseRatio * hardwareZoom
                didAutoZoomInSession = true
                true
            }
            else -> false
        }
    }

    var focusPointPx by remember { mutableStateOf<Offset?>(null) }
    var focusNonce by remember { mutableIntStateOf(0) }
    var focusReticleVisible by remember { mutableStateOf(false) }

    val previewView = remember(context) { GlCameraPreviewView(context) }
    var gridViewRef by remember { mutableStateOf<CompositionGridView?>(null) }

    val vibrator = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun tickHaptic() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(18L)
            }
        }
    }

    fun exitDirectedLock(resetZoom: Boolean) {
        val shouldResetZoom = resetZoom && didAutoZoomInSession
        isHuntActive = false
        huntCandidates = emptyList()
        activeHuntIndex = 0
        activeManualFrame = null
        showBoxOverlay = false
        pendingAutoZoom = false
        didAutoZoomInSession = false
        aimLockState = AimLockState.IDLE
        aimLockGate.reset()
        OverlayStateHolder.setBeforeScan(null, null)
        lockIsMovingSubject = false
        lockSuggestedZoom = null
        attitudeProjector.clear()
        subjectPredictor.reset()
        clearPinNonce++
        if (shouldResetZoom) {
            activeBaseRatio = 1.0f
            hardwareZoom = 1.0f
            lastZoomAtPin = 1.0f
        }
    }

    val controller = remember(context, lifecycleOwner) {
        ProCameraController(
            context = context,
            lifecycleOwner = lifecycleOwner,
            surfaceProvider = previewView,
            onCapabilities = { caps -> capabilities = caps },
            onHuntCandidates = { found ->
                huntCandidates = found
                activeHuntIndex = 0
                val first = found.firstOrNull()
                if (first != null && hasAttitudeSensor) {
                    anchorAttitudeTarget(
                        pt = first.subjectPoint,
                        box = first.box,
                        movingSubject = first.styleTag == "Portrait",
                        targetPt = NormPoint(0.5f, 0.5f),
                        suggestedZoom = first.suggestedZoomRatio,
                        modeTag = "Hunt"
                    )
                }
            },
            onAnalysis = { c, p, suggestions, _, _ ->
                if (aimLockState == AimLockState.LOCKED && attitudeProjector.isAnchored) {
                    if (lockIsMovingSubject && c.subjectPoint != null) {
                        val (hFov, vFov) = currentFovPair()
                        attitudeProjector.nudgeTowardVisual(
                            visualPoint = c.subjectPoint,
                            deviceQuat = latestQuatRef[0],
                            hFovRad = hFov,
                            vFovRad = vFov,
                            deviceRotDeg = orientationDeg,
                            weight = 0.22f
                        )
                    }
                    return@ProCameraController
                }
                val analysisZoom = zoomDecisionFor(c.suggestedZoomRatio)
                if (OverlayStateHolder.state.value.autoZoomEnabled &&
                    pendingAutoZoom &&
                    c.status == CoachStatus.LOCKED &&
                    c.suggestedZoomRatio != null
                ) {
                    pendingAutoZoom = false
                    if (applyAutoZoom(analysisZoom)) {
                        repinRequest = ((repinRequest?.first ?: 0) + 1) to NormPoint(0.5f, 0.5f)
                    }
                }
                val zoomReached = isCurrentZoomReached(analysisZoom)
                val adjustedCoaching = when {
                    c.status == CoachStatus.LOCKED && analysisZoom != AutoZoomPolicy.Decision.None ->
                        c.copy(
                            headline = lockedZoomHeadline(analysisZoom),
                            suggestedZoomRatio = if (zoomReached) null else analysisZoom.targetRatioOrNull()
                        )
                    c.status == CoachStatus.LOCKED ->
                        c.copy(headline = "Take the shot", suggestedZoomRatio = null)
                    else -> c.copy(suggestedZoomRatio = if (zoomReached) null else analysisZoom.targetRatioOrNull())
                }
                coaching = adjustedCoaching
                poseResult = p
                if (suggestions.isNotEmpty()) {
                    poseSuggestions = suggestions
                }
                val pred = subjectPredictor.onVisualAnchor(
                    point = adjustedCoaching.subjectPoint,
                    box = adjustedCoaching.trackedBox,
                    nowMs = SystemClock.elapsedRealtime(),
                    isSteady = isGyroSteady,
                    isDirectedTarget = adjustedCoaching.isSubjectPinned || activeManualFrame != null
                )
                gridViewRef?.updatePredictedSubject(pred.point, pred.box, fromGyro = false)
            },
            onTelemetry = { t -> telemetry = t }
        )
    }

    fun fireShutterNow() {
        scope.launch {
            shutterFlash = true
            delay(90)
            shutterFlash = false
        }
        controller.capturePhoto(context.cacheDir) { uri, rawDngPath ->
            if (uri != null) {
                onCapturedPhoto(uri, selectedLook, rawDngPath)
            }
        }
    }

    fun handleShutterTap() {
        val activeJob = timerJob
        if (activeJob != null && activeJob.isActive) {
            activeJob.cancel()
            timerJob = null
            countdownRemaining = 0
            return
        }
        if (timerSeconds <= 0) {
            fireShutterNow()
            return
        }
        timerJob = scope.launch {
            for (sec in timerSeconds downTo 1) {
                countdownRemaining = sec
                tickHaptic()
                delay(1000L)
            }
            countdownRemaining = 0
            fireShutterNow()
        }
    }

    LaunchedEffect(focusNonce) {
        if (focusNonce > 0) {
            focusReticleVisible = true
            delay(1100L)
            focusReticleVisible = false
        }
    }

    LaunchedEffect(aimLockState, lockIsMovingSubject, hasAttitudeSensor) {
        val lockActive = aimLockState == AimLockState.LOCKED && hasAttitudeSensor && attitudeProjector.isAnchored
        controller.setStaticAttitudeLock(
            lockedStatic = lockActive,
            trackMovingPatchOnly = lockActive && lockIsMovingSubject
        )
    }

    LaunchedEffect(pendingLensStopSwitch) {
        val stop = pendingLensStopSwitch ?: return@LaunchedEffect
        controller.selectLensStop(stop)
        pendingLensStopSwitch = null
    }

    LaunchedEffect(repinRequest) {
        val req = repinRequest ?: return@LaunchedEffect
        delay(360L)
        if (isHuntActive || activeManualFrame != null) {
            controller.repinDirectedAt(req.second)
        }
    }

    LaunchedEffect(activeBaseRatio, hardwareZoom) {
        val displayZoomNow = activeBaseRatio * hardwareZoom
        if (pendingLensStopSwitch == null) {
            if (capabilities.activeStandaloneCameraId != null && abs(activeBaseRatio - 1.0f) < 0.01f) {
                controller.selectLensStop(ZoomStop(hardwareZoom, "1×", true, standaloneCameraId = null))
            } else {
                controller.setZoomRatio(hardwareZoom)
            }
        }
        if ((isHuntActive || activeManualFrame != null) &&
            abs(displayZoomNow - lastZoomAtPin) / lastZoomAtPin.coerceAtLeast(0.5f) >= 0.18f
        ) {
            val scaleRatio = displayZoomNow / lastZoomAtPin.coerceAtLeast(0.5f)
            val cur = subjectPredictor.current().point ?: coaching.subjectPoint ?: NormPoint(0.5f, 0.5f)
            val proj = NormPoint(
                x = (0.5f + (cur.x - 0.5f) * scaleRatio).coerceIn(0.15f, 0.85f),
                y = (0.5f + (cur.y - 0.5f) * scaleRatio).coerceIn(0.15f, 0.85f)
            )
            delay(340L)
            lastZoomAtPin = displayZoomNow
            if (isHuntActive || activeManualFrame != null) {
                controller.repinDirectedAt(proj)
            }
        }
    }

    LaunchedEffect(captureAspect) {
        controller.setCaptureAspect(captureAspect)
    }

    LaunchedEffect(selectedLook) {
        val lut = LutGenerator.getOrGeneratePresetLut(selectedLook, context.cacheDir)
        previewView.setLook(selectedLook, lut)
    }

    LaunchedEffect(
        coachMode, activeManualFrame, activePoseId, poseTransform,
        huntNonce, clearPinNonce, tiltDeg, orientationDeg,
        isGyroSteady, activeRule, showGuideLines
    ) {
        controller.updateCoachState(
            OverlayState(
                isOverlayRunning = true,
                aiSuggestEnabled = true,
                coachMode = coachMode,
                showGuideLines = showGuideLines,
                activeRule = activeRule,
                userLockedRule = true,
                viewfinderBounds = ViewfinderBounds.FULL_SCREEN,
                activeManualFrame = activeManualFrame,
                activePoseId = activePoseId,
                poseTransform = poseTransform,
                pendingHuntNonce = huntNonce,
                clearPinNonce = clearPinNonce,
                horizonTiltDegrees = tiltDeg,
                deviceOrientationDegrees = orientationDeg,
                isDeviceSteady = isGyroSteady
            )
        )
    }

    LaunchedEffect(
        coaching, poseResult, orientationDeg, activePoseId,
        poseTransform, coachMode, activeRule, showGuideLines
    ) {
        gridViewRef?.updateState(
            OverlayState(
                isOverlayRunning = true,
                aiSuggestEnabled = true,
                showGuideLines = showGuideLines,
                activeRule = activeRule,
                userLockedRule = true,
                coachMode = coachMode,
                viewfinderBounds = ViewfinderBounds.FULL_SCREEN,
                horizonTiltDegrees = tiltDeg,
                isHorizonLevel = abs(tiltDeg) <= 1.5f,
                deviceOrientationDegrees = orientationDeg,
                activeManualFrame = activeManualFrame,
                activePoseId = activePoseId,
                poseTransform = poseTransform,
                poseResult = poseResult,
                coaching = coaching
            )
        )
    }

    DisposableEffect(Unit) {
        val horizon = HorizonLevelTracker(context) { t, o ->
            if (abs(t - tiltDeg) >= 0.5f) tiltDeg = t
            if (o != orientationDeg) orientationDeg = o
            gridViewRef?.updateLiveHorizonTilt(t, o)
        }
        val gyro = GyroMotionTracker(
            context = context,
            orientationProvider = { orientationDeg },
            zoomFactorProvider = { coaching.suggestedZoomRatio ?: (activeBaseRatio * hardwareZoom) },
            onGyroDelta = { dx, dy, _, isSteady, nowMs ->
                isGyroSteady = isSteady
                if (aimLockState != AimLockState.LOCKED || !attitudeProjector.isAnchored) {
                    val pred = subjectPredictor.onGyroDelta(dx, dy, nowMs)
                    if (pred != null) {
                        gridViewRef?.updatePredictedSubject(pred.point, pred.box, fromGyro = true)
                    }
                }
            }
        )
        val attitude = AttitudeTracker(context) { quat, _ ->
            latestQuatRef[0] = quat
            if (aimLockState == AimLockState.LOCKED && attitudeProjector.isAnchored) {
                val (hFov, vFov) = currentFovPair()
                val proj = attitudeProjector.project(quat, hFov, vFov, orientationDeg)
                if (proj == null) {
                    aimLockGate.reset()
                    gridViewRef?.updatePredictedSubject(null, null, fromGyro = true)
                    if (coaching.status != CoachStatus.SEARCHING || coaching.headline != "Subject out of view") {
                        coaching = CoachingInstruction(
                            status = CoachStatus.SEARCHING,
                            headline = "Subject out of view",
                            modeTag = lockModeTag,
                            isSubjectPinned = true,
                            suggestedRule = CompositionRule.CENTER_SYMMETRY
                        )
                    }
                } else {
                    gridViewRef?.updatePredictedSubject(proj.point, proj.box, fromGyro = true)
                    val target = lockTargetPoint
                    val dist = hypot((target.x - proj.point.x).toDouble(), (target.y - proj.point.y).toDouble()).toFloat()
                    val progress = (1f - dist / 0.30f).coerceIn(0f, 1f)
                    val zoomDecision = zoomDecisionFor(lockSuggestedZoom)
                    val gate = aimLockGate.update(dist, tiltDeg, SystemClock.elapsedRealtime())
                    if (gate.justEngaged) tickHaptic()
                    if (OverlayStateHolder.state.value.autoZoomEnabled &&
                        pendingAutoZoom &&
                        gate.phase == AimLockGate.Phase.ENGAGED
                    ) {
                        pendingAutoZoom = false
                        applyAutoZoom(zoomDecision)
                    }
                    val zoomReached = isCurrentZoomReached(zoomDecision)
                    val (status, headline) = when (gate.phase) {
                        AimLockGate.Phase.ENGAGED -> CoachStatus.LOCKED to lockedZoomHeadline(zoomDecision)
                        AimLockGate.Phase.SETTLING -> CoachStatus.ADJUST to "Hold steady…"
                        AimLockGate.Phase.AIMING -> if (gate.levelBlocked) {
                            CoachStatus.ADJUST to "Level phone"
                        } else {
                            CoachStatus.ADJUST to FramingCoachEngine.directionalMove(
                                dx = target.x - proj.point.x,
                                dy = target.y - proj.point.y
                            )
                        }
                    }
                    val activeIdeaScore = if (isHuntActive) {
                        huntCandidates.getOrNull(activeHuntIndex)?.predictedScore
                    } else {
                        null
                    }
                    val resolvedScore = activeIdeaScore ?: coaching.shotScore
                    val resolvedSuggestedZoom = if (zoomReached) null else zoomDecision.targetRatioOrNull()
                    if (coaching.status != status ||
                        coaching.headline != headline ||
                        !coaching.isSubjectPinned ||
                        coaching.shotScore != resolvedScore ||
                        coaching.suggestedZoomRatio != resolvedSuggestedZoom
                    ) {
                        coaching = CoachingInstruction(
                            status = status,
                            headline = headline,
                            modeTag = lockModeTag,
                            subjectPoint = proj.point,
                            targetPoint = target,
                            trackedBox = proj.box,
                            isSubjectPinned = true,
                            lockProgress = if (status == CoachStatus.LOCKED) 1f else progress,
                            suggestedRule = CompositionRule.CENTER_SYMMETRY,
                            suggestedZoomRatio = resolvedSuggestedZoom,
                            shotScore = resolvedScore
                        )
                    }
                }
            }
        }
        hasAttitudeSensor = attitude.isAvailable
        horizon.start()
        gyro.start()
        attitude.start()
        controller.start()
        onDispose {
            timerJob?.cancel()
            horizon.stop()
            gyro.stop()
            attitude.stop()
            attitudeProjector.clear()
            subjectPredictor.reset()
            controller.release()
        }
    }

    val isManualExposure = manualShutterNs != null || manualIso != null
    val displayZoom = activeBaseRatio * hardwareZoom
    val effectiveFocal35 = (capabilities.activeFocal35mm * hardwareZoom).roundToInt().coerceAtLeast(12)
    val isDigitalCrop = hardwareZoom > 1.15f &&
        capabilities.zoomStops.none { it.isOptical && abs(displayZoom - it.ratio) <= 0.15f }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SightlineColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        ProCameraTopInstrumentBar(
            coaching = coaching,
            flashOn = flashOn,
            onOpenDarkroom = onOpenDarkroom,
            onOpenOverlayHub = onOpenOverlayHub,
            onToggleFlash = {
                flashOn = !flashOn
                controller.setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
            },
            onFlipCamera = {
                exitDirectedLock(resetZoom = false)
                manualShutterNs = null
                manualIso = null
                exposureTab = ExposureTab.AUTO
                activeBaseRatio = 1.0f
                hardwareZoom = 1.0f
                controller.toggleLensFacing()
            }
        )

        ProCameraQuickControlsBar(
            telemetry = telemetry,
            effectiveFocal35 = effectiveFocal35,
            isDigitalCrop = isDigitalCrop,
            isManualExposure = isManualExposure,
            capabilities = capabilities,
            captureAspect = captureAspect,
            showGuideLines = showGuideLines,
            activeRule = activeRule,
            autoZoomEnabled = autoZoomEnabled,
            timerSeconds = timerSeconds,
            onToggleRawDng = { controller.setRawDngEnabled(!capabilities.isRawDngEnabled) },
            onCycleAspect = { captureAspect = captureAspect.next() },
            onCycleGrid = {
                if (!showGuideLines) {
                    showGuideLines = true
                    activeRule = CompositionRule.RULE_OF_THIRDS
                } else {
                    val entries = CompositionRule.entries
                    val idx = entries.indexOf(activeRule)
                    if (idx == entries.lastIndex) showGuideLines = false else activeRule = entries[idx + 1]
                }
            },
            onToggleAutoZoom = {
                val next = !OverlayStateHolder.state.value.autoZoomEnabled
                OverlayStateHolder.setAutoZoomEnabled(next)
                pendingAutoZoom = next && (isHuntActive || activeManualFrame != null)
            },
            onCycleTimer = {
                timerSeconds = when (timerSeconds) {
                    0 -> 3
                    3 -> 10
                    else -> 0
                }
            }
        )

        ProCameraViewfinderStage(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            captureAspect = captureAspect,
            previewView = previewView,
            coachMode = coachMode,
            poseTransform = poseTransform,
            capabilities = capabilities,
            hardwareZoom = hardwareZoom,
            displayZoom = displayZoom,
            effectiveFocal35 = effectiveFocal35,
            isDigitalCrop = isDigitalCrop,
            isScrubbingZoom = isScrubbingZoom,
            coaching = coaching,
            telemetry = telemetry,
            flashOn = flashOn,
            countdownRemaining = countdownRemaining,
            isHuntActive = isHuntActive,
            huntCandidates = huntCandidates,
            activeHuntIndex = activeHuntIndex,
            activeManualFrame = activeManualFrame,
            showBoxOverlay = showBoxOverlay,
            orientationDeg = orientationDeg,
            shutterFlash = shutterFlash,
            focusPointPx = focusPointPx,
            focusReticleVisible = focusReticleVisible,
            onGridViewCreated = { gridViewRef = it },
            onScrubbingZoomChange = { scrubbing ->
                if (scrubbing) {
                    pendingAutoZoom = false
                    didAutoZoomInSession = false
                }
                isScrubbingZoom = scrubbing
            },
            onHardwareZoomChange = { hardwareZoom = it },
            onPoseTransformChange = { poseTransform = it },
            onFlingPose = { forward ->
                activePoseId = if (forward) {
                    PoseCatalog.nextAfter(activePoseId).id
                } else {
                    PoseCatalog.previousBefore(activePoseId).id
                }
                poseTransform = PoseTransform()
                tickHaptic()
            },
            onLongPressPin = { px, nx, ny ->
                isHuntActive = false
                huntCandidates = emptyList()
                activeHuntIndex = 0
                activeManualFrame = null
                showBoxOverlay = false
                pendingAutoZoom = false
                didAutoZoomInSession = false
                lastZoomAtPin = activeBaseRatio * hardwareZoom
                focusPointPx = px
                focusNonce++
                controller.focusAt(nx, ny)
                controller.pinSubject(NormPoint(nx, ny))
                val pinBox = NormBox(
                    left = (nx - 0.085f).coerceIn(0f, 0.83f),
                    top = (ny - 0.075f).coerceIn(0f, 0.85f),
                    right = (nx + 0.085f).coerceIn(0.17f, 1f),
                    bottom = (ny + 0.075f).coerceIn(0.15f, 1f)
                )
                val thirdsTargets = listOf(
                    NormPoint(1f / 3f, 1f / 3f),
                    NormPoint(2f / 3f, 1f / 3f),
                    NormPoint(1f / 3f, 2f / 3f),
                    NormPoint(2f / 3f, 2f / 3f)
                )
                val nearestThird = thirdsTargets.minByOrNull {
                    hypot((it.x - nx).toDouble(), (it.y - ny).toDouble())
                } ?: NormPoint(1f / 3f, 1f / 3f)
                anchorAttitudeTarget(
                    pt = NormPoint(nx, ny),
                    box = pinBox,
                    movingSubject = true,
                    targetPt = nearestThird,
                    suggestedZoom = null,
                    modeTag = "Pin"
                )
                tickHaptic()
            },
            onTapFocus = { px, nx, ny ->
                focusPointPx = px
                focusNonce++
                controller.focusAt(nx, ny)
            },
            onEnableLowLightFlash = {
                flashOn = true
                controller.setFlashMode(ImageCapture.FLASH_MODE_ON)
            },
            onClearPin = { exitDirectedLock(resetZoom = false) },
            onCycleHuntIdea = {
                val nextIdx = (activeHuntIndex + 1) % huntCandidates.size
                activeHuntIndex = nextIdx
                val next = huntCandidates[nextIdx]
                pendingAutoZoom = OverlayStateHolder.state.value.autoZoomEnabled
                lastZoomAtPin = displayZoom
                controller.selectHuntCandidate(next)
                OverlayStateHolder.setBeforeScanBox(next.box)
                anchorAttitudeTarget(
                    pt = next.subjectPoint,
                    box = next.box,
                    movingSubject = next.styleTag == "Portrait",
                    targetPt = NormPoint(0.5f, 0.5f),
                    suggestedZoom = next.suggestedZoomRatio,
                    modeTag = "Hunt"
                )
                tickHaptic()
            },
            onCommitManualFrame = { target ->
                isHuntActive = false
                huntCandidates = emptyList()
                activeHuntIndex = 0
                activeManualFrame = target
                showBoxOverlay = false
                pendingAutoZoom = OverlayStateHolder.state.value.autoZoomEnabled
                didAutoZoomInSession = false
                lastZoomAtPin = displayZoom
                controller.pinSubject(target.center)
                anchorAttitudeTarget(
                    pt = target.center,
                    box = target.box,
                    movingSubject = false,
                    targetPt = NormPoint(0.5f, 0.5f),
                    suggestedZoom = target.suggestedZoomRatio,
                    modeTag = "Box"
                )
            },
            onCancelManualFrame = { showBoxOverlay = false }
        )

        ProCameraBottomDeck(
            capabilities = capabilities,
            telemetry = telemetry,
            effectiveFocal35 = effectiveFocal35,
            displayZoom = displayZoom,
            hardwareZoom = hardwareZoom,
            isScrubbingZoom = isScrubbingZoom,
            showExposurePanel = showExposurePanel,
            exposureTab = exposureTab,
            manualShutterNs = manualShutterNs,
            manualIso = manualIso,
            evIndex = evIndex,
            isManualExposure = isManualExposure,
            coachMode = coachMode,
            selectedPoseCategory = selectedPoseCategory,
            activePoseId = activePoseId,
            poseSuggestions = poseSuggestions,
            selectedLook = selectedLook,
            isHuntActive = isHuntActive,
            activeManualFrame = activeManualFrame,
            showBoxOverlay = showBoxOverlay,
            countdownRemaining = countdownRemaining,
            onSelectExposureTab = { exposureTab = it },
            onSelectAutoExposure = {
                manualShutterNs = null
                manualIso = null
                evIndex = 0
                controller.setManualExposure(null, null)
                controller.setExposureCompensation(0)
            },
            onSelectShutter = { ns ->
                manualShutterNs = ns
                controller.setManualExposure(ns, manualIso)
            },
            onSelectIso = { isoVal ->
                manualIso = isoVal
                controller.setManualExposure(manualShutterNs, isoVal)
            },
            onChangeEv = { idx ->
                evIndex = idx
                manualShutterNs = null
                manualIso = null
                controller.setExposureCompensation(idx)
            },
            onToggleExposurePanel = { showExposurePanel = !showExposurePanel },
            onSelectPoseCategory = { selectedPoseCategory = it },
            onSelectPose = { id ->
                activePoseId = id
                poseTransform = PoseTransform()
            },
            onSelectZoomStop = { stop ->
                pendingAutoZoom = false
                didAutoZoomInSession = false
                controller.selectLensStop(stop)
                activeBaseRatio = if (stop.standaloneCameraId != null) stop.ratio else 1.0f
                hardwareZoom = if (stop.standaloneCameraId != null) 1.0f else stop.ratio
                if ((isHuntActive || activeManualFrame != null) && stop.ratio <= 1.05f) {
                    exitDirectedLock(resetZoom = false)
                }
            },
            onScrubZoomStart = {
                pendingAutoZoom = false
                didAutoZoomInSession = false
                isScrubbingZoom = true
            },
            onScrubZoomDelta = { hardwareZoom = it },
            onScrubZoomEnd = { isScrubbingZoom = false },
            onSelectLook = { selectedLook = it },
            onToggleScan = {
                if (isHuntActive) {
                    exitDirectedLock(resetZoom = true)
                } else {
                    activeManualFrame = null
                    showBoxOverlay = false
                    isHuntActive = true
                    huntCandidates = emptyList()
                    activeHuntIndex = 0
                    aimLockState = AimLockState.SCANNING
                    attitudeProjector.clear()
                    pendingAutoZoom = OverlayStateHolder.state.value.autoZoomEnabled
                    didAutoZoomInSession = false
                    lastZoomAtPin = displayZoom
                    huntNonce++
                }
            },
            onToggleBox = {
                if (activeManualFrame != null) {
                    exitDirectedLock(resetZoom = true)
                } else {
                    isHuntActive = false
                    showBoxOverlay = !showBoxOverlay
                }
            },
            onShutterTap = ::handleShutterTap,
            onPoseAction = {
                if (isHuntActive || activeManualFrame != null) {
                    exitDirectedLock(resetZoom = false)
                }
                if (coachMode == CoachMode.POSE) {
                    activePoseId = PoseCatalog.nextAfter(activePoseId).id
                    poseTransform = PoseTransform()
                } else {
                    coachMode = CoachMode.POSE
                    activePoseId = activePoseId ?: PoseCatalog.ALL.first().id
                }
            },
            onAutoAction = {
                exitDirectedLock(resetZoom = true)
                coachMode = CoachMode.AUTO
                activePoseId = null
            }
        )
    }
}
