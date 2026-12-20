package com.sightline.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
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
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import com.sightline.app.ai.PoseSuggestion
import com.sightline.app.ai.SceneAnalyzer
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseMatchResult
import com.sightline.app.lab.ExifPreserver
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.domain.NormBox
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class CaptureAspect(
    val label: String,
    val viewAspect: Float,
    val rational: Rational
) {
    RATIO_3_4("3:4", 3f / 4f, Rational(3, 4)),
    RATIO_1_1("1:1", 1f, Rational(1, 1)),
    RATIO_9_16("9:16", 9f / 16f, Rational(9, 16)),
    RATIO_XPAN("65:24", 65f / 24f, Rational(65, 24));

    fun next(): CaptureAspect = entries[(ordinal + 1) % entries.size]
}

data class LiveCameraTelemetry(
    val shutterNs: Long = 0L,
    val iso: Int = 0,
    val aperture: Float = 0f,
    val focalMm: Float = 0f,
    val suggestFlash: Boolean = false
) {
    fun formatShutter(): String {
        if (shutterNs <= 0L) return "AUTO"
        val sec = shutterNs / 1_000_000_000.0
        return if (sec >= 0.45) {
            if (sec >= 1.0 && abs(sec - sec.roundToInt()) < 0.08) "${sec.roundToInt()}s"
            else "${"%.1f".format(sec)}s"
        } else {
            val denom = (1.0 / sec).roundToInt().coerceAtLeast(2)
            "1/$denom"
        }
    }

    fun formatExposureLine(focal35mm: Int): String {
        val parts = buildList {
            if (shutterNs > 0L) add(formatShutter())
            if (iso > 0) add("ISO $iso")
            if (aperture > 0.1f) add("f/${"%.1f".format(aperture)}")
            if (focal35mm > 0) add("${focal35mm}mm")
        }
        return parts.joinToString(" · ")
    }
}

data class ProCameraCapabilities(
    val zoomStops: List<ZoomStop> = listOf(ZoomStop(1f, "1×", true)),
    val minZoom: Float = 1f,
    val maxZoom: Float = 4f,
    val baseFocal35mm: Int = 24,
    val activeFocal35mm: Int = baseFocal35mm,
    val sensorWidthMm: Float = 6.4f,
    val sensorHeightMm: Float = 4.8f,
    val activeFocalMm: Float = 5.0f,
    val hasOpticalTele: Boolean = false,
    /** Largest JPEG output the bound camera gives apps (often binned, e.g. 12 MP on a 108 MP sensor). */
    val captureMegapixels: Float = 12f,
    /** Largest JPEG output of the default 1× sensor (kept accurate even while on a standalone ultrawide lens). */
    val mainCaptureMegapixels: Float = captureMegapixels,
    /** Max zoom ratio of the default 1× sensor (kept accurate even while on a standalone ultrawide lens). */
    val mainMaxZoom: Float = maxZoom,
    val activeStandaloneCameraId: String? = null,
    val evRange: IntRange = 0..0,
    val evStep: Float = 0.25f,
    val supportsManualSensor: Boolean = false,
    val isoRange: IntRange = 100..3200,
    val exposureTimeNsRange: LongRange = 125_000L..500_000_000L,
    val supportsUltraHdr: Boolean = false,
    val supportsRawDng: Boolean = false,
    val isRawDngEnabled: Boolean = false,
    val supportsHdrExtension: Boolean = false,
    val supportsNightExtension: Boolean = false
)

/**
 * CameraX 1.4.2 + Camera2Interop controller supporting multi-lens optical zoom stops,
 * manual Shutter Speed & ISO via Camera2CameraControl, live capture telemetry,
 * Ultra HDR / HDR Extensions, WYSIWYG aspect ratios (including 65:24 XPan), tap-to-focus,
 * and unified offline SceneAnalyzer coaching.
 */
