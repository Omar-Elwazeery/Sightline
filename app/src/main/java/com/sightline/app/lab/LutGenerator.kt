package com.sightline.app.lab

import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class CubeLut(
    val size: Int,
    val rgbBytes: ByteArray // size * size * size * 3 (R fastest, then G, then B)
)

/**
 * Clean-room analytical 33x33x33 3D LUT generator for the 10 built-in film looks
 * plus a standard Adobe .cube parser for offline user-imported LUTs.
 */
object LutGenerator {

    const val DEFAULT_CUBE_SIZE = 33

    fun getOrGeneratePresetLut(preset: FilmLookPreset, cacheDir: File? = null): CubeLut {
        if (preset == FilmLookPreset.NONE) {
            return generateIdentity(DEFAULT_CUBE_SIZE)
        }
        val cacheFile = cacheDir?.let { File(File(it, "luts"), "${preset.id}_v2_$DEFAULT_CUBE_SIZE.bin") }
        if (cacheFile != null && cacheFile.exists()) {
            val expectedLen = DEFAULT_CUBE_SIZE * DEFAULT_CUBE_SIZE * DEFAULT_CUBE_SIZE * 3
            val bytes = runCatching { cacheFile.readBytes() }.getOrNull()
            if (bytes != null && bytes.size == expectedLen) {
                return CubeLut(DEFAULT_CUBE_SIZE, bytes)
            }
        }
        val lut = generatePreset(preset, DEFAULT_CUBE_SIZE)
        if (cacheFile != null) {
            runCatching {
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeBytes(lut.rgbBytes)
            }
        }
        return lut
    }

    fun generateIdentity(size: Int = DEFAULT_CUBE_SIZE): CubeLut {
        val bytes = ByteArray(size * size * size * 3)
        val denom = (size - 1).coerceAtLeast(1).toFloat()
        var idx = 0
        for (b in 0 until size) {
            val fb = (b / denom * 255f + 0.5f).toInt().coerceIn(0, 255)
            for (g in 0 until size) {
                val fg = (g / denom * 255f + 0.5f).toInt().coerceIn(0, 255)
                for (r in 0 until size) {
                    val fr = (r / denom * 255f + 0.5f).toInt().coerceIn(0, 255)
                    bytes[idx++] = fr.toByte()
                    bytes[idx++] = fg.toByte()
                    bytes[idx++] = fb.toByte()
                }
            }
        }
        return CubeLut(size, bytes)
    }

