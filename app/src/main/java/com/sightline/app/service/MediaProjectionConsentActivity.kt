package com.sightline.app.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Isolated-task translucent consent trampoline.
 * Never shares MainActivity's task stack, so granting screen consent drops the user straight
 * into the Camera app (or stays right inside Camera) instead of bouncing back to Sightline.
 */
class MediaProjectionConsentActivity : ComponentActivity() {

    private val openCameraAfter: Boolean by lazy {
        intent?.getBooleanExtra(EXTRA_OPEN_CAMERA_AFTER, false) == true
    }

    private val consentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, CompositionOverlayService::class.java).apply {
                action = CompositionOverlayService.ACTION_ENABLE_AI
                putExtra(CompositionOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(CompositionOverlayService.EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        }
        if (openCameraAfter) {
            launchCameraApp()
        }
        finishAndRemoveTask()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            }
            consentLauncher.launch(intent)
        }
    }

    private fun launchCameraApp() {
        val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(camIntent)
        } catch (_: Throwable) {
            val fallback = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(fallback) }
        }
    }

    companion object {
        private const val EXTRA_OPEN_CAMERA_AFTER = "extra_open_camera_after"

        fun launch(context: Context, openCameraAfter: Boolean = false) {
            val intent = Intent(context, MediaProjectionConsentActivity::class.java).apply {
                putExtra(EXTRA_OPEN_CAMERA_AFTER, openCameraAfter)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            context.startActivity(intent)
        }
    }
}
