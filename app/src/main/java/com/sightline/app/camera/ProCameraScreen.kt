package com.sightline.app.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sightline.app.ai.PoseSuggestion
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.HybridSubjectPredictor
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseCategory
import com.sightline.app.domain.PoseTransform
import com.sightline.app.domain.ViewfinderBounds
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.lab.LutGenerator
import com.sightline.app.overlay.CompositionGridView
import com.sightline.app.overlay.ManualFrameOverlayView
import com.sightline.app.sensor.GyroMotionTracker
import com.sightline.app.sensor.HorizonLevelTracker
import com.sightline.app.ui.components.PrecisionDialSlider
import com.sightline.app.ui.components.TactileIconButton
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class ExposureTab(val label: String) {
    AUTO("AUTO"),
    SHUTTER("SHUTTER"),
    ISO("ISO"),
    EV("EV")
}

private val SHUTTER_STOPS: List<Pair<String, Long>> = listOf(
    "1/4000" to 250_000L,
    "1/2000" to 500_000L,
    "1/1000" to 1_000_000L,
    "1/500" to 2_000_000L,
    "1/250" to 4_000_000L,
    "1/125" to 8_000_000L,
    "1/60" to 16_666_666L,
    "1/30" to 33_333_333L,
    "1/15" to 66_666_666L,
    "1/8" to 125_000_000L,
    "1/4" to 250_000_000L,
    "1/2" to 500_000_000L,
    "1s" to 1_000_000_000L
)

private val ISO_STOPS: List<Int> = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)

