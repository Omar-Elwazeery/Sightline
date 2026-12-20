package com.sightline.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.CoachMode
import com.sightline.app.service.CompositionOverlayService
import com.sightline.app.service.MediaProjectionConsentActivity
import com.sightline.app.ui.components.PrecisionDialSlider
import com.sightline.app.ui.components.TactileIconButton
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography

@Composable
fun CoachHomeScreen(
    modifier: Modifier = Modifier,
    onOpenGuide: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by OverlayStateHolder.state.collectAsState()

    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasNotifPerm by remember { mutableStateOf(hasNotificationPermission(context)) }
    var notifPrompted by rememberSaveable { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
        notifPrompted = true
    }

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

    fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        context.startActivity(intent)
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val activity = context.findActivity()
        val canShowRationale = activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        if (notifPrompted && !canShowRationale) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            context.startActivity(intent)
        } else {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun openCameraApp() {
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

    fun startOpticalGuides() {
        if (!Settings.canDrawOverlays(context)) {
            openOverlayPermissionSettings()
            return
        }
        CompositionOverlayService.start(context)
        openCameraApp()
    }

    fun startLiveAiVision() {
        if (!Settings.canDrawOverlays(context)) {
            openOverlayPermissionSettings()
            return
        }
        CompositionOverlayService.start(context)
        if (!state.aiSuggestEnabled) {
            MediaProjectionConsentActivity.launch(context, openCameraAfter = true)
        } else {
            openCameraApp()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Editorial Leica header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(SightlineColors.LeicaRed)
                    )
                    Text(
                        text = "Overlay",
                        style = SightlineTypography.displaySerif(30.sp)
                    )
                }
                Text(
                    text = "Ghost-mode guides & optional AI over your stock camera",
                    fontSize = 13.sp,
                    color = SightlineColors.WarmStone
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SightlineColors.SurfaceLow)
                        .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(50))
                        .pressScaleClickable(onClick = onOpenGuide)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "? Guide",
                        maxLines = 1,
                        softWrap = false,
                        style = SightlineTypography.monoMeta(
                            size = 10.sp,
                            color = SightlineColors.FilmAmber,
                            weight = FontWeight.SemiBold
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SightlineColors.SurfaceLow)
                        .border(
                            1.dp,
                            if (state.isOverlayRunning) SightlineColors.LockGreen.copy(alpha = 0.45f)
                            else SightlineColors.Hairline,
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (state.isOverlayRunning) SightlineColors.LockGreen else SightlineColors.FilmAmber)
                    )
                    Text(
                        text = if (state.isOverlayRunning) "LIVE HUD" else "OFFLINE",
                        maxLines = 1,
                        softWrap = false,
                        style = SightlineTypography.monoMeta(
                            size = 10.sp,
                            color = if (state.isOverlayRunning) SightlineColors.LockGreen else SightlineColors.Ivory,
                            weight = FontWeight.SemiBold
                        )
                    )
                }
            }
        }

        // Hero Anodized Rangefinder Frame (outer 24dp, padding 10dp -> inner 14dp concentric)
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SightlineColors.SurfaceLow,
            border = BorderStroke(1.dp, SightlineColors.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RangefinderCard(
                    mode = state.coachMode,
                    showGuides = state.showGuideLines,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(14.dp))
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.coachMode.label.uppercase()} · 60HZ GYRO",
                        maxLines = 1,
                        softWrap = false,
                        style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber)
                    )
                    Text(
                        text = state.coachMode.hint,
                        fontSize = 11.5.sp,
                        color = SightlineColors.WarmStone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Launch Overlay CTAs: Primary Zero-Dialog Optical Guides + Optional Live AI Vision
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clip(RoundedCornerShape(27.dp))
                        .background(SightlineColors.Ivory)
                        .pressScaleClickable { startOpticalGuides() }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Icon(
                            imageVector = SightlineIcons.Viewfinder,
                            contentDescription = null,
                            tint = SightlineColors.Obsidian,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (state.isOverlayRunning) "Open Stock Camera" else "Start Optical Guides",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SightlineColors.Obsidian
                        )
                    }
                }

                if (state.isOverlayRunning) {
                    TactileIconButton(
                        icon = SightlineIcons.StopSquare,
                        contentDescription = "Stop Overlay",
                        containerColor = SightlineColors.SurfaceMid,
                        activeColor = SightlineColors.LeicaRed,
                        active = true,
                        modifier = Modifier.size(54.dp),
                        onClick = { CompositionOverlayService.stop(context) }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SightlineColors.SurfaceLow)
                    .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .pressScaleClickable { startLiveAiVision() }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (state.aiSuggestEnabled) "Live AI Vision Active" else "+ Live AI Vision",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SightlineColors.FilmAmber
                    )
                    Text(
                        text = "Adds AI Hunt & subject tracking over stock camera (uses screen capture)",
                        fontSize = 11.sp,
                        color = SightlineColors.WarmStone
                    )
                }
                Icon(
                    imageVector = SightlineIcons.Crosshair,
                    contentDescription = "Start Live AI Vision",
                    tint = SightlineColors.FilmAmber,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Permissions notice (only if missing)
        if (!hasOverlayPerm) {
            PermissionBanner(
                title = "Display over camera apps",
                subtitle = "Required once so Sightline floats above your OEM camera.",
                onAllow = ::openOverlayPermissionSettings
            )
        }
        if (!hasNotifPerm) {
            PermissionBanner(
                title = "Coach notification toggle",
                subtitle = "Lets you pause or stop the HUD from your shade.",
                onAllow = ::requestNotificationPermission
            )
        }

        // Shooting Modes Strip with crisp vector icons
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "SHOOTING MODE",
                style = SightlineTypography.labelCaps()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CoachMode.entries.forEach { mode ->
                    val selected = mode == state.coachMode
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (selected) SightlineColors.SurfaceHigh else SightlineColors.SurfaceLow)
                            .border(
                                1.dp,
                                if (selected) SightlineColors.FilmAmber else SightlineColors.Hairline,
                                RoundedCornerShape(22.dp)
                            )
                            .pressScaleClickable { OverlayStateHolder.setCoachMode(mode) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = iconForMode(mode),
                            contentDescription = null,
                            tint = if (selected) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = mode.label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) SightlineColors.Ivory else SightlineColors.WarmStone
                        )
                    }
                }
            }
        }

        // Grouped HUD Instrument Preferences
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SightlineColors.SurfaceLow,
            border = BorderStroke(1.dp, SightlineColors.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "VIEWFINDER INSTRUMENTS",
                    style = SightlineTypography.labelCaps()
                )
                DarkroomToggleRow(
                    title = "Ghost edge pill (clutter-free)",
                    checked = state.ghostMode,
                    onCheckedChange = { OverlayStateHolder.setGhostMode(it) }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(SightlineColors.Hairline)
                )
                DarkroomToggleRow(
                    title = "65:24 XPan panoramic matte",
                    checked = state.showXPanMatte,
                    onCheckedChange = { OverlayStateHolder.setShowXPanMatte(it) }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(SightlineColors.Hairline)
                )
                DarkroomToggleRow(
                    title = "Rule-of-thirds guide lines",
                    checked = state.showGuideLines,
                    onCheckedChange = { OverlayStateHolder.setShowGuideLines(it) }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(SightlineColors.Hairline)
                )
                DarkroomToggleRow(
                    title = "Tactile haptic on shot lock",
                    checked = state.hapticLockEnabled,
                    onCheckedChange = { OverlayStateHolder.setHapticLockEnabled(it) }
                )

                if (state.coachMode == CoachMode.POSE || state.activePoseId != null) {
                    val poseName = PoseCatalog.byId(state.activePoseId)?.name ?: "Pose"
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(SightlineColors.Hairline)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("ACTIVE POSE", style = SightlineTypography.labelCaps(9.5.sp))
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(poseName, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = SightlineColors.Ivory)
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(SightlineColors.SurfaceHigh)
                                .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                                .pressScaleClickable { OverlayStateHolder.cyclePoseTemplate() }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Next Pose",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SightlineColors.FilmAmber
                            )
                        }
                    }
                    PrecisionDialSlider(
                        label = "Silhouette Opacity",
                        value = state.poseOpacity,
                        range = 0.2f..0.85f,
                        defaultValue = 0.45f,
                        formatValue = { "${(it * 100).toInt()}%" },
                        onValueChange = { OverlayStateHolder.setPoseOpacity(it) }
                    )
                }
            }
        }

        // Pro Cam Preferences
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SightlineColors.SurfaceLow,
            border = BorderStroke(1.dp, SightlineColors.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "PRO CAM",
                    style = SightlineTypography.labelCaps()
                )
                DarkroomToggleRow(
                    title = "Auto-zoom on lock",
                    subtitle = "Switches to an optical lens first, or safe ≥3 MP sensor crop. Stock overlay shows zoom hints only.",
                    checked = state.autoZoomEnabled,
                    onCheckedChange = { OverlayStateHolder.setAutoZoomEnabled(it) }
                )
            }
        }
    }
}

