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
                seed = 777,
                beforeFramePath = "/cache/before.jpg"
            )

            store.save(original)
            val loaded = store.load("rec_42")
            assertEquals(original, loaded)
            assertEquals(1, store.listRecipes().size)
            assertTrue(store.delete("rec_42"))
            assertTrue(store.listRecipes().isEmpty())

            // Backward compatibility with v1 JSON missing lightLeak/dustScratches/motionBlur
            val legacyJson = """{"id":"rec_old","sourceUri":"content://x","createdAtMs":123,"look":"daylight_400","border":"specs","seed":1,"adjustments":{"exposure":0.2}}"""
            val parsedLegacy = RecipeStore.fromJson(legacyJson)
            assertEquals(0f, parsedLegacy.adjustments.lightLeak, 1e-4f)
            assertEquals(0f, parsedLegacy.adjustments.dustScratches, 1e-4f)
            assertEquals(0f, parsedLegacy.adjustments.motionBlur, 1e-4f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
