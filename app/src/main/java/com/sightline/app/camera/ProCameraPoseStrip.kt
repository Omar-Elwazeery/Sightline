package com.sightline.app.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ai.PoseSuggestion
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.PoseCategory
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.theme.SightlineColors

@Composable
internal fun ProCameraPoseStrip(
    selectedCategory: PoseCategory?,
    activePoseId: String?,
    poseSuggestions: List<PoseSuggestion>,
    onSelectCategory: (PoseCategory?) -> Unit,
    onSelectPose: (String) -> Unit
) {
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
                active = selectedCategory == null,
                onClick = { onSelectCategory(null) }
            )
            PoseCategory.entries.forEach { cat ->
                QuickInstrumentPill(
                    text = cat.label,
                    active = selectedCategory == cat,
                    onClick = { onSelectCategory(cat) }
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selectedCategory == null) {
                val list = poseSuggestions.ifEmpty {
                    listOf(
                        PoseSuggestion("couple_side_lean", "Shoulder Lean", "Couples"),
                        PoseSuggestion("group_trio_huddle", "Trio Huddle", "Groups"),
                        PoseSuggestion("stand_confident_stride", "Natural Stride", "Full body")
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
                            .pressScaleClickable { onSelectPose(sug.poseId) }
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
                PoseCatalog.ALL.filter { it.category == selectedCategory }.forEach { tpl ->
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
                            .pressScaleClickable { onSelectPose(tpl.id) }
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
