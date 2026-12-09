package com.sightline.app.ai

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.domain.ViewfinderBounds
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Throttled (~1.1 FPS), downscaled (~240px wide) MediaProjection capture pipeline running on a
 * single low-priority background HandlerThread. Never blocks the UI or Camera app.
 */
class ScreenFrameCapturer(
    private val onProjectionStopped: () -> Unit
) {

    private val analyzer = SceneAnalyzer()
    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val isProcessing = AtomicBoolean(false)

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var captureWidth: Int = 240
    private var captureHeight: Int = 520
    private var fullBitmap: Bitmap? = null
    private var unpaddedBitmap: Bitmap? = null
    private var fullPixels: IntArray = IntArray(0)
    private var fullLuma: ByteArray = ByteArray(0)
    private var cropLuma: ByteArray = ByteArray(0)
    private var lastAnalyzedAtMs: Long = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stop()
            onProjectionStopped()
        }
    }

    fun start(projection: MediaProjection, screenWidth: Int, screenHeight: Int) {
        stop()

        val targetW = 240
        val aspect = screenHeight.toFloat() / max(1, screenWidth).toFloat()
        val targetH = (targetW * aspect).roundToInt().coerceIn(240, 640)
        captureWidth = targetW
        captureHeight = targetH

        val thread = HandlerThread("SightlineVision", Process.THREAD_PRIORITY_BACKGROUND).apply {
            start()
        }
        val handler = Handler(thread.looper)

        workerThread = thread
        workerHandler = handler
        mediaProjection = projection
        isRunning.set(true)
        isPaused.set(false)
        lastAnalyzedAtMs = 0L

        analyzer.start()
        projection.registerCallback(projectionCallback, handler)

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ imgReader ->
            handleAvailableImage(imgReader)
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "SightlineAnalysis",
            captureWidth,
            captureHeight,
            120,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    fun setPaused(paused: Boolean) {
        isPaused.set(paused)
    }

    fun stop() {
        isRunning.set(false)
        try {
            imageReader?.setOnImageAvailableListener(null, null)
            virtualDisplay?.release()
            imageReader?.close()
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (_: Throwable) {
            // Safe cleanup even if system already revoked projection
        } finally {
            virtualDisplay = null
            imageReader = null
            mediaProjection = null
        }

        analyzer.close()
        fullBitmap?.recycle()
        fullBitmap = null
        unpaddedBitmap?.recycle()
        unpaddedBitmap = null
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        isProcessing.set(false)
    }

    private fun handleAvailableImage(reader: ImageReader) {
        val image: Image = try {
            reader.acquireLatestImage() ?: return
        } catch (_: Throwable) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (!isRunning.get() || isPaused.get() ||
            now - lastAnalyzedAtMs < ANALYSIS_INTERVAL_MS ||
            !isProcessing.compareAndSet(false, true)
        ) {
            image.close()
            return
        }

        lastAnalyzedAtMs = now
        var cropBmp: Bitmap? = null
        try {
            val fullBmp = copyImageToBitmap(image)
            image.close()
            if (fullBmp == null || !isRunning.get()) return

            val w = fullBmp.width
            val h = fullBmp.height
            val fullLen = w * h
            if (fullPixels.size != fullLen) {
                fullPixels = IntArray(fullLen)
                fullLuma = ByteArray(fullLen)
            }
            fullBmp.getPixels(fullPixels, 0, w, 0, 0, w, h)
            argbToLuma(fullPixels, fullLuma, fullLen)

            val state = OverlayStateHolder.state.value
            val bounds: ViewfinderBounds = state.viewfinderBounds.clamped()
            val cropX = (bounds.leftFraction * w).roundToInt().coerceIn(0, max(0, w - 32))
            val cropY = (bounds.topFraction * h).roundToInt().coerceIn(0, max(0, h - 32))
            val cropW = ((bounds.widthFraction * w).roundToInt()).coerceIn(32, w - cropX)
            val cropH = ((bounds.heightFraction * h).roundToInt()).coerceIn(32, h - cropY)

            cropBmp = Bitmap.createBitmap(fullBmp, cropX, cropY, cropW, cropH)
            val cropLen = cropW * cropH
            if (cropLuma.size != cropLen) {
                cropLuma = ByteArray(cropLen)
            }
            for (row in 0 until cropH) {
                val srcOffset = (cropY + row) * w + cropX
                val dstOffset = row * cropW
                System.arraycopy(fullLuma, srcOffset, cropLuma, dstOffset, cropW)
            }

            val result = analyzer.analyze(
                fullLuma = fullLuma,
                fullW = w,
                fullH = h,
                cropBitmap = cropBmp,
                cropLuma = cropLuma,
                currentState = state
            )

            if (isRunning.get()) {
                OverlayStateHolder.updateAnalysis(
                    suggestion = result.suggestion,
                    alignment = result.alignment,
                    vanishingX = result.vanishingX,
                    vanishingY = result.vanishingY,
                    autoDetectedBounds = result.detectedBounds
                )
            }
        } catch (_: Throwable) {
            // Keep background analysis resilient against transient surface changes
        } finally {
            try {
                image.close()
            } catch (_: Throwable) {
            }
            cropBmp?.recycle()
            isProcessing.set(false)
        }
    }

    private fun copyImageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / max(1, pixelStride)

        var bmp = fullBitmap
        if (bmp == null || bmp.width != paddedWidth || bmp.height != image.height) {
            bmp?.recycle()
            bmp = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            fullBitmap = bmp
        }
        buffer.rewind()
        bmp.copyPixelsFromBuffer(buffer)

        return if (paddedWidth == image.width) {
            bmp
        } else {
            var cropped = unpaddedBitmap
            if (cropped == null || cropped.width != image.width || cropped.height != image.height) {
                cropped?.recycle()
                cropped = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
                unpaddedBitmap = cropped
            }
            bmp.getPixels(
                if (fullPixels.size >= image.width * image.height) fullPixels else IntArray(image.width * image.height).also { fullPixels = it },
                0,
                image.width,
                0,
                0,
                image.width,
                image.height
            )
            cropped.setPixels(fullPixels, 0, image.width, 0, 0, image.width, image.height)
            cropped
        }
    }

    private fun argbToLuma(argb: IntArray, out: ByteArray, len: Int) {
        for (i in 0 until len) {
            val c = argb[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            // Fast integer Rec.601 luma
            out[i] = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
        }
    }

    companion object {
        private const val ANALYSIS_INTERVAL_MS = 900L
    }
}
