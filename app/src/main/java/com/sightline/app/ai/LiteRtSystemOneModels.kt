package com.sightline.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class NimaDistribution(
    val mean: Float,
    val std: Float,
    val highProb: Float,
    val probs: FloatArray = FloatArray(10)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NimaDistribution) return false
        return mean == other.mean && std == other.std && highProb == other.highProb && probs.contentEquals(other.probs)
    }

    override fun hashCode(): Int {
        var result = mean.hashCode()
        result = 31 * result + std.hashCode()
        result = 31 * result + highProb.hashCode()
        result = 31 * result + probs.contentHashCode()
        return result
    }
}

data class NeuralSaliencyResult(
    val mask: FloatArray,
    val width: Int,
    val height: Int,
    val inferenceMs: Long
)

data class NeuralFullSignals(
    val aesthetic: NimaDistribution? = null,
    val technical: NimaDistribution? = null,
    val saliency: NeuralSaliencyResult? = null,
    val totalInferenceMs: Long = 0L
)

/**
 * Shared, lazy-loaded 100% offline Google LiteRT model pool for Sightline's System-1 engine:
 * - nima_aesthetic_fp16.tflite (6.15 MB, AVA 1-10 aesthetic distribution)
 * - nima_technical_fp16.tflite (6.15 MB, TID2013 1-10 technical quality distribution)
 * - u2netp.tflite              (4.36 MB, general salient object segmentation mask)
 *
 * Uses zero-copy MappedByteBuffer loading (uncompressed .tflite APK assets) and pre-allocated
 * direct ByteBuffers so inference creates near-zero GC churn on budget 3-4 GB Android phones.
 */
object LiteRtSystemOneModels {

    private const val TAG = "SightlineSystem1"
    private const val ASSET_NIMA_AESTHETIC = "models/nima_aesthetic_fp16.tflite"
    private const val ASSET_NIMA_TECHNICAL = "models/nima_technical_fp16.tflite"
    private const val ASSET_U2NETP = "models/u2netp.tflite"

    private const val NIMA_SIZE = 224
    private const val U2_SIZE = 320
    private const val U2_OUT_SIZE = 64

    private val IMAGENET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val IMAGENET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    @Volatile
    private var appContext: Context? = null

    private val nimaLock = Any()
    private val u2Lock = Any()

    private var aestheticInterpreter: Interpreter? = null
    private var technicalInterpreter: Interpreter? = null
    private var u2Interpreter: Interpreter? = null
    private var u2PrimaryOutputIdx: Int = 0
    private var u2OutputCount: Int = 1

    private var aestheticFailed = false
    private var technicalFailed = false
    private var u2Failed = false

    private var nimaInputBuf: ByteBuffer? = null
    private var u2InputBuf: ByteBuffer? = null
    private var u2OutputBuffers: Array<ByteBuffer>? = null
    private var u2OutputMap: HashMap<Int, Any>? = null

    @Volatile
    var lastNimaMs: Long = 0L
        private set

    @Volatile
    var lastSaliencyMs: Long = 0L
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun isInitialized(): Boolean = appContext != null

    /**
     * Pre-loads NIMA Aesthetic on a background thread so the first live frame or Hunt never stalls.
     */
    fun warmUpAesthetic() {
        val ctx = appContext ?: return
        synchronized(nimaLock) {
            ensureAesthetic(ctx)
        }
    }

    /**
     * Runs NIMA Aesthetic (and optionally NIMA Technical) on an upright ARGB pixel buffer,
     * reusing a single 224x224 normalized input buffer across both models.
     */
    fun runNima(
        argb: IntArray,
        width: Int,
        height: Int,
        includeTechnical: Boolean = true,
        cropLeft: Float = 0f,
        cropTop: Float = 0f,
        cropRight: Float = 1f,
        cropBottom: Float = 1f
    ): Pair<NimaDistribution?, NimaDistribution?> {
        val ctx = appContext ?: return null to null
        if (width < 8 || height < 8 || argb.size < width * height) return null to null

        synchronized(nimaLock) {
            val aes = ensureAesthetic(ctx)
            val tech = if (includeTechnical) ensureTechnical(ctx) else null
            if (aes == null && tech == null) return null to null

            val t0 = SystemClock.elapsedRealtime()
            val input = ensureNimaInputBuffer()
            fillNimaBufferFromArgb(input, argb, width, height, cropLeft, cropTop, cropRight, cropBottom)

            val aesDist = if (aes != null) {
                runCatching {
                    input.rewind()
                    val out = Array(1) { FloatArray(10) }
                    aes.run(input, out)
                    parseDistribution(out[0])
                }.onFailure { Log.w(TAG, "NIMA aesthetic inference failed", it) }.getOrNull()
            } else {
                null
            }

            val techDist = if (tech != null) {
                runCatching {
                    input.rewind()
                    val out = Array(1) { FloatArray(10) }
                    tech.run(input, out)
                    parseDistribution(out[0])
                }.onFailure { Log.w(TAG, "NIMA technical inference failed", it) }.getOrNull()
            } else {
                null
            }

            lastNimaMs = SystemClock.elapsedRealtime() - t0
            return aesDist to techDist
        }
    }