    fun generatePreset(preset: FilmLookPreset, size: Int = DEFAULT_CUBE_SIZE): CubeLut {
        if (preset == FilmLookPreset.NONE) return generateIdentity(size)
        val bytes = ByteArray(size * size * size * 3)
        val denom = (size - 1).coerceAtLeast(1).toFloat()
        var idx = 0
        for (bi in 0 until size) {
            val b0 = bi / denom
            for (gi in 0 until size) {
                val g0 = gi / denom
                for (ri in 0 until size) {
                    val r0 = ri / denom
                    val (ro, go, bo) = transformRgb(preset, r0, g0, b0)
                    bytes[idx++] = (ro.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                    bytes[idx++] = (go.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                    bytes[idx++] = (bo.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                }
            }
        }
        return CubeLut(size, bytes)
    }

    fun parseCube(input: InputStream): CubeLut {
        var size = -1
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        val triplets = ArrayList<Float>(33 * 33 * 33 * 3)

        BufferedReader(InputStreamReader(input)).use { reader ->
            reader.lineSequence().forEach { rawLine ->
                val line = rawLine.substringBefore('#').trim()
                if (line.isEmpty()) return@forEach
                val tokens = line.split(Regex("\\s+"))
                when (tokens[0].uppercase()) {
                    "TITLE", "LUT_1D_SIZE" -> Unit
                    "LUT_3D_SIZE" -> if (tokens.size >= 2) size = tokens[1].toIntOrNull() ?: -1
                    "DOMAIN_MIN" -> if (tokens.size >= 4) {
                        domainMin = floatArrayOf(
                            tokens[1].toFloatOrNull() ?: 0f,
                            tokens[2].toFloatOrNull() ?: 0f,
                            tokens[3].toFloatOrNull() ?: 0f
                        )
                    }
                    "DOMAIN_MAX" -> if (tokens.size >= 4) {
                        domainMax = floatArrayOf(
                            tokens[1].toFloatOrNull() ?: 1f,
                            tokens[2].toFloatOrNull() ?: 1f,
                            tokens[3].toFloatOrNull() ?: 1f
                        )
                    }
                    else -> {
                        if (tokens.size >= 3) {
                            val r = tokens[0].toFloatOrNull()
                            val g = tokens[1].toFloatOrNull()
                            val b = tokens[2].toFloatOrNull()
                            if (r != null && g != null && b != null) {
                                val nr = ((r - domainMin[0]) / max(1e-5f, domainMax[0] - domainMin[0])).coerceIn(0f, 1f)
                                val ng = ((g - domainMin[1]) / max(1e-5f, domainMax[1] - domainMin[1])).coerceIn(0f, 1f)
                                val nb = ((b - domainMin[2]) / max(1e-5f, domainMax[2] - domainMin[2])).coerceIn(0f, 1f)
                                triplets.add(nr)
                                triplets.add(ng)
                                triplets.add(nb)
                            }
                        }
                    }
                }
            }
        }

        require(size in 2..65) { "Unsupported LUT_3D_SIZE: $size" }
        val expected = size * size * size * 3
        require(triplets.size >= expected) { "Incomplete .cube LUT data: got ${triplets.size / 3}, expected ${size * size * size}" }
        val bytes = ByteArray(expected) { i ->
            (triplets[i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return CubeLut(size, bytes)
    }

    private fun transformRgb(preset: FilmLookPreset, rIn: Float, gIn: Float, bIn: Float): Triple<Float, Float, Float> {
        var r = rIn
        var g = gIn
        var b = bIn
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b

        when (preset) {
            FilmLookPreset.NONE -> Unit
            FilmLookPreset.DAYLIGHT_400 -> {
                r = sCurve(r, 0.16f, 0.02f, 0.96f)
                g = sCurve(g, 0.16f, 0.018f, 0.955f)
                b = sCurve(b, 0.14f, 0.024f, 0.93f)
                // Gentle warm highlight + cool shadow
                r += (1f - luma) * -0.015f + luma * 0.025f
                g += luma * 0.01f
                b += (1f - luma) * 0.02f - luma * 0.02f
            }
            FilmLookPreset.WARM_GOLD -> {
                r = sCurve(r, 0.18f, 0.025f, 0.98f)
                g = sCurve(g, 0.16f, 0.02f, 0.94f)
                b = sCurve(b, 0.12f, 0.015f, 0.87f)
                r += 0.03f * (1f - abs(luma - 0.5f))
                g += 0.012f * luma
                b -= 0.025f * luma
            }
            FilmLookPreset.NIGHT_TUNGSTEN -> {
                r = sCurve(r, 0.20f, 0.01f, 0.94f)
                g = sCurve(g, 0.20f, 0.015f, 0.96f)
                b = sCurve(b, 0.18f, 0.03f, 1.0f)
                val coolMask = (1f - luma).pow(1.4f)
                r -= 0.035f * coolMask
                g += 0.012f * coolMask
                b += 0.05f * coolMask
            }
            FilmLookPreset.SOFT_PASTEL -> {
                // Airy lifted toe, lowered contrast, soft minty greens
                r = sCurve(r, 0.06f, 0.045f, 0.96f)
                g = sCurve(g, 0.06f, 0.05f, 0.96f)
                b = sCurve(b, 0.06f, 0.055f, 0.95f)
                val satScale = 0.86f
                r = luma + (r - luma) * satScale + 0.015f
                g = luma + (g - luma) * satScale + 0.01f
                b = luma + (b - luma) * satScale
            }
            FilmLookPreset.EDITORIAL_MUTE -> {
                r = sCurve(r, 0.28f, 0.005f, 0.95f)
                g = sCurve(g, 0.28f, 0.005f, 0.95f)
                b = sCurve(b, 0.26f, 0.01f, 0.94f)
                val satScale = 0.78f
                r = luma + (r - luma) * satScale
                g = luma + (g - luma) * satScale
                b = luma + (b - luma) * satScale
            }
            FilmLookPreset.CRISP_CLEAN -> {
                r = sCurve(r, 0.24f, 0.0f, 1.0f)
                g = sCurve(g, 0.24f, 0.0f, 1.0f)
                b = sCurve(b, 0.24f, 0.0f, 1.0f)
                val satScale = 1.08f
                r = luma + (r - luma) * satScale
                g = luma + (g - luma) * satScale
                b = luma + (b - luma) * satScale
            }
            FilmLookPreset.GOLDEN_DUSK -> {
                r = sCurve(r, 0.22f, 0.02f, 0.97f)
                g = sCurve(g, 0.20f, 0.015f, 0.92f)
                b = sCurve(b, 0.16f, 0.028f, 0.88f)
                r += 0.035f * luma
                b += 0.03f * (1f - luma) - 0.025f * luma
            }
            FilmLookPreset.CINE_TEAL -> {
                r = sCurve(r, 0.24f, 0.015f, 0.96f)
                g = sCurve(g, 0.22f, 0.02f, 0.95f)
                b = sCurve(b, 0.20f, 0.022f, 0.93f)
                val shadowW = (1f - luma).pow(1.35f)
                val highW = luma.pow(1.2f)
                r += highW * 0.042f - shadowW * 0.04f
                g += shadowW * 0.015f + highW * 0.01f
                b += shadowW * 0.045f - highW * 0.028f
            }
            FilmLookPreset.HONEY_GLOW -> {
                r = sCurve(r, 0.14f, 0.035f, 0.98f)
                g = sCurve(g, 0.12f, 0.028f, 0.94f)
                b = sCurve(b, 0.10f, 0.018f, 0.85f)
                val midW = 1f - abs(luma - 0.52f) * 1.8f
                r += 0.045f * max(0f, midW) + 0.02f * luma
                g += 0.024f * max(0f, midW)
                b -= 0.03f * luma
            }
            FilmLookPreset.SIENNA_EARTH -> {
                r = sCurve(r, 0.26f, 0.012f, 0.95f)
                g = sCurve(g, 0.24f, 0.010f, 0.91f)
                b = sCurve(b, 0.22f, 0.010f, 0.86f)
                r += 0.032f * (1f - luma * 0.3f)
                g -= 0.008f
                b -= 0.028f
            }
            FilmLookPreset.ARCHIVE_74 -> {
                r = sCurve(r, 0.12f, 0.055f, 0.92f)
                g = sCurve(g, 0.12f, 0.050f, 0.90f)
                b = sCurve(b, 0.10f, 0.045f, 0.84f)
                val fadedSat = 0.84f
                r = luma + (r - luma) * fadedSat + 0.022f
                g = luma + (g - luma) * fadedSat + 0.010f
                b = luma + (b - luma) * fadedSat - 0.012f
            }
            FilmLookPreset.VELVET_CHROME -> {
                r = sCurve(r, 0.34f, 0.0f, 0.99f)
                g = sCurve(g, 0.33f, 0.0f, 0.985f)
                b = sCurve(b, 0.32f, 0.005f, 0.98f)
                val slideSat = 1.18f
                r = luma + (r - luma) * slideSat
                g = luma + (g - luma) * slideSat
                b = luma + (b - luma) * slideSat
            }
            FilmLookPreset.BLEACH_BYPASS -> {
                val c = sCurve(luma, 0.42f, 0.0f, 0.98f)
                val rC = sCurve(r, 0.35f, 0.0f, 0.98f)
                val gC = sCurve(g, 0.35f, 0.0f, 0.98f)
                val bC = sCurve(b, 0.35f, 0.0f, 0.98f)
                r = rC * 0.48f + c * 0.52f - 0.006f * (1f - luma)
                g = gC * 0.48f + c * 0.52f
                b = bC * 0.48f + c * 0.52f + 0.010f * (1f - luma)
            }
            FilmLookPreset.CLASSIC_MONO -> {
                val m = (0.28f * r + 0.59f * g + 0.13f * b).coerceIn(0f, 1f)
                val c = sCurve(m, 0.30f, 0.018f, 0.97f)
                r = c; g = c; b = c
            }
            FilmLookPreset.HIGH_KEY_MONO -> {
                val m = (0.33f * r + 0.56f * g + 0.11f * b).coerceIn(0f, 1f)
                val c = sCurve(m.pow(0.86f), 0.18f, 0.035f, 0.99f)
                r = c; g = c; b = c
            }
        }
        return Triple(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun sCurve(x: Float, strength: Float, toe: Float, shoulder: Float): Float {
        val c = x.coerceIn(0f, 1f)
        val s = c * c * (3f - 2f * c)
        val blended = c + strength * (s - c)
        return (toe + blended * (shoulder - toe)).coerceIn(0f, 1f)
    }
}
