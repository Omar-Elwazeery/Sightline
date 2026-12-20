package com.sightline.app.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography

@Composable
internal fun QuickInstrumentPill(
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
            maxLines = 1,
            softWrap = false,
            style = SightlineTypography.monoMeta(
                10.sp,
                if (active) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                FontWeight.SemiBold
            )
        )
    }
}

@Composable
internal fun MetaBadge(text: String) {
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
internal fun InstrumentAction(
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
