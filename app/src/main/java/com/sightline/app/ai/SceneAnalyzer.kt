package com.sightline.app.ai

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.sightline.app.data.PoseCatalog
import com.sightline.app.domain.CoachMode
import com.sightline.app.domain.CoachStatus
import com.sightline.app.domain.CoachingInstruction
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.HuntRecommendation
import com.sightline.app.domain.NormBox
import com.sightline.app.domain.NormPoint
import com.sightline.app.domain.OrientationMath
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.PoseJoint
import com.sightline.app.domain.PoseMatchResult
import com.sightline.app.domain.ViewfinderBounds
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

data class AnalysisOutput(
    val coaching: CoachingInstruction,
    val vanishingX: Float,
    val vanishingY: Float,
    val detectedBounds: ViewfinderBounds?,
    val faceCount: Int = 0,
    val objectCount: Int = 0,
    val meanLuma: Float = 128f,
    val saliencyConcentration: Float = 0f,
    val deviceRot: Int = 0,
    val patchScore: Double = 0.0,
    val patchMargin: Double = 0.0,
    val poseResult: PoseMatchResult? = null,
    val poseSuggestions: List<PoseSuggestion> = emptyList(),
    val huntCandidates: List<HuntRecommendation> = emptyList()
)

/**
 * Coordinates bundled offline ML Kit clients (FaceDetection + ObjectDetection + ImageLabeling),
 * ZNCC PatchSubjectTracker, and viewer-upright GeometryFeatureExtractor across Portrait and Landscape.
 */
class SceneAnalyzer {

    private var faceDetector: FaceDetector? = null
    private var objectDetector: ObjectDetector? = null
    private var imageLabeler: ImageLabeler? = null
    private var poseDetector: PoseDetector? = null
    private var selfieSegmenter: Segmenter? = null
    private val coach = FramingCoachEngine()
    private val patchTracker = PatchSubjectTracker()
    private val boundsSmoother = ViewfinderBoundsSmoother()

    private var lastClearPinNonce: Int = 0
    private var lastHuntNonce: Int = 0
    private var deferredHuntFrames: Int = 0
    private var lastMaskRule: CompositionRule? = null
    private var lastMaskTransform: GuideTransform? = null
    private var lastMaskW: Int = 0
    private var lastMaskH: Int = 0
    private var cachedMask: BooleanArray? = null
    private var rotLumaBuf: ByteArray = ByteArray(0)
    private var rotPixelsBuf: IntArray = IntArray(0)
    private var frameCounter: Int = 0
    private var cachedLabels: List<ImageLabel> = emptyList()
    private var cachedNimaAesthetic: NimaDistribution? = null
    private var cachedSalientMetrics: SalientSubjectMetrics = SalientSubjectMetrics()
    private var lastSystemOneFrame: Int = -100

    @Synchronized
    fun start() {
        if (faceDetector == null) {
            val faceOpts = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .build()
            faceDetector = FaceDetection.getClient(faceOpts)
        }
        if (objectDetector == null) {
            val objOpts = ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
            objectDetector = ObjectDetection.getClient(objOpts)
        }
        if (imageLabeler == null) {
            val labelOpts = ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
            imageLabeler = ImageLabeling.getClient(labelOpts)
        }
        coach.reset()
        patchTracker.clear()
        boundsSmoother.reset()
        frameCounter = 0
        cachedLabels = emptyList()
        cachedNimaAesthetic = null
        cachedSalientMetrics = SalientSubjectMetrics()
        lastSystemOneFrame = -100
        deferredHuntFrames = 0
    }

    @Synchronized
    fun close() {
        faceDetector?.close()
        faceDetector = null
        objectDetector?.close()
        objectDetector = null
        imageLabeler?.close()
        imageLabeler = null
        poseDetector?.close()
        poseDetector = null
        selfieSegmenter?.close()
        selfieSegmenter = null
        cachedMask = null
        coach.reset()
        patchTracker.clear()
        boundsSmoother.reset()
        lastHuntNonce = 0
        deferredHuntFrames = 0
        frameCounter = 0
        cachedLabels = emptyList()
        cachedNimaAesthetic = null
        cachedSalientMetrics = SalientSubjectMetrics()
        lastSystemOneFrame = -100
    }

