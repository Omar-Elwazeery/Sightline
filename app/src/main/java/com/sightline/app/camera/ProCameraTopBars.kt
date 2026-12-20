package com.sightline.app.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionRule
import com.sightline.app.ui.components.TactileIconButton
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography

@Composable
internal fun ProCameraTopInstrumentBar(
    coaching: CoachingInstruction,
    flashOn: Boolean,
    onOpenDarkroom: () -> Unit,
    onOpenOverlayHub: () -> Unit,
    onToggleFlash: () -> Unit,
    onFlipCamera: () -> Unit
) {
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
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (coaching.status == CoachStatus.LOCKED && coaching.shotScore != null) {
                    Text(
                        text = "${coaching.shotScore}",
                        style = SightlineTypography.monoMeta(
                            size = 11.sp,
                            color = SightlineColors.Obsidian,
                            weight = FontWeight.Bold
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(SightlineColors.LockGreen)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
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
                onClick = onToggleFlash
            )
            TactileIconButton(
                icon = SightlineIcons.FlipCamera,
                contentDescription = "Flip Camera",
                containerColor = SightlineColors.SurfaceLow,
                onClick = onFlipCamera
            )
        }
    }
}

@Composable
internal fun ProCameraQuickControlsBar(
    telemetry: LiveCameraTelemetry,
    effectiveFocal35: Int,
    isDigitalCrop: Boolean,
    isManualExposure: Boolean,
    capabilities: ProCameraCapabilities,
    captureAspect: CaptureAspect,
    showGuideLines: Boolean,
    activeRule: CompositionRule,
    autoZoomEnabled: Boolean,
    timerSeconds: Int,
    onToggleRawDng: () -> Unit,
    onCycleAspect: () -> Unit,
    onCycleGrid: () -> Unit,
    onToggleAutoZoom: () -> Unit,
    onCycleTimer: () -> Unit
) {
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
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (capabilities.supportsRawDng) {
                QuickInstrumentPill(
                    text = "RAW",
                    active = capabilities.isRawDngEnabled,
                    onClick = onToggleRawDng
                )
            }
            QuickInstrumentPill(
                text = captureAspect.label,
                active = captureAspect != CaptureAspect.RATIO_3_4,
                onClick = onCycleAspect
            )
            QuickInstrumentPill(
                text = if (showGuideLines) activeRule.shortLabel else "Grid Off",
                active = showGuideLines,
                onClick = onCycleGrid
            )
            if (AutoZoomPolicy.canAutoZoom(
                    stops = capabilities.zoomStops,
                    captureMp = capabilities.mainCaptureMegapixels,
                    maxZoomRatio = capabilities.mainMaxZoom
                )
            ) {
                QuickInstrumentPill(
                    text = "Auto Z",
                    active = autoZoomEnabled,
                    onClick = onToggleAutoZoom
                )
            }
            QuickInstrumentPill(
                text = if (timerSeconds == 0) "Timer" else "${timerSeconds}s",
                active = timerSeconds > 0,
                onClick = onCycleTimer
            )
        }
    }
}
