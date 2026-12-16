package com.sightline.app.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ui.components.TactileIconButton
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography

@Composable
internal fun ProCameraPermissionGate(
    onOpenDarkroom: () -> Unit,
    onOpenOverlayHub: () -> Unit,
    onAllowCamera: () -> Unit
) {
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
                    .pressScaleClickable(onClick = onAllowCamera)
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
                Text(
                    "Allow Camera Access",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SightlineColors.Obsidian
                )
            }
        }
    }
}
