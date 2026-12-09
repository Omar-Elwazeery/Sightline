package com.sightline.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.domain.AspectPreset
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideColor
import com.sightline.app.domain.OverlayState
import com.sightline.app.service.CompositionOverlayService
import com.sightline.app.service.MediaProjectionConsentActivity
import kotlin.math.min

private val ObsidianBg = Color(0xFF0B0F17)
private val CardSurface = Color(0xFF131A26)
private val CardBorder = Color(0xFF232E42)
private val GoldAccent = Color(0xFFF5B942)
private val EmeraldAccent = Color(0xFF34D399)
private val MutedText = Color(0xFF94A3B8)

private val SightlineColors = darkColorScheme(
    primary = GoldAccent,
    onPrimary = ObsidianBg,
    secondary = EmeraldAccent,
    background = ObsidianBg,
    surface = CardSurface,
    onBackground = Color.White,
    onSurface = Color.White
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        OverlayStateHolder.init(this)

        setContent {
            MaterialTheme(colorScheme = SightlineColors) {
                SightlineHomeScreen()
            }
        }
    }
}

@Composable
private fun SightlineHomeScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by OverlayStateHolder.state.collectAsState()

    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasNotifPerm by remember { mutableStateOf(hasNotificationPermission(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPerm = Settings.canDrawOverlays(context)
                hasNotifPerm = hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || hasNotificationPermission(context)
    }

    fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        context.startActivity(intent)
    }

    fun startOverlayAndLaunchCamera() {
        if (!Settings.canDrawOverlays(context)) {
            requestOverlayPermission()
            return
        }
        CompositionOverlayService.start(context)
        val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(camIntent)
        } catch (_: Throwable) {
            val fallback = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Sightline",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Pro composition coach over any camera",
                    fontSize = 13.sp,
                    color = MutedText
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x1F34D399))
                    .border(1.dp, Color(0x5534D399), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "100% Offline",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = EmeraldAccent
                )
            }
        }

        // Hero Live Composition Preview Card
        LiveRulePreviewCard(state = state)

        // Primary CTAs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { startOverlayAndLaunchCamera() },
                modifier = Modifier
                    .weight(1.35f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GoldAccent,
                    contentColor = ObsidianBg
                )
            ) {
                Text(
                    text = if (state.isOverlayRunning) "Open Camera" else "Start & Open Camera",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            OutlinedButton(
                onClick = {
                    if (!hasOverlayPerm) {
                        requestOverlayPermission()
                    } else if (state.isOverlayRunning) {
                        CompositionOverlayService.stop(context)
                    } else {
                        CompositionOverlayService.start(context)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (state.isOverlayRunning) Color(0xFFEF4444) else CardBorder
                )
            ) {
                Text(
                    text = if (state.isOverlayRunning) "Stop Overlay" else "Start Only",
                    color = if (state.isOverlayRunning) Color(0xFFFCA5A5) else Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp
                )
            }
        }

        // Permissions Checklist
        PermissionsCard(
            hasOverlay = hasOverlayPerm,
            hasNotif = hasNotifPerm,
            isRunning = state.isOverlayRunning,
            aiActive = state.aiSuggestEnabled,
            onGrantOverlay = { requestOverlayPermission() },
            onGrantNotif = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onEnableAi = {
                if (!hasOverlayPerm) {
                    requestOverlayPermission()
                } else {
                    if (!state.isOverlayRunning) {
                        CompositionOverlayService.start(context)
                    }
                    MediaProjectionConsentActivity.launch(context)
                }
            }
        )

        // Rule & Visual Settings
        SettingsCard(state = state)

        Text(
            text = "Tip: Add Sightline to your phone's Quick Settings tiles to toggle the overlay in 1 tap directly inside your Camera app.",
            fontSize = 12.sp,
            color = MutedText,
            lineHeight = 17.sp,
            modifier = Modifier.padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun LiveRulePreviewCard(state: OverlayState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1A2436), Color(0xFF0E1420), Color(0xFF1F2A3E))
                        )
                    )
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(12.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val primitives = CompositionGeometry.generate(
                        rule = state.activeRule,
                        transform = state.transform,
                        aspectRatio = w / h,
                        vanishingX = state.vanishingPointX,
                        vanishingY = state.vanishingPointY
                    )
                    val guideColor = Color(state.guideColor.argb).copy(alpha = state.opacity)
                    val secondaryColor = guideColor.copy(alpha = state.opacity * 0.45f)
                    val strokePx = state.strokeWidthDp.dp.toPx()
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)

                    for (line in primitives.lines) {
                        drawLine(
                            color = if (line.isSecondary) secondaryColor else guideColor,
                            start = Offset(line.x1 * w, line.y1 * h),
                            end = Offset(line.x2 * w, line.y2 * h),
                            strokeWidth = if (line.isSecondary) strokePx * 0.85f else strokePx,
                            cap = StrokeCap.Round,
                            pathEffect = if (line.isSecondary) dashEffect else null
                        )
                    }
                    for (arc in primitives.arcs) {
                        val cx = arc.cx * w
                        val cy = arc.cy * h
                        val rx = arc.radiusX * w
                        val ry = arc.radiusY * h
                        drawArc(
                            color = guideColor,
                            startAngle = arc.startAngleDeg,
                            sweepAngle = arc.sweepAngleDeg,
                            useCenter = false,
                            topLeft = Offset(cx - rx, cy - ry),
                            size = Size(rx * 2f, ry * 2f),
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    for (circle in primitives.circles) {
                        drawCircle(
                            color = secondaryColor,
                            radius = circle.radiusNorm * min(w, h),
                            center = Offset(circle.cx * w, circle.cy * h),
                            style = Stroke(width = strokePx * 0.85f, pathEffect = dashEffect)
                        )
                    }
                    for (pt in primitives.powerPoints) {
                        drawCircle(
                            color = guideColor,
                            radius = 4.dp.toPx(),
                            center = Offset(pt.x * w, pt.y * h)
                        )
                    }

                    if (state.showHorizonLevel) {
                        val cx = w * 0.5f
                        val cy = h * 0.5f
                        drawLine(
                            color = EmeraldAccent,
                            start = Offset(cx - 16.dp.toPx(), cy),
                            end = Offset(cx + 16.dp.toPx(), cy),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                // Rule pill badge inside preview
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xAA0B0F17))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = state.activeRule.displayName,
                        color = GoldAccent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (state.activeRule.supportsTransform) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC0B0F17))
                            .border(1.dp, Color(0x55F5B942), RoundedCornerShape(8.dp))
                            .clickable { OverlayStateHolder.cycleTransform() }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Flip / Rotate",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = state.activeRule.description,
                fontSize = 12.5.sp,
                color = MutedText,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun PermissionsCard(
    hasOverlay: Boolean,
    hasNotif: Boolean,
    isRunning: Boolean,
    aiActive: Boolean,
    onGrantOverlay: () -> Unit,
    onGrantNotif: () -> Unit,
    onEnableAi: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Setup & Live AI",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = Color.White
            )

            PermissionRow(
                title = "Display over other apps",
                subtitle = "Required to draw grids over your stock Camera app",
                granted = hasOverlay,
                actionText = "Grant",
                onClick = onGrantOverlay
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionRow(
                    title = "Overlay notification",
                    subtitle = "Keeps the floating pill alive in the background",
                    granted = hasNotif,
                    actionText = "Allow",
                    onClick = onGrantNotif
                )
            }

            PermissionRow(
                title = "Offline AI Scene Coach",
                subtitle = if (aiActive) "Active on-device (0 network)" else "Optional · analyzes viewfinder at 1 FPS when toggled",
                granted = aiActive,
                actionText = if (isRunning) "Enable AI" else "Start + AI",
                onClick = onEnableAi
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = MutedText, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        if (granted) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x2234D399))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(text = "Ready", color = EmeraldAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(GoldAccent)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(text = actionText, color = ObsidianBg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SettingsCard(state: OverlayState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Composition Rule",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = Color.White
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (rule in CompositionRule.entries) {
                    val selected = rule == state.activeRule
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) GoldAccent else Color(0xFF1D2638))
                            .clickable { OverlayStateHolder.setRule(rule) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = rule.shortLabel,
                            color = if (selected) ObsidianBg else Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Color swatches & Opacity
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "Line Color", color = Color.White, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (colorOption in GuideColor.entries) {
                        val selected = colorOption == state.guideColor
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(colorOption.argb))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) GoldAccent else Color(0x44FFFFFF),
                                    shape = CircleShape
                                )
                                .clickable { OverlayStateHolder.setColor(colorOption) }
                        )
                    }
                }
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Grid Opacity", color = Color.White, fontSize = 13.sp)
                    Text(text = "${(state.opacity * 100).toInt()}%", color = GoldAccent, fontSize = 13.sp)
                }
                Slider(
                    value = state.opacity,
                    onValueChange = { OverlayStateHolder.setOpacity(it) },
                    valueRange = 0.15f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = GoldAccent,
                        activeTrackColor = GoldAccent
                    )
                )
            }

            // Aspect ratio presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Default Viewfinder Frame", color = Color.White, fontSize = 13.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (preset in AspectPreset.entries) {
                        val active = state.viewfinderBounds == preset.bounds
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF28354D) else Color(0xFF1A2233))
                                .border(
                                    1.dp,
                                    if (active) GoldAccent else Color.Transparent,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { OverlayStateHolder.setViewfinderBounds(preset.bounds, persist = true) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset.label,
                                color = if (active) GoldAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            ToggleRow(
                title = "Auto-Fit Viewfinder",
                subtitle = "Automatically snap grid inside dark camera toolbars when AI is active",
                checked = state.autoFitViewfinder,
                onCheckedChange = { OverlayStateHolder.setAutoFitViewfinder(it) }
            )
            ToggleRow(
                title = "Live Horizon Level",
                subtitle = "Show real-time IMU tilt bar that snaps emerald when level",
                checked = state.showHorizonLevel,
                onCheckedChange = { OverlayStateHolder.setShowHorizonLevel(it) }
            )
            ToggleRow(
                title = "Haptic Framing Lock",
                subtitle = "Subtle micro-vibration when your subject locks onto a power point",
                checked = state.hapticLockEnabled,
                onCheckedChange = { OverlayStateHolder.setHapticLockEnabled(it) }
            )
            ToggleRow(
                title = "Auto-Apply AI Suggestions",
                subtitle = "Switch grids automatically instead of showing a tap-to-apply chip",
                checked = state.autoApplySuggestions,
                onCheckedChange = { OverlayStateHolder.setAutoApplySuggestions(it) }
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = MutedText, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = EmeraldAccent
            )
        )
    }
}

private fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}
