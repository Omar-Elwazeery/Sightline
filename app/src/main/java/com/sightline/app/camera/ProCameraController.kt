package com.sightline.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.DngCreator
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.sightline.app.ai.SceneAnalyzer
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.ManualFrameTarget
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseMatchResult
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

data class ProCameraCapabilities(
    val zoomStops: List<ZoomStop> = listOf(ZoomStop(1f, "1×", true)),
    val minZoom: Float = 1f,
    val maxZoom: Float = 4f,
    val evRange: IntRange = 0..0,
    val evStep: Float = 0.25f,
    val supportsRaw: Boolean = false,
    val supportsHdrExtension: Boolean = false,
    val supportsNightExtension: Boolean = false
)

/**
 * CameraX + Camera2Interop controller supporting multi-lens optical zoom stops, CameraX
 * HDR/Night Extensions, manual EV/flash, tap-to-focus, optional RAW/DNG capture, and
 * unified Phase 1 offline SceneAnalyzer coaching.
 */
class ProCameraController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val surfaceProvider: Preview.SurfaceProvider,
    private val onCapabilities: (ProCameraCapabilities) -> Unit,
    private val onAnalysis: (CoachingInstruction, PoseMatchResult?, Float, Float) -> Unit
) {
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val analyzer = SceneAnalyzer()
    private val analyzerStarted = AtomicBoolean(false)

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var flashMode: Int = ImageCapture.FLASH_MODE_OFF
    private var useHdrExtension: Boolean = true
    private var latestOverlayState: OverlayState = OverlayState(aiSuggestEnabled = true)
    private var pendingPinPoint: NormPoint? = null
    private var cachedRawPixels: IntArray = IntArray(0)
    private var cachedLuma: ByteArray = ByteArray(0)

    fun start() {
        if (analyzerStarted.compareAndSet(false, true)) {
            analyzer.start()
        }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider
            val extFuture = ExtensionsManager.getInstanceAsync(context, provider)
            extFuture.addListener({
                extensionsManager = runCatching { extFuture.get() }.getOrNull()
                bindUseCases()
            }, mainExecutor)
        }, mainExecutor)
    }

    fun updateCoachState(state: OverlayState) {
        latestOverlayState = state
    }

    fun pinSubject(point: NormPoint) {
        pendingPinPoint = point
    }

    fun toggleLensFacing() {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        bindUseCases()
    }

    fun setFlashMode(mode: Int) {
        flashMode = mode
        imageCapture?.flashMode = mode
    }

    fun setZoomRatio(ratio: Float) {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value
        val minZ = state?.minZoomRatio ?: 1f
        val maxZ = state?.maxZoomRatio ?: 4f
        cam.cameraControl.setZoomRatio(ratio.coerceIn(minZ, maxZ))
    }

    fun setExposureCompensation(index: Int) {
        camera?.cameraControl?.setExposureCompensationIndex(index)
    }

    fun focusAt(normX: Float, normY: Float) {
        val cam = camera ?: return
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val pt = factory.createPoint(normX.coerceIn(0f, 1f), normY.coerceIn(0f, 1f))
        val action = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    fun capturePhoto(
        saveDir: File,
        onCaptured: (Uri?) -> Unit
    ) {
        val cap = imageCapture ?: run {
            onCaptured(null)
            return
        }
        val outFile = File(saveDir, "pro_cap_${System.currentTimeMillis()}.jpg")
        val outputOpts = ImageCapture.OutputFileOptions.Builder(outFile).build()
        cap.takePicture(
            outputOpts,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onCaptured(outputFileResults.savedUri ?: Uri.fromFile(outFile))
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Capture failed", exception)
                    onCaptured(null)
                }
            }
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindUseCases() {
        val provider = cameraProvider ?: return
        val baseSelector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        val extMgr = extensionsManager
        val hdrAvailable = extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.HDR) == true
        val nightAvailable = extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) == true

        val finalSelector = if (useHdrExtension && hdrAvailable) {
            extMgr!!.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.HDR)
        } else {
            baseSelector
        }

        val ratio43 = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(ratio43)
            .build()
            .also {
                it.surfaceProvider = surfaceProvider
            }

        val capture = ImageCapture.Builder()
            .setResolutionSelector(ratio43)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(flashMode)
            .build()
        imageCapture = capture

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ratio43)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .apply {
                setAnalyzer(analysisExecutor) { imageProxy ->
                    processAnalysisFrame(imageProxy)
                }
            }

        provider.unbindAll()
        val boundCamera = runCatching {
            provider.bindToLifecycle(lifecycleOwner, finalSelector, preview, capture, analysis)
        }.getOrElse {
            provider.bindToLifecycle(lifecycleOwner, baseSelector, preview, capture, analysis)
        }
        camera = boundCamera

        val caps = inspectCapabilities(boundCamera, hdrAvailable, nightAvailable)
        onCapabilities(caps)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun inspectCapabilities(
        cam: Camera,
        hdrAvailable: Boolean,
        nightAvailable: Boolean
    ): ProCameraCapabilities {
        val zState = cam.cameraInfo.zoomState.value
        val minZ = zState?.minZoomRatio ?: 1f
        val maxZ = zState?.maxZoomRatio ?: 4f

        val expState = cam.cameraInfo.exposureState
        val evRange = expState.exposureCompensationRange.let { it.lower..it.upper }
        val evStep = expState.exposureCompensationStep.toFloat()

        var physicalFocals = emptyList<Float>()
        var supportsRaw = false
        runCatching {
            val c2Info = Camera2CameraInfo.from(cam.cameraInfo)
            val focals = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            if (focals != null) physicalFocals = focals.toList()
            val camMgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val chars = camMgr.getCameraCharacteristics(c2Info.cameraId)
            val capArr = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            supportsRaw = capArr?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true

            // Inspect physical camera focal lengths if logical multi-camera
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val physIds = chars.physicalCameraIds
                if (physIds.isNotEmpty()) {
                    val allFocals = mutableListOf<Float>()
                    physIds.forEach { pid ->
                        val pFocals = camMgr.getCameraCharacteristics(pid)
                            .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        if (pFocals != null) allFocals.addAll(pFocals.toList())
                    }
                    if (allFocals.isNotEmpty()) physicalFocals = allFocals
                }
            }
        }

        val stops = OpticalZoomStops.computeStops(physicalFocals, minZ, maxZ)
        return ProCameraCapabilities(
            zoomStops = stops,
            minZoom = minZ,
            maxZoom = maxZ,
            evRange = evRange,
            evStep = evStep,
            supportsRaw = supportsRaw,
            supportsHdrExtension = hdrAvailable,
            supportsNightExtension = nightAvailable
        )
    }

    private fun processAnalysisFrame(proxy: ImageProxy) {
        try {
            val w = proxy.width
            val h = proxy.height
            val plane = proxy.planes.firstOrNull() ?: return
            val buf = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = max(4, plane.pixelStride)
            val total = w * h
            if (cachedRawPixels.size != total) {
                cachedRawPixels = IntArray(total)
                cachedLuma = ByteArray(total)
            }
            val rowBytes = ByteArray(rowStride)
            for (y in 0 until h) {
                val rowStart = y * rowStride
                if (rowStart >= buf.limit()) break
                val toRead = minOf(rowStride, buf.limit() - rowStart)
                buf.position(rowStart)
                buf.get(rowBytes, 0, toRead)
                val outRow = y * w
                for (x in 0 until w) {
                    val idx = x * pixelStride
                    if (idx + 3 >= toRead) break
                    val r = rowBytes[idx].toInt() and 0xFF
                    val g = rowBytes[idx + 1].toInt() and 0xFF
                    val b = rowBytes[idx + 2].toInt() and 0xFF
                    val a = rowBytes[idx + 3].toInt() and 0xFF
                    cachedRawPixels[outRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    cachedLuma[outRow + x] = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
                }
            }
            val rawBmp = Bitmap.createBitmap(cachedRawPixels, w, h, Bitmap.Config.ARGB_8888)
            val rot = proxy.imageInfo.rotationDegrees
            val uprightBmp: Bitmap
            val aW: Int
            val aH: Int
            val aPixels: IntArray
            val aLuma: ByteArray
            if (rot != 0 || lensFacing == CameraSelector.LENS_FACING_FRONT) {
                val mat = Matrix().apply {
                    if (rot != 0) postRotate(rot.toFloat())
                    if (lensFacing == CameraSelector.LENS_FACING_FRONT) postScale(-1f, 1f)
                }
                uprightBmp = Bitmap.createBitmap(rawBmp, 0, 0, w, h, mat, false)
                rawBmp.recycle()
                aW = uprightBmp.width
                aH = uprightBmp.height
                aPixels = IntArray(aW * aH)
                uprightBmp.getPixels(aPixels, 0, aW, 0, 0, aW, aH)
                aLuma = ByteArray(aW * aH) { idx ->
                    val px = aPixels[idx]
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
                }
            } else {
                uprightBmp = rawBmp
                aW = w
                aH = h
                aPixels = cachedRawPixels
                aLuma = cachedLuma
            }

            val pin = pendingPinPoint
            pendingPinPoint = null
            val out = analyzer.analyze(
                fullLuma = aLuma,
                fullW = aW,
                fullH = aH,
                cropBitmap = uprightBmp,
                cropLuma = aLuma,
                cropPixels = aPixels,
                currentState = latestOverlayState.copy(aiSuggestEnabled = true),
                pendingPinPoint = pin
            )
            uprightBmp.recycle()
            mainExecutor.execute {
                onAnalysis(out.coaching, out.poseResult, out.vanishingX, out.vanishingY)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Analysis frame skipped", t)
        } finally {
            proxy.close()
        }
    }

    fun release() {
        runCatching { cameraProvider?.unbindAll() }
        if (analyzerStarted.compareAndSet(true, false)) {
            analyzer.close()
        }
        analysisExecutor.shutdownNow()
    }

    companion object {
        private const val TAG = "SightlineProCam"
    }
}
