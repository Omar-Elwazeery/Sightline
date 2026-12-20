package com.sightline.app.lab

import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

data class CubeLut(
    val size: Int,
    val rgbBytes: ByteArray // size * size * size * 3 (R fastest, then G, then B)
)

/**
 * Clean-room perceptual Oklab 33x33x33 3D LUT generator for all 16 built-in film looks,
 * standard Adobe .cube parser for offline user-imported LUTs, and .cube exporter for
 * baking custom Sightline recipes.
 */
object LutGenerator {

    const val DEFAULT_CUBE_SIZE = 33

    fun getOrGeneratePresetLut(preset: FilmLookPreset, cacheDir: File? = null): CubeLut {
        if (preset == FilmLookPreset.NONE) {
            return generateIdentity(DEFAULT_CUBE_SIZE)
        }
        val cacheFile = cacheDir?.let { File(File(it, "luts"), "${preset.id}_v3_oklab_$DEFAULT_CUBE_SIZE.bin") }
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

    /**
     * Decomposes any built-in Oklab film look into an honest, human-editable LabAdjustments
     * slider recipe ("Every look opens as sliders") so photographers can inspect and fine-tune
     * exposure, tone, fade, 3-way color grading, and RGB calibration directly.
     */
    fun decomposePresetToAdjustments(preset: FilmLookPreset): LabAdjustments = when (preset) {
        FilmLookPreset.NONE -> LabAdjustments()
        FilmLookPreset.DAYLIGHT_400 -> LabAdjustments(
            exposure = 0.08f, contrast = 0.14f, highlights = -0.18f, shadows = 0.16f,
            temperature = 0.12f, tint = 0.04f, vibrance = 0.14f, fade = 0.06f,
            shadowGrade = ColorGradeWheel(hueDeg = 205f, sat = 0.10f, lum = 0.02f),
            highlightGrade = ColorGradeWheel(hueDeg = 42f, sat = 0.14f, lum = 0.02f)
        )
        FilmLookPreset.WARM_GOLD -> LabAdjustments(
            exposure = 0.12f, contrast = 0.16f, highlights = -0.22f, shadows = 0.22f,
            temperature = 0.34f, tint = 0.08f, vibrance = 0.22f, saturation = 0.08f, fade = 0.08f,
            shadowGrade = ColorGradeWheel(hueDeg = 35f, sat = 0.14f, lum = 0.03f),
            highlightGrade = ColorGradeWheel(hueDeg = 38f, sat = 0.26f, lum = 0.04f),
            calRedSat = 0.12f, calBlueSat = -0.10f
        )
        FilmLookPreset.NIGHT_TUNGSTEN -> LabAdjustments(
            exposure = -0.06f, contrast = 0.24f, highlights = -0.14f, shadows = -0.06f,
            temperature = -0.34f, tint = -0.08f, vibrance = 0.18f, fade = 0.04f,
            shadowGrade = ColorGradeWheel(hueDeg = 200f, sat = 0.30f, lum = -0.04f),
            highlightGrade = ColorGradeWheel(hueDeg = 45f, sat = 0.14f, lum = 0.02f),
            calBlueHue = -0.18f, calBlueSat = 0.16f
        )
        FilmLookPreset.SOFT_PASTEL -> LabAdjustments(
            exposure = 0.22f, contrast = -0.18f, highlights = -0.26f, shadows = 0.34f,
            temperature = 0.08f, tint = 0.10f, vibrance = -0.10f, saturation = -0.16f, fade = 0.22f,
            shadowGrade = ColorGradeWheel(hueDeg = 165f, sat = 0.12f, lum = 0.08f),
            highlightGrade = ColorGradeWheel(hueDeg = 35f, sat = 0.12f, lum = 0.04f)
        )
        FilmLookPreset.EDITORIAL_MUTE -> LabAdjustments(
            exposure = -0.08f, contrast = 0.26f, highlights = -0.20f, shadows = -0.14f,
            blacks = -0.18f, temperature = 0.06f, vibrance = -0.24f, saturation = -0.22f, fade = 0.08f,
            shadowGrade = ColorGradeWheel(hueDeg = 220f, sat = 0.10f, lum = -0.05f),
            midtoneGrade = ColorGradeWheel(hueDeg = 38f, sat = 0.08f, lum = 0f)
        )
        FilmLookPreset.CRISP_CLEAN -> LabAdjustments(
            exposure = 0.06f, contrast = 0.22f, highlights = -0.08f, shadows = 0.12f,
            whites = 0.14f, blacks = -0.10f, vibrance = 0.18f, sharpen = 0.22f
        )
        FilmLookPreset.GOLDEN_DUSK -> LabAdjustments(
            exposure = -0.04f, contrast = 0.18f, highlights = -0.24f, shadows = 0.14f,
            temperature = 0.28f, tint = 0.16f, vibrance = 0.18f, fade = 0.12f,
            shadowGrade = ColorGradeWheel(hueDeg = 235f, sat = 0.22f, lum = -0.02f),
            highlightGrade = ColorGradeWheel(hueDeg = 28f, sat = 0.28f, lum = 0.02f)
        )
        FilmLookPreset.CINE_TEAL -> LabAdjustments(
            exposure = -0.04f, contrast = 0.28f, highlights = -0.18f, shadows = 0.08f,
            temperature = -0.10f, tint = -0.06f, vibrance = 0.16f, fade = 0.06f,
            shadowGrade = ColorGradeWheel(hueDeg = 188f, sat = 0.34f, lum = -0.04f),
            highlightGrade = ColorGradeWheel(hueDeg = 32f, sat = 0.24f, lum = 0.02f),
            calRedHue = 0.10f, calBlueHue = -0.22f, calBlueSat = 0.16f
        )
        FilmLookPreset.HONEY_GLOW -> LabAdjustments(
            exposure = 0.14f, contrast = -0.06f, highlights = -0.20f, shadows = 0.24f,
            temperature = 0.30f, tint = 0.06f, vibrance = 0.12f, fade = 0.16f,
            midtoneGrade = ColorGradeWheel(hueDeg = 42f, sat = 0.22f, lum = 0.04f),
            highlightGrade = ColorGradeWheel(hueDeg = 46f, sat = 0.20f, lum = 0.04f)
        )
        FilmLookPreset.SIENNA_EARTH -> LabAdjustments(
            exposure = -0.06f, contrast = 0.24f, highlights = -0.16f, shadows = -0.08f,
            temperature = 0.26f, tint = 0.12f, vibrance = 0.14f, saturation = -0.06f, fade = 0.08f,
            shadowGrade = ColorGradeWheel(hueDeg = 18f, sat = 0.22f, lum = -0.04f),
            midtoneGrade = ColorGradeWheel(hueDeg = 24f, sat = 0.16f, lum = 0f),
            calRedHue = -0.08f, calGreenSat = -0.16f
        )
        FilmLookPreset.ARCHIVE_74 -> LabAdjustments(
            exposure = 0.06f, contrast = -0.12f, highlights = -0.24f, shadows = 0.20f,
            temperature = 0.22f, tint = 0.04f, vibrance = -0.20f, saturation = -0.24f, fade = 0.34f,
            shadowGrade = ColorGradeWheel(hueDeg = 48f, sat = 0.18f, lum = 0.08f),
            highlightGrade = ColorGradeWheel(hueDeg = 44f, sat = 0.22f, lum = -0.02f)
        )
        FilmLookPreset.VELVET_CHROME -> LabAdjustments(
            exposure = -0.04f, contrast = 0.34f, highlights = -0.10f, shadows = -0.18f,
            whites = 0.12f, blacks = -0.20f, vibrance = 0.34f, saturation = 0.22f, sharpen = 0.16f,
            calRedSat = 0.18f, calGreenSat = 0.14f, calBlueSat = 0.16f
        )
        FilmLookPreset.BLEACH_BYPASS -> LabAdjustments(
            exposure = -0.06f, contrast = 0.44f, highlights = 0.10f, shadows = -0.24f,
            blacks = -0.18f, temperature = -0.08f, vibrance = -0.42f, saturation = -0.52f, sharpen = 0.20f,
            shadowGrade = ColorGradeWheel(hueDeg = 210f, sat = 0.16f, lum = -0.06f)
        )
        FilmLookPreset.CLASSIC_MONO -> LabAdjustments(
            exposure = 0.0f, contrast = 0.30f, highlights = -0.12f, shadows = 0.06f,
            blacks = -0.14f, saturation = -1.0f, fade = 0.08f, sharpen = 0.14f
        )
        FilmLookPreset.HIGH_KEY_MONO -> LabAdjustments(
            exposure = 0.30f, contrast = 0.16f, highlights = 0.14f, shadows = 0.32f,
            whites = 0.18f, saturation = -1.0f, fade = 0.14f
        )
    }

    /**
     * Bakes the active PhotoRecipe color grade + base 3D LUT into a standard Adobe .cube string.
     */
    fun exportToCubeString(
        title: String,
        recipe: PhotoRecipe,
        baseLut: CubeLut,
        size: Int = DEFAULT_CUBE_SIZE
    ): String {
        val sb = StringBuilder(size * size * size * 24 + 128)
        val cleanTitle = title.replace("\"", "'").ifBlank { "Sightline Look" }
        sb.append("TITLE \"").append(cleanTitle).append("\"\n")
        sb.append("LUT_3D_SIZE ").append(size).append("\n")
        sb.append("DOMAIN_MIN 0.0 0.0 0.0\n")
        sb.append("DOMAIN_MAX 1.0 1.0 1.0\n")

        val adj = recipe.adjustments
        val expGain = 2.0.pow(adj.exposure.toDouble()).toFloat()
        val kContrast = 1f + adj.contrast * 0.55f
        val useLut = recipe.look != FilmLookPreset.NONE || recipe.customLutPath != null
        val lutK = if (useLut) adj.lookIntensity.coerceIn(0f, 1f) else 0f
        val rgbCurve = ToneCurves.sampleChannel(adj.curves.rgb, 256)
        val rCurve = ToneCurves.sampleChannel(adj.curves.red, 256)
        val gCurve = ToneCurves.sampleChannel(adj.curves.green, 256)
        val bCurve = ToneCurves.sampleChannel(adj.curves.blue, 256)
        val gs = wheelOffset(adj.shadowGrade)
        val gm = wheelOffset(adj.midtoneGrade)
        val gh = wheelOffset(adj.highlightGrade)

        val denom = (size - 1).coerceAtLeast(1).toFloat()
        for (bi in 0 until size) {
            val bIn = bi / denom
            for (gi in 0 until size) {
                val gIn = gi / denom
                for (ri in 0 until size) {
                    val rIn = ri / denom
                    val (ro, go, bo) = evalDevelopColor(
                        rIn, gIn, bIn, adj, expGain, kContrast,
                        rgbCurve, rCurve, gCurve, bCurve, gs, gm, gh, baseLut, lutK
                    )
                    sb.append(String.format(Locale.US, "%.6f %.6f %.6f\n", ro, go, bo))
                }
            }
        }
        return sb.toString()
    }

    internal fun evalDevelopColor(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        adj: LabAdjustments,
        expGain: Float,
        kContrast: Float,
        rgbCurve: FloatArray,
        rCurve: FloatArray,
        gCurve: FloatArray,
        bCurve: FloatArray,
        gs: FloatArray,
        gm: FloatArray,
        gh: FloatArray,
        baseLut: CubeLut,
        lutK: Float
    ): Triple<Float, Float, Float> {
        var lr = srgbToLinear(rIn) * expGain * (1f + adj.temperature * 0.18f + adj.tint * 0.06f)
        var lg = srgbToLinear(gIn) * expGain * (1f - adj.tint * 0.12f)
        var lb = srgbToLinear(bIn) * expGain * (1f - adj.temperature * 0.18f + adj.tint * 0.06f)

        // Linear RGB camera primary calibration (white-preserving)
        if (abs(adj.calRedHue) > 1e-4f || abs(adj.calGreenHue) > 1e-4f || abs(adj.calBlueHue) > 1e-4f ||
            abs(adj.calRedSat) > 1e-4f || abs(adj.calGreenSat) > 1e-4f || abs(adj.calBlueSat) > 1e-4f
        ) {
            val (cr, cg, cb) = applyPrimaryCalibrationLinear(lr, lg, lb, adj)
            lr = cr; lg = cg; lb = cb
        }

        var r = linearToSrgb(max(0f, lr)).coerceIn(0f, 1f)
        var g = linearToSrgb(max(0f, lg)).coerceIn(0f, 1f)
        var b = linearToSrgb(max(0f, lb)).coerceIn(0f, 1f)

        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val shadowMask = (1f - luma) * (1f - luma)
        val highMask = luma * luma
        val whiteMask = smoothstep(0.65f, 1.0f, luma)
        val blackMask = 1f - smoothstep(0.0f, 0.35f, luma)
        val toneDelta = adj.shadows * 0.25f * shadowMask +
            adj.highlights * 0.25f * highMask +
            adj.whites * 0.15f * whiteMask +
            adj.blacks * 0.15f * blackMask
        r = (r + toneDelta).coerceIn(0f, 1f)
        g = (g + toneDelta).coerceIn(0f, 1f)
        b = (b + toneDelta).coerceIn(0f, 1f)

        r = ((r - 0.5f) * kContrast + 0.5f).coerceIn(0f, 1f)
        g = ((g - 0.5f) * kContrast + 0.5f).coerceIn(0f, 1f)
        b = ((b - 0.5f) * kContrast + 0.5f).coerceIn(0f, 1f)

        if (adj.fade > 0.001f) {
            val lift = adj.fade * 0.14f
            val scale = 1f - adj.fade * 0.22f
            r = (r * scale + lift).coerceIn(0f, 1f)
            g = (g * scale + lift).coerceIn(0f, 1f)
            b = (b * scale + lift).coerceIn(0f, 1f)
        }

        r = rCurve[(rgbCurve[(r * 255f).toInt().coerceIn(0, 255)] * 255f).toInt().coerceIn(0, 255)]
        g = gCurve[(rgbCurve[(g * 255f).toInt().coerceIn(0, 255)] * 255f).toInt().coerceIn(0, 255)]
        b = bCurve[(rgbCurve[(b * 255f).toInt().coerceIn(0, 255)] * 255f).toInt().coerceIn(0, 255)]

        val lum2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val vibAmt = 1f + adj.vibrance * (1f - (maxC - minC)) * 0.85f
        val satScale = vibAmt * (1f + adj.saturation)
        r = (lum2 + (r - lum2) * satScale).coerceIn(0f, 1f)
        g = (lum2 + (g - lum2) * satScale).coerceIn(0f, 1f)
        b = (lum2 + (b - lum2) * satScale).coerceIn(0f, 1f)

        // 3-Way Color Grading
        val balLum = (lum2 + adj.gradeBalance * 0.25f).coerceIn(0f, 1f)
        val wS = (1f - balLum) * (1f - balLum)
        val wH = balLum * balLum
        val wM = (1f - wS - wH).coerceIn(0f, 1f)
        val lumShift = (adj.shadowGrade.lum * wS + adj.midtoneGrade.lum * wM + adj.highlightGrade.lum * wH) * 0.2f
        r = (r + gs[0] * wS + gm[0] * wM + gh[0] * wH + lumShift).coerceIn(0f, 1f)
        g = (g + gs[1] * wS + gm[1] * wM + gh[1] * wH + lumShift).coerceIn(0f, 1f)
        b = (b + gs[2] * wS + gm[2] * wM + gh[2] * wH + lumShift).coerceIn(0f, 1f)

        if (lutK > 0.001f) {
            val (tr, tg, tb) = sampleLutTrilinear(baseLut, r, g, b)
            r = (r + lutK * (tr - r)).coerceIn(0f, 1f)
            g = (g + lutK * (tg - g)).coerceIn(0f, 1f)
            b = (b + lutK * (tb - b)).coerceIn(0f, 1f)
        }
        return Triple(r, g, b)
    }

    private fun applyPrimaryCalibrationLinear(
        r: Float,
        g: Float,
        b: Float,
        adj: LabAdjustments
    ): Triple<Float, Float, Float> {
        val rh = adj.calRedHue * 0.22f
        val gh = adj.calGreenHue * 0.22f
        val bh = adj.calBlueHue * 0.22f
        val rs = adj.calRedSat * 0.18f
        val gs = adj.calGreenSat * 0.18f
        val bs = adj.calBlueSat * 0.18f

        var m00 = 1f + rs; var m01 = -rh * 0.5f - rs * 0.5f; var m02 = bh * 0.5f - rs * 0.5f
        var m10 = rh * 0.5f - gs * 0.5f; var m11 = 1f + gs; var m12 = -bh * 0.5f - gs * 0.5f
        var m20 = -rh * 0.5f - bs * 0.5f; var m21 = gh * 0.5f - bs * 0.5f; var m22 = 1f + bs

        val s0 = (m00 + m01 + m02).coerceAtLeast(0.1f)
        val s1 = (m10 + m11 + m12).coerceAtLeast(0.1f)
        val s2 = (m20 + m21 + m22).coerceAtLeast(0.1f)
        m00 /= s0; m01 /= s0; m02 /= s0
        m10 /= s1; m11 /= s1; m12 /= s1
        m20 /= s2; m21 /= s2; m22 /= s2

        return Triple(
            max(0f, m00 * r + m01 * g + m02 * b),
            max(0f, m10 * r + m11 * g + m12 * b),
            max(0f, m20 * r + m21 * g + m22 * b)
        )
    }

    internal fun sampleLutTrilinear(lut: CubeLut, r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val s = lut.size
        val maxI = (s - 1).coerceAtLeast(1)
        val fr = r.coerceIn(0f, 1f) * maxI
        val fg = g.coerceIn(0f, 1f) * maxI
        val fb = b.coerceIn(0f, 1f) * maxI
        val r0 = fr.toInt().coerceIn(0, maxI)
        val g0 = fg.toInt().coerceIn(0, maxI)
        val b0 = fb.toInt().coerceIn(0, maxI)
        val r1 = min(r0 + 1, maxI)
        val g1 = min(g0 + 1, maxI)
        val b1 = min(b0 + 1, maxI)
        val dr = fr - r0
        val dg = fg - g0
        val db = fb - b0

        fun fetch(ri: Int, gi: Int, bi: Int, ch: Int): Float {
            val idx = ((bi * s + gi) * s + ri) * 3 + ch
            return (lut.rgbBytes[idx].toInt() and 0xFF) / 255f
        }

        fun interpCh(ch: Int): Float {
            val c000 = fetch(r0, g0, b0, ch)
            val c100 = fetch(r1, g0, b0, ch)
            val c010 = fetch(r0, g1, b0, ch)
            val c110 = fetch(r1, g1, b0, ch)
            val c001 = fetch(r0, g0, b1, ch)
            val c101 = fetch(r1, g0, b1, ch)
            val c011 = fetch(r0, g1, b1, ch)
            val c111 = fetch(r1, g1, b1, ch)

            val c00 = c000 + dr * (c100 - c000)
            val c10 = c010 + dr * (c110 - c010)
            val c01 = c001 + dr * (c101 - c001)
            val c11 = c011 + dr * (c111 - c011)
            val c0 = c00 + dg * (c10 - c00)
            val c1 = c01 + dg * (c11 - c01)
            return c0 + db * (c1 - c0)
        }

        return Triple(interpCh(0), interpCh(1), interpCh(2))
    }

    internal fun wheelOffset(w: ColorGradeWheel): FloatArray {
        if (w.sat <= 0.001f) return floatArrayOf(0f, 0f, 0f)
        val rad = Math.toRadians(w.hueDeg.toDouble())
        val r = (cos(rad) * w.sat * 0.22).toFloat()
        val g = (cos(rad - 2.094395) * w.sat * 0.22).toFloat()
        val b = (cos(rad + 2.094395) * w.sat * 0.22).toFloat()
        return floatArrayOf(r, g, b)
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

    /**
     * Perceptual Oklab + filmic tanh highlight shoulder transform for all 16 built-in film stocks.
     */
    private fun transformRgb(preset: FilmLookPreset, rIn: Float, gIn: Float, bIn: Float): Triple<Float, Float, Float> {
        if (preset == FilmLookPreset.NONE) return Triple(rIn, gIn, bIn)

        val linR = srgbToLinear(rIn)
        val linG = srgbToLinear(gIn)
        val linB = srgbToLinear(bIn)

        // Monochrome stocks compute linear channel-mixed density with Oklab perceptual L shaping
        if (preset == FilmLookPreset.CLASSIC_MONO) {
            val yLin = (0.29f * linR + 0.59f * linG + 0.12f * linB).coerceIn(0f, 1f)
            val lOk = cbrt(yLin.toDouble()).toFloat()
            val shaped = filmicLightness(lOk, contrast = 0.30f, toe = 0.032f, shoulder = 0.975f)
            val s = linearToSrgb((shaped * shaped * shaped).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            return Triple(s, s, s)
        }
        if (preset == FilmLookPreset.HIGH_KEY_MONO) {
            val yLin = (0.34f * linR + 0.55f * linG + 0.11f * linB).coerceIn(0f, 1f)
            val lOk = cbrt(yLin.toDouble()).toFloat().pow(0.88f)
            val shaped = filmicLightness(lOk, contrast = 0.18f, toe = 0.055f, shoulder = 0.992f)
            val s = linearToSrgb((shaped * shaped * shaped).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            return Triple(s, s, s)
        }

        val (l0, a0, b0) = linearSrgbToOklab(linR, linG, linB)
        var l = l0
        var a = a0
        var b = b0

        // Natural film highlight desaturation envelope so bright skies/skin roll softly to cream/white
        val highRoll = 1f - 0.24f * l0 * l0 * l0
        val shadowW = (1f - l0).pow(1.6f)
        val midW = (4f * l0 * (1f - l0)).coerceIn(0f, 1f)
        val highW = l0.pow(1.5f)

        when (preset) {
            FilmLookPreset.DAYLIGHT_400 -> {
                l = filmicLightness(l0, contrast = 0.18f, toe = 0.025f, shoulder = 0.97f)
                val sat = 1.03f * highRoll
                a = a0 * sat + highW * 0.006f - shadowW * 0.005f
                b = b0 * sat + highW * 0.014f - shadowW * 0.009f
            }
            FilmLookPreset.WARM_GOLD -> {
                l = filmicLightness(l0, contrast = 0.20f, toe = 0.030f, shoulder = 0.975f)
                val sat = 1.08f * highRoll
                a = a0 * sat + midW * 0.010f + highW * 0.007f
                b = b0 * sat + midW * 0.018f + highW * 0.024f
            }
            FilmLookPreset.NIGHT_TUNGSTEN -> {
                l = filmicLightness(l0, contrast = 0.24f, toe = 0.018f, shoulder = 0.985f)
                val sat = 0.96f * highRoll
                a = a0 * sat - shadowW * 0.016f + highW * 0.004f
                b = b0 * sat - shadowW * 0.028f + highW * 0.006f
            }
            FilmLookPreset.SOFT_PASTEL -> {
                l = filmicLightness(l0, contrast = 0.06f, toe = 0.065f, shoulder = 0.97f)
                val sat = 0.84f * highRoll
                a = a0 * sat + 0.003f * midW
                b = b0 * sat + 0.008f * highW - 0.004f * shadowW
            }
            FilmLookPreset.EDITORIAL_MUTE -> {
                l = filmicLightness(l0, contrast = 0.28f, toe = 0.012f, shoulder = 0.955f)
                val sat = 0.76f * highRoll
                a = a0 * sat - 0.002f * shadowW
                b = b0 * sat + 0.005f * highW - 0.004f * shadowW
            }
            FilmLookPreset.CRISP_CLEAN -> {
                l = filmicLightness(l0, contrast = 0.24f, toe = 0.0f, shoulder = 0.998f)
                val sat = 1.09f * (1f - 0.12f * l0 * l0 * l0)
                a = a0 * sat
                b = b0 * sat
            }
            FilmLookPreset.GOLDEN_DUSK -> {
                l = filmicLightness(l0, contrast = 0.22f, toe = 0.026f, shoulder = 0.965f)
                val sat = 1.04f * highRoll
                a = a0 * sat + highW * 0.016f + shadowW * 0.006f
                b = b0 * sat + highW * 0.026f - shadowW * 0.016f
            }
            FilmLookPreset.CINE_TEAL -> {
                l = filmicLightness(l0, contrast = 0.26f, toe = 0.020f, shoulder = 0.965f)
                val sat = 1.05f * highRoll
                a = a0 * sat - shadowW * 0.020f + highW * 0.015f
                b = b0 * sat - shadowW * 0.022f + highW * 0.020f
            }
            FilmLookPreset.HONEY_GLOW -> {
                l = filmicLightness(l0, contrast = 0.14f, toe = 0.045f, shoulder = 0.975f)
                val sat = 1.02f * highRoll
                a = a0 * sat + midW * 0.008f + highW * 0.005f
                b = b0 * sat + midW * 0.028f + highW * 0.022f
            }
            FilmLookPreset.SIENNA_EARTH -> {
                l = filmicLightness(l0, contrast = 0.27f, toe = 0.016f, shoulder = 0.955f)
                val sat = 1.04f * highRoll
                a = a0 * sat + 0.018f * (0.4f + 0.6f * midW)
                b = b0 * sat + 0.020f * (0.3f + 0.7f * highW)
            }
            FilmLookPreset.ARCHIVE_74 -> {
                l = filmicLightness(l0, contrast = 0.12f, toe = 0.080f, shoulder = 0.930f)
                val sat = 0.80f * highRoll
                a = a0 * sat + 0.006f * midW
                b = b0 * sat + 0.016f * (0.4f + 0.6f * highW)
            }
            FilmLookPreset.VELVET_CHROME -> {
                l = filmicLightness(l0, contrast = 0.34f, toe = 0.005f, shoulder = 0.992f)
                val sat = 1.22f * (1f - 0.14f * l0 * l0 * l0)
                a = a0 * sat
                b = b0 * sat + 0.004f * highW - 0.005f * shadowW
            }
            FilmLookPreset.BLEACH_BYPASS -> {
                l = filmicLightness(l0, contrast = 0.40f, toe = 0.008f, shoulder = 0.980f)
                val sat = 0.46f * highRoll
                a = a0 * sat - 0.004f * shadowW
                b = b0 * sat - 0.009f * shadowW + 0.003f * highW
            }
            FilmLookPreset.NONE, FilmLookPreset.CLASSIC_MONO, FilmLookPreset.HIGH_KEY_MONO -> Unit
        }

        // Preserve neutral gray chroma on near-achromatic presets when tint wasn't intentionally added
        val chroma = hypot(a.toDouble(), b.toDouble()).toFloat()
        if (chroma > 0.34f) {
            val scale = 0.34f / chroma
            a *= scale
            b *= scale
        }

        val (outLinR, outLinG, outLinB) = oklabToLinearSrgb(l.coerceIn(0f, 1f), a, b)
        return Triple(
            linearToSrgb(outLinR.coerceIn(0f, 1f)).coerceIn(0f, 1f),
            linearToSrgb(outLinG.coerceIn(0f, 1f)).coerceIn(0f, 1f),
            linearToSrgb(outLinB.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        )
    }

    private fun filmicLightness(x: Float, contrast: Float, toe: Float, shoulder: Float): Float {
        val c = x.coerceIn(0f, 1f)
        // Smooth perceptual S-curve
        val s = c * c * (3f - 2f * c)
        val blended = c + contrast * (s - c)
        // Soft tanh highlight shoulder roll-off above knee 0.72
        val knee = 0.72f
        val rolled = if (blended <= knee) {
            blended
        } else {
            val head = (1f - knee).coerceAtLeast(0.05f)
            knee + head * tanh(((blended - knee) / head).toDouble()).toFloat()
        }
        return (toe + rolled * (shoulder - toe)).coerceIn(0f, 1f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    internal fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    internal fun linearToSrgb(c: Float): Float {
        val x = max(0f, c)
        return if (x <= 0.0031308f) x * 12.92f else 1.055f * x.pow(1f / 2.4f) - 0.055f
    }

    internal fun linearSrgbToOklab(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val l = 0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b
        val m = 0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b
        val s = 0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b
        val lC = cbrt(max(0.0, l.toDouble())).toFloat()
        val mC = cbrt(max(0.0, m.toDouble())).toFloat()
        val sC = cbrt(max(0.0, s.toDouble())).toFloat()
        val okL = 0.2104542553f * lC + 0.7936177850f * mC - 0.0040720468f * sC
        val okA = 1.9779984951f * lC - 2.4285922050f * mC + 0.4505937099f * sC
        val okB = 0.0259040371f * lC + 0.7827717662f * mC - 0.8086757660f * sC
        return Triple(okL, okA, okB)
    }

    internal fun oklabToLinearSrgb(okL: Float, okA: Float, okB: Float): Triple<Float, Float, Float> {
        val lC = okL + 0.3963377774f * okA + 0.2158037573f * okB
        val mC = okL - 0.1055613458f * okA - 0.0638541728f * okB
        val sC = okL - 0.0894841775f * okA - 1.2914855480f * okB
        val l = lC * lC * lC
        val m = mC * mC * mC
        val s = sC * sC * sC
        val r = +4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        val g = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        val b = -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
        return Triple(r, g, b)
    }
}
