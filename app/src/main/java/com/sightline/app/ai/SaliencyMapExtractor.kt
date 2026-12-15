package com.sightline.app.ai

import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class SaliencyMap(
    val width: Int,
    val height: Int,
    val values: FloatArray // [0..1] normalized perceptual saliency per cell
) {
    fun sampleRegionMean(nx: Float, ny: Float, rxNorm: Float = 0.06f, ryNorm: Float = 0.06f): Float {
        if (width <= 0 || height <= 0 || values.size < width * height) return 0f
        val x0 = ((nx - rxNorm) * (width - 1)).toInt().coerceIn(0, width - 1)
        val x1 = ((nx + rxNorm) * (width - 1)).toInt().coerceIn(x0, width - 1)
        val y0 = ((ny - ryNorm) * (height - 1)).toInt().coerceIn(0, height - 1)
        val y1 = ((ny + ryNorm) * (height - 1)).toInt().coerceIn(y0, height - 1)
        var sum = 0f
        var count = 0
        for (y in y0..y1) {
            val row = y * width
            for (x in x0..x1) {
                sum += values[row + x]
                count++
            }
        }
        return if (count > 0) (sum / count).coerceIn(0f, 1f) else 0f
    }
}

/**
 * Pure-Kotlin perceptual Oklab frequency-tuned + multi-scale center-surround saliency extractor.
 * Runs in < 2ms on a compact 40x50 downsampled grid and scores ANY visual subject symmetrically
 * (sunsets, glowing skies, architectural focal points, products, portraits) with zero vertical bias.
 */
object SaliencyMapExtractor {

    private const val MAP_W = 40
    private const val MAP_H = 50

    fun extract(
        luma: ByteArray,
        argb: IntArray,
        width: Int,
        height: Int
    ): SaliencyMap {
        if (width < 16 || height < 16 || luma.size < width * height) {
            return SaliencyMap(0, 0, FloatArray(0))
        }
        val gw = min(MAP_W, width)
        val gh = min(MAP_H, height)
        val n = gw * gh
        val hasColor = argb.size >= width * height

        val okL = FloatArray(n)
        val okA = FloatArray(n)
        val okB = FloatArray(n)

        var meanL = 0f
        var meanA = 0f
        var meanB = 0f

        for (gy in 0 until gh) {
            val sy = ((gy + 0.5f) * height / gh).toInt().coerceIn(0, height - 1)
            val srcRow = sy * width
            val dstRow = gy * gw
            for (gx in 0 until gw) {
                val sx = ((gx + 0.5f) * width / gw).toInt().coerceIn(0, width - 1)
                val idx = dstRow + gx
                if (hasColor) {
                    val p = argb[srcRow + sx]
                    val r = srgbToLinear(((p shr 16) and 0xFF) / 255f)
                    val g = srgbToLinear(((p shr 8) and 0xFF) / 255f)
                    val b = srgbToLinear((p and 0xFF) / 255f)
                    val l = cbrt((0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b).toDouble()).toFloat()
                    val m = cbrt((0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b).toDouble()).toFloat()
                    val s = cbrt((0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b).toDouble()).toFloat()
                    val lv = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
                    val av = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
                    val bv = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
                    okL[idx] = lv
                    okA[idx] = av
                    okB[idx] = bv
                    meanL += lv
                    meanA += av
                    meanB += bv
                } else {
                    val lv = (luma[srcRow + sx].toInt() and 0xFF) / 255f
                    okL[idx] = lv
                    meanL += lv
                }
            }
        }
        meanL /= n
        meanA /= n
        meanB /= n

        // Box-blur fine (radius 1) and broad surround (radius 5) for multi-scale contrast
        val fineL = boxBlur(okL, gw, gh, 1)
        val fineA = if (hasColor) boxBlur(okA, gw, gh, 1) else okA
        val fineB = if (hasColor) boxBlur(okB, gw, gh, 1) else okB

        val broadL = boxBlur(okL, gw, gh, 5)
        val broadA = if (hasColor) boxBlur(okA, gw, gh, 5) else okA
        val broadB = if (hasColor) boxBlur(okB, gw, gh, 5) else okB

        val raw = FloatArray(n)
        var maxVal = 0f
        for (i in 0 until n) {
            // 1. Global Achanta frequency-tuned perceptual rarity in Oklab
            val dLg = fineL[i] - meanL
            val dAg = (fineA[i] - meanA) * 2.2f
            val dBg = (fineB[i] - meanB) * 2.2f
            val globalDist = sqrt((dLg * dLg + dAg * dAg + dBg * dBg).toDouble()).toFloat()

            // 2. Local center-surround pop (fine vs broad surround)
            val dLs = fineL[i] - broadL[i]
            val dAs = (fineA[i] - broadA[i]) * 2.2f
            val dBs = (fineB[i] - broadB[i]) * 2.2f
            val localDist = sqrt((dLs * dLs + dAs * dAs + dBs * dBs).toDouble()).toFloat()

            val combined = 0.55f * globalDist + 0.45f * localDist
            raw[i] = combined
            if (combined > maxVal) maxVal = combined
        }

        // Normalize gently against realistic floor so flat uniform frames stay low instead of amplifying noise
        val scale = max(maxVal, 0.22f)
        for (i in 0 until n) {
            raw[i] = (raw[i] / scale).coerceIn(0f, 1f)
        }
        return SaliencyMap(gw, gh, raw)
    }

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else c * c // fast gamma~2.0 approximation for saliency speed

    private fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                var sum = 0f
                for (k in x0..x1) sum += src[row + k]
                tmp[row + x] = sum / (x1 - x0 + 1)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            for (y in 0 until h) {
                val y0 = max(0, y - radius)
                val y1 = min(h - 1, y + radius)
                var sum = 0f
                for (k in y0..y1) sum += tmp[k * w + x]
                out[y * w + x] = sum / (y1 - y0 + 1)
            }
        }
        return out
    }
}