    fun runNimaOnBitmap(
        bitmap: Bitmap,
        includeTechnical: Boolean = true
    ): Pair<NimaDistribution?, NimaDistribution?> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return null to null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return runNima(pixels, w, h, includeTechnical = includeTechnical)
    }

    /**
     * Runs U2-Netp salient object detection on an upright ARGB buffer and returns a 64x64
     * min-max normalized [0..1] saliency map from the fused primary head (d0 / PartitionedCall:0).
     */
    fun runSalientObjectMask(
        argb: IntArray,
        width: Int,
        height: Int
    ): NeuralSaliencyResult? {
        val ctx = appContext ?: return null
        if (width < 8 || height < 8 || argb.size < width * height) return null

        synchronized(u2Lock) {
            val interp = ensureU2Netp(ctx) ?: return null
            val t0 = SystemClock.elapsedRealtime()
            val input = ensureU2InputBuffer()
            fillU2BufferFromArgb(input, argb, width, height)

            val outputs = ensureU2Outputs(u2OutputCount)
            val outMap = u2OutputMap!!
            for (buf in outputs) buf.rewind()

            val ok = runCatching {
                input.rewind()
                interp.runForMultipleInputsOutputs(arrayOf(input), outMap)
                true
            }.onFailure { Log.w(TAG, "U2-Netp inference failed", it) }.getOrDefault(false)
            if (!ok) return null

            val primaryBuf = outputs[u2PrimaryOutputIdx.coerceIn(0, outputs.lastIndex)]
            primaryBuf.rewind()
            val floatView = primaryBuf.asFloatBuffer()
            val downsampled = downsampleAndNormalizeU2(floatView, U2_SIZE, U2_OUT_SIZE)
            val elapsed = SystemClock.elapsedRealtime() - t0
            lastSaliencyMs = elapsed
            return NeuralSaliencyResult(
                mask = downsampled,
                width = U2_OUT_SIZE,
                height = U2_OUT_SIZE,
                inferenceMs = elapsed
            )
        }
    }

    fun runFull(
        argb: IntArray,
        width: Int,
        height: Int,
        includeTechnical: Boolean = true,
        includeSaliency: Boolean = true
    ): NeuralFullSignals {
        val t0 = SystemClock.elapsedRealtime()
        val (aes, tech) = runNima(argb, width, height, includeTechnical = includeTechnical)
        val sal = if (includeSaliency) runSalientObjectMask(argb, width, height) else null
        return NeuralFullSignals(
            aesthetic = aes,
            technical = tech,
            saliency = sal,
            totalInferenceMs = SystemClock.elapsedRealtime() - t0
        )
    }

    fun release() {
        synchronized(nimaLock) {
            runCatching { aestheticInterpreter?.close() }
            runCatching { technicalInterpreter?.close() }
            aestheticInterpreter = null
            technicalInterpreter = null
            nimaInputBuf = null
        }
        synchronized(u2Lock) {
            runCatching { u2Interpreter?.close() }
            u2Interpreter = null
            u2InputBuf = null
            u2OutputBuffers = null
            u2OutputMap = null
        }
    }

    private fun ensureAesthetic(ctx: Context): Interpreter? {
        if (aestheticFailed) return null
        aestheticInterpreter?.let { return it }
        return createInterpreter(ctx, ASSET_NIMA_AESTHETIC)?.also {
            aestheticInterpreter = it
        } ?: run {
            aestheticFailed = true
            null
        }
    }

    private fun ensureTechnical(ctx: Context): Interpreter? {
        if (technicalFailed) return null
        technicalInterpreter?.let { return it }
        return createInterpreter(ctx, ASSET_NIMA_TECHNICAL)?.also {
            technicalInterpreter = it
        } ?: run {
            technicalFailed = true
            null
        }
    }

    private fun ensureU2Netp(ctx: Context): Interpreter? {
        if (u2Failed) return null
        u2Interpreter?.let { return it }
        val interp = createInterpreter(ctx, ASSET_U2NETP) ?: run {
            u2Failed = true
            return null
        }
        u2OutputCount = interp.outputTensorCount.coerceAtLeast(1)
        var primary = 0
        for (i in 0 until u2OutputCount) {
            val name = runCatching { interp.getOutputTensor(i).name() }.getOrDefault("")
            if (name.endsWith(":0") || name.equals("d0", ignoreCase = true)) {
                primary = i
                break
            }
        }
        u2PrimaryOutputIdx = primary
        u2Interpreter = interp
        Log.d(TAG, "Loaded U2-Netp outputs=$u2OutputCount primaryIdx=$u2PrimaryOutputIdx")
        return interp
    }

    private fun createInterpreter(ctx: Context, assetPath: String): Interpreter? {
        return runCatching {
            val mapped = loadModelBuffer(ctx, assetPath)
            val opts = Interpreter.Options().apply {
                setNumThreads(4)
                setUseXNNPACK(true)
            }
            Interpreter(mapped, opts)
        }.onFailure { err ->
            Log.e(TAG, "Failed to load LiteRT asset $assetPath", err)
        }.getOrNull()
    }

    private fun loadModelBuffer(ctx: Context, assetPath: String): ByteBuffer {
        return try {
            ctx.assets.openFd(assetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                }
            }
        } catch (_: Throwable) {
            val bytes = ctx.assets.open(assetPath).use { it.readBytes() }
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                rewind()
            }
        }
    }

    private fun ensureNimaInputBuffer(): ByteBuffer {
        return nimaInputBuf ?: ByteBuffer.allocateDirect(NIMA_SIZE * NIMA_SIZE * 3 * 4)
            .order(ByteOrder.nativeOrder())
            .also { nimaInputBuf = it }
    }

    private fun ensureU2InputBuffer(): ByteBuffer {
        return u2InputBuf ?: ByteBuffer.allocateDirect(U2_SIZE * U2_SIZE * 3 * 4)
            .order(ByteOrder.nativeOrder())
            .also { u2InputBuf = it }
    }

    private fun ensureU2Outputs(count: Int): Array<ByteBuffer> {
        val existing = u2OutputBuffers
        if (existing != null && existing.size == count && u2OutputMap != null) {
            return existing
        }
        val bytesPerMap = U2_SIZE * U2_SIZE * 4
        val arr = Array(count) {
            ByteBuffer.allocateDirect(bytesPerMap).order(ByteOrder.nativeOrder())
        }
        val map = HashMap<Int, Any>(count)
        for (i in 0 until count) map[i] = arr[i]
        u2OutputBuffers = arr
        u2OutputMap = map
        return arr
    }

    private fun fillNimaBufferFromArgb(
        buf: ByteBuffer,
        argb: IntArray,
        w: Int,
        h: Int,
        cLeft: Float,
        cTop: Float,
        cRight: Float,
        cBottom: Float
    ) {
        buf.rewind()
        val x0 = (cLeft.coerceIn(0f, 0.95f) * w)
        val y0 = (cTop.coerceIn(0f, 0.95f) * h)
        val spanW = ((cRight.coerceIn(cLeft + 0.05f, 1f) - cLeft.coerceIn(0f, 0.95f)) * w).coerceAtLeast(1f)
        val spanH = ((cBottom.coerceIn(cTop + 0.05f, 1f) - cTop.coerceIn(0f, 0.95f)) * h).coerceAtLeast(1f)
        val inv = 1f / 127.5f
        val maxX = w - 1
        val maxY = h - 1

        for (dy in 0 until NIMA_SIZE) {
            val sy = (y0 + (dy + 0.5f) * spanH / NIMA_SIZE).toInt().coerceIn(0, maxY)
            val row = sy * w
            for (dx in 0 until NIMA_SIZE) {
                val sx = (x0 + (dx + 0.5f) * spanW / NIMA_SIZE).toInt().coerceIn(0, maxX)
                val p = argb[row + sx]
                val r = ((p ushr 16) and 0xFF) * inv - 1f
                val g = ((p ushr 8) and 0xFF) * inv - 1f
                val b = (p and 0xFF) * inv - 1f
                buf.putFloat(r)
                buf.putFloat(g)
                buf.putFloat(b)
            }
        }
        buf.rewind()
    }

    private fun fillU2BufferFromArgb(buf: ByteBuffer, argb: IntArray, w: Int, h: Int) {
        buf.rewind()
        val inv255 = 1f / 255f
        val invStdR = 1f / IMAGENET_STD[0]
        val invStdG = 1f / IMAGENET_STD[1]
        val invStdB = 1f / IMAGENET_STD[2]
        val meanR = IMAGENET_MEAN[0]
        val meanG = IMAGENET_MEAN[1]
        val meanB = IMAGENET_MEAN[2]
        val maxX = w - 1
        val maxY = h - 1

        for (dy in 0 until U2_SIZE) {
            val sy = ((dy + 0.5f) * h / U2_SIZE).toInt().coerceIn(0, maxY)
            val row = sy * w
            for (dx in 0 until U2_SIZE) {
                val sx = ((dx + 0.5f) * w / U2_SIZE).toInt().coerceIn(0, maxX)
                val p = argb[row + sx]
                val r = (((p ushr 16) and 0xFF) * inv255 - meanR) * invStdR
                val g = (((p ushr 8) and 0xFF) * inv255 - meanG) * invStdG
                val b = ((p and 0xFF) * inv255 - meanB) * invStdB
                buf.putFloat(r)
                buf.putFloat(g)
                buf.putFloat(b)
            }
        }
        buf.rewind()
    }

    internal fun parseDistribution(raw: FloatArray): NimaDistribution {
        val probs = FloatArray(10)
        var sum = 0f
        var hasNeg = false
        for (i in 0 until min(10, raw.size)) {
            if (raw[i] < 0f) hasNeg = true
            sum += raw[i]
        }
        if (hasNeg || sum < 0.5f || sum > 1.5f) {
            // Softmax fallback if a model outputs logits rather than probabilities.
            var mx = Float.NEGATIVE_INFINITY
            for (i in 0 until min(10, raw.size)) mx = max(mx, raw[i])
            var expSum = 0.0
            for (i in 0 until min(10, raw.size)) {
                val e = exp((raw[i] - mx).toDouble())
                probs[i] = e.toFloat()
                expSum += e
            }
            if (expSum > 1e-8) {
                for (i in 0 until 10) probs[i] = (probs[i] / expSum).toFloat()
            }
        } else {
            val inv = if (sum > 1e-6f) 1f / sum else 0.1f
            for (i in 0 until min(10, raw.size)) probs[i] = (raw[i] * inv).coerceIn(0f, 1f)
        }

        var mean = 0f
        for (i in 0 until 10) mean += (i + 1) * probs[i]
        var variance = 0f
        for (i in 0 until 10) {
            val d = (i + 1) - mean
            variance += d * d * probs[i]
        }
        val highProb = (probs[6] + probs[7] + probs[8] + probs[9]).coerceIn(0f, 1f)
        return NimaDistribution(
            mean = mean.coerceIn(1f, 10f),
            std = sqrt(max(0f, variance)),
            highProb = highProb,
            probs = probs
        )
    }

    private fun downsampleAndNormalizeU2(
        src: java.nio.FloatBuffer,
        srcSize: Int,
        dstSize: Int
    ): FloatArray {
        val out = FloatArray(dstSize * dstSize)
        val stride = srcSize / dstSize // 320 / 64 = 5
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        var needsSigmoid = false

        for (dy in 0 until dstSize) {
            val y0 = dy * stride
            for (dx in 0 until dstSize) {
                val x0 = dx * stride
                var acc = 0f
                // 3-point sub-sample inside each 5x5 cell for fast anti-aliased pooling
                val c = src.get((y0 + stride / 2) * srcSize + (x0 + stride / 2))
                val tl = src.get(y0 * srcSize + x0)
                val br = src.get((y0 + stride - 1) * srcSize + (x0 + stride - 1))
                acc = (c * 2f + tl + br) * 0.25f
                if (acc < -0.05f || acc > 1.05f) needsSigmoid = true
                out[dy * dstSize + dx] = acc
            }
        }

        if (needsSigmoid) {
            for (i in out.indices) {
                val v = out[i].coerceIn(-12f, 12f)
                out[i] = (1.0 / (1.0 + exp(-v.toDouble()))).toFloat()
            }
        }

        for (v in out) {
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        val range = maxV - minV
        if (range > 1e-5f) {
            val inv = 1f / range
            for (i in out.indices) {
                out[i] = ((out[i] - minV) * inv).coerceIn(0f, 1f)
            }
        } else {
            out.fill(0f)
        }
        return out
    }
}