class ProCameraController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val surfaceProvider: Preview.SurfaceProvider,
    private val onCapabilities: (ProCameraCapabilities) -> Unit,
    private val onAnalysis: (CoachingInstruction, PoseMatchResult?, List<PoseSuggestion>, Float, Float) -> Unit,
    private val onTelemetry: (LiveCameraTelemetry) -> Unit = {},
    private val onHuntCandidates: (List<HuntRecommendation>) -> Unit = {}
) {
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val analyzer = SceneAnalyzer()
    private val analyzerStarted = AtomicBoolean(false)

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var activeStandaloneCameraId: String? = null
    private var pendingPostBindZoom: Float? = null
    private var cachedUniversalStops: List<ZoomStop>? = null
    private var cachedBaseFocal35: Int = 24
    private var cachedMainCaptureMp: Float = 12f
    private var cachedMainMaxZoom: Float = 4f
    private var flashMode: Int = ImageCapture.FLASH_MODE_OFF
    // Vendor HDR extensions frequently break ImageAnalysis / custom GL surfaces on Samsung & OnePlus HALs.
    private var useHdrExtension: Boolean = false
    private var rawDngRequested: Boolean = false
    private var isRawDngBound: Boolean = false
    private var captureAspect: CaptureAspect = CaptureAspect.RATIO_3_4
    private var currentCapabilities: ProCameraCapabilities = ProCameraCapabilities()

    private var manualShutterNs: Long? = null
    private var manualIso: Int? = null
    @Volatile
    private var lastTelemetryShutterNs: Long = 16_666_666L
    @Volatile
    private var lastTelemetryIso: Int = 200
    @Volatile
    private var lastTelemetryAtMs: Long = 0L

    private var latestOverlayState: OverlayState = OverlayState(aiSuggestEnabled = true)
    @Volatile
    private var pendingPinPoint: NormPoint? = null
    @Volatile
    private var pendingRepinPoint: NormPoint? = null
    @Volatile
    private var pendingSelectHuntCandidate: HuntRecommendation? = null
    @Volatile
    private var staticAttitudeLocked: Boolean = false
    @Volatile
    private var movingPatchOnlyLock: Boolean = false
    private var lastAnalysisAtMs: Long = 0L
    private var cachedRowBytes: ByteArray = ByteArray(0)
    private var cachedUprightPixels: IntArray = IntArray(0)
    private var cachedUprightLuma: ByteArray = ByteArray(0)
    private var cachedUprightBitmap: Bitmap? = null

    fun start() {
        if (analyzerStarted.compareAndSet(false, true)) {
            analyzer.start()
        }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = runCatching { providerFuture.get() }.onFailure { err ->
                Log.e(TAG, "Failed to obtain ProcessCameraProvider", err)
            }.getOrNull() ?: return@addListener
            cameraProvider = provider
            val extFuture = runCatching {
                ExtensionsManager.getInstanceAsync(context, provider)
            }.getOrNull()
            if (extFuture != null) {
                extFuture.addListener({
                    extensionsManager = runCatching { extFuture.get() }.getOrNull()
                    bindUseCases()
                }, mainExecutor)
            } else {
                bindUseCases()
            }
        }, mainExecutor)
    }

    fun updateCoachState(state: OverlayState) {
        latestOverlayState = state
    }

    fun pinSubject(point: NormPoint) {
        pendingPinPoint = point
    }

    fun repinDirectedAt(point: NormPoint) {
        pendingRepinPoint = point
    }

    fun selectHuntCandidate(rec: HuntRecommendation) {
        pendingSelectHuntCandidate = rec
    }

    /**
     * Pauses heavy ML Kit detectors once a directed 3D attitude lock is acquired.
     * - lockedStatic=true, trackMovingPatchOnly=false -> 100% 60 Hz 3D attitude glide (zero ML Kit CPU).
     * - lockedStatic=true, trackMovingPatchOnly=true  -> lightweight low-rate ZNCC correction only (~4 Hz).
     */
    fun setStaticAttitudeLock(lockedStatic: Boolean, trackMovingPatchOnly: Boolean = false) {
        staticAttitudeLocked = lockedStatic
        movingPatchOnlyLock = lockedStatic && trackMovingPatchOnly
    }

    fun selectLensStop(stop: ZoomStop) {
        if (lensFacing != CameraSelector.LENS_FACING_BACK) {
            setZoomRatio(stop.ratio)
            return
        }
        val targetStandalone = stop.standaloneCameraId
        if (targetStandalone != activeStandaloneCameraId) {
            activeStandaloneCameraId = targetStandalone
            pendingPostBindZoom = if (targetStandalone != null) 1.0f else stop.ratio
            bindUseCases()
        } else {
            setZoomRatio(if (targetStandalone != null) 1.0f else stop.ratio)
        }
    }

    fun toggleLensFacing() {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        activeStandaloneCameraId = null
        pendingPostBindZoom = null
        manualShutterNs = null
        manualIso = null
        bindUseCases()
    }

    fun setFlashMode(mode: Int) {
        flashMode = mode
        imageCapture?.flashMode = mode
    }

    fun setCaptureAspect(aspect: CaptureAspect) {
        captureAspect = aspect
        runCatching { imageCapture?.setCropAspectRatio(aspect.rational) }
    }

    fun setRawDngEnabled(enabled: Boolean) {
        if (rawDngRequested == enabled) return
        rawDngRequested = enabled
        bindUseCases()
    }

    fun setZoomRatio(ratio: Float) {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value
        val minZ = state?.minZoomRatio ?: 1f
        val maxZ = state?.maxZoomRatio ?: 4f
        cam.cameraControl.setZoomRatio(ratio.coerceIn(minZ, maxZ))
    }

    fun setExposureCompensation(index: Int) {
        if (manualShutterNs != null || manualIso != null) {
            setManualExposure(null, null)
        }
        camera?.cameraControl?.setExposureCompensationIndex(index)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun setManualExposure(shutterNs: Long?, iso: Int?) {
        manualShutterNs = shutterNs
        manualIso = iso
        val wantsManual = shutterNs != null || iso != null
        if (wantsManual && useHdrExtension) {
            // Vendor HDR extensions override manual AE on many HALs; unbind HDR once cleanly.
            useHdrExtension = false
            bindUseCases()
            return
        }
        applyManualCaptureOptions()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyManualCaptureOptions() {
        val cam = camera ?: return
        val c2Control = runCatching { Camera2CameraControl.from(cam.cameraControl) }.getOrNull() ?: return
        val reqShutter = manualShutterNs
        val reqIso = manualIso
        if (reqShutter == null && reqIso == null) {
            runCatching { c2Control.clearCaptureRequestOptions() }
            return
        }
        if (!currentCapabilities.supportsManualSensor) return

        val clampedShutter = (reqShutter ?: lastTelemetryShutterNs).coerceIn(
            currentCapabilities.exposureTimeNsRange.first,
            currentCapabilities.exposureTimeNsRange.last
        )
        val clampedIso = (reqIso ?: lastTelemetryIso).coerceIn(
            currentCapabilities.isoRange.first,
            currentCapabilities.isoRange.last
        )
        runCatching {
            val opts = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, clampedShutter)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, clampedIso)
                .build()
            c2Control.setCaptureRequestOptions(opts)
        }.onFailure { err ->
            Log.w(TAG, "Manual AE capture options rejected by HAL", err)
        }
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
        onCaptured: (Uri?, String?) -> Unit
    ) {
        val cap = imageCapture ?: run {
            onCaptured(null, null)
            return
        }
        val aspectAtShot = captureAspect
        val ts = System.currentTimeMillis()
        val jpgFile = File(saveDir, "pro_cap_$ts.jpg")

        if (isRawDngBound) {
            val rawDir = File(context.filesDir, "raw").apply { mkdirs() }
            val dngFile = File(rawDir, "sightline_$ts.dng")
            val rawOpts = ImageCapture.OutputFileOptions.Builder(dngFile).build()
            val jpgOpts = ImageCapture.OutputFileOptions.Builder(jpgFile).build()
            val delivered = AtomicBoolean(false)
            var savedJpgUri: Uri? = null
            var savedDngPath: String? = null
            var remainingCallbacks = 2

            fun finishOnce() {
                if (!delivered.compareAndSet(false, true)) return
                val finalJpg = savedJpgUri ?: if (jpgFile.exists()) Uri.fromFile(jpgFile) else null
                val finalDng = savedDngPath ?: dngFile.takeIf { it.exists() && it.length() > 1024L }?.absolutePath
                if (finalJpg == null) {
                    onCaptured(null, null)
                    return
                }
                if (aspectAtShot == CaptureAspect.RATIO_3_4) {
                    onCaptured(finalJpg, finalDng)
                } else {
                    ioExecutor.execute {
                        runCatching { ensureAspectCrop(jpgFile, aspectAtShot.viewAspect) }
                        mainExecutor.execute { onCaptured(Uri.fromFile(jpgFile), finalDng) }
                    }
                }
            }

            cap.takePicture(
                rawOpts,
                jpgOpts,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (outputFileResults.imageFormat == ImageFormat.RAW_SENSOR) {
                            savedDngPath = dngFile.takeIf { it.exists() && it.length() > 1024L }?.absolutePath
                            Log.i(TAG, "Saved DNG RAW negative: $savedDngPath (${dngFile.length()} bytes)")
                        } else {
                            savedJpgUri = outputFileResults.savedUri ?: Uri.fromFile(jpgFile)
                        }
                        remainingCallbacks--
                        if (remainingCallbacks <= 0) {
                            finishOnce()
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.e(TAG, "RAW+JPEG capture callback error", exception)
                        remainingCallbacks--
                        if (remainingCallbacks <= 0 || savedJpgUri != null) {
                            finishOnce()
                        } else {
                            if (delivered.compareAndSet(false, true)) {
                                onCaptured(null, null)
                            }
                        }
                    }
                }
            )
            return
        }

        runCatching { cap.setCropAspectRatio(aspectAtShot.rational) }
        val outputOpts = ImageCapture.OutputFileOptions.Builder(jpgFile).build()
        cap.takePicture(
            outputOpts,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val uri = outputFileResults.savedUri ?: Uri.fromFile(jpgFile)
                    if (aspectAtShot == CaptureAspect.RATIO_3_4) {
                        onCaptured(uri, null)
                        return
                    }
                    // Guarantee exact WYSIWYG crop on devices where CameraX HAL ignores non-standard Rational (e.g., 65:24 XPan)
                    ioExecutor.execute {
                        runCatching {
                            ensureAspectCrop(jpgFile, aspectAtShot.viewAspect)
                        }
                        mainExecutor.execute { onCaptured(Uri.fromFile(jpgFile), null) }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Capture failed", exception)
                    onCaptured(null, null)
                }
            }
        )
    }

    private fun ensureAspectCrop(file: File, targetAspect: Float) {
        if (!file.exists()) return
        val uri = Uri.fromFile(file)
        val summary = ExifPreserver.readSummary(context, uri)
        val upright = ExifPreserver.decodeUprightBitmap(context, uri, maxEdge = 4096) ?: return
        val curAspect = upright.width.toFloat() / max(1, upright.height).toFloat()
        if (abs(curAspect - targetAspect) / max(0.01f, targetAspect) <= 0.05f) {
            upright.recycle()
            return
        }
        val cropW: Int
        val cropH: Int
        if (curAspect > targetAspect) {
            cropH = upright.height
            cropW = (cropH * targetAspect).roundToInt().coerceIn(1, upright.width)
        } else {
            cropW = upright.width
            cropH = (cropW / targetAspect).roundToInt().coerceIn(1, upright.height)
        }
        val left = ((upright.width - cropW) / 2).coerceAtLeast(0)
        val top = ((upright.height - cropH) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(upright, left, top, cropW, cropH)
        upright.recycle()
        FileOutputStream(file).use { out ->
            cropped.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        cropped.recycle()
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            summary.make?.let { exif.setAttribute(ExifInterface.TAG_MAKE, it) }
            summary.model?.let { exif.setAttribute(ExifInterface.TAG_MODEL, it) }
            summary.dateTime?.let { exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, it) }
            summary.iso?.let { exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it) }
            exif.saveAttributes()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindUseCases() {
        val provider = cameraProvider ?: return
        val targetStandaloneId = if (lensFacing == CameraSelector.LENS_FACING_BACK) activeStandaloneCameraId else null
        val baseSelector = if (targetStandaloneId != null) {
            CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                .addCameraFilter { infos ->
                    val matched = infos.filter { info ->
                        runCatching { Camera2CameraInfo.from(info).cameraId == targetStandaloneId }.getOrDefault(false)
                    }
                    matched.ifEmpty { infos.take(1) }
                }
                .build()
        } else {
            CameraSelector.Builder().requireLensFacing(lensFacing).build()
        }
        val extMgr = extensionsManager
        val hdrAvailable = targetStandaloneId == null && runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.HDR) == true
        }.getOrDefault(false)
        val nightAvailable = targetStandaloneId == null && runCatching {
            extMgr?.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) == true
        }.getOrDefault(false)

        val wantsManual = manualShutterNs != null || manualIso != null
        val rawSupportedOnBase = runCatching {
            val baseInfo = provider.getCameraInfo(baseSelector)
            ImageCapture.getImageCaptureCapabilities(baseInfo).supportedOutputFormats
                .contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
        }.getOrDefault(false)
        val useRawNow = rawDngRequested && rawSupportedOnBase
        val useHdrNow = useHdrExtension && hdrAvailable && !wantsManual && !useRawNow
        val finalSelector = if (useHdrNow) {
            runCatching {
                extMgr?.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.HDR)
            }.getOrNull() ?: baseSelector
        } else {
            baseSelector
        }

        val ratio43 = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        val previewBuilder = Preview.Builder()
            .setResolutionSelector(ratio43)

        val captureCallback = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastTelemetryAtMs < TELEMETRY_INTERVAL_MS) return
                lastTelemetryAtMs = now
                val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
                val aperture = result.get(CaptureResult.LENS_APERTURE) ?: 0f
                val focal = result.get(CaptureResult.LENS_FOCAL_LENGTH) ?: 0f
                if (expNs > 0L) lastTelemetryShutterNs = expNs
                if (iso > 0) lastTelemetryIso = iso
                val suggestFlash = iso >= 1100 && expNs >= 28_000_000L && lensFacing == CameraSelector.LENS_FACING_BACK
                val telemetry = LiveCameraTelemetry(
                    shutterNs = expNs,
                    iso = iso,
                    aperture = aperture,
                    focalMm = focal,
                    suggestFlash = suggestFlash
                )
                mainExecutor.execute { onTelemetry(telemetry) }
            }
        }
        runCatching {
            Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(captureCallback)
        }

        val preview = previewBuilder.build().also {
            it.surfaceProvider = surfaceProvider
        }

        val ultraHdrCapable = !useHdrNow && !useRawNow && runCatching {
            val camInfo = provider.getCameraInfo(finalSelector)
            ImageCapture.getImageCaptureCapabilities(camInfo).supportedOutputFormats
                .contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
        }.getOrDefault(false)

        val captureBuilder = ImageCapture.Builder()
            .setResolutionSelector(ratio43)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(flashMode)
        if (useRawNow) {
            runCatching { captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG) }
        } else if (ultraHdrCapable) {
            runCatching { captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR) }
        }
        val capture = captureBuilder.build().also {
            if (!useRawNow) {
                runCatching { it.setCropAspectRatio(captureAspect.rational) }
            }
        }
        imageCapture = capture
        isRawDngBound = useRawNow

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
        var hdrBound = useHdrNow
        var ultraHdrBound = ultraHdrCapable
        val boundCamera = runCatching {
            provider.bindToLifecycle(lifecycleOwner, finalSelector, preview, capture, analysis)
        }.getOrElse { primaryErr ->
            Log.w(TAG, "Primary camera bind failed; falling back to standard JPEG pipeline", primaryErr)
            isRawDngBound = false
            hdrBound = false
            ultraHdrBound = false
            runCatching { provider.unbindAll() }
            val fallbackPreview = Preview.Builder()
                .setResolutionSelector(ratio43)
                .build()
                .also { it.surfaceProvider = surfaceProvider }
            val fallbackCap = ImageCapture.Builder()
                .setResolutionSelector(ratio43)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(flashMode)
                .build()
            imageCapture = fallbackCap
            runCatching {
                provider.bindToLifecycle(lifecycleOwner, baseSelector, fallbackPreview, fallbackCap, analysis)
            }.getOrElse { secondaryErr ->
                Log.w(TAG, "3-stream fallback failed; binding Preview + ImageCapture only", secondaryErr)
                runCatching { provider.unbindAll() }
                runCatching {
                    provider.bindToLifecycle(lifecycleOwner, baseSelector, fallbackPreview, fallbackCap)
                }.onFailure { fatalErr ->
                    Log.e(TAG, "Unable to bind any camera use cases", fatalErr)
                }.getOrNull()
            }
        } ?: return
        camera = boundCamera

        val postZoom = pendingPostBindZoom
        pendingPostBindZoom = null
        if (postZoom != null) {
            val zs = boundCamera.cameraInfo.zoomState.value
            val minZ = zs?.minZoomRatio ?: 1f
            val maxZ = zs?.maxZoomRatio ?: 4f
            boundCamera.cameraControl.setZoomRatio(postZoom.coerceIn(minZ, maxZ))
        }

        val caps = inspectCapabilities(boundCamera, hdrBound, nightAvailable, ultraHdrBound, rawSupportedOnBase, isRawDngBound)
        currentCapabilities = caps
        onCapabilities(caps)
        if (wantsManual) {
            applyManualCaptureOptions()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun inspectCapabilities(
        cam: Camera,
        hdrActive: Boolean,
        nightAvailable: Boolean,
        ultraHdrCapable: Boolean,
        rawDngSupported: Boolean,
        rawDngEnabled: Boolean
    ): ProCameraCapabilities {
        val zState = cam.cameraInfo.zoomState.value
        val minZ = zState?.minZoomRatio ?: 1f
        val maxZ = zState?.maxZoomRatio ?: 4f

        val expState = cam.cameraInfo.exposureState
        val evRange = expState.exposureCompensationRange.let { it.lower..it.upper }
        val evStep = expState.exposureCompensationStep.toFloat()

        var physicalFocals = emptyList<Float>()
        var supportsManual = false
        var isoRange = 100..3200
        var expNsRange = 125_000L..500_000_000L
        var activeFocal35 = 24
        var sensorW = 6.4f
        var sensorH = 4.8f
        var activeFocalMm = 5.0f
        var captureMp = 12f
        var boundCameraId = ""
        val backDescriptors = mutableListOf<BackCameraDescriptor>()

        runCatching {
            val c2Info = Camera2CameraInfo.from(cam.cameraInfo)
            boundCameraId = c2Info.cameraId
            val focals = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            if (focals != null) physicalFocals = focals.toList()
            val camMgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val chars = camMgr.getCameraCharacteristics(boundCameraId)
            val capArr = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            supportsManual = capArr?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true

            chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { r ->
                isoRange = r.lower.coerceAtLeast(25)..r.upper.coerceAtLeast(r.lower)
            }
            chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { r ->
                val lo = r.lower.coerceAtLeast(100_000L)
                val hi = r.upper.coerceAtMost(4_000_000_000L).coerceAtLeast(lo)
                expNsRange = lo..hi
            }
            chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(android.graphics.ImageFormat.JPEG)
                ?.maxByOrNull { it.width.toLong() * it.height }
                ?.let { captureMp = it.width * it.height / 1_000_000f }
            val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val primaryFocal = physicalFocals.firstOrNull()
            if (sensorSize != null && sensorSize.width > 0.5f && sensorSize.height > 0.5f) {
                sensorW = sensorSize.width
                sensorH = sensorSize.height
            }
            if (primaryFocal != null && primaryFocal > 0.5f) {
                activeFocalMm = primaryFocal
            }
            if (sensorSize != null && sensorSize.width > 0.5f && primaryFocal != null && primaryFocal > 0.5f) {
                activeFocal35 = (primaryFocal * 36f / sensorSize.width).roundToInt().coerceIn(12, 240)
            }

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

            if (lensFacing == CameraSelector.LENS_FACING_BACK && activeStandaloneCameraId == null) {
                val exposedCameraXIds = cameraProvider?.availableCameraInfos
                    ?.mapNotNull { info -> runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull() }
                    ?.toSet()
                    ?: setOf(boundCameraId)

                for (cid in camMgr.cameraIdList) {
                    if (cid !in exposedCameraXIds) continue
                    val c = runCatching { camMgr.getCameraCharacteristics(cid) }.getOrNull() ?: continue
                    val facing = c.get(CameraCharacteristics.LENS_FACING) ?: continue
                    if (facing != CameraCharacteristics.LENS_FACING_BACK) continue
                    val cCaps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    val backwardCompat = cCaps?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) == true
                    val pxSize = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE) ?: continue
                    val sSize = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: continue
                    val cFocal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: continue
                    if (sSize.width <= 0.5f || cFocal <= 0.5f) continue
                    val f35 = cFocal * 36f / sSize.width
                    backDescriptors.add(
                        BackCameraDescriptor(
                            cameraId = cid,
                            focal35mm = f35,
                            pixelWidth = pxSize.width,
                            pixelHeight = pxSize.height,
                            isDefaultLogical = (cid == boundCameraId),
                            isBackwardCompatible = backwardCompat
                        )
                    )
                }
                Log.i(TAG, "CameraX exposed back cameras: ${backDescriptors.joinToString { "${it.cameraId}(${it.focal35mm.roundToInt()}mm,${it.pixelWidth}x${it.pixelHeight})" }}")
            }
        }

        val stops: List<ZoomStop>
        val baseFocal35: Int
        val mainCaptureMp: Float
        val mainMaxZoom: Float
        if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            if (activeStandaloneCameraId == null) {
                stops = OpticalZoomStops.computeUniversalStops(
                    defaultPhysicalFocalsMm = physicalFocals,
                    defaultMinZoom = minZ,
                    defaultMaxZoom = maxZ,
                    defaultMainFocal35mm = activeFocal35.toFloat(),
                    allBackCameras = backDescriptors
                )
                cachedUniversalStops = stops
                cachedBaseFocal35 = activeFocal35
                cachedMainCaptureMp = captureMp
                cachedMainMaxZoom = maxZ
                baseFocal35 = activeFocal35
                mainCaptureMp = captureMp
                mainMaxZoom = maxZ
            } else {
                stops = cachedUniversalStops ?: OpticalZoomStops.computeStops(physicalFocals, minZ, maxZ)
                baseFocal35 = cachedBaseFocal35
                mainCaptureMp = cachedMainCaptureMp
                mainMaxZoom = cachedMainMaxZoom
            }
        } else {
            stops = OpticalZoomStops.computeStops(physicalFocals, minZ, maxZ)
            baseFocal35 = activeFocal35
            mainCaptureMp = captureMp
            mainMaxZoom = maxZ
        }

        Log.i(
            TAG,
            "Lens kit: stops=${stops.joinToString { (if (it.isOptical) "opt " else "dig ") + it.label }} " +
                "tele=${OpticalZoomStops.hasOpticalTele(stops)} capture=${"%.1f".format(captureMp)}MP"
        )
        return ProCameraCapabilities(
            zoomStops = stops,
            minZoom = minZ,
            maxZoom = maxZ,
            baseFocal35mm = baseFocal35,
            activeFocal35mm = activeFocal35,
            sensorWidthMm = sensorW,
            sensorHeightMm = sensorH,
            activeFocalMm = activeFocalMm,
            hasOpticalTele = lensFacing == CameraSelector.LENS_FACING_BACK && OpticalZoomStops.hasOpticalTele(stops),
            captureMegapixels = captureMp,
            mainCaptureMegapixels = mainCaptureMp,
            mainMaxZoom = mainMaxZoom,
            activeStandaloneCameraId = if (lensFacing == CameraSelector.LENS_FACING_BACK) activeStandaloneCameraId else null,
            evRange = evRange,
            evStep = evStep,
            supportsManualSensor = supportsManual,
            isoRange = isoRange,
            exposureTimeNsRange = expNsRange,
            supportsUltraHdr = ultraHdrCapable,
            supportsRawDng = rawDngSupported,
            isRawDngEnabled = rawDngEnabled,
            supportsHdrExtension = hdrActive,
            supportsNightExtension = nightAvailable
        )
    }

    /**
     * Saves the wide frame the scan ran on (the "SEE" half of the See/Take card) plus the chosen
     * target box. Unique file per scan so earlier recipes keep their own frame; keeps the last 30.
     */
    private fun saveScanBeforeFrame(frame: Bitmap?, box: NormBox) {
        if (frame == null || frame.isRecycled) return
        runCatching {
            val dir = File(context.filesDir, "scan_before").apply { mkdirs() }
            val file = File(dir, "scan_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out -> frame.compress(Bitmap.CompressFormat.JPEG, 90, out) }
            OverlayStateHolder.setBeforeScan(file.absolutePath, box)
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
        }.onFailure { Log.w(TAG, "Could not save scan frame", it) }
    }

    private fun processAnalysisFrame(proxy: ImageProxy) {
        try {
            val hasPendingCommand = pendingPinPoint != null || pendingRepinPoint != null || pendingSelectHuntCandidate != null
            if (staticAttitudeLocked && !movingPatchOnlyLock && !hasPendingCommand) {
                // Static 3D attitude lock active: pause vision processing completely so 60 Hz quaternion glide runs with zero CPU/GC overhead.
                return
            }
            val now = SystemClock.elapsedRealtime()
            val minInterval = if (movingPatchOnlyLock && !hasPendingCommand) MOVING_PATCH_INTERVAL_MS else MIN_ANALYSIS_INTERVAL_MS
            if (now - lastAnalysisAtMs < minInterval) return
            lastAnalysisAtMs = now

            val w = proxy.width
            val h = proxy.height
            if (w <= 0 || h <= 0) return
            val plane = proxy.planes.firstOrNull() ?: return
            val buf = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = max(4, plane.pixelStride)
            val normRot = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360
            val mirrorHoriz = lensFacing == CameraSelector.LENS_FACING_FRONT
            val aW = if (normRot == 90 || normRot == 270) h else w
            val aH = if (normRot == 90 || normRot == 270) w else h
            val total = aW * aH

            if (cachedUprightPixels.size != total) {
                cachedUprightPixels = IntArray(total)
                cachedUprightLuma = ByteArray(total)
            }
            if (cachedRowBytes.size < rowStride) {
                cachedRowBytes = ByteArray(rowStride)
            }
            var uprightBmp = cachedUprightBitmap
            if (uprightBmp == null || uprightBmp.width != aW || uprightBmp.height != aH) {
                uprightBmp?.recycle()
                uprightBmp = Bitmap.createBitmap(aW, aH, Bitmap.Config.ARGB_8888)
                cachedUprightBitmap = uprightBmp
            }

            val limit = buf.limit()
            for (y in 0 until h) {
                val rowStart = y * rowStride
                if (rowStart >= limit) break
                val toRead = minOf(rowStride, limit - rowStart)
                buf.position(rowStart)
                buf.get(cachedRowBytes, 0, toRead)
                for (x in 0 until w) {
                    val idx = x * pixelStride
                    if (idx + 3 >= toRead) break
                    val r = cachedRowBytes[idx].toInt() and 0xFF
                    val g = cachedRowBytes[idx + 1].toInt() and 0xFF
                    val b = cachedRowBytes[idx + 2].toInt() and 0xFF
                    val a = cachedRowBytes[idx + 3].toInt() and 0xFF
                    val dstIdx = mapToUprightIndex(x, y, w, h, normRot, mirrorHoriz)
                    cachedUprightPixels[dstIdx] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    cachedUprightLuma[dstIdx] = ((77 * r + 150 * g + 29 * b) ushr 8).toByte()
                }
            }
            val skipDetectors = movingPatchOnlyLock && !hasPendingCommand
            if (!skipDetectors) {
                uprightBmp.setPixels(cachedUprightPixels, 0, aW, 0, 0, aW, aH)
            }

            val pin = pendingPinPoint
            pendingPinPoint = null
            val repin = pendingRepinPoint
            pendingRepinPoint = null
            val selectedHunt = pendingSelectHuntCandidate
            pendingSelectHuntCandidate = null
            val out = analyzer.analyze(
                fullLuma = cachedUprightLuma,
                fullW = aW,
                fullH = aH,
                cropBitmap = uprightBmp,
                cropLuma = cachedUprightLuma,
                cropPixels = cachedUprightPixels,
                currentState = latestOverlayState.copy(aiSuggestEnabled = true),
                pendingPinPoint = pin,
                repinDirectedPoint = repin,
                selectedHuntCandidate = selectedHunt,
                skipDetectorsWhenLocked = skipDetectors
            )
            if (out.huntCandidates.isNotEmpty()) {
                saveScanBeforeFrame(uprightBmp, out.huntCandidates.first().box)
            }
            mainExecutor.execute {
                if (out.huntCandidates.isNotEmpty()) {
                    onHuntCandidates(out.huntCandidates)
                }
                onAnalysis(out.coaching, out.poseResult, out.poseSuggestions, out.vanishingX, out.vanishingY)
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
        ioExecutor.shutdownNow()
        cachedUprightBitmap?.recycle()
        cachedUprightBitmap = null
    }

    companion object {
        private const val TAG = "SightlineProCam"
        private const val MIN_ANALYSIS_INTERVAL_MS = 110L
        private const val MOVING_PATCH_INTERVAL_MS = 240L
        private const val TELEMETRY_INTERVAL_MS = 160L

        internal fun mapToUprightIndex(
            x: Int,
            y: Int,
            w: Int,
            h: Int,
            rot: Int,
            mirrorHoriz: Boolean
        ): Int {
            val normRot = ((rot % 360) + 360) % 360
            val rx: Int
            val ry: Int
            val rw: Int
            when (normRot) {
                90 -> {
                    rx = h - 1 - y
                    ry = x
                    rw = h
                }
                180 -> {
                    rx = w - 1 - x
                    ry = h - 1 - y
                    rw = w
                }
                270 -> {
                    rx = y
                    ry = w - 1 - x
                    rw = h
                }
                else -> {
                    rx = x
                    ry = y
                    rw = w
                }
            }
            val fx = if (mirrorHoriz) rw - 1 - rx else rx
            return ry * rw + fx
        }
    }
}
