package com.sightline.app.lab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.lab.CurvePoint
import com.sightline.app.lab.ToneCurves
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlin.math.hypot

private enum class CurveChannel(val label: String, val color: Color) {
    RGB("RGB", SightlineColors.Ivory),
    RED("R", SightlineColors.LeicaRed),
    GREEN("G", SightlineColors.LockGreen),
    BLUE("B", Color(0xFF60A5FA))
}

@Composable
fun ToneCurveEditor(
    curves: ToneCurves,
    onCurvesChanged: (ToneCurves) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedChannel by remember { mutableStateOf(CurveChannel.RGB) }
    var draggingIdx by remember { mutableIntStateOf(-1) }

    val activePoints = when (selectedChannel) {
        CurveChannel.RGB -> curves.rgb
        CurveChannel.RED -> curves.red
        CurveChannel.GREEN -> curves.green
        CurveChannel.BLUE -> curves.blue
    }

    fun updateActive(nextPoints: List<CurvePoint>) {
        val sorted = nextPoints
            .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }
        val updated = when (selectedChannel) {
            CurveChannel.RGB -> curves.copy(rgb = sorted)
            CurveChannel.RED -> curves.copy(red = sorted)
            CurveChannel.GREEN -> curves.copy(green = sorted)
            CurveChannel.BLUE -> curves.copy(blue = sorted)
        }
        onCurvesChanged(updated)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CurveChannel.entries.forEach { ch ->
                    val selected = ch == selectedChannel
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 42.dp, minHeight = 32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) ch.color else SightlineColors.SurfaceMid)
                            .border(
                                1.dp,
                                if (selected) ch.color else SightlineColors.Hairline,
                                RoundedCornerShape(16.dp)
                            )
                            .pressScaleClickable { selectedChannel = ch }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ch.label,
                            style = SightlineTypography.monoMeta(
                                size = 11.sp,
                                color = if (selected) SightlineColors.Obsidian else SightlineColors.Ivory,
                                weight = FontWeight.Bold
                            )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(SightlineColors.SurfaceMid)
                    .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(14.dp))
                    .pressScaleClickable { updateActive(ToneCurves.DEFAULT_POINTS) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = SightlineIcons.ResetIcon,
                    contentDescription = "Reset curve",
                    tint = SightlineColors.WarmStone,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "Reset",
                    fontSize = 11.sp,
                    color = SightlineColors.WarmStone,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val sampled = remember(activePoints) {
            ToneCurves.sampleChannel(activePoints, size = 128)
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(146.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SightlineColors.SurfaceLow)
                .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(14.dp))
                .pointerInput(selectedChannel, activePoints) {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (offset.x / w).coerceIn(0f, 1f)
                            val ny = (1f - offset.y / h).coerceIn(0f, 1f)
                            val hitIdx = activePoints.indexOfFirst {
                                hypot((it.x - nx).toDouble(), (it.y - ny).toDouble()) < 0.08
                            }
                            if (hitIdx > 0 && hitIdx < activePoints.lastIndex && activePoints.size > 2) {
                                updateActive(activePoints.toMutableList().apply { removeAt(hitIdx) })
                            }
                        },
                        onTap = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (offset.x / w).coerceIn(0.02f, 0.98f)
                            val ny = (1f - offset.y / h).coerceIn(0f, 1f)
                            val near = activePoints.any {
                                hypot((it.x - nx).toDouble(), (it.y - ny).toDouble()) < 0.06
                            }
                            if (!near && activePoints.size < 8) {
                                updateActive(activePoints + CurvePoint(nx, ny))
                            }
                        }
                    )
                }
                .pointerInput(selectedChannel, activePoints) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (start.x / w).coerceIn(0f, 1f)
                            val ny = (1f - start.y / h).coerceIn(0f, 1f)
                            val nearest = activePoints.withIndex().minByOrNull { (_, p) ->
                                hypot((p.x - nx).toDouble(), (p.y - ny).toDouble())
                            }
                            draggingIdx = if (nearest != null &&
                                hypot((nearest.value.x - nx).toDouble(), (nearest.value.y - ny).toDouble()) < 0.14
                            ) {
                                nearest.index
                            } else {
                                -1
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val idx = draggingIdx
                            if (idx !in activePoints.indices) return@detectDragGestures
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (change.position.x / w).coerceIn(0f, 1f)
                            val ny = (1f - change.position.y / h).coerceIn(0f, 1f)
                            val mutable = activePoints.toMutableList()
                            val minX = if (idx == 0) 0f else (mutable[idx - 1].x + 0.03f)
                            val maxX = if (idx == mutable.lastIndex) 1f else (mutable[idx + 1].x - 0.03f)
                            val clampedX = if (idx == 0) 0f else if (idx == mutable.lastIndex) 1f else nx.coerceIn(minX, maxX)
                            mutable[idx] = CurvePoint(clampedX, ny)
                            updateActive(mutable)
                        },
                        onDragEnd = { draggingIdx = -1 },
                        onDragCancel = { draggingIdx = -1 }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            val gridPaint = SightlineColors.Hairline
            for (i in 1..3) {
                val gx = w * (i / 4f)
                val gy = h * (i / 4f)
                drawLine(gridPaint, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1.dp.toPx())
                drawLine(gridPaint, Offset(0f, gy), Offset(w, gy), strokeWidth = 1.dp.toPx())
            }
            drawLine(
                SightlineColors.MutedAsh.copy(alpha = 0.35f),
                Offset(0f, h),
                Offset(w, 0f),
                strokeWidth = 1.dp.toPx()
            )

            val path = Path()
            for (i in sampled.indices) {
                val px = (i.toFloat() / (sampled.size - 1)) * w
                val py = (1f - sampled[i]) * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(
                path = path,
                color = selectedChannel.color,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
            )

            activePoints.forEachIndexed { idx, pt ->
                val cx = pt.x * w
                val cy = (1f - pt.y) * h
                val ringColor = if (idx == draggingIdx) SightlineColors.FilmAmber else selectedChannel.color
                drawCircle(color = SightlineColors.Obsidian, radius = 6.5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(
                    color = ringColor,
                    radius = if (idx == draggingIdx) 6.dp.toPx() else 5.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
    }
}
