package com.sightline.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.sightline.app.MainActivity
import com.sightline.app.R
import com.sightline.app.ai.ScreenFrameCapturer
import com.sightline.app.data.OverlayPreferences
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.domain.HybridSubjectPredictor
import com.sightline.app.domain.OrientationMath
import com.sightline.app.overlay.CompositionGridView
import com.sightline.app.overlay.FloatingControlPillView
import com.sightline.app.overlay.ManualFrameOverlayView
import com.sightline.app.overlay.RotatableOverlayContainer
import com.sightline.app.overlay.SubjectPickerOverlayView
import com.sightline.app.overlay.ViewfinderResizeOverlayView
import com.sightline.app.sensor.GyroMotionTracker
import com.sightline.app.sensor.HorizonLevelTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground overlay service managing the optical rangefinder HUD, single-line top coaching
 * pill, on-demand viewfinder resize handles, IMU horizon tracker, and offline AI vision coach.
 */
class CompositionOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateCollectJob: Job? = null

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: OverlayPreferences
    private lateinit var horizonTracker: HorizonLevelTracker
    private lateinit var gyroTracker: GyroMotionTracker
    private val subjectPredictor = HybridSubjectPredictor()
    private lateinit var frameCapturer: ScreenFrameCapturer

    private var gridView: CompositionGridView? = null
    private var pillContainer: RotatableOverlayContainer? = null
    private var pillView: FloatingControlPillView? = null
    private var pillLayoutParams: WindowManager.LayoutParams? = null
    private var resizeView: ViewfinderResizeOverlayView? = null
    private var pickerView: SubjectPickerOverlayView? = null
    private var manualFrameView: ManualFrameOverlayView? = null
    private var lastAppliedOrientation: Int = -1
    private var isGyroSteady: Boolean = true
    private var lastVisualSubjectKey: Any? = null

    private var isForegroundActive = false
    private var isProjectionForeground = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    horizonTracker.stop()
                    gyroTracker.stop()
                    frameCapturer.setPaused(true)
                }
                Intent.ACTION_SCREEN_ON -> {
                    val state = OverlayStateHolder.state.value
                    if (state.isOverlayRunning && state.showHorizonLevel) {
                        horizonTracker.start()
                    }
                    if (state.isOverlayRunning && state.aiSuggestEnabled) {
                        gyroTracker.start()
                    }
                    frameCapturer.setPaused(false)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = OverlayStateHolder.init(this)
        horizonTracker = HorizonLevelTracker(this) { tilt, orientation ->
            gridView?.updateLiveHorizonTilt(tilt, orientation)
            OverlayStateHolder.updateHorizonState(tilt, orientation)
        }
        gyroTracker = GyroMotionTracker(
            context = this,
            orientationProvider = { OverlayStateHolder.state.value.deviceOrientationDegrees },
            zoomFactorProvider = { OverlayStateHolder.state.value.coaching.suggestedZoomRatio ?: 1f },
            onGyroDelta = { dx, dy, _, isSteady, nowMs ->
                isGyroSteady = isSteady
                OverlayStateHolder.updateDeviceSteady(isSteady)
                val predicted = subjectPredictor.onGyroDelta(dx, dy, nowMs)
                if (predicted != null) {
                    gridView?.updatePredictedSubject(predicted.point, predicted.box, fromGyro = true)
                }
            }
        )
        frameCapturer = ScreenFrameCapturer(
            beforeScanDir = cacheDir,
            onProjectionStopped = {
                serviceScope.launch {
                    disableAi(downgradeForeground = true)
                }
            }
        )
        createNotificationChannel()
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OVERLAY -> {
                stopFromStartCommand()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_OVERLAY -> {
                if (OverlayStateHolder.state.value.isOverlayRunning) {
                    stopFromStartCommand()
                    return START_NOT_STICKY
                }
                if (!Settings.canDrawOverlays(this)) {
                    stopFromStartCommand()
                    return START_NOT_STICKY
                }
                startOverlay()
                return START_STICKY
            }
            ACTION_DISABLE_AI -> {
                if (!isForegroundActive && !OverlayStateHolder.state.value.isOverlayRunning) {
                    stopFromStartCommand()
                    return START_NOT_STICKY
                }
                disableAi(downgradeForeground = true)
                return START_STICKY
            }
            ACTION_ENABLE_AI -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopFromStartCommand()
                    return START_NOT_STICKY
                }
                startOverlay()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    enableAiWithProjection(resultCode, resultData)
                }
                return START_STICKY
            }
            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopFromStartCommand()
                    return START_NOT_STICKY
                }
                startOverlay()
                return START_STICKY
            }
        }
    }

    private fun stopFromStartCommand() {
        if (!isForegroundActive) {
            runCatching { promoteForeground(withProjection = false) }
        }
        stopOverlayAndSelf()
    }

    private fun startOverlay() {
        promoteForeground(withProjection = isProjectionForeground)
        ensureOverlayAttached()
        OverlayStateHolder.setOverlayRunning(true)
        if (OverlayStateHolder.state.value.showHorizonLevel) {
            horizonTracker.start()
        }
        requestTileSync()
    }

    private fun ensureOverlayAttached() {
        if (gridView == null) {
            val grid = CompositionGridView(this)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                // Android 12+ requires <= 0.8f opacity for touch pass-through overlays
                alpha = 0.8f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                runCatching {
                    val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                    val defaultDisplay = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                    if (defaultDisplay != null) {
                        val currentMode = defaultDisplay.mode
                        val bestMode = defaultDisplay.supportedModes
                            .filter {
                                it.physicalWidth == currentMode.physicalWidth &&
                                    it.physicalHeight == currentMode.physicalHeight
                            }
                            .maxByOrNull { it.refreshRate }
                        if (bestMode != null) {
                            preferredDisplayModeId = bestMode.modeId
                            preferredRefreshRate = bestMode.refreshRate
                        }
                    }
                }
            }
            gridView = grid
            windowManager.addView(grid, params)
        }

        if (pillView == null) {
            val (screenW, screenH) = getScreenSize()

            val pill = FloatingControlPillView(
                context = this,
                onSelectMode = { mode ->
                    OverlayStateHolder.setCoachMode(mode)
                },
                onToggleAi = {
                    if (OverlayStateHolder.state.value.aiSuggestEnabled) {
                        disableAi(downgradeForeground = true)
                    } else {
                        MediaProjectionConsentActivity.launch(this, openCameraAfter = false)
                    }
                },
                onToggleSubjectPick = {
                    OverlayStateHolder.setSubjectPickMode(!OverlayStateHolder.state.value.isSubjectPickMode)
                },
                onClearSubjectPin = {
                    OverlayStateHolder.clearSubjectPin()
                },
                onToggleGuides = {
                    OverlayStateHolder.setShowGuideLines(!OverlayStateHolder.state.value.showGuideLines)
                },
                onCycleRule = {
                    OverlayStateHolder.cycleCompositionRule()
                },
                onToggleResize = {
                    OverlayStateHolder.setResizeMode(!OverlayStateHolder.state.value.isResizeMode)
                },
                onTriggerHunt = {
                    OverlayStateHolder.triggerWholeFrameHunt()
                },
                onToggleManualFrame = {
                    val cur = OverlayStateHolder.state.value
                    if (cur.activeManualFrame != null) {
                        OverlayStateHolder.clearManualFrame()
                    } else {
                        OverlayStateHolder.setManualFrameMode(!cur.isManualFrameMode)
                    }
                },
                onCyclePose = {
                    OverlayStateHolder.cyclePoseTemplate()
                },
                onOpenLab = {
                    val labIntent = Intent(this, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_LAB
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    startActivity(labIntent)
                },
                onToggleGhostMode = {
                    OverlayStateHolder.setGhostMode(!OverlayStateHolder.state.value.ghostMode)
                },
                onToggleXPanMatte = {
                    OverlayStateHolder.setShowXPanMatte(!OverlayStateHolder.state.value.showXPanMatte)
                },
                onExpandedStateChanged = {
                    clampPillIntoScreenBounds()
                    pillContainer?.post { clampPillIntoScreenBounds() }
                },
                onCloseOverlay = {
                    stopOverlayAndSelf()
                },
                onDragDelta = { dx, dy ->
                    val lp = pillLayoutParams ?: return@FloatingControlPillView
                    val pc = pillContainer ?: return@FloatingControlPillView
                    val (sw, sh) = getScreenSize()
                    lp.x = (lp.x + dx).coerceIn(0, (sw - pc.width).coerceAtLeast(0))
                    lp.y = (lp.y + dy).coerceIn(dp(24), (sh - pc.height - dp(24)).coerceAtLeast(dp(24)))
                    windowManager.updateViewLayout(pc, lp)
                },
                onDragFinished = {
                    val lp = pillLayoutParams ?: return@FloatingControlPillView
                    val (sw, sh) = getScreenSize()
                    prefs.savePillPosition(
                        rot = lastAppliedOrientation,
                        xFraction = lp.x.toFloat() / sw.coerceAtLeast(1),
                        yFraction = lp.y.toFloat() / sh.coerceAtLeast(1)
                    )
                }
            )

            val container = RotatableOverlayContainer(this).apply {
                addView(pill)
                addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                    val newW = right - left
                    val newH = bottom - top
                    val oldW = oldRight - oldLeft
                    val oldH = oldBottom - oldTop
                    if (newW != oldW || newH != oldH) {
                        clampPillIntoScreenBounds()
                    }
                }
            }
            val initialRot = OrientationMath.normalizeQuarterRotation(
                OverlayStateHolder.state.value.deviceOrientationDegrees
            )
            container.setOrientationDegrees(initialRot)
            lastAppliedOrientation = initialRot

            container.measure(
                View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(screenH, View.MeasureSpec.AT_MOST)
            )
            val (initialX, initialY) = resolvePillPosition(
                rot = initialRot,
                screenW = screenW,
                screenH = screenH,
                containerW = container.measuredWidth,
                containerH = container.measuredHeight
            )

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = initialX
                y = initialY
            }

            pillContainer = container
            pillView = pill
            pillLayoutParams = params
            windowManager.addView(container, params)
        }

        if (stateCollectJob == null) {
            stateCollectJob = serviceScope.launch {
                OverlayStateHolder.state.collectLatest { state ->
                    if (state.aiSuggestEnabled) {
                        val visualKey = state.coaching.subjectPoint to state.coaching.trackedBox
                        if (visualKey != lastVisualSubjectKey) {
                            lastVisualSubjectKey = visualKey
                            val pred = subjectPredictor.onVisualAnchor(
                                point = state.coaching.subjectPoint,
                                box = state.coaching.trackedBox,
                                nowMs = android.os.SystemClock.elapsedRealtime(),
                                isSteady = isGyroSteady,
                                isDirectedTarget = state.coaching.isSubjectPinned || state.activeManualFrame != null
                            )
                            gridView?.updatePredictedSubject(pred.point, pred.box, fromGyro = false)
                        }
                    } else {
                        lastVisualSubjectKey = null
                        subjectPredictor.reset()
                    }
                    gridView?.updateState(state)
                    pillView?.updateState(state)
                    syncPillOrientation(state.deviceOrientationDegrees)
                    syncResizeOverlay(state.isResizeMode)
                    syncSubjectPickerOverlay(state.isSubjectPickMode)
                    syncManualFrameOverlay(state.isManualFrameMode)
                }
            }
        }
    }

    private fun syncPillOrientation(rot: Int) {
        val normalized = OrientationMath.normalizeQuarterRotation(rot)
        if (normalized == lastAppliedOrientation) return
        lastAppliedOrientation = normalized

        val pc = pillContainer ?: return
        val lp = pillLayoutParams ?: return
        pc.setOrientationDegrees(normalized)
        val (sw, sh) = getScreenSize()
        pc.measure(
            View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST)
        )
        val (nx, ny) = resolvePillPosition(
            rot = normalized,
            screenW = sw,
            screenH = sh,
            containerW = pc.measuredWidth,
            containerH = pc.measuredHeight
        )
        lp.x = nx
        lp.y = ny
        if (pc.isAttachedToWindow) {
            windowManager.updateViewLayout(pc, lp)
        }
    }

    private fun resolvePillPosition(
        rot: Int,
        screenW: Int,
        screenH: Int,
        containerW: Int,
        containerH: Int
    ): Pair<Int, Int> {
        val saved = prefs.loadPillPosition(rot)
        if (saved != null) {
            val maxX = (screenW - containerW).coerceAtLeast(0)
            val minY = dp(24)
            val maxY = (screenH - containerH - dp(24)).coerceAtLeast(minY)
            return (screenW * saved.first).toInt().coerceIn(0, maxX) to
                (screenH * saved.second).toInt().coerceIn(minY, maxY)
        }
        return defaultPillPositionForOrientation(rot, screenW, screenH, containerW, containerH)
    }

    private fun defaultPillPositionForOrientation(
        rot: Int,
        screenW: Int,
        screenH: Int,
        containerW: Int,
        containerH: Int
    ): Pair<Int, Int> {
        return when (OrientationMath.normalizeQuarterRotation(rot)) {
            90 -> {
                val x = (screenW - containerW - dp(20)).coerceAtLeast(dp(8))
                val y = ((screenH - containerH) / 2).coerceIn(dp(24), (screenH - containerH - dp(24)).coerceAtLeast(dp(24)))
                x to y
            }
            270 -> {
                val x = dp(20)
                val y = ((screenH - containerH) / 2).coerceIn(dp(24), (screenH - containerH - dp(24)).coerceAtLeast(dp(24)))
                x to y
            }
            180 -> {
                val x = ((screenW - containerW) / 2).coerceAtLeast(dp(12))
                val y = (screenH - containerH - dp(48)).coerceAtLeast(dp(24))
                x to y
            }
            else -> {
                if (OverlayStateHolder.state.value.ghostMode) {
                    val x = (screenW - containerW - dp(10)).coerceAtLeast(dp(8))
                    val y = (screenH * 0.22f).toInt().coerceIn(dp(36), (screenH - containerH - dp(36)).coerceAtLeast(dp(36)))
                    x to y
                } else {
                    val x = ((screenW - containerW) / 2).coerceAtLeast(dp(12))
                    val y = dp(40)
                    x to y
                }
            }
        }
    }

    private fun clampPillIntoScreenBounds() {
        val pc = pillContainer ?: return
        val lp = pillLayoutParams ?: return
        if (!pc.isAttachedToWindow) return
        val (sw, sh) = getScreenSize()
        pc.measure(
            View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST)
        )
        val cw = maxOf(pc.width, pc.measuredWidth)
        val ch = maxOf(pc.height, pc.measuredHeight)
        val clampedX = lp.x.coerceIn(0, (sw - cw).coerceAtLeast(0))
        val clampedY = lp.y.coerceIn(dp(24), (sh - ch - dp(24)).coerceAtLeast(dp(24)))
        if (clampedX != lp.x || clampedY != lp.y) {
            lp.x = clampedX
            lp.y = clampedY
            runCatching { windowManager.updateViewLayout(pc, lp) }
        }
    }

    private fun syncResizeOverlay(show: Boolean) {
        if (show && resizeView == null) {
            val view = ViewfinderResizeOverlayView(
                context = this,
                initialBounds = OverlayStateHolder.state.value.viewfinderBounds,
                onBoundsChanged = { newBounds ->
                    if (OverlayStateHolder.state.value.autoFitViewfinder) {
                        OverlayStateHolder.setAutoFitViewfinder(false)
                    }
                    OverlayStateHolder.setViewfinderBounds(newBounds, persist = true)
                },
                onDone = {
                    OverlayStateHolder.setResizeMode(false)
                }
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            resizeView = view
            windowManager.addView(view, params)
            pillContainer?.let { pc ->
                pillLayoutParams?.let { lp ->
                    windowManager.removeViewImmediate(pc)
                    windowManager.addView(pc, lp)
                }
            }
        } else if (!show && resizeView != null) {
            resizeView?.let { windowManager.removeViewImmediate(it) }
            resizeView = null
        }
    }

    private fun syncSubjectPickerOverlay(show: Boolean) {
        if (show && pickerView == null) {
            val view = SubjectPickerOverlayView(
                context = this,
                boundsProvider = { OverlayStateHolder.state.value.viewfinderBounds },
                onSubjectTapped = { normPoint ->
                    OverlayStateHolder.pinSubjectAt(normPoint)
                }
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            pickerView = view
            windowManager.addView(view, params)
            pillContainer?.let { pc ->
                pillLayoutParams?.let { lp ->
                    windowManager.removeViewImmediate(pc)
                    windowManager.addView(pc, lp)
                }
            }
        } else if (!show && pickerView != null) {
            pickerView?.let { windowManager.removeViewImmediate(it) }
            pickerView = null
        }
    }

    private fun syncManualFrameOverlay(show: Boolean) {
        if (show && manualFrameView == null) {
            val view = ManualFrameOverlayView(
                context = this,
                boundsProvider = { OverlayStateHolder.state.value.viewfinderBounds },
                orientationProvider = { OverlayStateHolder.state.value.deviceOrientationDegrees },
                onCommit = { target ->
                    OverlayStateHolder.commitManualFrame(target)
                },
                onCancel = {
                    OverlayStateHolder.setManualFrameMode(false)
                }
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            manualFrameView = view
            windowManager.addView(view, params)
            pillContainer?.let { pc ->
                pillLayoutParams?.let { lp ->
                    windowManager.removeViewImmediate(pc)
                    windowManager.addView(pc, lp)
                }
            }
        } else if (!show && manualFrameView != null) {
            manualFrameView?.let { windowManager.removeViewImmediate(it) }
            manualFrameView = null
        }
    }

    private fun enableAiWithProjection(resultCode: Int, data: Intent) {
        promoteForeground(withProjection = true)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = manager.getMediaProjection(resultCode, data) ?: return
        val (sw, sh) = getScreenSize()
        OverlayStateHolder.setAiSuggestEnabled(true)
        gyroTracker.start()
        frameCapturer.start(projection, sw, sh, resources.displayMetrics.density)
        promoteForeground(withProjection = true)
    }

    private fun disableAi(downgradeForeground: Boolean) {
        gyroTracker.stop()
        subjectPredictor.reset()
        frameCapturer.stop()
        OverlayStateHolder.setAiSuggestEnabled(false)
        if (downgradeForeground && isForegroundActive) {
            promoteForeground(withProjection = false)
        }
    }

    private fun promoteForeground(withProjection: Boolean) {
        isProjectionForeground = withProjection
        val notification = buildNotification(withProjection)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val types = if (withProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIF_ID, notification, types)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (withProjection) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
        isForegroundActive = true
    }

    private fun buildNotification(aiActive: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CompositionOverlayService::class.java).apply { action = ACTION_STOP_OVERLAY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sightline)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(
                if (aiActive) getString(R.string.notif_body_ai)
                else getString(R.string.notif_body_manual)
            )
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopOverlayAndSelf() {
        disableAi(downgradeForeground = false)
        horizonTracker.stop()
        gyroTracker.stop()
        stateCollectJob?.cancel()
        stateCollectJob = null
        detachAllViews()
        OverlayStateHolder.setOverlayRunning(false)
        requestTileSync()
        if (isForegroundActive) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForegroundActive = false
        }
        stopSelf()
    }

    private fun detachAllViews() {
        manualFrameView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        manualFrameView = null
        pickerView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        pickerView = null
        resizeView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        resizeView = null
        pillContainer?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        pillContainer = null
        pillView = null
        pillLayoutParams = null
        gridView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        gridView = null
        lastAppliedOrientation = -1
    }

    private fun requestTileSync() {
        try {
            TileService.requestListeningState(this, ComponentName(this, CameraRulesTileService::class.java))
        } catch (_: Throwable) {
        }
    }

    private fun getScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val pt = Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(pt)
            pt.x to pt.y
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {
        }
        frameCapturer.release()
        OverlayStateHolder.setAiSuggestEnabled(false)
        horizonTracker.stop()
        gyroTracker.stop()
        detachAllViews()
        OverlayStateHolder.setOverlayRunning(false)
        requestTileSync()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START_OVERLAY = "com.sightline.app.ACTION_START_OVERLAY"
        const val ACTION_STOP_OVERLAY = "com.sightline.app.ACTION_STOP_OVERLAY"
        const val ACTION_TOGGLE_OVERLAY = "com.sightline.app.ACTION_TOGGLE_OVERLAY"
        const val ACTION_ENABLE_AI = "com.sightline.app.ACTION_ENABLE_AI"
        const val ACTION_DISABLE_AI = "com.sightline.app.ACTION_DISABLE_AI"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "sightline_coach_silent"
        private const val NOTIF_ID = 4107

        fun start(context: Context) {
            val intent = Intent(context, CompositionOverlayService::class.java).apply {
                action = ACTION_START_OVERLAY
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!OverlayStateHolder.state.value.isOverlayRunning) return
            val intent = Intent(context, CompositionOverlayService::class.java).apply {
                action = ACTION_STOP_OVERLAY
            }
            runCatching { context.startService(intent) }
        }
    }
}
