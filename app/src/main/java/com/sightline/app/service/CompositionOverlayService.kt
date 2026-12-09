package com.sightline.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Point
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.service.quicksettings.TileService
import android.content.ComponentName
import android.view.Gravity
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.sightline.app.MainActivity
import com.sightline.app.R
import com.sightline.app.ai.ScreenFrameCapturer
import com.sightline.app.data.OverlayPreferences
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.overlay.CompositionGridView
import com.sightline.app.overlay.FloatingControlPillView
import com.sightline.app.overlay.ViewfinderResizeOverlayView
import com.sightline.app.sensor.HorizonLevelTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground overlay service managing the touch-transparent CompositionGridView, interactive
 * FloatingControlPillView, on-demand ViewfinderResizeOverlayView, IMU horizon tracker, and
 * optional MediaProjection offline scene suggestion engine.
 */
class CompositionOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateCollectJob: Job? = null

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: OverlayPreferences
    private lateinit var horizonTracker: HorizonLevelTracker
    private lateinit var frameCapturer: ScreenFrameCapturer

    private var gridView: CompositionGridView? = null
    private var pillView: FloatingControlPillView? = null
    private var pillLayoutParams: WindowManager.LayoutParams? = null
    private var resizeView: ViewfinderResizeOverlayView? = null

    private var isForegroundActive = false
    private var isProjectionForeground = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    horizonTracker.stop()
                    frameCapturer.setPaused(true)
                }
                Intent.ACTION_SCREEN_ON -> {
                    val state = OverlayStateHolder.state.value
                    if (state.isOverlayRunning && state.showHorizonLevel) {
                        horizonTracker.start()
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
        horizonTracker = HorizonLevelTracker(this) { tilt ->
            OverlayStateHolder.updateHorizonTilt(tilt)
        }
        frameCapturer = ScreenFrameCapturer(
            onProjectionStopped = {
                serviceScope.launch {
                    disableAi(downgradeForeground = true)
                }
            }
        )
        createNotificationChannel()
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OVERLAY -> {
                stopOverlayAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_OVERLAY -> {
                if (OverlayStateHolder.state.value.isOverlayRunning) {
                    stopOverlayAndSelf()
                    return START_NOT_STICKY
                }
                startOverlay()
                return START_STICKY
            }
            ACTION_DISABLE_AI -> {
                disableAi(downgradeForeground = true)
                return START_STICKY
            }
            ACTION_ENABLE_AI -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureOverlayAttached()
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
                    stopSelf()
                    return START_NOT_STICKY
                }
                startOverlay()
                return START_STICKY
            }
        }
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            gridView = grid
            windowManager.addView(grid, params)
        }

        if (pillView == null) {
            val (screenW, screenH) = getScreenSize()
            val dockRight = prefs.loadPillDockRight()
            val dockYFrac = prefs.loadPillDockYFraction()
            val initiallyCollapsed = prefs.loadPillCollapsed()

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = if (dockRight) screenW - dp(56) else dp(8)
                y = (screenH * dockYFrac).toInt()
            }

            val pill = FloatingControlPillView(
                context = this,
                initiallyCollapsed = initiallyCollapsed,
                onSelectRule = { rule ->
                    OverlayStateHolder.setRule(rule)
                },
                onCycleTransform = {
                    OverlayStateHolder.cycleTransform()
                },
                onCycleColor = {
                    OverlayStateHolder.cycleColor()
                },
                onOpacityChanged = { opacity ->
                    OverlayStateHolder.setOpacity(opacity)
                },
                onToggleAi = {
                    if (OverlayStateHolder.state.value.aiSuggestEnabled) {
                        disableAi(downgradeForeground = true)
                    } else {
                        MediaProjectionConsentActivity.launch(this)
                    }
                },
                onApplySuggestion = {
                    OverlayStateHolder.applyCurrentSuggestion()
                },
                onToggleResize = {
                    val next = !OverlayStateHolder.state.value.isResizeMode
                    OverlayStateHolder.setResizeMode(next)
                },
                onToggleAutoFit = {
                    val next = !OverlayStateHolder.state.value.autoFitViewfinder
                    OverlayStateHolder.setAutoFitViewfinder(next)
                },
                onToggleHorizonLevel = {
                    val next = !OverlayStateHolder.state.value.showHorizonLevel
                    OverlayStateHolder.setShowHorizonLevel(next)
                    if (next) horizonTracker.start() else horizonTracker.stop()
                },
                onToggleHaptic = {
                    val next = !OverlayStateHolder.state.value.hapticLockEnabled
                    OverlayStateHolder.setHapticLockEnabled(next)
                },
                onCollapsedChanged = { collapsed ->
                    prefs.savePillCollapsed(collapsed)
                    snapPillToEdge()
                },
                onCloseOverlay = {
                    stopOverlayAndSelf()
                },
                onDragDelta = { dx, dy ->
                    val lp = pillLayoutParams ?: return@FloatingControlPillView
                    val pv = pillView ?: return@FloatingControlPillView
                    val (sw, sh) = getScreenSize()
                    lp.x = (lp.x + dx).coerceIn(0, (sw - pv.width).coerceAtLeast(0))
                    lp.y = (lp.y + dy).coerceIn(dp(24), (sh - pv.height - dp(24)).coerceAtLeast(dp(24)))
                    windowManager.updateViewLayout(pv, lp)
                },
                onDragFinished = {
                    snapPillToEdge()
                }
            )
            pillView = pill
            pillLayoutParams = params
            windowManager.addView(pill, params)
        }

        if (stateCollectJob == null) {
            stateCollectJob = serviceScope.launch {
                OverlayStateHolder.state.collectLatest { state ->
                    gridView?.updateState(state)
                    pillView?.updateState(state)
                    syncResizeOverlay(state.isResizeMode)
                }
            }
        }
    }

    private fun syncResizeOverlay(show: Boolean) {
        if (show && resizeView == null) {
            val view = ViewfinderResizeOverlayView(
                context = this,
                initialBounds = OverlayStateHolder.state.value.viewfinderBounds,
                onBoundsChanged = { newBounds ->
                    // Manual adjustment pauses Auto-Fit until re-enabled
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
            // Keep pill above resize overlay
            pillView?.let { pv ->
                pillLayoutParams?.let { lp ->
                    windowManager.removeViewImmediate(pv)
                    windowManager.addView(pv, lp)
                }
            }
        } else if (!show && resizeView != null) {
            resizeView?.let { windowManager.removeViewImmediate(it) }
            resizeView = null
        }
    }

    private fun snapPillToEdge() {
        val lp = pillLayoutParams ?: return
        val pv = pillView ?: return
        val (sw, sh) = getScreenSize()
        val center = lp.x + pv.width * 0.5f
        val dockRight = center >= sw * 0.5f
        val targetX = if (dockRight) (sw - pv.width - dp(8)).coerceAtLeast(0) else dp(8)
        lp.x = targetX
        lp.y = lp.y.coerceIn(dp(24), (sh - pv.height - dp(24)).coerceAtLeast(dp(24)))
        if (pv.isAttachedToWindow) {
            windowManager.updateViewLayout(pv, lp)
        }
        prefs.savePillDock(lp.y.toFloat() / sh.coerceAtLeast(1), dockRight)
    }

    private fun enableAiWithProjection(resultCode: Int, data: Intent) {
        // Must declare MEDIA_PROJECTION foreground service type BEFORE acquiring MediaProjection
        promoteForeground(withProjection = true)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = manager.getMediaProjection(resultCode, data) ?: return
        val (sw, sh) = getScreenSize()
        OverlayStateHolder.setAiSuggestEnabled(true)
        frameCapturer.start(projection, sw, sh)
        promoteForeground(withProjection = true)
    }

    private fun disableAi(downgradeForeground: Boolean) {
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

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sightline)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(
                if (aiActive) getString(R.string.notif_body_ai)
                else getString(R.string.notif_body_manual)
            )
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)

        if (aiActive) {
            val pauseAiIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, CompositionOverlayService::class.java).apply { action = ACTION_DISABLE_AI },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, getString(R.string.notif_action_pause_ai), pauseAiIntent)
        }

        return builder.build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopOverlayAndSelf() {
        disableAi(downgradeForeground = false)
        horizonTracker.stop()
        stateCollectJob?.cancel()
        stateCollectJob = null
        detachAllViews()
        OverlayStateHolder.setOverlayRunning(false)
        requestTileSync()
        stopForeground(STOP_FOREGROUND_REMOVE)
        isForegroundActive = false
        stopSelf()
    }

    private fun detachAllViews() {
        resizeView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        resizeView = null
        pillView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        pillView = null
        pillLayoutParams = null
        gridView?.let { if (it.isAttachedToWindow) windowManager.removeViewImmediate(it) }
        gridView = null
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
        disableAi(downgradeForeground = false)
        horizonTracker.stop()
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

        private const val CHANNEL_ID = "sightline_overlay"
        private const val NOTIF_ID = 4107

        fun start(context: Context) {
            val intent = Intent(context, CompositionOverlayService::class.java).apply {
                action = ACTION_START_OVERLAY
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CompositionOverlayService::class.java).apply {
                action = ACTION_STOP_OVERLAY
            }
            context.startService(intent)
        }
    }
}