    fun analyze(
        fullLuma: ByteArray,
        fullW: Int,
        fullH: Int,
        cropBitmap: Bitmap,
        cropLuma: ByteArray,
        cropPixels: IntArray = IntArray(0),
        currentState: OverlayState,
        pendingPinPoint: NormPoint? = null,
        repinDirectedPoint: NormPoint? = null,
        selectedHuntCandidate: HuntRecommendation? = null,
        capturePxPerDp: Float? = null,
        skipDetectorsWhenLocked: Boolean = false
    ): AnalysisOutput {
        val cropW = cropBitmap.width
        val cropH = cropBitmap.height
        val deviceRot = OrientationMath.normalizeQuarterRotation(currentState.deviceOrientationDegrees)
        val mlKitRot = OrientationMath.mlKitRotationDegrees(deviceRot)

        if (currentState.clearPinNonce != lastClearPinNonce) {
            patchTracker.clear()
            lastClearPinNonce = currentState.clearPinNonce
        }

        // Rotate cropPixels + cropLuma into viewer-upright coordinates so ML Kit,
        // GeometryFeatureExtractor, PatchSubjectTracker, and exclusion masks stay aligned!
        val (uprightLuma, uprightW, uprightH) = rotateLumaToUpright(cropLuma, cropW, cropH, deviceRot)
        val hasPixels = cropPixels.size >= cropW * cropH
        val uprightPixels = if (hasPixels) {
            rotatePixelsToUpright(cropPixels, cropW, cropH, deviceRot)
        } else {
            IntArray(0)
        }

        val uprightTap = pendingPinPoint?.let { OrientationMath.screenToUpright(it, deviceRot) }
        val uprightRepin = repinDirectedPoint?.let { OrientationMath.screenToUpright(it, deviceRot) }
        if (uprightTap != null && uprightPixels.isNotEmpty()) {
            patchTracker.pinAt(uprightPixels, uprightW, uprightH, uprightTap.x, uprightTap.y)
        } else if (uprightRepin != null && uprightPixels.isNotEmpty()) {
            patchTracker.pinAt(uprightPixels, uprightW, uprightH, uprightRepin.x, uprightRepin.y)
        }

        val detectedRawBounds = if (currentState.autoFitViewfinder && !currentState.isResizeMode) {
            ViewfinderBoundsDetector.detect(fullLuma, fullW, fullH)
        } else {
            null
        }
        val smoothedBounds = if (currentState.autoFitViewfinder && !currentState.isResizeMode) {
            boundsSmoother.update(detectedRawBounds)
        } else {
            null
        }

        val trackedPatchUpright: NormalizedBox? = when {
            uprightRepin != null -> NormalizedBox(
                left = (uprightRepin.x - 0.08f).coerceIn(0f, 0.84f),
                top = (uprightRepin.y - 0.07f).coerceIn(0f, 0.86f),
                right = (uprightRepin.x + 0.08f).coerceIn(0.16f, 1f),
                bottom = (uprightRepin.y + 0.07f).coerceIn(0.14f, 1f)
            )
            uprightTap == null && patchTracker.isActive && uprightPixels.isNotEmpty() ->
                patchTracker.track(uprightPixels, uprightW, uprightH)
            else -> null
        }

        // Fast-path during locked moving-subject tracking: skip all ML Kit detectors & CountDownLatch!
        if (skipDetectorsWhenLocked &&
            uprightTap == null &&
            uprightRepin == null &&
            selectedHuntCandidate == null &&
            currentState.pendingHuntNonce == lastHuntNonce
        ) {
            val fastCoaching = coach.evaluate(
                coachMode = currentState.coachMode,
                scene = SceneFeatures(),
                horizonTiltDegrees = currentState.horizonTiltDegrees,
                clearPinNonce = currentState.clearPinNonce,
                pinnedPatchBox = trackedPatchUpright,
                isPatchTrackerActive = patchTracker.isActive,
                activeManualFrame = currentState.activeManualFrame
            )
            return AnalysisOutput(
                coaching = fastCoaching,
                vanishingX = currentState.vanishingPointX,
                vanishingY = currentState.vanishingPointY,
                detectedBounds = null,
                deviceRot = deviceRot,
                patchScore = patchTracker.lastScore,
                patchMargin = patchTracker.lastMargin
            )
        }

        // Build guide & HUD exclusion masks directly in viewer-upright coordinates
        val guideMask = if (currentState.showGuideLines) {
            getOrBuildUprightGuideMask(
                rule = currentState.activeRule,
                transform = currentState.transform,
                uprightW = uprightW,
                uprightH = uprightH,
                vanishingX = currentState.vanishingPointX,
                vanishingY = currentState.vanishingPointY
            )
        } else {
            null
        }
        val uprightMask = CompositionGeometry.applyHudExclusionMask(
            baseMask = guideMask,
            width = uprightW,
            height = uprightH,
            showHorizonLevel = currentState.showHorizonLevel,
            horizonTiltDegrees = currentState.horizonTiltDegrees,
            coaching = currentState.coaching,
            aiSuggestEnabled = currentState.aiSuggestEnabled,
            capturePxPerDp = capturePxPerDp
        )

        val needsPose = currentState.coachMode == CoachMode.POSE || currentState.activePoseId != null
        val activePoseDetector = if (needsPose) ensurePoseDetector() else null

        val fDetector = faceDetector
        val oDetector = objectDetector
        val labeler = imageLabeler
        val inputImage = InputImage.fromBitmap(cropBitmap, mlKitRot)

        var facesResult: List<Face> = emptyList()
        var objectsResult: List<DetectedObject> = emptyList()
        var labelsResult: List<ImageLabel> = emptyList()
        var poseDetection: Pose? = null
        val latch = CountDownLatch(4)

        if (fDetector != null) {
            fDetector.process(inputImage)
                .addOnSuccessListener { facesResult = it }
                .addOnCompleteListener { latch.countDown() }
        } else {
            latch.countDown()
        }

        if (oDetector != null) {
            oDetector.process(inputImage)
                .addOnSuccessListener { objectsResult = it }
                .addOnCompleteListener { latch.countDown() }
        } else {
            latch.countDown()
        }

        val runLabeler = (frameCounter % 4 == 0) || cachedLabels.isEmpty()
        frameCounter++

        if (labeler != null && runLabeler) {
            labeler.process(inputImage)
                .addOnSuccessListener {
                    labelsResult = it
                    cachedLabels = it
                }
                .addOnCompleteListener { latch.countDown() }
        } else {
            labelsResult = cachedLabels
            latch.countDown()
        }

        if (activePoseDetector != null) {
            activePoseDetector.process(inputImage)
                .addOnSuccessListener { poseDetection = it }
                .addOnCompleteListener { latch.countDown() }
        } else {
            latch.countDown()
        }

        val geometry = GeometryFeatureExtractor.extract(
            luma = uprightLuma,
            width = uprightW,
            height = uprightH,
            exclusionMask = uprightMask,
            argb = uprightPixels
        )

        latch.await(800L, TimeUnit.MILLISECONDS)

        val normFaces = facesResult.map { face ->
            val b = face.boundingBox
            NormalizedBox(
                left = (b.left.toFloat() / max(1, uprightW)).coerceIn(0f, 1f),
                top = (b.top.toFloat() / max(1, uprightH)).coerceIn(0f, 1f),
                right = (b.right.toFloat() / max(1, uprightW)).coerceIn(0f, 1f),
                bottom = (b.bottom.toFloat() / max(1, uprightH)).coerceIn(0f, 1f)
            )
        }
        val normObjects = objectsResult.mapNotNull { obj ->
            val b = obj.boundingBox
            val box = NormalizedBox(
                left = (b.left.toFloat() / max(1, uprightW)).coerceIn(0f, 1f),
                top = (b.top.toFloat() / max(1, uprightH)).coerceIn(0f, 1f),
                right = (b.right.toFloat() / max(1, uprightW)).coerceIn(0f, 1f),
                bottom = (b.bottom.toFloat() / max(1, uprightH)).coerceIn(0f, 1f)
            )
            val isEdgeSlab = (box.left <= 0.01f || box.right >= 0.99f) && box.area > 0.25f
            if (box.area in 0.015f..0.55f && !isEdgeSlab) box else null
        }
        val sceneLabels = labelsResult.map { SceneLabel(it.text, it.confidence) }

        // Adaptive System-1 neural pass on steady live frames (auto-throttled for older CPUs)
        val isHuntFrame = currentState.pendingHuntNonce != lastHuntNonce &&
            (currentState.isDeviceSteady || deferredHuntFrames >= 6)
        if (!isHuntFrame && uprightPixels.isNotEmpty() && LiteRtSystemOneModels.isInitialized()) {
            val nimaMs = LiteRtSystemOneModels.lastNimaMs
            val liveStride = when {
                nimaMs > 140L -> Int.MAX_VALUE // Very slow budget CPU: save neural runs for Hunt & Post-Shot
                nimaMs > 75L -> 9
                else -> 5
            }
            val shouldRefreshLive = currentState.isDeviceSteady &&
                (frameCounter - lastSystemOneFrame) >= liveStride
            if (shouldRefreshLive) {
                lastSystemOneFrame = frameCounter
                val (aes, _) = LiteRtSystemOneModels.runNima(
                    argb = uprightPixels,
                    width = uprightW,
                    height = uprightH,
                    includeTechnical = false
                )
                if (aes != null) cachedNimaAesthetic = aes
                if (normFaces.isEmpty() && normObjects.isEmpty() && LiteRtSystemOneModels.lastSaliencyMs <= 120L) {
                    val salRes = LiteRtSystemOneModels.runSalientObjectMask(uprightPixels, uprightW, uprightH)
                    if (salRes != null) {
                        cachedSalientMetrics = SalientSubjectExtractor.extract(salRes.mask, salRes.width, salRes.height)
                    }
                }
            }
        }

        // Enrich ML Kit objects with neural salient subject when ML Kit sees no face or generic object
        val enrichedObjects = if (normFaces.isEmpty() && normObjects.isEmpty()) {
            val nb = cachedSalientMetrics.primaryBox
            if (nb != null && cachedSalientMetrics.separationScore >= 0.42f && nb.area in 0.025f..0.52f) {
                listOf(nb)
            } else {
                normObjects
            }
        } else {
            normObjects
        }

        val sceneFeatures = SceneFeatures(
            faces = normFaces,
            objects = enrichedObjects,
            labels = sceneLabels,
            geometry = geometry
        )

        var isHuntDeferred = false
        var freshHuntCandidates: List<HuntRecommendation> = emptyList()
        val huntRec = when {
            selectedHuntCandidate != null -> {
                if (uprightPixels.isNotEmpty()) {
                    patchTracker.pinAt(
                        uprightPixels,
                        uprightW,
                        uprightH,
                        selectedHuntCandidate.subjectPoint.x,
                        selectedHuntCandidate.subjectPoint.y
                    )
                }
                selectedHuntCandidate
            }
            currentState.pendingHuntNonce != lastHuntNonce -> {
                if (!currentState.isDeviceSteady && deferredHuntFrames < 6) {
                    deferredHuntFrames++
                    isHuntDeferred = true
                    null
                } else {
                    deferredHuntFrames = 0
                    lastHuntNonce = currentState.pendingHuntNonce
                    val (fgMask, fgW, fgH) = runOnDemandSegmentation(inputImage)
                    val neuralSal = if (uprightPixels.isNotEmpty() && LiteRtSystemOneModels.isInitialized()) {
                        LiteRtSystemOneModels.runSalientObjectMask(uprightPixels, uprightW, uprightH)
                    } else {
                        null
                    }
                    val neuralMetrics = if (neuralSal != null) {
                        SalientSubjectExtractor.extract(neuralSal.mask, neuralSal.width, neuralSal.height).also {
                            cachedSalientMetrics = it
                        }
                    } else {
                        null
                    }
                    val saliency = if (neuralSal != null) {
                        SaliencyMap(neuralSal.width, neuralSal.height, neuralSal.mask)
                    } else {
                        SaliencyMapExtractor.extract(uprightLuma, uprightPixels, uprightW, uprightH)
                    }
                    val cropScorer: ((NormBox) -> Int?)? = if (uprightPixels.isNotEmpty() && LiteRtSystemOneModels.isInitialized()) {
                        { cropBox ->
                            val (aes, _) = LiteRtSystemOneModels.runNima(
                                argb = uprightPixels,
                                width = uprightW,
                                height = uprightH,
                                includeTechnical = false,
                                cropLeft = cropBox.left,
                                cropTop = cropBox.top,
                                cropRight = cropBox.right,
                                cropBottom = cropBox.bottom
                            )
                            aes?.let { SystemOnePhotoEngine.calibrateNimaAesthetic(it) }
                        }
                    } else {
                        null
                    }
                    val found = WholeFrameHunter.huntTopCandidates(
                        luma = uprightLuma,
                        argb = uprightPixels,
                        width = uprightW,
                        height = uprightH,
                        scene = sceneFeatures,
                        maxCandidates = 3,
                        saliencyMap = saliency,
                        foregroundMask = fgMask,
                        maskWidth = fgW,
                        maskHeight = fgH,
                        neuralSaliency = neuralMetrics,
                        cropAestheticScorer = cropScorer
                    )
                    freshHuntCandidates = found
                    found.firstOrNull()?.also { rec ->
                        if (uprightPixels.isNotEmpty()) {
                            patchTracker.pinAt(uprightPixels, uprightW, uprightH, rec.subjectPoint.x, rec.subjectPoint.y)
                        }
                    }
                }
            }
            else -> {
                deferredHuntFrames = 0
                null
            }
        }

        val poseSuggestions = if (needsPose) {
            PoseSceneSuggester.suggest(sceneFeatures)
        } else {
            emptyList()
        }

        val poseResult = if (needsPose) {
            val template = PoseCatalog.byId(currentState.activePoseId) ?: PoseCatalog.ALL.first()
            val (detectedJoints, confidences) = extractNormalizedPose(poseDetection, uprightW, uprightH)
            PoseAlignmentScorer.score(detectedJoints, template, confidences, currentState.poseTransform)
        } else {
            null
        }

        val baseCoaching = if (isHuntDeferred) {
            CoachingInstruction(
                status = CoachStatus.ADJUST,
                headline = "Hold still to scan…",
                modeTag = "Hunt",
                suggestedRule = currentState.activeRule
            )
        } else {
            coach.evaluate(
                coachMode = currentState.coachMode,
                scene = sceneFeatures,
                horizonTiltDegrees = currentState.horizonTiltDegrees,
                pendingPinPoint = uprightTap,
                clearPinNonce = currentState.clearPinNonce,
                pinnedPatchBox = trackedPatchUpright,
                isPatchTrackerActive = patchTracker.isActive,
                activeManualFrame = currentState.activeManualFrame,
                huntRecommendation = huntRec,
                poseResult = poseResult
            )
        }

        // Attach calibrated System-1 shot score & subtle lighting/clutter warning (shown on Lock per Option A)
        val activeSubjectBox = baseCoaching.trackedBox?.let {
            NormalizedBox(it.left, it.top, it.right, it.bottom)
        } ?: normFaces.firstOrNull() ?: cachedSalientMetrics.primaryBox ?: enrichedObjects.firstOrNull()
        val lightStats = SystemOnePhotoEngine.measureLightAndColor(
            luma = uprightLuma,
            argb = uprightPixels,
            width = uprightW,
            height = uprightH,
            subjectBox = activeSubjectBox
        )
        // If just locked and we haven't scored this composition yet, run a quick aesthetic pass
        if (baseCoaching.status == CoachStatus.LOCKED &&
            cachedNimaAesthetic == null &&
            uprightPixels.isNotEmpty() &&
            LiteRtSystemOneModels.isInitialized()
        ) {
            val (aes, _) = LiteRtSystemOneModels.runNima(
                argb = uprightPixels,
                width = uprightW,
                height = uprightH,
                includeTechnical = false
            )
            if (aes != null) cachedNimaAesthetic = aes
        }
        val liveScore = SystemOnePhotoEngine.scoreFromSignals(
            aesthetic = cachedNimaAesthetic,
            technical = null,
            salient = cachedSalientMetrics,
            geometry = geometry,
            light = lightStats,
            horizonTiltDegrees = currentState.horizonTiltDegrees,
            faces = normFaces,
            objects = enrichedObjects
        )
        val sysHint = SystemOnePhotoEngine.liveSystemOneHint(cachedSalientMetrics, lightStats)
        val coaching = baseCoaching.copy(
            shotScore = huntRec?.predictedScore ?: liveScore.overallScore,
            systemOneHint = sysHint
        )

        return AnalysisOutput(
            coaching = coaching,
            vanishingX = geometry.estimatedVanishingX,
            vanishingY = geometry.estimatedVanishingY,
            detectedBounds = smoothedBounds,
            faceCount = normFaces.size,
            objectCount = normObjects.size,
            meanLuma = geometry.meanLuma,
            saliencyConcentration = geometry.saliencyConcentration,
            deviceRot = deviceRot,
            patchScore = patchTracker.lastScore,
            patchMargin = patchTracker.lastMargin,
            poseResult = poseResult,
            poseSuggestions = poseSuggestions,
            huntCandidates = freshHuntCandidates
        )
    }

