package com.sightline.app.lab

import kotlin.math.abs

enum class FilmLookPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val stockCode: String,
    val swatchAccent: Long,
    val isMonochrome: Boolean = false
) {
    NONE("none", "Original", "Unprocessed image", "RAW", 0xFF9C968BL),
    DAYLIGHT_400("daylight_400", "Daylight 400", "Balanced natural color & gentle highlight roll-off", "D400", 0xFFE8A838L),
    WARM_GOLD("warm_gold", "Warm Gold", "Amber highlights, open shadows, sunlit skin", "G200", 0xFFD97724L),
    NIGHT_TUNGSTEN("night_tungsten", "Tungsten", "Cool shadows with clean neutral tungsten highlights", "800T", 0xFF5B8DB8L),
    SOFT_PASTEL("soft_pastel", "Soft Pastel", "Airy lifted shadows & low-contrast greens", "P160", 0xFF9FB89AL),
    EDITORIAL_MUTE("editorial_mute", "Editorial", "Restrained chroma with deep sculptural blacks", "ED01", 0xFF8B857CL),
    CRISP_CLEAN("crisp_clean", "Crisp Clean", "Punchy modern contrast & clean whites", "CLN", 0xFFE6E1D6L),
    GOLDEN_DUSK("golden_dusk", "Dusk", "Warm twilight tones with subtle split-toning", "DSK", 0xFFC77D52L),
    CINE_TEAL("cine_teal", "Cine 500", "Teal shadow density & warm skin roll-off", "C500", 0xFF3E8E8EL),
    HONEY_GLOW("honey_glow", "Honey", "Creamy golden midtones & nostalgic soft contrast", "HNY", 0xFFE6B655L),
    SIENNA_EARTH("sienna_earth", "Sienna", "Terracotta warmth & deep earthy contrast", "SNA", 0xFFB85D3BL),
    ARCHIVE_74("archive_74", "Archive '74", "Faded vintage print toe with warm brass tint", "A74", 0xFFC4A068L),
    VELVET_CHROME("velvet_chrome", "Chrome 100", "Rich slide-film saturation & crisp blacks", "E100", 0xFFD93829L),
    BLEACH_BYPASS("bleach_bypass", "Bleach", "Silver-retained contrast & muted steel tones", "BLC", 0xFF7D8894L),
    CLASSIC_MONO("classic_mono", "Mono 400", "Rich silver gelatin monochrome curve", "M400", 0xFFB5B2AAL, isMonochrome = true),
    HIGH_KEY_MONO("high_key_mono", "Bright Mono", "Luminous editorial black & white", "HP5", 0xFFEAE7E0L, isMonochrome = true);

    companion object {
        fun fromId(id: String?): FilmLookPreset = entries.firstOrNull { it.id == id } ?: NONE
    }
}

data class CurvePoint(
    val x: Float,
    val y: Float
)

data class ToneCurves(
    val rgb: List<CurvePoint> = DEFAULT_POINTS,
    val red: List<CurvePoint> = DEFAULT_POINTS,
    val green: List<CurvePoint> = DEFAULT_POINTS,
    val blue: List<CurvePoint> = DEFAULT_POINTS
) {
    companion object {
        val DEFAULT_POINTS = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))

        /**
         * Monotonic piecewise cubic Hermite (Fritsch-Carlson) curve sampler producing [size]
         * values in [0..1] for GPU 1D/2D curve texture upload.
         */
        fun sampleChannel(points: List<CurvePoint>, size: Int = 1024): FloatArray {
            val out = FloatArray(size)
            val sorted = points
                .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
                .sortedBy { it.x }
                .distinctBy { (it.x * 1000f).toInt() }

            if (sorted.size < 2) {
                for (i in 0 until size) out[i] = i.toFloat() / (size - 1).coerceAtLeast(1)
                return out
            }

            val n = sorted.size
            val xs = FloatArray(n) { sorted[it].x }
            val ys = FloatArray(n) { sorted[it].y }
            val d = FloatArray(n - 1)
            val m = FloatArray(n)

            for (i in 0 until n - 1) {
                val h = (xs[i + 1] - xs[i]).coerceAtLeast(1e-5f)
                d[i] = (ys[i + 1] - ys[i]) / h
            }
            m[0] = d[0]
            m[n - 1] = d[n - 2]
            for (i in 1 until n - 1) {
                m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) * 0.5f
            }
            for (i in 0 until n - 1) {
                if (abs(d[i]) < 1e-6f) {
                    m[i] = 0f
                    m[i + 1] = 0f
                } else {
                    val a = m[i] / d[i]
                    val b = m[i + 1] / d[i]
                    val s = a * a + b * b
                    if (s > 9f) {
                        val t = 3f / kotlin.math.sqrt(s)
                        m[i] = t * a * d[i]
                        m[i + 1] = t * b * d[i]
                    }
                }
            }

            var seg = 0
            for (i in 0 until size) {
                val x = i.toFloat() / (size - 1).coerceAtLeast(1)
                if (x <= xs.first()) {
                    out[i] = ys.first()
                    continue
                }
                if (x >= xs.last()) {
                    out[i] = ys.last()
                    continue
                }
                while (seg < n - 2 && x > xs[seg + 1]) seg++
                val h = (xs[seg + 1] - xs[seg]).coerceAtLeast(1e-5f)
                val t = ((x - xs[seg]) / h).coerceIn(0f, 1f)
                val t2 = t * t
                val t3 = t2 * t
                val h00 = 2f * t3 - 3f * t2 + 1f
                val h10 = t3 - 2f * t2 + t
                val h01 = -2f * t3 + 3f * t2
                val h11 = t3 - t2
                val y = h00 * ys[seg] + h10 * h * m[seg] + h01 * ys[seg + 1] + h11 * h * m[seg + 1]
                out[i] = y.coerceIn(0f, 1f)
            }
            return out
        }
    }
}

