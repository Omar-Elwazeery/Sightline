package com.sightline.app.lab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.domain.AutoDevelopSuggestion
import com.sightline.app.domain.DiagnosticKind
import com.sightline.app.domain.PhotoScoreReport
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlin.math.roundToInt

@Composable
internal fun LabCritiqueOverlay(
    report: PhotoScoreReport,
    beforeScore: Int?,
    onApplyAutoDevelop: (AutoDevelopSuggestion) -> Unit,
    onDismiss: () -> Unit
) {
    val scoreColor = scoreAccentColor(report.overallScore)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8050504))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SightlineColors.SurfaceLow,
            border = BorderStroke(1.dp, SightlineColors.Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(scoreColor)
                        )
                        Text(
                            text = "SYSTEM-1 CRITIQUE",
                            style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.Ivory, FontWeight.Bold)
                        )
                        Text(
                            text = if (report.isNeuralBacked) "OFFLINE AI" else "OPTICAL",
                            style = SightlineTypography.monoMeta(9.sp, SightlineColors.WarmStone, FontWeight.SemiBold),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(SightlineColors.SurfaceMid)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(SightlineColors.SurfaceMid)
                            .pressScaleClickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "✕",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SightlineColors.WarmStone
                        )
                    }
                }

                // Hero Score & Meta
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SightlineColors.Obsidian)
                        .border(1.dp, scoreColor.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${report.overallScore}",
                            style = SightlineTypography.displaySerif(42.sp),
                            color = scoreColor
                        )
                        Text(
                            text = "/100",
                            style = SightlineTypography.monoMeta(12.sp, SightlineColors.WarmStone),
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = report.tierLabel.uppercase(),
                            style = SightlineTypography.monoMeta(11.sp, scoreColor, FontWeight.Bold)
                        )
                        Text(
                            text = "${report.bestRule.displayName} · ${(report.confidence * 100f).roundToInt()}% conf",
                            fontSize = 11.sp,
                            color = SightlineColors.WarmStone,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (beforeScore != null) {
                            val delta = report.overallScore - beforeScore
                            val deltaSign = if (delta >= 0) "+$delta" else "$delta"
                            val deltaColor = if (delta >= 0) SightlineColors.LockGreen else SightlineColors.FilmAmber
                            Text(
                                text = "SEE $beforeScore → TAKE ${report.overallScore} ($deltaSign)",
                                style = SightlineTypography.monoMeta(10.sp, deltaColor, FontWeight.Bold),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(deltaColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // 4 Sub-Score Bars
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SubScoreRow("Composition", report.subScores.composition)
                    SubScoreRow("Aesthetics", report.subScores.aesthetics)
                    SubScoreRow("Light & Color", report.subScores.lightAndColor)
                    SubScoreRow("Technical", report.subScores.technical)
                }

                // Diagnostics
                if (report.diagnostics.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(SightlineColors.Hairline)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "NOTES",
                            style = SightlineTypography.labelCaps(9.5.sp)
                        )
                        report.diagnostics.forEach { diag ->
                            val dotColor = if (diag.kind == DiagnosticKind.STRENGTH) {
                                SightlineColors.LockGreen
                            } else {
                                SightlineColors.FilmAmber
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 5.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = diag.title,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SightlineColors.Ivory
                                    )
                                    Text(
                                        text = diag.detail,
                                        fontSize = 11.5.sp,
                                        color = SightlineColors.WarmStone
                                    )
                                }
                            }
                        }
                    }
                }

                // 1-Tap Auto-Develop Suggestion
                val auto = report.autoDevelop
                if (auto != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(SightlineColors.SurfaceMid)
                            .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .pressScaleClickable {
                                onApplyAutoDevelop(auto)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "1-Tap Auto-Develop",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SightlineColors.FilmAmber
                            )
                            Text(
                                text = auto.summary,
                                fontSize = 11.sp,
                                color = SightlineColors.WarmStone,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(SightlineColors.FilmAmber)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = SightlineIcons.Sparkles,
                                contentDescription = "Apply Auto-Develop",
                                tint = SightlineColors.Obsidian,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Apply",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SightlineColors.Obsidian
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubScoreRow(label: String, value: Int) {
    val barColor = scoreAccentColor(value)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = SightlineColors.Ivory
            )
            Text(
                text = "$value",
                style = SightlineTypography.monoMeta(11.sp, barColor, FontWeight.Bold)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(SightlineColors.SurfaceHigh)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((value / 100f).coerceIn(0.04f, 1f))
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor)
            )
        }
    }
}

internal fun scoreAccentColor(score: Int): Color = when {
    score >= 78 -> SightlineColors.LockGreen
    score >= 56 -> SightlineColors.FilmAmber
    else -> SightlineColors.WarmStone
}
