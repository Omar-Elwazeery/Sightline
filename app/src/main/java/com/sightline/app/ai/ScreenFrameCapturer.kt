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
import android.util.Log
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.domain.ViewfinderBounds
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Throttled (~2.2 FPS), downscaled (360px short edge) MediaProjection capture pipeline running on a
 * single low-priority background HandlerThread. All ImageReader/SceneAnalyzer/Bitmap teardown is
 * serialized onto the worker thread with a session generation guard to prevent stop/restart races.
 */
class ScreenFrameCapturer(
    private val beforeScanDir: File? = null,
    private val onProjectionStopped: () -> Unit
) {

    private val analyzer = SceneAnalyzer()
    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val isProcessing = AtomicBoolean(false)
    private val sessionGeneration = AtomicInteger(0)

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var activeProjectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var captureWidth: Int = 360
    private var captureHeight: Int = 800
    private var capturePxPerDp: Float? = null
    private var fullBitmap: Bitmap? = null
    private var fullPixels: IntArray = IntArray(0)
    private var fullLuma: ByteArray = ByteArray(0)
    private var cropPixels: IntArray = IntArray(0)
    private var cropLuma: ByteArray = ByteArray(0)
    private var rowBuffer: ByteArray = ByteArray(0)
    private var lastAnalyzedAtMs: Long = 0L
    private var lastSavedHuntNonce: Int = 0

    @Synchronized
    fun start(
        projection: MediaProjection,
        screenWidth: Int,
        screenHeight: Int,
        screenDensity: Float = 0f
    ) {
        stop()

        val (targetW, targetH) = computeCaptureSize(screenWidth, screenHeight)
        captureWidth = targetW
        captureHeight = targetH
        capturePxPerDp = computeCapturePxPerDp(screenWidth, targetW, screenDensity)

        val (thread, handler) = ensureWorker()
        val sessionId = sessionGeneration.incrementAndGet()

        mediaProjection = projection
        isRunning.set(true)
        isPaused.set(false)
        lastAnalyzedAtMs = 0L

        // FIFO ordering on workerHandler guarantees prior teardown finishes before analyzer.start()
        handler.post {
            if (isRunning.get() && sessionGeneration.get() == sessionId) {
                analyzer.start()
            }
        }

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (sessionGeneration.get() != sessionId) return
                Log.d(TAG, "MediaProjection stopped by system")
                stop()
                onProjectionStopped()
            }
        }
        activeProjectionCallback = callback
        projection.registerCallback(callback, handler)

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ imgReader ->
            handleAvailableImage(imgReader, sessionId)
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "SightlineAnalysis",
            captureWidth,
            captureHeight,
            160,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
        Log.d(
            TAG,
            "Capture started ${captureWidth}x${captureHeight} (screen=${screenWidth}x${screenHeight}, thread=${thread.name})"
        )
    }

    fun setPaused(paused: Boolean) {
        isPaused.set(paused)
    }

    @Synchronized
    fun stop() {
        isRunning.set(false)
        sessionGeneration.incrementAndGet()

        val vd = virtualDisplay
        virtualDisplay = null
        val proj = mediaProjection
        mediaProjection = null
        val cb = activeProjectionCallback
        activeProjectionCallback = null
        val ir = imageReader
        imageReader = null

        try {
            ir?.setOnImageAvailableListener(null, null)
            vd?.release()
            if (cb != null) proj?.unregisterCallback(cb)
            proj?.stop()
        } catch (_: Throwable) {
        }

        val handler = workerHandler
        val cleanup = Runnable {
            try {
                ir?.close()
            } catch (_: Throwable) {
            }
            analyzer.close()
            fullBitmap?.recycle()
            fullBitmap = null
            isProcessing.set(false)
        }
        if (handler != null) {
            handler.post(cleanup)
        } else {
            cleanup.run()
        }
    }

    @Synchronized
    fun release() {
        stop()
        val thread = workerThread
        val handler = workerHandler
        workerThread = null
        workerHandler = null
        if (handler != null && thread != null) {
            handler.post {
                thread.quitSafely()
            }
        } else {
            thread?.quitSafely()
        }
    }

    private fun ensureWorker(): Pair<HandlerThread, Handler> {
        val existingThread = workerThread
        val existingHandler = workerHandler
        if (existingThread != null && existingThread.isAlive && existingHandler != null) {
            return existingThread to existingHandler
        }
        val thread = HandlerThread("SightlineVision", Process.THREAD_PRIORITY_BACKGROUND).apply {
            start()
        }
        val handler = Handler(thread.looper)
        workerThread = thread
        workerHandler = handler
        return thread to handler
    }

    private fun handleAvailableImage(reader: ImageReader, sessionId: Int) {
        val image: Image = try {
            reader.acquireLatestImage() ?: return
        } catch (_: Throwable) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (!isRunning.get() ||
            sessionGeneration.get() != sessionId ||
            isPaused.get() ||
            now - lastAnalyzedAtMs < ANALYSIS_INTERVAL_MS ||
            !isProcessing.compareAndSet(false, true)
        ) {
            image.close()
            return
        }

        lastAnalyzedAtMs = now
        try {
            val fullBmp = extractImageSafe(image)
            image.close()
            if (fullBmp == null || !isRunning.get() || sessionGeneration.get() != sessionId) return

            val w = fullBmp.width
            val h = fullBmp.height

            val state = OverlayStateHolder.state.value
            val bounds: ViewfinderBounds = state.viewfinderBounds.clamped()
            val cropX = (bounds.leftFraction * w).roundToInt().coerceIn(0, max(0, w - 48))
            val cropY = (bounds.topFraction * h).roundToInt().coerceIn(0, max(0, h - 48))
            val cropW = ((bounds.widthFraction * w).roundToInt()).coerceIn(48, w - cropX)
            val cropH = ((bounds.heightFraction * h).roundToInt()).coerceIn(48, h - cropY)

            val cropBmp = Bitmap.createBitmap(fullBmp, cropX, cropY, cropW, cropH)
            val cropLen = cropW * cropH
            if (cropLuma.size != cropLen) {
                cropLuma = ByteArray(cropLen)
                cropPixels = IntArray(cropLen)
            }
            for (row in 0 until cropH) {
                val srcOffset = (cropY + row) * w + cropX
                val dstOffset = row * cropW
                System.arraycopy(fullLuma, srcOffset, cropLuma, dstOffset, cropW)
                System.arraycopy(fullPixels, srcOffset, cropPixels, dstOffset, cropW)
            }

            val pendingPin = OverlayStateHolder.consumePendingPin()
            val prevHuntNonce = lastSavedHuntNonce
            val shouldSaveBeforeFrame = beforeScanDir != null &&
                (state.pendingHuntNonce != prevHuntNonce || pendingPin != null)

            val result = analyzer.analyze(
                fullLuma = fullLuma,
                fullW = w,
                fullH = h,
                cropBitmap = cropBmp,
                cropLuma = cropLuma,
                cropPixels = cropPixels,
                currentState = state,
                pendingPinPoint = pendingPin,
                capturePxPerDp = capturePxPerDp
            )

            if (shouldSaveBeforeFrame) {
                val saveDir = beforeScanDir ?: return
                lastSavedHuntNonce = state.pendingHuntNonce
                runCatching {
                    val beforeFile = File(saveDir, "last_scan_before.jpg")
                    FileOutputStream(beforeFile).use { out ->
                        cropBmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    }
                    OverlayStateHolder.setBeforeScanPath(beforeFile.absolutePath)
                }
            }

            Log.d(
                TAG,
                "rot=${result.deviceRot} luma=${result.meanLuma.toInt()} " +
                    "faces=${result.faceCount} objs=${result.objectCount} " +
                    "pinned=${result.coaching.isSubjectPinned} " +
                    "score=${"%.2f".format(result.patchScore)} margin=${"%.2f".format(result.patchMargin)} -> ${result.coaching.headline}"
            )

            if (isRunning.get() && sessionGeneration.get() == sessionId) {
                OverlayStateHolder.updateCoachAnalysis(
                    coaching = result.coaching,
                    vanishingX = result.vanishingX,
                    vanishingY = result.vanishingY,
                    autoDetectedBounds = result.detectedBounds,
                    poseResult = result.poseResult,
                    assignmentCompletedId = result.assignmentCompletedId
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Frame analysis failed", t)
        } finally {
            try {
                image.close()
            } catch (_: Throwable) {
            }
            isProcessing.set(false)
        }
    }

    /**
     * Safely reads RGBA_8888 plane row-by-row without overflowing ByteBuffer on padded strides,
     * populating both fullPixels/fullBitmap and fullLuma in a single pass.
     */
    private fun extractImageSafe(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val w = image.width
        val h = image.height
        val pixelStride = max(4, plane.pixelStride)
        val rowStride = plane.rowStride
        val totalPixels = w * h

        if (fullPixels.size != totalPixels) {
            fullPixels = IntArray(totalPixels)
            fullLuma = ByteArray(totalPixels)
        }
        val neededRowBytes = (w - 1) * pixelStride + 4
        if (rowBuffer.size < rowStride.coerceAtLeast(neededRowBytes)) {
            rowBuffer = ByteArray(rowStride.coerceAtLeast(neededRowBytes))
        }

        var bmp = fullBitmap
        if (bmp == null || bmp.width != w || bmp.height != h) {
            bmp?.recycle()
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            fullBitmap = bmp
        }

        val limit = buffer.limit()
        for (y in 0 until h) {
            val rowStart = y * rowStride
            if (rowStart >= limit) break
            val available = limit - rowStart
            val toRead = minOf(rowStride, neededRowBytes, available)
            buffer.position(rowStart)
            buffer.get(rowBuffer, 0, toRead)

            val outRow = y * w
            for (x in 0 until w) {
                val idx = x * pixelStride
                if (idx + 3 >= toRead) break
                val r = rowBuffer[idx].toInt() and 0xFF
                val g = rowBuffer[idx + 1].toInt() and 0xFF
                val b = rowBuffer[idx + 2].toInt() and 0xFF
                val a = rowBuffer[idx + 3].toInt() and 0xFF
                fullPixels[outRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                fullLuma[outRow + x] = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
            }
        }

        bmp.setPixels(fullPixels, 0, w, 0, 0, w, h)
        return bmp
    }

    companion object {
        private const val TAG = "SightlineCoach"
        private const val ANALYSIS_INTERVAL_MS = 450L

        internal fun computeCaptureSize(screenWidth: Int, screenHeight: Int): Pair<Int, Int> {
            val safeW = max(1, screenWidth)
            val safeH = max(1, screenHeight)
            val targetShort = 360
            return if (safeH >= safeW) {
                val aspect = safeH.toFloat() / safeW.toFloat()
                val h = ((targetShort * aspect).roundToInt().coerceIn(360, 840)) and 1.inv()
                targetShort to h
            } else {
                val aspect = safeW.toFloat() / safeH.toFloat()
                val w = ((targetShort * aspect).roundToInt().coerceIn(360, 840)) and 1.inv()
                w to targetShort
            }
        }

        internal fun computeCapturePxPerDp(
            screenWidth: Int,
            captureWidth: Int,
            screenDensity: Float
        ): Float? {
            if (screenDensity <= 0f || screenWidth <= 0 || captureWidth <= 0) return null
            return screenDensity * (captureWidth.toFloat() / screenWidth.toFloat())
        }
    }
}