    private fun rotatePixelsToUpright(src: IntArray, w: Int, h: Int, rot: Int): IntArray {
        if (rot == 0) return src
        val total = w * h
        if (rotPixelsBuf.size != total) {
            rotPixelsBuf = IntArray(total)
        }
        val out = rotPixelsBuf
        when (rot) {
            90 -> {
                for (v in 0 until w) {
                    val sx = w - 1 - v
                    val dstRow = v * h
                    for (u in 0 until h) {
                        out[dstRow + u] = src[u * w + sx]
                    }
                }
            }
            270 -> {
                for (v in 0 until w) {
                    val dstRow = v * h
                    for (u in 0 until h) {
                        out[dstRow + u] = src[(h - 1 - u) * w + v]
                    }
                }
            }
            180 -> {
                for (i in 0 until total) {
                    out[i] = src[total - 1 - i]
                }
            }
        }
        return out
    }

    private fun rotateLumaToUpright(src: ByteArray, w: Int, h: Int, rot: Int): Triple<ByteArray, Int, Int> {
        if (rot == 0) return Triple(src, w, h)
        val total = w * h
        if (rotLumaBuf.size != total) {
            rotLumaBuf = ByteArray(total)
        }
        val out = rotLumaBuf
        return when (rot) {
            90 -> {
                for (v in 0 until w) {
                    val sx = w - 1 - v
                    val dstRow = v * h
                    for (u in 0 until h) {
                        out[dstRow + u] = src[u * w + sx]
                    }
                }
                Triple(out, h, w)
            }
            270 -> {
                for (v in 0 until w) {
                    val dstRow = v * h
                    for (u in 0 until h) {
                        out[dstRow + u] = src[(h - 1 - u) * w + v]
                    }
                }
                Triple(out, h, w)
            }
            180 -> {
                for (i in 0 until total) {
                    out[i] = src[total - 1 - i]
                }
                Triple(out, w, h)
            }
            else -> Triple(src, w, h)
        }
    }

