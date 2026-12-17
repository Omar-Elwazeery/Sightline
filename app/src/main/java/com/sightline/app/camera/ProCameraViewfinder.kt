package com.sightline.app.camera

import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.PoseTransform
import com.sightline.app.domain.ViewfinderBounds
import com.sightline.app.overlay.CompositionGridView
import com.sightline.app.overlay.ManualFrameOverlayView
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
internal fun ProCameraViewfinderStage(
    modifier: Modifier,
    captureAspect: CaptureAspect,
    previewView: GlCameraPreviewView,
    coachMode: CoachMode,
    poseTransform: PoseTransform,
    capabilities: ProCameraCapabilities,
    hardwareZoom: Float,
    displayZoom: Float,
    effectiveFocal35: Int,
    isDigitalCrop: Boolean,
    isScrubbingZoom: Boolean,
    coaching: CoachingInstruction,
    telemetry: LiveCameraTelemetry,
    flashOn: Boolean,
    countdownRemaining: Int,
    isHuntActive: Boolean,
    huntCandidates: List<HuntRecommendation>,
    activeHuntIndex: Int,
    activeManualFrame: ManualFrameTarget?,
    showBoxOverlay: Boolean,
    orientationDeg: Int,
    shutterFlash: Boolean,
    focusPointPx: Offset?,
    focusReticleVisible: Boolean,
    onGridViewCreated: (CompositionGridView) -> Unit,
    onScrubbingZoomChange: (Boolean) -> Unit,
    onHardwareZoomChange: (Float) -> Unit,
    onPoseTransformChange: (PoseTransform) -> Unit,
    onFlingPose: (forward: Boolean) -> Unit,
    onLongPressPin: (px: Offset, normX: Float, normY: Float) -> Unit,
    onTapFocus: (px: Offset, normX: Float, normY: Float) -> Unit,
    onEnableLowLightFlash: () -> Unit,
    onClearPin: () -> Unit,
    onCycleHuntIdea: () -> Unit,
    onCommitManualFrame: (ManualFrameTarget) -> Unit,
    onCancelManualFrame: () -> Unit
) {
    val latestCoachMode by rememberUpdatedState(coachMode)
    val latestPoseTransform by rememberUpdatedState(poseTransform)
    val latestCapabilities by rememberUpdatedState(capabilities)
    val latestHardwareZoom by rememberUpdatedState(hardwareZoom)
    val latestOrientationDeg by rememberUpdatedState(orientationDeg)

    BoxWithConstraints(
        modifier = modifier,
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
                                if (latestCoachMode != CoachMode.POSE) {
                                    onScrubbingZoomChange(true)
                                }
                                return true
                            }

                            override fun onScale(detector: ScaleGestureDetector): Boolean {
                                if (latestCoachMode == CoachMode.POSE) {
                                    val cur = latestPoseTransform
                                    onPoseTransformChange(
                                        cur.copy(scale = (cur.scale * detector.scaleFactor).coerceIn(0.55f, 1.65f))
                                    )
                                } else {
                                    val caps = latestCapabilities
                                    onHardwareZoomChange(
                                        (latestHardwareZoom * detector.scaleFactor).coerceIn(caps.minZoom, caps.maxZoom)
                                    )
                                }
                                return true
                            }

                            override fun onScaleEnd(detector: ScaleGestureDetector) {
                                isScaling = false
                                onScrubbingZoomChange(false)
                            }
                        }
                    )

                    val tapDetector = GestureDetector(
                        ctx,
                        object : GestureDetector.SimpleOnGestureListener() {
                            override fun onDoubleTap(e: MotionEvent): Boolean {
                                if (latestCoachMode == CoachMode.POSE) {
                                    onPoseTransformChange(PoseTransform())
                                    return true
                                }
                                return false
                            }

                            override fun onFling(
                                e1: MotionEvent?,
                                e2: MotionEvent,
                                velocityX: Float,
                                velocityY: Float
                            ): Boolean {
                                if (latestCoachMode != CoachMode.POSE || e1 == null || isScaling) return false
                                val dx = e2.x - e1.x
                                val dy = e2.y - e1.y
                                if (abs(velocityX) > 1200f && abs(dx) > 110f && abs(dy) < 100f) {
                                    onFlingPose(dx < 0f)
                                    return true
                                }
                                return false
                            }

                            override fun onLongPress(e: MotionEvent) {
                                if (latestCoachMode == CoachMode.POSE || isScaling) return
                                didLongPress = true
                                val vw = previewView.width.coerceAtLeast(1).toFloat()
                                val vh = previewView.height.coerceAtLeast(1).toFloat()
                                val nx = (e.x / vw).coerceIn(0.06f, 0.94f)
                                val ny = (e.y / vh).coerceIn(0.06f, 0.94f)
                                onLongPressPin(Offset(e.x, e.y), nx, ny)
                            }
                        }
                    )

                    previewView.apply {
                        setOnTouchListener { v, event ->
                            val inPose = latestCoachMode == CoachMode.POSE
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
                                            val cur = latestPoseTransform
                                            onPoseTransformChange(
                                                cur.copy(
                                                    offsetX = (cur.offsetX + dx).coerceIn(-0.38f, 0.38f),
                                                    offsetY = (cur.offsetY + dy).coerceIn(-0.38f, 0.38f)
                                                )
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
                                            onTapFocus(Offset(event.x, event.y), nx, ny)
                                        }
                                    }
                                    isDraggingPose = false
                                    didLongPress = false
                                }
                                MotionEvent.ACTION_CANCEL -> {
                                    isDraggingPose = false
                                    isScaling = false
                                    didLongPress = false
                                    onScrubbingZoomChange(false)
                                }
                            }
                            true
                        }
                    }
                }
            )
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> CompositionGridView(ctx).also(onGridViewCreated) }
            )

            if (focusPointPx != null) {
                ProCameraFocusReticle(
                    focusPointPx = focusPointPx,
                    visible = focusReticleVisible
                )
            }

            if (telemetry.suggestFlash && !flashOn && countdownRemaining == 0) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xCC090908))
                        .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .pressScaleClickable(onClick = onEnableLowLightFlash)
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
            } else if (coaching.systemOneHint != null &&
                coaching.status != com.sightline.app.domain.CoachStatus.LOCKED &&
                !isScrubbingZoom &&
                countdownRemaining == 0
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xC0090908))
                        .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = coaching.systemOneHint,
                        style = SightlineTypography.monoMeta(9.5.sp, SightlineColors.FilmAmber, FontWeight.Medium)
                    )
                }
            }

            if (coaching.isSubjectPinned && !isHuntActive && activeManualFrame == null && countdownRemaining == 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xCC090908))
                        .border(1.dp, SightlineColors.Ivory.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .pressScaleClickable(onClick = onClearPin)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "× Clear Pin",
                        style = SightlineTypography.monoMeta(10.sp, SightlineColors.Ivory, FontWeight.SemiBold)
                    )
                }
            }

            if (isHuntActive && huntCandidates.isNotEmpty() && !isScrubbingZoom && countdownRemaining == 0) {
                val curIdea = huntCandidates[activeHuntIndex.coerceIn(0, huntCandidates.lastIndex)]
                val canCycle = huntCandidates.size > 1
                val scorePart = curIdea.predictedScore?.let { " · $it" } ?: ""
                val label = if (canCycle) {
                    "Idea ${activeHuntIndex + 1}/${huntCandidates.size} · ${curIdea.styleTag}$scorePart ↻"
                } else {
                    "${curIdea.styleTag}$scorePart"
                }
                if (canCycle || curIdea.predictedScore != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (coaching.suggestedZoomRatio != null) 44.dp else 14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xD8090908))
                            .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.65f), RoundedCornerShape(50))
                            .pressScaleClickable(enabled = canCycle, onClick = onCycleHuntIdea)
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
                        )
                    }
                }
            }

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

            if (countdownRemaining > 0) {
                ProCameraCountdownOverlay(countdownRemaining)
            }

            if (showBoxOverlay) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ManualFrameOverlayView(
                            context = ctx,
                            boundsProvider = { ViewfinderBounds.FULL_SCREEN },
                            orientationProvider = { latestOrientationDeg },
                            onCommit = onCommitManualFrame,
                            onCancel = onCancelManualFrame
                        )
                    }
                )
            }

            AnimatedVisibility(
                visible = shutterFlash,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize().background(SightlineColors.Ivory.copy(alpha = 0.7f)))
            }
        }
    }
}

