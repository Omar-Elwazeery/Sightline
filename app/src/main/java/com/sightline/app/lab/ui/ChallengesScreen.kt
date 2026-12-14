package com.sightline.app.lab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.domain.PhotoAssignment
import com.sightline.app.domain.PhotoAssignments
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography

@Composable
fun ChallengesScreen(
    activeAssignmentId: String?,
    completedIds: Set<String>,
    onSelectAssignment: (PhotoAssignment) -> Unit
) {
    val total = PhotoAssignments.ALL.size
    val doneCount = completedIds.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Assignments",
                    style = SightlineTypography.displaySerif(30.sp)
                )
                Text(
                    text = "Offline field studies evaluated by the coach.",
                    fontSize = 13.sp,
                    color = SightlineColors.WarmStone
                )
            }
            Text(
                text = "%02d / %02d".format(doneCount, total),
                style = SightlineTypography.monoMeta(
                    size = 13.sp,
                    color = if (doneCount > 0) SightlineColors.LockGreen else SightlineColors.FilmAmber,
                    weight = FontWeight.SemiBold
                )
            )
        }

        // 10-frame analog film strip progress indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            PhotoAssignments.ALL.forEach { assignment ->
                val isDone = assignment.id in completedIds
                val isActive = assignment.id == activeAssignmentId
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            when {
                                isDone -> SightlineColors.LockGreen
                                isActive -> SightlineColors.FilmAmber
                                else -> SightlineColors.SurfaceHigh
                            }
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        PhotoAssignments.ALL.forEachIndexed { index, assignment ->
            val isDone = assignment.id in completedIds
            val isActive = assignment.id == activeAssignmentId
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isActive) SightlineColors.SurfaceMid else SightlineColors.SurfaceLow,
                border = BorderStroke(
                    1.dp,
                    when {
                        isActive -> SightlineColors.FilmAmber
                        isDone -> SightlineColors.LockGreen.copy(alpha = 0.45f)
                        else -> SightlineColors.Hairline
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScaleClickable { onSelectAssignment(assignment) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SightlineColors.SurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "%02d".format(index + 1),
                            style = SightlineTypography.monoMeta(
                                size = 12.sp,
                                color = when {
                                    isDone -> SightlineColors.LockGreen
                                    isActive -> SightlineColors.FilmAmber
                                    else -> SightlineColors.WarmStone
                                },
                                weight = FontWeight.SemiBold
                            )
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = assignment.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SightlineColors.Ivory
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = assignment.prompt,
                            fontSize = 12.sp,
                            color = SightlineColors.WarmStone,
                            lineHeight = 16.5.sp
                        )
                    }

                    when {
                        isDone -> Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(SightlineColors.LockGreen),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = SightlineIcons.CheckMark,
                                contentDescription = "Done",
                                tint = SightlineColors.Obsidian,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        isActive -> Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SightlineColors.FilmAmber)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "ACTIVE",
                                style = SightlineTypography.monoMeta(10.sp, SightlineColors.Obsidian, FontWeight.Bold)
                            )
                        }
                        else -> Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(50))
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = assignment.ruleLabel,
                                style = SightlineTypography.monoMeta(10.sp, SightlineColors.WarmStone)
                            )
                        }
                    }
                }
            }
        }
    }
}
