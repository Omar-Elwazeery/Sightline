package com.sightline.app.camera

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.ViewfinderBounds
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.lab.LutGenerator
import com.sightline.app.overlay.CompositionGridView
import com.sightline.app.overlay.ManualFrameOverlayView
import com.sightline.app.sensor.HorizonLevelTracker
import com.sightline.app.ui.components.PrecisionDialSlider
import com.sightline.app.ui.components.TactileIconButton
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ProCameraScreen(
    onExitCamera: () -> Unit = {},
    onCapturedPhoto: (Uri, FilmLookPreset) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onExitCamera)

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
            TactileIconButton(
                icon = SightlineIcons.ArrowBack,
                contentDescription = "Back",
                onClick = onExitCamera,
                modifier = Modifier.align(Alignment.TopStart)
            )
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
                    text = "Preview 16 film LUTs live, snap physical optical zoom stops, track poses, and hand captures straight into the Darkroom.",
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
    var currentZoom by remember { mutableFloatStateOf(1.0f) }
    var evIndex by remember { mutableIntStateOf(0) }
    var showEvDial by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var shutterFlash by remember { mutableStateOf(false) }
    var selectedLook by remember { mutableStateOf(FilmLookPreset.DAYLIGHT_400) }
    var coachMode by remember { mutableStateOf(CoachMode.AUTO) }
    var showBoxOverlay by remember { mutableStateOf(false) }
    var activeManualFrame by remember { mutableStateOf<ManualFrameTarget?>(null) }
    var activePoseId by remember { mutableStateOf<String?>(null) }
    var huntNonce by remember { mutableIntStateOf(0) }
    var clearPinNonce by remember { mutableIntStateOf(0) }
    var isHuntActive by remember { mutableStateOf(false) }
    var pendingAutoZoom by remember { mutableStateOf(false) }
    var tiltDeg by remember { mutableFloatStateOf(0f) }
    var orientationDeg by remember { mutableIntStateOf(0) }
    var coaching by remember { mutableStateOf(CoachingInstruction(headline = "Point at subject")) }
    var poseResult by remember { mutableStateOf<com.sightline.app.domain.PoseMatchResult?>(null) }

    fun exitDirectedLock(resetZoom: Boolean) {
        isHuntActive = false
        activeManualFrame = null
        showBoxOverlay = false
        pendingAutoZoom = false
        clearPinNonce++
        if (resetZoom) {
            currentZoom = 1.0f
        }
    }

    val previewView = remember(context) { GlCameraPreviewView(context) }
    var gridViewRef by remember { mutableStateOf<CompositionGridView?>(null) }

    val controller = remember(context, lifecycleOwner) {
        ProCameraController(
            context = context,
            lifecycleOwner = lifecycleOwner,
            surfaceProvider = previewView,
            onCapabilities = { caps -> capabilities = caps },
            onAnalysis = { c, p, _, _ ->
                coaching = c
                poseResult = p
                if (pendingAutoZoom && c.status == CoachStatus.LOCKED && c.suggestedZoomRatio != null) {
                    val snapped = OpticalZoomStops.snapToNearestOptical(c.suggestedZoomRatio, capabilities.zoomStops)
                    currentZoom = snapped
                    pendingAutoZoom = false
                }
            }
        )
    }

    LaunchedEffect(currentZoom) {
        controller.setZoomRatio(currentZoom)
    }

    LaunchedEffect(selectedLook) {
        val lut = LutGenerator.getOrGeneratePresetLut(selectedLook, context.cacheDir)
        previewView.setLook(selectedLook, lut)
    }

    LaunchedEffect(coachMode, activeManualFrame, activePoseId, huntNonce, clearPinNonce, tiltDeg, orientationDeg) {
        controller.updateCoachState(
            OverlayState(
                isOverlayRunning = true,
                aiSuggestEnabled = true,
                coachMode = coachMode,
                viewfinderBounds = ViewfinderBounds.FULL_SCREEN,
                activeManualFrame = activeManualFrame,
                activePoseId = activePoseId,
                pendingHuntNonce = huntNonce,
                clearPinNonce = clearPinNonce,
                horizonTiltDegrees = tiltDeg,
                deviceOrientationDegrees = orientationDeg
            )
        )
    }

    LaunchedEffect(coaching, poseResult, tiltDeg, orientationDeg, activePoseId, coachMode) {
        gridViewRef?.updateState(
            OverlayState(
                isOverlayRunning = true,
                aiSuggestEnabled = true,
                showGuideLines = true,
                coachMode = coachMode,
                viewfinderBounds = ViewfinderBounds.FULL_SCREEN,
                horizonTiltDegrees = tiltDeg,
                isHorizonLevel = kotlin.math.abs(tiltDeg) <= 1.5f,
                deviceOrientationDegrees = orientationDeg,
                activeManualFrame = activeManualFrame,
                activePoseId = activePoseId,
                poseResult = poseResult,
                coaching = coaching
            )
        )
    }

    DisposableEffect(Unit) {
        val horizon = HorizonLevelTracker(context) { t, o ->
            tiltDeg = t
            orientationDeg = o
        }
        horizon.start()
        controller.start()
        onDispose {
            horizon.stop()
            controller.release()
        }
    }

    // Leica/Framed 3-zone darkroom layout: top bar -> true 3:4 optical viewfinder -> instrument deck
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SightlineColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Instrument Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                TactileIconButton(
                    icon = SightlineIcons.ArrowBack,
                    contentDescription = "Exit Pro Cam",
                    containerColor = SightlineColors.SurfaceLow,
                    onClick = onExitCamera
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (capabilities.supportsHdrExtension) {
                    MetaBadge("HDR")
                }
                if (capabilities.supportsRaw) {
                    MetaBadge("RAW")
                }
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
                    onClick = { controller.toggleLensFacing() }
                )
            }
        }

        // 2. True 3:4 WYSIWYG Optical Viewfinder (zero distortion / zero squeeze)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val frameW = min(maxWidth, maxHeight * (3f / 4f))
            val frameH = frameW * (4f / 3f)
            Box(
                modifier = Modifier
                    .size(frameW, frameH)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SightlineColors.SurfaceLow)
                    .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(18.dp))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = {
                        previewView.apply {
                            setOnTouchListener { v, event ->
                                if (event.actionMasked == MotionEvent.ACTION_UP) {
                                    val nx = (event.x / v.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (event.y / v.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    controller.focusAt(nx, ny)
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
                                    activeManualFrame = target
                                    showBoxOverlay = false
                                    pendingAutoZoom = true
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showEvDial && capabilities.evRange.last > capabilities.evRange.first) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SightlineColors.SurfaceLow)
                        .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    PrecisionDialSlider(
                        label = "Exposure Compensation",
                        value = evIndex.toFloat(),
                        range = capabilities.evRange.first.toFloat()..capabilities.evRange.last.toFloat(),
                        defaultValue = 0f,
                        formatValue = { "%+.1f EV".format(it * capabilities.evStep) },
                        onValueChange = { v ->
                            val idx = v.toInt()
                            evIndex = idx
                            controller.setExposureCompensation(idx)
                        }
                    )
                }
            }

            // Optical zoom ring + EV trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SightlineColors.SurfaceLow)
                        .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(50))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    capabilities.zoomStops.forEach { stop ->
                        val sel = kotlin.math.abs(currentZoom - stop.ratio) < 0.12f
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 40.dp, minHeight = 32.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) SightlineColors.FilmAmber else Color.Transparent)
                                .pressScaleClickable {
                                    pendingAutoZoom = false
                                    currentZoom = stop.ratio
                                    if ((isHuntActive || activeManualFrame != null) && stop.ratio <= 1.05f) {
                                        exitDirectedLock(resetZoom = false)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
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
                    if (capabilities.evRange.last > capabilities.evRange.first) {
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 32.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (showEvDial || evIndex != 0) SightlineColors.SurfaceHigh else Color.Transparent)
                                .pressScaleClickable { showEvDial = !showEvDial }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = SightlineIcons.ExposureEV,
                                contentDescription = "Exposure",
                                tint = if (evIndex != 0) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "%+.1f".format(evIndex * capabilities.evStep),
                                style = SightlineTypography.monoMeta(
                                    size = 10.5.sp,
                                    color = if (evIndex != 0) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                                    weight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }

            // Film Stock LUT Bar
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

            // Shutter Deck
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                InstrumentAction(
                    icon = SightlineIcons.Crosshair,
                    label = if (isHuntActive) "Exit" else "Hunt",
                    active = isHuntActive,
                    onClick = {
                        if (isHuntActive) {
                            exitDirectedLock(resetZoom = true)
                        } else {
                            activeManualFrame = null
                            showBoxOverlay = false
                            isHuntActive = true
                            pendingAutoZoom = true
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

                // Leica-style machined double-ring shutter button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(2.5.dp, SightlineColors.Ivory, CircleShape)
                        .pressScaleClickable {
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
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(SightlineColors.Ivory)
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
