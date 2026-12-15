package com.sightline.app.lab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.sightline.app.lab.ColorGradeWheel
import com.sightline.app.lab.HslBand
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal fun hslChipColor(band: HslBand): Color = when (band) {
    HslBand.RED -> Color(0xFFE05252)
    HslBand.ORANGE -> Color(0xFFE88D38)
    HslBand.YELLOW -> Color(0xFFE8C840)
    HslBand.GREEN -> Color(0xFF4ADE80)
    HslBand.AQUA -> Color(0xFF38BDF8)
    HslBand.BLUE -> Color(0xFF60A5FA)
    HslBand.PURPLE -> Color(0xFFA78BFA)
    HslBand.MAGENTA -> Color(0xFFF472B6)
}

@Composable
internal fun ColorGradingWheelCanvas(
    wheel: ColorGradeWheel,
    onWheelChange: (ColorGradeWheel) -> Unit
) {
    val wheelSize = 108.dp
    Canvas(
        modifier = Modifier
            .size(wheelSize)
            .clip(CircleShape)
            .pointerInput(wheel) {
                detectTapGestures(
                    onDoubleTap = { onWheelChange(wheel.copy(hueDeg = 0f, sat = 0f)) }
                )
            }
            .pointerInput(wheel) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val r = (minOf(size.width, size.height) * 0.46f).coerceAtLeast(1f)
                    val dx = change.position.x - cx
                    val dy = change.position.y - cy
                    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    val sat = (dist / r).coerceIn(0f, 1f)
                    val deg = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 360f) % 360f
                    onWheelChange(wheel.copy(hueDeg = deg, sat = sat))
                }
            }
    ) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val radius = minOf(size.width, size.height) * 0.48f

        drawCircle(
            brush = Brush.sweepGradient(
                listOf(
                    Color(0xFFE55B5B),
                    Color(0xFFE8A838),
                    Color(0xFFE6DC50),
                    Color(0xFF4ADE80),
                    Color(0xFF38BDF8),
                    Color(0xFF60A5FA),
                    Color(0xFFC084FC),
                    Color(0xFFE55B5B)
                ),
                center = Offset(cx, cy)
            ),
            radius = radius,
            center = Offset(cx, cy)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1A1917), Color(0xCC1A1917), Color.Transparent),
                center = Offset(cx, cy),
                radius = radius
            ),
            radius = radius,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color(0x44FFFFFF),
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(Color(0x66FFFFFF), radius = 2.dp.toPx(), center = Offset(cx, cy))

        val rad = Math.toRadians(wheel.hueDeg.toDouble())
        val px = cx + (cos(rad) * wheel.sat.coerceIn(0f, 1f) * radius * 0.92f).toFloat()
        val py = cy + (sin(rad) * wheel.sat.coerceIn(0f, 1f) * radius * 0.92f).toFloat()
        drawLine(Color(0xAAFFFFFF), Offset(cx, cy), Offset(px, py), strokeWidth = 1.2.dp.toPx())
        drawCircle(Color(0xFF090908), radius = 7.dp.toPx(), center = Offset(px, py))
        drawCircle(Color(0xFFFFD60A), radius = 5.5.dp.toPx(), center = Offset(px, py), style = Stroke(2.dp.toPx()))
    }
}
