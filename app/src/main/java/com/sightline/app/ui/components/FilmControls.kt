package com.sightline.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlin.math.abs

fun Modifier.pressScaleClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "pressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

@Composable
fun TactileIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    containerColor: Color = SightlineColors.SurfaceMid,
    activeColor: Color = SightlineColors.FilmAmber,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> containerColor.copy(alpha = 0.45f)
        active -> activeColor
        else -> containerColor
    }
    val fg = when {
        !enabled -> SightlineColors.MutedAsh
        active -> SightlineColors.Obsidian
        else -> SightlineColors.Ivory
    }
    val borderColor = if (active) activeColor else SightlineColors.Hairline

    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .pressScaleClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
fun PrecisionDialSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    defaultValue: Float = 0f,
    formatValue: (Float) -> String = { v ->
        if (abs(v) < 0.005f) "0.00" else "%+.2f".format(v)
    },
    onValueChange: (Float) -> Unit
) {
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    var widthPx by remember { mutableIntStateOf(1) }

    val span = (range.endInclusive - range.start).coerceAtLeast(1e-4f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val originFraction = ((defaultValue - range.start) / span).coerceIn(0f, 1f)
    val isEdited = abs(value - defaultValue) > 0.008f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (isEdited) SightlineColors.Ivory else SightlineColors.WarmStone
            )
            Text(
                text = formatValue(value),
                style = SightlineTypography.monoMeta(
                    size = 11.5.sp,
                    color = if (isEdited) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                    weight = if (isEdited) FontWeight.SemiBold else FontWeight.Normal
                )
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(range) {
                    detectTapGestures(
                        onDoubleTap = { latestOnChange(defaultValue.coerceIn(range.start, range.endInclusive)) },
                        onTap = { offset ->
                            val frac = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            latestOnChange(range.start + frac * span)
                        }
                    )
                }
                .pointerInput(range) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val frac = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        latestOnChange(range.start + frac * span)
                    }
                }
        ) {
            val hPad = 8.dp.toPx()
            val trackLeft = hPad
            val trackRight = (size.width - hPad).coerceAtLeast(trackLeft + 1f)
            val trackWidth = trackRight - trackLeft
            val cy = size.height * 0.56f

            // 41 precision scale ticks
            val tickCount = 41
            for (i in 0 until tickCount) {
                val tf = i.toFloat() / (tickCount - 1)
                val x = trackLeft + tf * trackWidth
                val isMajor = i % 10 == 0
                val isMid = i % 5 == 0
                val tickH = when {
                    isMajor -> 10.dp.toPx()
                    isMid -> 7.dp.toPx()
                    else -> 4.dp.toPx()
                }
                drawLine(
                    color = if (isMajor) SightlineColors.WarmStone.copy(alpha = 0.65f) else SightlineColors.Hairline,
                    start = Offset(x, cy - tickH * 0.5f),
                    end = Offset(x, cy + tickH * 0.5f),
                    strokeWidth = if (isMajor) 1.3.dp.toPx() else 0.9.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Origin tick marker
            val originX = trackLeft + originFraction * trackWidth
            drawCircle(
                color = SightlineColors.WarmStone.copy(alpha = 0.85f),
                radius = 2.dp.toPx(),
                center = Offset(originX, cy - 9.dp.toPx())
            )

            // Active fill range from default origin to thumb
            val thumbX = trackLeft + fraction * trackWidth
            drawLine(
                color = SightlineColors.FilmAmber,
                start = Offset(originX, cy),
                end = Offset(thumbX, cy),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Brass vertical needle + crown dot
            drawLine(
                color = SightlineColors.Ivory,
                start = Offset(thumbX, cy - 10.dp.toPx()),
                end = Offset(thumbX, cy + 10.dp.toPx()),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = SightlineColors.FilmAmber,
                radius = 3.dp.toPx(),
                center = Offset(thumbX, cy - 12.dp.toPx())
            )
        }
    }
}

data class NavDockItem(
    val label: String,
    val icon: ImageVector
)

@Composable
fun FloatingNavDock(
    items: List<NavDockItem>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(30.dp))
            .background(Color(0xEE121210))
            .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(30.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { index, item ->
            val selected = index == activeIndex
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 52.dp, minHeight = 46.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (selected) SightlineColors.SurfaceHigh else Color.Transparent)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) SightlineColors.FilmAmber.copy(alpha = 0.45f) else Color.Transparent,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .pressScaleClickable { onSelect(index) }
                    .padding(horizontal = if (selected) 15.dp else 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = if (selected) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                    modifier = Modifier.size(18.dp)
                )
                if (selected) {
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = item.label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SightlineColors.Ivory
                    )
                }
            }
        }
    }
}