@Composable
private fun ProCameraFocusReticle(
    focusPointPx: Offset,
    visible: Boolean
) {
    val density = LocalDensity.current
    val reticleScale by animateFloatAsState(
        targetValue = if (visible) 1.0f else 1.28f,
        animationSpec = tween(durationMillis = 220),
        label = "focusReticleScale"
    )
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(260))
    ) {
        val boxSizePx = with(density) { 58.dp.toPx() }
        Canvas(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (focusPointPx.x - boxSizePx * 0.5f).roundToInt(),
                        (focusPointPx.y - boxSizePx * 0.5f).roundToInt()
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
            drawLine(gold, Offset(0f, arm), Offset(0f, 0f), stroke, StrokeCap.Round)
            drawLine(gold, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Round)
            drawLine(gold, Offset(w - arm, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
            drawLine(gold, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Round)
            drawLine(gold, Offset(0f, h - arm), Offset(0f, h), stroke, StrokeCap.Round)
            drawLine(gold, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Round)
            drawLine(gold, Offset(w - arm, h), Offset(w, h), stroke, StrokeCap.Round)
            drawLine(gold, Offset(w, h - arm), Offset(w, h), stroke, StrokeCap.Round)
            drawCircle(gold, radius = 2.2.dp.toPx(), center = Offset(w * 0.5f, h * 0.5f))
        }
    }
}

@Composable
private fun ProCameraCountdownOverlay(countdownRemaining: Int) {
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
