package com.sightline.app.lab

import android.content.Context
import java.io.File

/**
 * Pure-Kotlin JSON persistence for non-destructive PhotoRecipes in filesDir/recipes/
 * (runs identically in JVM unit tests and Android without org.json stub dependencies).
 */
class RecipeStore(private val recipesDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "recipes"))

    fun listRecipes(): List<PhotoRecipe> {
        if (!recipesDir.exists()) return emptyList()
        return recipesDir.listFiles { f -> f.isFile && f.extension == "json" }
            ?.mapNotNull { file ->
                runCatching { fromJson(file.readText()) }.getOrNull()
            }
            ?.sortedByDescending { it.createdAtMs }
            ?: emptyList()
    }

    fun load(id: String): PhotoRecipe? {
        val file = File(recipesDir, "$id.json")
        if (!file.exists()) return null
        return runCatching { fromJson(file.readText()) }.getOrNull()
    }

    fun save(recipe: PhotoRecipe): File {
        if (!recipesDir.exists()) recipesDir.mkdirs()
        val file = File(recipesDir, "${recipe.id}.json")
        file.writeText(toJson(recipe))
        return file
    }

    fun delete(id: String): Boolean {
        val file = File(recipesDir, "$id.json")
        return if (file.exists()) file.delete() else false
    }

    companion object {
        fun toJson(r: PhotoRecipe): String {
            val adj = r.adjustments
            val map = linkedMapOf<String, Any?>(
                "id" to r.id,
                "sourceUri" to r.sourceUri,
                "createdAtMs" to r.createdAtMs,
                "look" to r.look.id,
                "customLutPath" to r.customLutPath,
                "border" to r.border.id,
                "borderSize" to r.borderSize,
                "captionText" to r.captionText,
                "captionFont" to r.captionFont.id,
                "seed" to r.seed,
                "beforeFramePath" to r.beforeFramePath,
                "beforeFrameBox" to r.beforeFrameBox?.let { listOf(it.left, it.top, it.right, it.bottom) },
                "rawDngPath" to r.rawDngPath,
                "adjustments" to linkedMapOf(
                    "lookIntensity" to adj.lookIntensity,
                    "exposure" to adj.exposure,
                    "contrast" to adj.contrast,
                    "highlights" to adj.highlights,
                    "shadows" to adj.shadows,
                    "whites" to adj.whites,
                    "blacks" to adj.blacks,
                    "temperature" to adj.temperature,
                    "tint" to adj.tint,
                    "vibrance" to adj.vibrance,
                    "saturation" to adj.saturation,
                    "grain" to adj.grain,
                    "grainSize" to adj.grainSize,
                    "halation" to adj.halation,
                    "bloom" to adj.bloom,
                    "lightLeak" to adj.lightLeak,
                    "dustScratches" to adj.dustScratches,
                    "motionBlur" to adj.motionBlur,
                    "aberration" to adj.aberration,
                    "vignette" to adj.vignette,
                    "fade" to adj.fade,
                    "sharpen" to adj.sharpen,
                    "calRedHue" to adj.calRedHue,
                    "calRedSat" to adj.calRedSat,
                    "calGreenHue" to adj.calGreenHue,
                    "calGreenSat" to adj.calGreenSat,
                    "calBlueHue" to adj.calBlueHue,
                    "calBlueSat" to adj.calBlueSat,
                    "halationRadius" to adj.halationRadius,
                    "motionAngleDeg" to adj.motionAngleDeg,
                    "leakX" to adj.leakX,
                    "leakY" to adj.leakY,
                    "leakWarmth" to adj.leakWarmth,
                    "gradeBalance" to adj.gradeBalance,
                    "curves" to linkedMapOf(
                        "rgb" to adj.curves.rgb.map { mapOf("x" to it.x, "y" to it.y) },
                        "red" to adj.curves.red.map { mapOf("x" to it.x, "y" to it.y) },
                        "green" to adj.curves.green.map { mapOf("x" to it.x, "y" to it.y) },
                        "blue" to adj.curves.blue.map { mapOf("x" to it.x, "y" to it.y) }
                    ),
                    "hsl" to adj.hsl.map { mapOf("h" to it.hueShift, "s" to it.satDelta, "l" to it.lumDelta) },
                    "shadowGrade" to mapOf("h" to adj.shadowGrade.hueDeg, "s" to adj.shadowGrade.sat, "l" to adj.shadowGrade.lum),
                    "midtoneGrade" to mapOf("h" to adj.midtoneGrade.hueDeg, "s" to adj.midtoneGrade.sat, "l" to adj.midtoneGrade.lum),
                    "highlightGrade" to mapOf("h" to adj.highlightGrade.hueDeg, "s" to adj.highlightGrade.sat, "l" to adj.highlightGrade.lum)
                )
            )
            return encodeJson(map)
        }

        @Suppress("UNCHECKED_CAST")
        fun fromJson(raw: String): PhotoRecipe {
            val o = JsonParser(raw).parseValue() as Map<String, Any?>
            val adjObj = o["adjustments"] as? Map<String, Any?>
            val adj = if (adjObj == null) {
                LabAdjustments()
            } else {
                val curvesObj = adjObj["curves"] as? Map<String, Any?>
                val curves = if (curvesObj == null) {
                    ToneCurves()
                } else {
                    ToneCurves(
                        rgb = parsePoints(curvesObj["rgb"] as? List<Any?>),
                        red = parsePoints(curvesObj["red"] as? List<Any?>),
                        green = parsePoints(curvesObj["green"] as? List<Any?>),
                        blue = parsePoints(curvesObj["blue"] as? List<Any?>)
                    )
                }
                val hslList = adjObj["hsl"] as? List<Any?>
                val hsl = List(8) { idx ->
                    val item = hslList?.getOrNull(idx) as? Map<String, Any?>
                    if (item == null) HslBandAdjust()
                    else HslBandAdjust(
                        hueShift = item.f("h", 0f),
                        satDelta = item.f("s", 0f),
                        lumDelta = item.f("l", 0f)
                    )
                }
                LabAdjustments(
                    lookIntensity = adjObj.f("lookIntensity", 1f),
                    exposure = adjObj.f("exposure", 0f),
                    contrast = adjObj.f("contrast", 0f),
                    highlights = adjObj.f("highlights", 0f),
                    shadows = adjObj.f("shadows", 0f),
                    whites = adjObj.f("whites", 0f),
                    blacks = adjObj.f("blacks", 0f),
                    temperature = adjObj.f("temperature", 0f),
                    tint = adjObj.f("tint", 0f),
                    vibrance = adjObj.f("vibrance", 0f),
                    saturation = adjObj.f("saturation", 0f),
                    grain = adjObj.f("grain", 0f),
                    grainSize = adjObj.f("grainSize", 0.5f),
                    halation = adjObj.f("halation", 0f),
                    bloom = adjObj.f("bloom", 0f),
                    lightLeak = adjObj.f("lightLeak", 0f),
                    dustScratches = adjObj.f("dustScratches", 0f),
                    motionBlur = adjObj.f("motionBlur", 0f),
                    aberration = adjObj.f("aberration", 0f),
                    vignette = adjObj.f("vignette", 0f),
                    fade = adjObj.f("fade", 0f),
                    sharpen = adjObj.f("sharpen", 0f),
                    calRedHue = adjObj.f("calRedHue", 0f),
                    calRedSat = adjObj.f("calRedSat", 0f),
                    calGreenHue = adjObj.f("calGreenHue", 0f),
                    calGreenSat = adjObj.f("calGreenSat", 0f),
                    calBlueHue = adjObj.f("calBlueHue", 0f),
                    calBlueSat = adjObj.f("calBlueSat", 0f),
                    halationRadius = adjObj.f("halationRadius", 0.5f),
                    motionAngleDeg = adjObj.f("motionAngleDeg", 16f),
                    leakX = adjObj.f("leakX", 0.12f),
                    leakY = adjObj.f("leakY", 0.45f),
                    leakWarmth = adjObj.f("leakWarmth", 0.5f),
                    curves = curves,
                    hsl = hsl,
                    shadowGrade = parseWheel(adjObj["shadowGrade"] as? Map<String, Any?>),
                    midtoneGrade = parseWheel(adjObj["midtoneGrade"] as? Map<String, Any?>),
                    highlightGrade = parseWheel(adjObj["highlightGrade"] as? Map<String, Any?>),
                    gradeBalance = adjObj.f("gradeBalance", 0f)
                )
            }
            return PhotoRecipe(
                id = o["id"] as String,
                sourceUri = o["sourceUri"] as String,
                createdAtMs = (o["createdAtMs"] as? Number)?.toLong() ?: 0L,
                look = FilmLookPreset.fromId(o["look"] as? String),
                customLutPath = o["customLutPath"] as? String,
                adjustments = adj,
                border = BorderStyle.fromId(o["border"] as? String),
                borderSize = o.f("borderSize", 1.0f),
                captionText = (o["captionText"] as? String) ?: "",
                captionFont = CaptionFont.fromId(o["captionFont"] as? String),
                seed = (o["seed"] as? Number)?.toInt() ?: 1337,
                beforeFramePath = o["beforeFramePath"] as? String,
                beforeFrameBox = (o["beforeFrameBox"] as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }
                    ?.takeIf { it.size == 4 }
                    ?.let { com.sightline.app.domain.NormBox(it[0], it[1], it[2], it[3]) },
                rawDngPath = o["rawDngPath"] as? String
            )
        }

        private fun Map<String, Any?>.f(key: String, default: Float): Float =
            (this[key] as? Number)?.toFloat() ?: default

        @Suppress("UNCHECKED_CAST")
        private fun parsePoints(list: List<Any?>?): List<CurvePoint> {
            if (list == null || list.size < 2) return ToneCurves.DEFAULT_POINTS
            return list.mapNotNull { item ->
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                CurvePoint(m.f("x", 0f), m.f("y", 0f))
            }.ifEmpty { ToneCurves.DEFAULT_POINTS }
        }

        private fun parseWheel(m: Map<String, Any?>?): ColorGradeWheel {
            if (m == null) return ColorGradeWheel()
            return ColorGradeWheel(
                hueDeg = m.f("h", 0f),
                sat = m.f("s", 0f),
                lum = m.f("l", 0f)
            )
        }

        private fun encodeJson(v: Any?): String = when (v) {
            null -> "null"
            is Boolean, is Int, is Long, is Double -> v.toString()
            is Float -> v.toString()
            is String -> buildString {
                append('"')
                for (ch in v) {
                    when (ch) {
                        '"' -> append("\\\"")
                        '\\' -> append("\\\\")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        else -> append(ch)
                    }
                }
                append('"')
            }
            is Map<*, *> -> v.entries.joinToString(",", "{", "}") { (k, valItem) ->
                "${encodeJson(k.toString())}:${encodeJson(valItem)}"
            }
            is Iterable<*> -> v.joinToString(",", "[", "]") { encodeJson(it) }
            else -> encodeJson(v.toString())
        }

        private class JsonParser(private val s: String) {
            private var pos = 0

            fun parseValue(): Any? {
                skipWs()
                return when (val c = peek()) {
                    '{' -> parseObject()
                    '[' -> parseArray()
                    '"' -> parseString()
                    't' -> { pos += 4; true }
                    'f' -> { pos += 5; false }
                    'n' -> { pos += 4; null }
                    else -> if (c == '-' || c.isDigit()) parseNumber() else error("Unexpected char $c at $pos")
                }
            }

            private fun parseObject(): Map<String, Any?> {
                pos++ // '{'
                val map = linkedMapOf<String, Any?>()
                skipWs()
                if (peek() == '}') { pos++; return map }
                while (pos < s.length) {
                    skipWs()
                    val key = parseString()
                    skipWs()
                    require(s[pos++] == ':')
                    map[key] = parseValue()
                    skipWs()
                    when (s[pos++]) {
                        ',' -> continue
                        '}' -> return map
                        else -> error("Expected , or } at $pos")
                    }
                }
                return map
            }

            private fun parseArray(): List<Any?> {
                pos++ // '['
                val list = mutableListOf<Any?>()
                skipWs()
                if (peek() == ']') { pos++; return list }
                while (pos < s.length) {
                    list.add(parseValue())
                    skipWs()
                    when (s[pos++]) {
                        ',' -> continue
                        ']' -> return list
                        else -> error("Expected , or ] at $pos")
                    }
                }
                return list
            }

            private fun parseString(): String {
                require(s[pos++] == '"')
                val sb = StringBuilder()
                while (pos < s.length) {
                    val c = s[pos++]
                    if (c == '"') return sb.toString()
                    if (c == '\\') {
                        when (val esc = s[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    } else {
                        sb.append(c)
                    }
                }
                return sb.toString()
            }

            private fun parseNumber(): Number {
                val start = pos
                while (pos < s.length && (s[pos].isDigit() || s[pos] in "-+.eE")) pos++
                val token = s.substring(start, pos)
                return if ('.' in token || 'e' in token || 'E' in token) {
                    token.toDouble()
                } else {
                    token.toLong()
                }
            }

            private fun skipWs() {
                while (pos < s.length && s[pos].isWhitespace()) pos++
            }

            private fun peek(): Char = s[pos]
        }
    }
}