@Composable
fun ProCameraScreen(
    onOpenDarkroom: () -> Unit = {},
    onOpenOverlayHub: () -> Unit = {},
    onCapturedPhoto: (Uri, FilmLookPreset) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SightlineColors.Obsidian)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp)
        ) {
            Row(
                modifier = Modifier.align(Alignment.TopStart),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TactileIconButton(
                    icon = SightlineIcons.FilmStrip,
                    contentDescription = "Open Darkroom",
                    onClick = onOpenDarkroom
                )
                TactileIconButton(
                    icon = SightlineIcons.Viewfinder,
                    contentDescription = "Stock Camera Overlay",
                    onClick = onOpenOverlayHub
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(SightlineColors.SurfaceLow)
                        .border(1.dp, SightlineColors.Hairline, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = SightlineIcons.CameraAperture,
                        contentDescription = null,
                        tint = SightlineColors.FilmAmber,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = "Pro Rangefinder Cam",
                    style = SightlineTypography.sectionSerif(24.sp)
                )
                Text(
                    text = "Preview 16 Oklab film LUTs live, shoot manual shutter & ISO, sculpt pose guides, and hand captures straight into the Darkroom.",
                    fontSize = 13.5.sp,
                    color = SightlineColors.WarmStone,
                    lineHeight = 19.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .height(50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .background(SightlineColors.Ivory)
                        .pressScaleClickable { permLauncher.launch(Manifest.permission.CAMERA) }
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = SightlineIcons.CameraAperture,
                        contentDescription = null,
                        tint = SightlineColors.Obsidian,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Allow Camera Access", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SightlineColors.Obsidian)
                }
            }
        }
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

    var selectedLook by remember { mutableStateOf(FilmLookPreset.DAYLIGHT_400) }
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
    var autoZoomCompleted by remember { mutableStateOf(false) }
    var lastZoomAtPin by remember { mutableFloatStateOf(1.0f) }
    var repinRequest by remember { mutableStateOf<Pair<Int, NormPoint>?>(null) }
    var pendingLensStopSwitch by remember { mutableStateOf<ZoomStop?>(null) }
    var tiltDeg by remember { mutableFloatStateOf(0f) }
    var orientationDeg by remember { mutableIntStateOf(0) }
    var isGyroSteady by remember { mutableStateOf(true) }
    var coaching by remember { mutableStateOf(CoachingInstruction(headline = "Point at subject")) }
    var poseResult by remember { mutableStateOf<com.sightline.app.domain.PoseMatchResult?>(null) }
    val subjectPredictor = remember { HybridSubjectPredictor() }

    // Tap-to-focus animated reticle state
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
        isHuntActive = false
        huntCandidates = emptyList()
        activeHuntIndex = 0
        activeManualFrame = null
        showBoxOverlay = false
        pendingAutoZoom = false
        autoZoomCompleted = false
        subjectPredictor.reset()
        clearPinNonce++
        if (resetZoom) {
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
            },
            onAnalysis = { c, p, suggestions, _, _ ->
                val needsStepCloser = c.status == CoachStatus.LOCKED &&
                    !capabilities.hasOpticalTele &&
                    (c.suggestedZoomRatio ?: 1f) >= 1.55f
                val adjustedCoaching = when {
                    needsStepCloser -> c.copy(headline = "Locked · Step closer", suggestedZoomRatio = null)
                    autoZoomCompleted && c.status == CoachStatus.LOCKED ->
                        c.copy(headline = "Take the shot", suggestedZoomRatio = null)
                    !capabilities.hasOpticalTele && c.suggestedZoomRatio != null ->
                        c.copy(suggestedZoomRatio = null)
                    else -> c
                }
                coaching = adjustedCoaching
                poseResult = p
                if (suggestions.isNotEmpty()) {
                    poseSuggestions = suggestions
                }
                val pred = subjectPredictor.onVisualAnchor(
                    point = adjustedCoaching.subjectPoint,
                    box = adjustedCoaching.trackedBox,
                    nowMs = android.os.SystemClock.elapsedRealtime(),
                    isSteady = isGyroSteady,
                    isDirectedTarget = adjustedCoaching.isSubjectPinned || activeManualFrame != null
                )
                gridViewRef?.updatePredictedSubject(pred.point, pred.box, fromGyro = false)
                if (pendingAutoZoom && c.status == CoachStatus.LOCKED && c.suggestedZoomRatio != null) {
                    val opticalStop = OpticalZoomStops.bestOpticalStopFor(c.suggestedZoomRatio, capabilities.zoomStops)
                    pendingAutoZoom = false
                    autoZoomCompleted = true
                    if (opticalStop != null) {
                        val curDisplay = activeBaseRatio * hardwareZoom
                        if (abs(opticalStop.ratio - curDisplay) >= 0.14f) {
                            pendingLensStopSwitch = opticalStop
                            activeBaseRatio = if (opticalStop.standaloneCameraId != null) opticalStop.ratio else 1.0f
                            hardwareZoom = if (opticalStop.standaloneCameraId != null) 1.0f else opticalStop.ratio
                            lastZoomAtPin = activeBaseRatio * hardwareZoom
                            repinRequest = ((repinRequest?.first ?: 0) + 1) to NormPoint(0.5f, 0.5f)
                        }
                    }
                }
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
        controller.capturePhoto(context.cacheDir) { uri ->
            if (uri != null) {
                onCapturedPhoto(uri, selectedLook)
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
        if (capabilities.activeStandaloneCameraId != null && abs(activeBaseRatio - 1.0f) < 0.01f) {
            controller.selectLensStop(ZoomStop(hardwareZoom, "1×", true, standaloneCameraId = null))
        } else {
            controller.setZoomRatio(hardwareZoom)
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
        coachMode,
        activeManualFrame,
        activePoseId,
        poseTransform,
        huntNonce,
        clearPinNonce,
        tiltDeg,
        orientationDeg,
        isGyroSteady,
        activeRule,
        showGuideLines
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
        coaching,
        poseResult,
        orientationDeg,
        activePoseId,
        poseTransform,
        coachMode,
        activeRule,
        showGuideLines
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
                val pred = subjectPredictor.onGyroDelta(dx, dy, nowMs)
                if (pred != null) {
                    gridViewRef?.updatePredictedSubject(pred.point, pred.box, fromGyro = true)
                }
            }
        )
        horizon.start()
        gyro.start()
        controller.start()
        onDispose {
            timerJob?.cancel()
            horizon.stop()
            gyro.stop()
            subjectPredictor.reset()
            controller.release()
        }
    }

    val isManualExposure = manualShutterNs != null || manualIso != null
    val displayZoom = activeBaseRatio * hardwareZoom
    val effectiveFocal35 = (capabilities.activeFocal35mm * hardwareZoom).roundToInt().coerceAtLeast(12)
    val isDigitalCrop = hardwareZoom > 1.15f &&
        capabilities.zoomStops.none { it.isOptical && abs(displayZoom - it.ratio) <= 0.15f }

    // Keep latest mutable pose state accessible to Android View OnTouchListener
    val touchCoachModeRef = remember { mutableStateOf(coachMode) }.also { it.value = coachMode }
    val touchPoseTransformRef = remember { mutableStateOf(poseTransform) }.also { it.value = poseTransform }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SightlineColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Instrument Bar (Pro Cam-first: Darkroom left, Coaching pill center, Overlay/Flash/Flip right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                TactileIconButton(
                    icon = SightlineIcons.FilmStrip,
                    contentDescription = "Open Darkroom",
                    containerColor = SightlineColors.SurfaceLow,
                    onClick = onOpenDarkroom
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(SightlineColors.SurfaceLow)
                        .border(
                            1.dp,
                            if (coaching.status == CoachStatus.LOCKED) SightlineColors.LockGreen.copy(alpha = 0.55f)
                            else SightlineColors.Hairline,
                            RoundedCornerShape(22.dp)
                        )
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when (coaching.status) {
                                    CoachStatus.LOCKED -> SightlineColors.LockGreen
                                    CoachStatus.ADJUST -> SightlineColors.FilmAmber
                                    CoachStatus.SEARCHING -> SightlineColors.WarmStone
                                }
                            )
                    )
                    Text(
                        text = coaching.headline,
                        color = if (coaching.status == CoachStatus.LOCKED) SightlineColors.LockGreen else SightlineColors.Ivory,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileIconButton(
                    icon = SightlineIcons.Viewfinder,
                    contentDescription = "Stock Camera Overlay",
                    containerColor = SightlineColors.SurfaceLow,
                    onClick = onOpenOverlayHub
                )
                TactileIconButton(
                    icon = if (flashOn) SightlineIcons.FlashOn else SightlineIcons.FlashOff,
                    contentDescription = "Toggle Flash",
                    active = flashOn,
                    containerColor = SightlineColors.SurfaceLow,
                    onClick = {
                        flashOn = !flashOn
                        controller.setFlashMode(
                            if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                        )
                    }
                )
                TactileIconButton(
                    icon = SightlineIcons.FlipCamera,
                    contentDescription = "Flip Camera",
                    containerColor = SightlineColors.SurfaceLow,
                    onClick = {
                        manualShutterNs = null
                        manualIso = null
                        exposureTab = ExposureTab.AUTO
                        activeBaseRatio = 1.0f
                        hardwareZoom = 1.0f
                        controller.toggleLensFacing()
                    }
                )
            }
        }

        // 1b. Quick Optical Controls Bar (Live Telemetry + HDR/MANUAL badge + Aspect, Grid, Self-Timer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val baseTelemetry = telemetry.formatExposureLine(effectiveFocal35).ifEmpty { "${effectiveFocal35}mm · AUTO" }
                val telemetryText = if (isDigitalCrop) "$baseTelemetry DIG" else baseTelemetry
                Text(
                    text = telemetryText,
                    style = SightlineTypography.monoMeta(10.sp, SightlineColors.WarmStone, FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                when {
                    isManualExposure -> MetaBadge("M")
                    capabilities.supportsUltraHdr -> MetaBadge("UHDR")
                    capabilities.supportsHdrExtension -> MetaBadge("HDR")
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickInstrumentPill(
                    text = captureAspect.label,
                    active = captureAspect != CaptureAspect.RATIO_3_4,
                    onClick = { captureAspect = captureAspect.next() }
                )
                QuickInstrumentPill(
                    text = if (showGuideLines) activeRule.shortLabel else "Grid Off",
                    active = showGuideLines,
                    onClick = {
                        if (!showGuideLines) {
                            showGuideLines = true
                            activeRule = CompositionRule.RULE_OF_THIRDS
                        } else {
                            val entries = CompositionRule.entries
                            val idx = entries.indexOf(activeRule)
                            if (idx == entries.lastIndex) {
                                showGuideLines = false
                            } else {
                                activeRule = entries[idx + 1]
                            }
                        }
                    }
                )
                QuickInstrumentPill(
                    text = if (timerSeconds == 0) "Timer" else "${timerSeconds}s",
                    active = timerSeconds > 0,
                    onClick = {
                        timerSeconds = when (timerSeconds) {
                            0 -> 3
                            3 -> 10
                            else -> 0
                        }
                    }
                )
            }
        }

        // 2. Dynamic WYSIWYG Optical Viewfinder (3:4, 1:1, 9:16, 65:24 XPan)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            val targetAspect = captureAspect.viewAspect
            val frameW = min(maxWidth, maxHeight * targetAspect)
            val frameH = frameW / targetAspect
            Box(
                modifier = Modifier
                    .size(frameW, frameH)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SightlineColors.SurfaceLow)
                    .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(18.dp))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        var downX = 0f
                        var downY = 0f
                        var lastX = 0f
                        var lastY = 0f
                        var isDraggingPose = false
                        var isScaling = false
                        var didLongPress = false

                        val scaleDetector = ScaleGestureDetector(
                            ctx,
                            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                                    isScaling = true
                                    if (touchCoachModeRef.value != CoachMode.POSE) {
                                        pendingAutoZoom = false
                                        isScrubbingZoom = true
                                    }
                                    return true
                                }

                                override fun onScale(detector: ScaleGestureDetector): Boolean {
                                    if (touchCoachModeRef.value == CoachMode.POSE) {
                                        val cur = touchPoseTransformRef.value
                                        poseTransform = cur.copy(
                                            scale = (cur.scale * detector.scaleFactor).coerceIn(0.55f, 1.65f)
                                        )
                                    } else {
                                        hardwareZoom = (hardwareZoom * detector.scaleFactor).coerceIn(
                                            capabilities.minZoom,
                                            capabilities.maxZoom
                                        )
                                    }
                                    return true
                                }

                                override fun onScaleEnd(detector: ScaleGestureDetector) {
                                    isScaling = false
                                    isScrubbingZoom = false
                                }
                            }
                        )

                        val tapDetector = GestureDetector(
                            ctx,
                            object : GestureDetector.SimpleOnGestureListener() {
                                override fun onDoubleTap(e: MotionEvent): Boolean {
                                    if (touchCoachModeRef.value == CoachMode.POSE) {
                                        poseTransform = PoseTransform()
                                        return true
                                    }
                                    return false
                                }

                                override fun onLongPress(e: MotionEvent) {
                                    if (touchCoachModeRef.value == CoachMode.POSE || isScaling) return
                                    didLongPress = true
                                    val vw = previewView.width.coerceAtLeast(1).toFloat()
                                    val vh = previewView.height.coerceAtLeast(1).toFloat()
                                    val nx = (e.x / vw).coerceIn(0.06f, 0.94f)
                                    val ny = (e.y / vh).coerceIn(0.06f, 0.94f)
                                    isHuntActive = false
                                    huntCandidates = emptyList()
                                    activeHuntIndex = 0
                                    activeManualFrame = null
                                    showBoxOverlay = false
                                    pendingAutoZoom = false
                                    autoZoomCompleted = false
                                    lastZoomAtPin = activeBaseRatio * hardwareZoom
                                    focusPointPx = Offset(e.x, e.y)
                                    focusNonce++
                                    controller.focusAt(nx, ny)
                                    controller.pinSubject(NormPoint(nx, ny))
                                    tickHaptic()
                                }
                            }
                        )

                        previewView.apply {
                            setOnTouchListener { v, event ->
                                val inPose = touchCoachModeRef.value == CoachMode.POSE
                                scaleDetector.onTouchEvent(event)
                                tapDetector.onTouchEvent(event)
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> {
                                        downX = event.x
                                        downY = event.y
                                        lastX = event.x
                                        lastY = event.y
                                        isDraggingPose = false
                                        didLongPress = false
                                    }
                                    MotionEvent.ACTION_MOVE -> {
                                        if (inPose && event.pointerCount == 1 && !isScaling) {
                                            val moveDist = hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()).toFloat()
                                            if (moveDist > 12f) isDraggingPose = true
                                            if (isDraggingPose) {
                                                val vw = v.width.coerceAtLeast(1).toFloat()
                                                val vh = v.height.coerceAtLeast(1).toFloat()
                                                val dx = (event.x - lastX) / vw
                                                val dy = (event.y - lastY) / vh
                                                val cur = touchPoseTransformRef.value
                                                poseTransform = cur.copy(
                                                    offsetX = (cur.offsetX + dx).coerceIn(-0.38f, 0.38f),
                                                    offsetY = (cur.offsetY + dy).coerceIn(-0.38f, 0.38f)
                                                )
                                                lastX = event.x
                                                lastY = event.y
                                            }
                                        }
                                    }
                                    MotionEvent.ACTION_UP -> {
                                        if (!isDraggingPose && !isScaling && !didLongPress) {
                                            val moveDist = hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()).toFloat()
                                            if (moveDist <= 18f) {
                                                val nx = (event.x / v.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (event.y / v.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                focusPointPx = Offset(event.x, event.y)
                                                focusNonce++
                                                controller.focusAt(nx, ny)
                                            }
                                        }
                                        isDraggingPose = false
                                        didLongPress = false
                                    }
                                    MotionEvent.ACTION_CANCEL -> {
                                        isDraggingPose = false
                                        isScaling = false
                                        didLongPress = false
                                        isScrubbingZoom = false
                                    }
                                }
                                true
                            }
                        }
                    }
                )
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        CompositionGridView(ctx).also { gridViewRef = it }
                    }
                )

                // Animated Tap-to-Focus Bracket Reticle (#FFD60A)
                val fPt = focusPointPx
                if (fPt != null) {
                    val reticleScale by animateFloatAsState(
                        targetValue = if (focusReticleVisible) 1.0f else 1.28f,
                        animationSpec = tween(durationMillis = 220),
                        label = "focusReticleScale"
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = focusReticleVisible,
                        enter = fadeIn(tween(120)),
                        exit = fadeOut(tween(260))
                    ) {
                        val boxSizePx = with(density) { 58.dp.toPx() }
                        Canvas(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (fPt.x - boxSizePx * 0.5f).roundToInt(),
                                        (fPt.y - boxSizePx * 0.5f).roundToInt()
                                    )
                                }
                                .size(58.dp)
                                .graphicsLayer {
                                    scaleX = reticleScale
                                    scaleY = reticleScale
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val arm = 12.dp.toPx()
                            val stroke = 2.dp.toPx()
                            val gold = Color(0xFFFFD60A)
                            // Top-left
                            drawLine(gold, Offset(0f, arm), Offset(0f, 0f), stroke, StrokeCap.Round)
                            drawLine(gold, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Round)
                            // Top-right
                            drawLine(gold, Offset(w - arm, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
                            drawLine(gold, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Round)
                            // Bottom-left
                            drawLine(gold, Offset(0f, h - arm), Offset(0f, h), stroke, StrokeCap.Round)
                            drawLine(gold, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Round)
                            // Bottom-right
                            drawLine(gold, Offset(w - arm, h), Offset(w, h), stroke, StrokeCap.Round)
                            drawLine(gold, Offset(w, h - arm), Offset(w, h), stroke, StrokeCap.Round)
                            // Center crosshair dot
                            drawCircle(gold, radius = 2.2.dp.toPx(), center = Offset(w * 0.5f, h * 0.5f))
                        }
                    }
                }

                // Low-light AI Fill Flash recommendation pill
                if (telemetry.suggestFlash && !flashOn && countdownRemaining == 0) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xCC090908))
                            .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.6f), RoundedCornerShape(50))
                            .pressScaleClickable {
                                flashOn = true
                                controller.setFlashMode(ImageCapture.FLASH_MODE_ON)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = SightlineIcons.FlashOn,
                            contentDescription = "Low light flash",
                            tint = SightlineColors.FilmAmber,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Low light · Flash?",
                            style = SightlineTypography.monoMeta(10.sp, SightlineColors.FilmAmber, FontWeight.SemiBold)
                        )
                    }
                }

                // Clear explicit long-press pin pill
                if (coaching.isSubjectPinned && !isHuntActive && activeManualFrame == null && countdownRemaining == 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xCC090908))
                            .border(1.dp, SightlineColors.Ivory.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .pressScaleClickable {
                                exitDirectedLock(resetZoom = false)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "× Clear Pin",
                            style = SightlineTypography.monoMeta(10.sp, SightlineColors.Ivory, FontWeight.SemiBold)
                        )
                    }
                }

                // Multi-idea composition cycler pill (Idea 1/3 · Style ↻) when Scan finds distinct spots
                if (isHuntActive && huntCandidates.size > 1 && !isScrubbingZoom && countdownRemaining == 0) {
                    val curIdea = huntCandidates[activeHuntIndex.coerceIn(0, huntCandidates.lastIndex)]
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (coaching.suggestedZoomRatio != null) 44.dp else 14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xD8090908))
                            .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.65f), RoundedCornerShape(50))
                            .pressScaleClickable {
                                val nextIdx = (activeHuntIndex + 1) % huntCandidates.size
                                activeHuntIndex = nextIdx
                                val next = huntCandidates[nextIdx]
                                autoZoomCompleted = false
                                pendingAutoZoom = true
                                lastZoomAtPin = displayZoom
                                controller.selectHuntCandidate(next)
                                tickHaptic()
                            }
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Idea ${activeHuntIndex + 1}/${huntCandidates.size} · ${curIdea.styleTag} ↻",
                            style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
                        )
                    }
                }

                // Live logarithmic / pinch zoom readout overlay
                if (isScrubbingZoom) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (coaching.suggestedZoomRatio != null) 44.dp else 14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xD8090908))
                            .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = buildString {
                                append("${"%.1f".format(displayZoom)}× · ${effectiveFocal35}mm")
                                if (isDigitalCrop) append(" · DIG")
                            },
                            style = SightlineTypography.monoMeta(11.sp, SightlineColors.FilmAmber, FontWeight.Bold)
                        )
                    }
                }

                // Visual Self-Timer Countdown Overlay
                if (countdownRemaining > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x44090908)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(108.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC090908))
                                .border(2.dp, SightlineColors.FilmAmber, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$countdownRemaining",
                                style = SightlineTypography.displaySerif(48.sp),
                                color = SightlineColors.FilmAmber
                            )
                        }
                    }
                }

                if (showBoxOverlay) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            ManualFrameOverlayView(
                                context = ctx,
                                boundsProvider = { ViewfinderBounds.FULL_SCREEN },
                                orientationProvider = { orientationDeg },
                                onCommit = { target ->
                                    isHuntActive = false
                                    huntCandidates = emptyList()
                                    activeHuntIndex = 0
                                    activeManualFrame = target
                                    showBoxOverlay = false
                                    pendingAutoZoom = true
                                    autoZoomCompleted = false
                                    lastZoomAtPin = displayZoom
                                    controller.pinSubject(target.center)
                                },
                                onCancel = { showBoxOverlay = false }
                            )
                        }
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = shutterFlash,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(SightlineColors.Ivory.copy(alpha = 0.7f)))
                }
            }
        }

        // 3. Bottom Camera Instrument Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 3a. Overlaid Exposure Panel (AUTO | SHUTTER | ISO | EV)
            if (showExposurePanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SightlineColors.SurfaceLow)
                        .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val tabs = if (capabilities.supportsManualSensor) {
                            ExposureTab.entries
                        } else {
                            listOf(ExposureTab.AUTO, ExposureTab.EV)
                        }
                        tabs.forEach { tab ->
                            val sel = exposureTab == tab
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceMid)
                                    .pressScaleClickable {
                                        exposureTab = tab
                                        if (tab == ExposureTab.AUTO) {
                                            manualShutterNs = null
                                            manualIso = null
                                            evIndex = 0
                                            controller.setManualExposure(null, null)
                                            controller.setExposureCompensation(0)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = tab.label,
                                    style = SightlineTypography.monoMeta(
                                        10.sp,
                                        if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                        FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }

                    when (exposureTab) {
                        ExposureTab.AUTO -> {
                            Text(
                                text = "Auto exposure active (${telemetry.formatExposureLine(effectiveFocal35).ifEmpty { "Metering" }})",
                                style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.WarmStone),
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        }
                        ExposureTab.SHUTTER -> {
                            val stops = SHUTTER_STOPS.filter { it.second in capabilities.exposureTimeNsRange }
                                .ifEmpty { SHUTTER_STOPS.subList(3, 10) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                stops.forEach { (label, ns) ->
                                    val sel = manualShutterNs == ns
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceMid)
                                            .pressScaleClickable {
                                                manualShutterNs = ns
                                                controller.setManualExposure(ns, manualIso)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = label,
                                            style = SightlineTypography.monoMeta(
                                                10.5.sp,
                                                if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                                FontWeight.Bold
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        ExposureTab.ISO -> {
                            val stops = ISO_STOPS.filter { it in capabilities.isoRange }
                                .ifEmpty { listOf(100, 200, 400, 800, 1600) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                stops.forEach { isoVal ->
                                    val sel = manualIso == isoVal
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceMid)
                                            .pressScaleClickable {
                                                manualIso = isoVal
                                                controller.setManualExposure(manualShutterNs, isoVal)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "$isoVal",
                                            style = SightlineTypography.monoMeta(
                                                10.5.sp,
                                                if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                                FontWeight.Bold
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        ExposureTab.EV -> {
                            if (capabilities.evRange.last > capabilities.evRange.first) {
                                PrecisionDialSlider(
                                    label = "Exposure Bias",
                                    value = evIndex.toFloat(),
                                    range = capabilities.evRange.first.toFloat()..capabilities.evRange.last.toFloat(),
                                    defaultValue = 0f,
                                    formatValue = { "%+.1f EV".format(it * capabilities.evStep) },
                                    onValueChange = { v ->
                                        val idx = v.toInt()
                                        evIndex = idx
                                        manualShutterNs = null
                                        manualIso = null
                                        controller.setExposureCompensation(idx)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 3b. Pose Category + Scene-Suggested Pose Strip when in POSE mode
            if (coachMode == CoachMode.POSE) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QuickInstrumentPill(
                            text = "★ Suggested",
                            active = selectedPoseCategory == null,
                            onClick = { selectedPoseCategory = null }
                        )
                        PoseCategory.entries.forEach { cat ->
                            QuickInstrumentPill(
                                text = cat.label,
                                active = selectedPoseCategory == cat,
                                onClick = { selectedPoseCategory = cat }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selectedPoseCategory == null) {
                            val list = poseSuggestions.ifEmpty {
                                listOf(
                                    PoseSuggestion("couple_side_lean", "Shoulder Lean", "Couples"),
                                    PoseSuggestion("stand_confident_stride", "Natural Stride", "Full body"),
                                    PoseSuggestion("portrait_classic_turn", "Editorial Turn", "Portrait")
                                )
                            }
                            list.forEach { sug ->
                                val sel = activePoseId == sug.poseId
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceLow)
                                        .border(
                                            1.dp,
                                            if (sel) SightlineColors.FilmAmber else SightlineColors.Hairline,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .pressScaleClickable {
                                            activePoseId = sug.poseId
                                            poseTransform = PoseTransform()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = sug.name,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (sel) SightlineColors.Obsidian else SightlineColors.Ivory
                                    )
                                    Text(
                                        text = sug.reason,
                                        fontSize = 9.sp,
                                        color = if (sel) SightlineColors.Obsidian.copy(alpha = 0.78f) else SightlineColors.WarmStone
                                    )
                                }
                            }
                        } else {
                            PoseCatalog.ALL.filter { it.category == selectedPoseCategory }.forEach { tpl ->
                                val sel = activePoseId == tpl.id
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceLow)
                                        .border(
                                            1.dp,
                                            if (sel) SightlineColors.FilmAmber else SightlineColors.Hairline,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .pressScaleClickable {
                                            activePoseId = tpl.id
                                            poseTransform = PoseTransform()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = tpl.name,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (sel) SightlineColors.Obsidian else SightlineColors.Ivory
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3c. Optical Zoom Ring (Tap stops OR drag horizontally for continuous logarithmic scrub) + Exposure Trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SightlineColors.SurfaceLow)
                        .border(
                            1.dp,
                            if (isScrubbingZoom) SightlineColors.FilmAmber else SightlineColors.Hairline,
                            RoundedCornerShape(50)
                        )
                        .pointerInput(capabilities.minZoom, capabilities.maxZoom) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    pendingAutoZoom = false
                                    isScrubbingZoom = true
                                },
                                onDragEnd = { isScrubbingZoom = false },
                                onDragCancel = { isScrubbingZoom = false },
                                onHorizontalDrag = { _, dragAmount ->
                                    val factor = exp(dragAmount * 0.0065f)
                                    hardwareZoom = (hardwareZoom * factor).coerceIn(
                                        capabilities.minZoom,
                                        capabilities.maxZoom
                                    )
                                }
                            )
                        }
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    capabilities.zoomStops.forEach { stop ->
                        val sel = (stop.standaloneCameraId == capabilities.activeStandaloneCameraId) &&
                            abs(displayZoom - stop.ratio) < 0.14f
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 38.dp, minHeight = 32.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) SightlineColors.FilmAmber else Color.Transparent)
                                .pressScaleClickable {
                                    pendingAutoZoom = false
                                    controller.selectLensStop(stop)
                                    activeBaseRatio = if (stop.standaloneCameraId != null) stop.ratio else 1.0f
                                    hardwareZoom = if (stop.standaloneCameraId != null) 1.0f else stop.ratio
                                    if ((isHuntActive || activeManualFrame != null) && stop.ratio <= 1.05f) {
                                        exitDirectedLock(resetZoom = false)
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stop.label,
                                style = SightlineTypography.monoMeta(
                                    size = 11.sp,
                                    color = if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                    weight = FontWeight.Bold
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (showExposurePanel || isManualExposure || evIndex != 0) SightlineColors.SurfaceHigh
                                else Color.Transparent
                            )
                            .pressScaleClickable { showExposurePanel = !showExposurePanel }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = SightlineIcons.ExposureEV,
                            contentDescription = "Exposure Controls",
                            tint = if (isManualExposure || evIndex != 0) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = when {
                                isManualExposure -> "M"
                                evIndex != 0 -> "%+.1f".format(evIndex * capabilities.evStep)
                                else -> "AE"
                            },
                            style = SightlineTypography.monoMeta(
                                size = 10.5.sp,
                                color = if (isManualExposure || evIndex != 0) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                                weight = FontWeight.SemiBold
                            )
                        )
                    }
                }
            }

            // 3d. Film Stock LUT Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilmLookPreset.entries.forEach { preset ->
                    val sel = preset == selectedLook
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceLow)
                            .border(
                                1.dp,
                                if (sel) SightlineColors.FilmAmber else SightlineColors.Hairline,
                                RoundedCornerShape(14.dp)
                            )
                            .pressScaleClickable { selectedLook = preset }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (sel) SightlineColors.Obsidian else Color(preset.swatchAccent))
                        )
                        Text(
                            text = preset.stockCode,
                            style = SightlineTypography.monoMeta(
                                size = 10.5.sp,
                                color = if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                weight = FontWeight.Bold
                            )
                        )
                    }
                }
            }

            // 3e. Shutter Deck
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                InstrumentAction(
                    icon = SightlineIcons.Crosshair,
                    label = if (isHuntActive) "Exit" else "Scan",
                    active = isHuntActive,
                    onClick = {
                        if (isHuntActive) {
                            exitDirectedLock(resetZoom = true)
                        } else {
                            activeManualFrame = null
                            showBoxOverlay = false
                            isHuntActive = true
                            huntCandidates = emptyList()
                            activeHuntIndex = 0
                            pendingAutoZoom = true
                            autoZoomCompleted = false
                            lastZoomAtPin = displayZoom
                            huntNonce++
                        }
                    }
                )
                InstrumentAction(
                    icon = SightlineIcons.CropBox,
                    label = "Box",
                    active = activeManualFrame != null || showBoxOverlay,
                    onClick = {
                        if (activeManualFrame != null) {
                            exitDirectedLock(resetZoom = true)
                        } else {
                            isHuntActive = false
                            showBoxOverlay = !showBoxOverlay
                        }
                    }
                )

                // Leica-style machined double-ring shutter button (supports self-timer start/cancel)
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(
                            2.5.dp,
                            if (countdownRemaining > 0) SightlineColors.FilmAmber else SightlineColors.Ivory,
                            CircleShape
                        )
                        .pressScaleClickable { handleShutterTap() }
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(if (countdownRemaining > 0) SightlineColors.FilmAmber else SightlineColors.Ivory)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.Center)
                                .clip(CircleShape)
                                .background(SightlineColors.LeicaRed.copy(alpha = 0.85f))
                        )
                    }
                }

                InstrumentAction(
                    icon = SightlineIcons.PersonPose,
                    label = "Pose",
                    active = coachMode == CoachMode.POSE,
                    onClick = {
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
                    }
                )
                InstrumentAction(
                    icon = SightlineIcons.Viewfinder,
                    label = "Auto",
                    active = coachMode == CoachMode.AUTO && !isHuntActive && activeManualFrame == null,
                    onClick = {
                        exitDirectedLock(resetZoom = true)
                        coachMode = CoachMode.AUTO
                        activePoseId = null
                    }
                )
            }
        }
    }
}

@Composable
private fun QuickInstrumentPill(
    text: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) SightlineColors.SurfaceHigh else SightlineColors.SurfaceLow)
            .border(
                1.dp,
                if (active) SightlineColors.FilmAmber.copy(alpha = 0.55f) else SightlineColors.Hairline,
                RoundedCornerShape(10.dp)
            )
            .pressScaleClickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = SightlineTypography.monoMeta(
                10.sp,
                if (active) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                FontWeight.SemiBold
            )
        )
    }
}

@Composable
private fun MetaBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SightlineColors.SurfaceLow)
            .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = SightlineTypography.monoMeta(9.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
        )
    }
}

@Composable
private fun InstrumentAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.pressScaleClickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (active) SightlineColors.FilmAmber else SightlineColors.SurfaceLow)
                .border(
                    1.dp,
                    if (active) SightlineColors.FilmAmber else SightlineColors.Hairline,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) SightlineColors.Obsidian else SightlineColors.Ivory,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = if (active) SightlineColors.FilmAmber else SightlineColors.WarmStone
        )
    }
}