private fun iconForMode(mode: CoachMode): ImageVector = when (mode) {
    CoachMode.AUTO -> SightlineIcons.Viewfinder
    CoachMode.PORTRAIT -> SightlineIcons.Crosshair
    CoachMode.LANDSCAPE -> SightlineIcons.GridRule
    CoachMode.CENTER -> SightlineIcons.CompassTarget
    CoachMode.OBJECT -> SightlineIcons.CropBox
    CoachMode.POSE -> SightlineIcons.PersonPose
}

@Composable
private fun RangefinderCard(
    mode: CoachMode,
    showGuides: Boolean,
    modifier: Modifier = Modifier
) {
    val sampleHeadline = when (mode) {
        CoachMode.AUTO, CoachMode.PORTRAIT -> "Pan left · thirds intersection"
        CoachMode.LANDSCAPE -> "Tilt down · align horizon"
        CoachMode.CENTER -> "Locked (92%) · capture"
        CoachMode.OBJECT -> "Frame subject · lock"
        CoachMode.POSE -> "33-joint pose · align limbs"
    }
    val isLocked = mode == CoachMode.CENTER

    Box(
        modifier = modifier.background(SightlineColors.Obsidian)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Rule grid
            if (showGuides) {
                val guideColor = SightlineColors.Ivory.copy(alpha = 0.11f)
                if (mode == CoachMode.CENTER) {
                    drawLine(guideColor, Offset(w * 0.5f, 0f), Offset(w * 0.5f, h), 1.dp.toPx())
                    drawLine(guideColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1.dp.toPx())
                } else {
                    drawLine(guideColor, Offset(w / 3f, 0f), Offset(w / 3f, h), 1.dp.toPx())
                    drawLine(guideColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), 1.dp.toPx())
                    drawLine(guideColor, Offset(0f, h / 3f), Offset(w, h / 3f), 1.dp.toPx())
                    drawLine(guideColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), 1.dp.toPx())
                }
            }

            // Rangefinder corner brackets
            val m = 14.dp.toPx()
            val arm = 14.dp.toPx()
            val bracketColor = SightlineColors.WarmStone.copy(alpha = 0.45f)
            val bStroke = 1.4.dp.toPx()
            drawLine(bracketColor, Offset(m, m), Offset(m + arm, m), bStroke)
            drawLine(bracketColor, Offset(m, m), Offset(m, m + arm), bStroke)
            drawLine(bracketColor, Offset(w - m, m), Offset(w - m - arm, m), bStroke)
            drawLine(bracketColor, Offset(w - m, m), Offset(w - m, m + arm), bStroke)
            drawLine(bracketColor, Offset(m, h - m), Offset(m + arm, h - m), bStroke)
            drawLine(bracketColor, Offset(m, h - m), Offset(m, h - m - arm), bStroke)
            drawLine(bracketColor, Offset(w - m, h - m), Offset(w - m - arm, h - m), bStroke)
            drawLine(bracketColor, Offset(w - m, h - m), Offset(w - m, h - m - arm), bStroke)

            val target = when (mode) {
                CoachMode.CENTER -> Offset(w * 0.5f, h * 0.5f)
                CoachMode.LANDSCAPE -> Offset(w * 0.5f, h / 3f)
                CoachMode.OBJECT -> Offset(w * 2f / 3f, h * 2f / 3f)
                CoachMode.POSE -> Offset(w * 0.5f, h * 0.48f)
                else -> Offset(w / 3f, h / 3f)
            }
            val subject = when (mode) {
                CoachMode.CENTER -> Offset(w * 0.5f, h * 0.5f)
                CoachMode.LANDSCAPE -> Offset(w * 0.5f, h * 0.47f)
                CoachMode.OBJECT -> Offset(w * 0.57f, h * 0.77f)
                CoachMode.POSE -> Offset(w * 0.5f, h * 0.48f)
                else -> Offset(w * 0.23f, h * 0.37f)
            }

            if (mode == CoachMode.POSE) {
                val poseColor = SightlineColors.FilmAmber.copy(alpha = 0.78f)
                val sw = 2.dp.toPx()
                drawCircle(poseColor, 11.dp.toPx(), Offset(w * 0.5f, h * 0.28f), style = Stroke(sw))
                drawLine(poseColor, Offset(w * 0.42f, h * 0.41f), Offset(w * 0.58f, h * 0.41f), sw, StrokeCap.Round)
                drawLine(poseColor, Offset(w * 0.5f, h * 0.36f), Offset(w * 0.5f, h * 0.62f), sw, StrokeCap.Round)
                drawLine(poseColor, Offset(w * 0.42f, h * 0.41f), Offset(w * 0.37f, h * 0.58f), sw, StrokeCap.Round)
                drawLine(poseColor, Offset(w * 0.58f, h * 0.41f), Offset(w * 0.64f, h * 0.56f), sw, StrokeCap.Round)
                drawLine(poseColor, Offset(w * 0.5f, h * 0.62f), Offset(w * 0.44f, h * 0.84f), sw, StrokeCap.Round)
                drawLine(poseColor, Offset(w * 0.5f, h * 0.62f), Offset(w * 0.56f, h * 0.84f), sw, StrokeCap.Round)
            } else if (mode == CoachMode.LANDSCAPE) {
                drawLine(
                    color = SightlineColors.FilmAmber.copy(alpha = 0.85f),
                    start = Offset(w * 0.14f, h / 3f),
                    end = Offset(w * 0.86f, h / 3f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            } else {
                if (!isLocked) {
                    drawLine(
                        color = SightlineColors.Ivory.copy(alpha = 0.45f),
                        start = subject,
                        end = target,
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                val ringColor = if (isLocked) SightlineColors.LockGreen else SightlineColors.FilmAmber
                if (isLocked) {
                    drawCircle(
                        color = SightlineColors.LockGreen.copy(alpha = 0.16f),
                        radius = 24.dp.toPx(),
                        center = target
                    )
                }
                drawCircle(
                    color = ringColor,
                    radius = 17.dp.toPx(),
                    center = target,
                    style = Stroke(width = 1.8.dp.toPx())
                )
                drawCircle(
                    color = ringColor,
                    radius = 4.5.dp.toPx(),
                    center = subject
                )
            }

            // Center spirit level mark
            val cx = w * 0.5f
            val cy = h * 0.5f
            drawLine(
                color = SightlineColors.LockGreen.copy(alpha = 0.7f),
                start = Offset(cx - 10.dp.toPx(), cy),
                end = Offset(cx + 10.dp.toPx(), cy),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Mock coaching HUD capsule
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xEB11100E))
                .border(
                    1.dp,
                    if (isLocked) SightlineColors.LockGreen.copy(alpha = 0.5f) else Color(0x2CF4F1EA),
                    RoundedCornerShape(50)
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isLocked) SightlineColors.LockGreen else SightlineColors.FilmAmber)
            )
            Text(
                text = sampleHeadline,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (isLocked) SightlineColors.LockGreen else SightlineColors.Ivory
            )
        }
    }
}

@Composable
private fun PermissionBanner(
    title: String,
    subtitle: String,
    onAllow: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SightlineColors.SurfaceLow,
        border = BorderStroke(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = SightlineColors.Ivory)
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.5.sp, color = SightlineColors.WarmStone)
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(SightlineColors.FilmAmber)
                    .pressScaleClickable(onClick = onAllow)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Allow",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SightlineColors.Obsidian
                )
            }
        }
    }
}

@Composable
private fun DarkroomToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, fontSize = 13.5.sp, color = SightlineColors.Ivory)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    color = SightlineColors.WarmStone
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SightlineColors.Obsidian,
                checkedTrackColor = SightlineColors.FilmAmber,
                uncheckedThumbColor = SightlineColors.WarmStone,
                uncheckedTrackColor = SightlineColors.SurfaceHigh
            )
        )
    }
}

private fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