enum class HslBand(val label: String, val centerHueDeg: Float) {
    RED("Red", 0f),
    ORANGE("Orange", 30f),
    YELLOW("Yellow", 60f),
    GREEN("Green", 120f),
    AQUA("Aqua", 180f),
    BLUE("Blue", 240f),
    PURPLE("Purple", 285f),
    MAGENTA("Magenta", 325f)
}

data class HslBandAdjust(
    val hueShift: Float = 0f,   // -1..+1 -> -30..+30 deg
    val satDelta: Float = 0f,   // -1..+1
    val lumDelta: Float = 0f    // -1..+1
)

data class ColorGradeWheel(
    val hueDeg: Float = 0f,
    val sat: Float = 0f,        // 0..1
    val lum: Float = 0f         // -0.5..+0.5
)

data class LabAdjustments(
    val lookIntensity: Float = 1.0f,
    val exposure: Float = 0f,         // -2..+2 EV
    val contrast: Float = 0f,         // -1..+1
    val highlights: Float = 0f,       // -1..+1
    val shadows: Float = 0f,          // -1..+1
    val whites: Float = 0f,           // -1..+1
    val blacks: Float = 0f,           // -1..+1
    val temperature: Float = 0f,      // -1..+1 (cool..warm)
    val tint: Float = 0f,             // -1..+1 (green..magenta)
    val vibrance: Float = 0f,         // -1..+1
    val saturation: Float = 0f,       // -1..+1
    val grain: Float = 0f,            // 0..1
    val grainSize: Float = 0.5f,      // 0..1
    val halation: Float = 0f,         // 0..1
    val bloom: Float = 0f,            // 0..1
    val lightLeak: Float = 0f,        // 0..1
    val dustScratches: Float = 0f,    // 0..1
    val motionBlur: Float = 0f,       // 0..1
    val aberration: Float = 0f,       // 0..1
    val vignette: Float = 0f,         // 0..1
    val fade: Float = 0f,             // 0..1 matte print lift
    val sharpen: Float = 0f,          // 0..1 unsharp mask
    val calRedHue: Float = 0f,        // -1..+1
    val calRedSat: Float = 0f,        // -1..+1
    val calGreenHue: Float = 0f,      // -1..+1
    val calGreenSat: Float = 0f,      // -1..+1
    val calBlueHue: Float = 0f,       // -1..+1
    val calBlueSat: Float = 0f,       // -1..+1
    val halationRadius: Float = 0.5f, // 0..1
    val motionAngleDeg: Float = 16f,  // 0..180 deg
    val leakX: Float = 0.12f,         // 0..1
    val leakY: Float = 0.45f,         // 0..1
    val leakWarmth: Float = 0.5f,     // 0..1
    val curves: ToneCurves = ToneCurves(),
    val hsl: List<HslBandAdjust> = List(8) { HslBandAdjust() },
    val shadowGrade: ColorGradeWheel = ColorGradeWheel(),
    val midtoneGrade: ColorGradeWheel = ColorGradeWheel(),
    val highlightGrade: ColorGradeWheel = ColorGradeWheel(),
    val gradeBalance: Float = 0f      // -1..+1
)

enum class CaptionFont(val id: String, val label: String) {
    NONE("none", "Default"),
    SERIF_CLASSIC("serif_classic", "Classic Serif"),
    EDITORIAL_ITALIC("editorial_italic", "Editorial"),
    TYPEWRITER_MONO("typewriter_mono", "Typewriter"),
    MINIMAL_SANS("minimal_sans", "Minimal Sans"),
    HANDWRITTEN_SCRIPT("handwritten_script", "Script");

    companion object {
        fun fromId(id: String?): CaptionFont = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class BorderStyle(val id: String, val label: String) {
    NONE("none", "None"),
    PLAIN_WHITE("plain_white", "White"),
    PLAIN_BLACK("plain_black", "Black"),
    PAPER("paper", "Paper"),
    GALLERY_MAT("gallery_mat", "Mat"),
    SPECS("specs", "Specs"),
    INSTANT("instant", "Instant"),
    FILM_STRIP("film_strip", "Film"),
    NEGATIVE("negative", "Negative"),
    DATE_STAMP("date_stamp", "Date");

    companion object {
        fun fromId(id: String?): BorderStyle = entries.firstOrNull { it.id == id } ?: NONE
    }
}

data class PhotoRecipe(
    val id: String,
    val sourceUri: String,
    val createdAtMs: Long,
    val look: FilmLookPreset = FilmLookPreset.NONE,
    val customLutPath: String? = null,
    val adjustments: LabAdjustments = LabAdjustments(),
    val border: BorderStyle = BorderStyle.NONE,
    val borderSize: Float = 1.0f,
    val captionText: String = "",
    val captionFont: CaptionFont = CaptionFont.NONE,
    val seed: Int = 1337,
    val beforeFramePath: String? = null,
    val beforeFrameBox: com.sightline.app.domain.NormBox? = null,
    val rawDngPath: String? = null
)