    private fun getOrBuildUprightGuideMask(
        rule: CompositionRule,
        transform: GuideTransform,
        uprightW: Int,
        uprightH: Int,
        vanishingX: Float,
        vanishingY: Float
    ): BooleanArray {
        val existing = cachedMask
        if (existing != null &&
            lastMaskRule == rule &&
            lastMaskTransform == transform &&
            lastMaskW == uprightW &&
            lastMaskH == uprightH &&
            rule != CompositionRule.LEADING_LINES
        ) {
            return existing
        }
        val primitives = CompositionGeometry.generate(
            rule = rule,
            transform = transform,
            aspectRatio = uprightW.toFloat() / max(1, uprightH).toFloat(),
            vanishingX = vanishingX,
            vanishingY = vanishingY
        )
        return CompositionGeometry.buildOverlayExclusionMask(primitives, uprightW, uprightH, marginPx = 2).also {
            cachedMask = it
            lastMaskRule = rule
            lastMaskTransform = transform
            lastMaskW = uprightW
            lastMaskH = uprightH
        }
    }

    @Synchronized
    private fun ensureSelfieSegmenter(): Segmenter {
        return selfieSegmenter ?: Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .enableRawSizeMask()
                .build()
        ).also { selfieSegmenter = it }
    }

    private fun runOnDemandSegmentation(inputImage: InputImage): Triple<FloatArray?, Int, Int> {
        return runCatching {
            val seg = ensureSelfieSegmenter()
            var maskFloats: FloatArray? = null
            var mw = 0
            var mh = 0
            val segLatch = CountDownLatch(1)
            seg.process(inputImage)
                .addOnSuccessListener { mask ->
                    mw = mask.width
                    mh = mask.height
                    val buf = mask.buffer
                    buf.rewind()
                    val arr = FloatArray(mw * mh)
                    for (i in arr.indices) {
                        arr[i] = buf.float
                    }
                    maskFloats = arr
                }
                .addOnCompleteListener { segLatch.countDown() }
            segLatch.await(320L, TimeUnit.MILLISECONDS)
            Triple(maskFloats, mw, mh)
        }.getOrDefault(Triple(null, 0, 0))
    }

    @Synchronized
    private fun ensurePoseDetector(): PoseDetector {
        return poseDetector ?: PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        ).also { poseDetector = it }
    }

    private fun extractNormalizedPose(
        pose: Pose?,
        uprightW: Int,
        uprightH: Int
    ): Pair<Map<PoseJoint, NormPoint>, Map<PoseJoint, Float>> {
        if (pose == null) return emptyMap<PoseJoint, NormPoint>() to emptyMap()
        val mapping = listOf(
            PoseLandmark.NOSE to PoseJoint.NOSE,
            PoseLandmark.LEFT_SHOULDER to PoseJoint.LEFT_SHOULDER,
            PoseLandmark.RIGHT_SHOULDER to PoseJoint.RIGHT_SHOULDER,
            PoseLandmark.LEFT_ELBOW to PoseJoint.LEFT_ELBOW,
            PoseLandmark.RIGHT_ELBOW to PoseJoint.RIGHT_ELBOW,
            PoseLandmark.LEFT_WRIST to PoseJoint.LEFT_WRIST,
            PoseLandmark.RIGHT_WRIST to PoseJoint.RIGHT_WRIST,
            PoseLandmark.LEFT_HIP to PoseJoint.LEFT_HIP,
            PoseLandmark.RIGHT_HIP to PoseJoint.RIGHT_HIP,
            PoseLandmark.LEFT_KNEE to PoseJoint.LEFT_KNEE,
            PoseLandmark.RIGHT_KNEE to PoseJoint.RIGHT_KNEE,
            PoseLandmark.LEFT_ANKLE to PoseJoint.LEFT_ANKLE,
            PoseLandmark.RIGHT_ANKLE to PoseJoint.RIGHT_ANKLE
        )
        val pts = mutableMapOf<PoseJoint, NormPoint>()
        val confs = mutableMapOf<PoseJoint, Float>()
        val w = max(1, uprightW).toFloat()
        val h = max(1, uprightH).toFloat()
        for ((mlType, joint) in mapping) {
            val lm = pose.getPoseLandmark(mlType) ?: continue
            pts[joint] = NormPoint(
                x = (lm.position.x / w).coerceIn(0f, 1f),
                y = (lm.position.y / h).coerceIn(0f, 1f)
            )
            confs[joint] = lm.inFrameLikelihood
        }
        return pts to confs
    }
}
