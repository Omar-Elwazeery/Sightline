package com.sightline.app.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.sightline.app.MainActivity
import com.sightline.app.data.OverlayStateHolder

/**
 * Android Quick Settings Tile allowing one-tap toggle of Sightline directly from the
 * notification shade while the user is already inside their stock Camera app.
 */
class CameraRulesTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        OverlayStateHolder.init(this)
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        OverlayStateHolder.init(this)

        if (!Settings.canDrawOverlays(this)) {
            openMainActivity()
            return
        }

        val running = OverlayStateHolder.state.value.isOverlayRunning
        if (running) {
            runCatching { CompositionOverlayService.stop(this) }
            syncTile(false)
            return
        }

        val intent = Intent(this, CompositionOverlayService::class.java).apply {
            action = CompositionOverlayService.ACTION_START_OVERLAY
        }
        try {
            ContextCompat.startForegroundService(this, intent)
            syncTile(true)
        } catch (_: Exception) {
            openMainActivity()
        }
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun syncTile(overrideActive: Boolean? = null) {
        val tile = qsTile ?: return
        val active = overrideActive ?: OverlayStateHolder.state.value.isOverlayRunning
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = OverlayStateHolder.state.value.coachMode.label
        }
        tile.updateTile()
    }
}
