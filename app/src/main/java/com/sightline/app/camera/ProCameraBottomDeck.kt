package com.sightline.app.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ai.PoseSuggestion
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.PoseCategory
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlin.math.abs
import kotlin.math.exp

@Composable
internal fun ProCameraBottomDeck(
    capabilities: ProCameraCapabilities,
    telemetry: LiveCameraTelemetry,
    effectiveFocal35: Int,
    displayZoom: Float,
    hardwareZoom: Float,
    isScrubbingZoom: Boolean,
    showExposurePanel: Boolean,
    exposureTab: ExposureTab,
    manualShutterNs: Long?,
    manualIso: Int?,
    evIndex: Int,
    isManualExposure: Boolean,
    coachMode: CoachMode,
    selectedPoseCategory: PoseCategory?,
    activePoseId: String?,
    poseSuggestions: List<PoseSuggestion>,
    selectedLook: FilmLookPreset,
    isHuntActive: Boolean,
    activeManualFrame: ManualFrameTarget?,
    showBoxOverlay: Boolean,
    countdownRemaining: Int,
    onSelectExposureTab: (ExposureTab) -> Unit,
    onSelectAutoExposure: () -> Unit,
    onSelectShutter: (Long) -> Unit,
    onSelectIso: (Int) -> Unit,
    onChangeEv: (Int) -> Unit,
    onToggleExposurePanel: () -> Unit,
    onSelectPoseCategory: (PoseCategory?) -> Unit,
    onSelectPose: (String) -> Unit,
    onSelectZoomStop: (ZoomStop) -> Unit,
    onScrubZoomStart: () -> Unit,
    onScrubZoomDelta: (Float) -> Unit,
    onScrubZoomEnd: () -> Unit,
    onSelectLook: (FilmLookPreset) -> Unit,
    onToggleScan: () -> Unit,
    onToggleBox: () -> Unit,
    onShutterTap: () -> Unit,
    onPoseAction: () -> Unit,
    onAutoAction: () -> Unit
) {
    val latestHardwareZoom by rememberUpdatedState(hardwareZoom)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showExposurePanel) {
            ProCameraExposurePanel(
                capabilities = capabilities,
                telemetry = telemetry,
                effectiveFocal35 = effectiveFocal35,
                exposureTab = exposureTab,
                manualShutterNs = manualShutterNs,
                manualIso = manualIso,
                evIndex = evIndex,
                onSelectTab = onSelectExposureTab,
                onSelectAuto = onSelectAutoExposure,
                onSelectShutter = onSelectShutter,
                onSelectIso = onSelectIso,
                onChangeEv = onChangeEv
            )
        }

        if (coachMode == CoachMode.POSE) {
            ProCameraPoseStrip(
                selectedCategory = selectedPoseCategory,
                activePoseId = activePoseId,
                poseSuggestions = poseSuggestions,
                onSelectCategory = onSelectPoseCategory,
                onSelectPose = onSelectPose
            )
        }

        // Optical Zoom Ring + Exposure Trigger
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
                            onDragStart = { onScrubZoomStart() },
                            onDragEnd = { onScrubZoomEnd() },
                            onDragCancel = { onScrubZoomEnd() },
                            onHorizontalDrag = { _, dragAmount ->
                                val factor = exp(dragAmount * 0.0065f)
                                onScrubZoomDelta(
                                    (latestHardwareZoom * factor).coerceIn(capabilities.minZoom, capabilities.maxZoom)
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
                            .pressScaleClickable { onSelectZoomStop(stop) }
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
                        .pressScaleClickable(onClick = onToggleExposurePanel)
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
                        .pressScaleClickable { onSelectLook(preset) }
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
                label = if (isHuntActive) "Exit" else "Scan",
                active = isHuntActive,
                onClick = onToggleScan
            )
            InstrumentAction(
                icon = SightlineIcons.CropBox,
                label = "Box",
                active = activeManualFrame != null || showBoxOverlay,
                onClick = onToggleBox
            )

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(
                        2.5.dp,
                        if (countdownRemaining > 0) SightlineColors.FilmAmber else SightlineColors.Ivory,
                        CircleShape
                    )
                    .pressScaleClickable(onClick = onShutterTap)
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
                onClick = onPoseAction
            )
            InstrumentAction(
                icon = SightlineIcons.Viewfinder,
                label = "Auto",
                active = coachMode == CoachMode.AUTO && !isHuntActive && activeManualFrame == null,
                onClick = onAutoAction
            )
        }
    }
}
