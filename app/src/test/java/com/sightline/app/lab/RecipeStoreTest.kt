package com.sightline.app.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class RecipeStoreTest {

    @Test
    fun roundTripJsonPersistencePreservesAllFields() {
        val tmpDir = Files.createTempDirectory("sightline_recipes").toFile()
        try {
            val store = RecipeStore(tmpDir)
            val original = PhotoRecipe(
                id = "rec_42",
                sourceUri = "content://media/external/images/media/42",
                createdAtMs = 1795633961107L,
                look = FilmLookPreset.WARM_GOLD,
                customLutPath = null,
                adjustments = LabAdjustments(
                    lookIntensity = 0.85f,
                    exposure = 0.35f,
                    contrast = 0.15f,
                    grain = 0.25f,
                    halation = 0.40f,
                    lightLeak = 0.35f,
                    dustScratches = 0.22f,
                    motionBlur = 0.15f,
                    fade = 0.24f,
                    sharpen = 0.30f,
                    calRedHue = 0.15f,
                    calBlueSat = -0.20f,
                    halationRadius = 0.72f,
                    motionAngleDeg = 45f,
                    leakX = 0.78f,
                    leakY = 0.28f,
                    leakWarmth = 0.85f,
                    curves = ToneCurves(
                        rgb = listOf(CurvePoint(0f, 0.03f), CurvePoint(0.5f, 0.55f), CurvePoint(1f, 0.98f))
                    ),
                    hsl = List(8) { idx ->
                        if (idx == 1) HslBandAdjust(hueShift = 0.2f, satDelta = -0.1f, lumDelta = 0.15f)
                        else HslBandAdjust()
                    },
                    shadowGrade = ColorGradeWheel(hueDeg = 210f, sat = 0.3f, lum = -0.05f)
                ),
                border = BorderStyle.SPECS,
                borderSize = 1.35f,
                captionText = "Cairo · 35mm",
                captionFont = CaptionFont.EDITORIAL_ITALIC,
                seed = 777,
                beforeFramePath = "/cache/before.jpg",
                rawDngPath = "/files/raw/sightline_42.dng"
            )

            store.save(original)
            val loaded = store.load("rec_42")
            assertEquals(original, loaded)
            assertEquals(1, store.listRecipes().size)
            assertTrue(store.delete("rec_42"))
            assertTrue(store.listRecipes().isEmpty())

            // Backward compatibility with v1/v2 JSON missing v3 fields
            val legacyJson = """{"id":"rec_old","sourceUri":"content://x","createdAtMs":123,"look":"daylight_400","border":"specs","seed":1,"adjustments":{"exposure":0.2}}"""
            val parsedLegacy = RecipeStore.fromJson(legacyJson)
            assertEquals(0f, parsedLegacy.adjustments.lightLeak, 1e-4f)
            assertEquals(0f, parsedLegacy.adjustments.dustScratches, 1e-4f)
            assertEquals(0f, parsedLegacy.adjustments.motionBlur, 1e-4f)
            assertEquals(0f, parsedLegacy.adjustments.fade, 1e-4f)
            assertEquals(0.5f, parsedLegacy.adjustments.halationRadius, 1e-4f)
            assertEquals(1.0f, parsedLegacy.borderSize, 1e-4f)
            assertEquals("", parsedLegacy.captionText)
            assertEquals(CaptionFont.NONE, parsedLegacy.captionFont)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
