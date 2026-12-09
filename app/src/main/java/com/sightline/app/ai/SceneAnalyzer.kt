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
import com.sightline.app.domain.AlignmentFeedback
import com.sightline.app.domain.CompositionGeometry
import com.sightline.app.domain.CompositionRule
import com.sightline.app.domain.GuideTransform
import com.sightline.app.domain.OverlayState
import com.sightline.app.domain.RuleSuggestion
import com.sightline.app.domain.ViewfinderBounds
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

data class AnalysisOutput(
    val suggestion: RuleSuggestion,
    val alignment: AlignmentFeedback,
    val vanishingX: Float,
    val vanishingY: Float,
    val detectedBounds: ViewfinderBounds?
)

/**
 * Lazily initializes bundled offline ML Kit clients (FaceDetection + ImageLabeling) only while
 * AI Suggest is active, and runs them alongside pure-Kotlin geometry and viewfinder detection.
 */
class SceneAnalyzer {

    private var faceDetector: FaceDetector? = null
    private var imageLabeler: ImageLabeler? = null
    private val suggester = CompositionRuleSuggester()
    private val boundsSmoother = ViewfinderBoundsSmoother()

    private var lastMaskRule: CompositionRule? = null
    private var lastMaskTransform: GuideTransform? = null
    private var lastMaskW: Int = 0
    private var lastMaskH: Int = 0
    private var cachedMask: BooleanArray? = null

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
        if (imageLabeler == null) {
            val labelOpts = ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.58f)
                .build()
            imageLabeler = ImageLabeling.getClient(labelOpts)
        }
        suggester.reset()
        boundsSmoother.reset()
    }

    @Synchronized
    fun close() {
        faceDetector?.close()
        faceDetector = null
        imageLabeler?.close()
        imageLabeler = null
        cachedMask = null
        suggester.reset()
        boundsSmoother.reset()
    }

    fun analyze(
        fullLuma: ByteArray,
        fullW: Int,
        fullH: Int,
        cropBitmap: Bitmap,
        cropLuma: ByteArray,
        currentState: OverlayState
    ): AnalysisOutput {
        val cropW = cropBitmap.width
        val cropH = cropBitmap.height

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

        val mask = getOrBuildExclusionMask(
            rule = currentState.activeRule,
            transform = currentState.transform,
            w = cropW,
            h = cropH,
            vanishingX = currentState.vanishingPointX,
            vanishingY = currentState.vanishingPointY
        )

        // Dispatch ML Kit tasks asynchronously, then compute pure-Kotlin geometry on current thread
        val detector = faceDetector
        val labeler = imageLabeler
        val inputImage = InputImage.fromBitmap(cropBitmap, 0)

        var facesResult: List<Face> = emptyList()
        var labelsResult: List<ImageLabel> = emptyList()
        val latch = CountDownLatch(2)

        if (detector != null) {
            detector.process(inputImage)
                .addOnSuccessListener { facesResult = it }
                .addOnCompleteListener { latch.countDown() }
        } else {
            latch.countDown()
        }

        if (labeler != null) {
            labeler.process(inputImage)
                .addOnSuccessListener { labelsResult = it }
                .addOnCompleteListener { latch.countDown() }
        } else {
            latch.countDown()
        }

        val geometry = GeometryFeatureExtractor.extract(
            luma = cropLuma,
            width = cropW,
            height = cropH,
            exclusionMask = mask
        )

        latch.await(650L, TimeUnit.MILLISECONDS)

        val normFaces = facesResult.map { face ->
            val b = face.boundingBox
            NormalizedBox(
                left = (b.left.toFloat() / max(1, cropW)).coerceIn(0f, 1f),
                top = (b.top.toFloat() / max(1, cropH)).coerceIn(0f, 1f),
                right = (b.right.toFloat() / max(1, cropW)).coerceIn(0f, 1f),
                bottom = (b.bottom.toFloat() / max(1, cropH)).coerceIn(0f, 1f)
            )
        }
        val sceneLabels = labelsResult.map { SceneLabel(it.text, it.confidence) }
        val sceneFeatures = SceneFeatures(
            faces = normFaces,
            labels = sceneLabels,
            geometry = geometry
        )

        val suggestion = suggester.evaluate(sceneFeatures)
        val aspectRatio = cropW.toFloat() / max(1, cropH).toFloat()
        val alignment = AlignmentEvaluator.evaluate(
            activeRule = currentState.activeRule,
            transform = currentState.transform,
            aspectRatio = aspectRatio,
            vanishingX = currentState.vanishingPointX,
            vanishingY = currentState.vanishingPointY,
            scene = sceneFeatures
        )

        return AnalysisOutput(
            suggestion = suggestion,
            alignment = alignment,
            vanishingX = geometry.estimatedVanishingX,
            vanishingY = geometry.estimatedVanishingY,
            detectedBounds = smoothedBounds
        )
    }

    private fun getOrBuildExclusionMask(
        rule: CompositionRule,
        transform: GuideTransform,
        w: Int,
        h: Int,
        vanishingX: Float,
        vanishingY: Float
    ): BooleanArray {
        val existing = cachedMask
        if (existing != null &&
            lastMaskRule == rule &&
            lastMaskTransform == transform &&
            lastMaskW == w &&
            lastMaskH == h &&
            rule != CompositionRule.LEADING_LINES
        ) {
            return existing
        }
        val primitives = CompositionGeometry.generate(
            rule = rule,
            transform = transform,
            aspectRatio = w.toFloat() / max(1, h).toFloat(),
            vanishingX = vanishingX,
            vanishingY = vanishingY
        )
        return CompositionGeometry.buildOverlayExclusionMask(primitives, w, h, marginPx = 2).also {
            cachedMask = it
            lastMaskRule = rule
            lastMaskTransform = transform
            lastMaskW = w
            lastMaskH = h
        }
    }
}
