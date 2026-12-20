package com.sightline.app.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class LutGeneratorTest {

    @Test
    fun identityLutMatchesInputCoordinates() {
        val lut = LutGenerator.generateIdentity(17)
        assertEquals(17 * 17 * 17 * 3, lut.rgbBytes.size)
        // First voxel (0,0,0) -> (0,0,0)
        assertEquals(0, lut.rgbBytes[0].toInt() and 0xFF)
        assertEquals(0, lut.rgbBytes[1].toInt() and 0xFF)
        assertEquals(0, lut.rgbBytes[2].toInt() and 0xFF)
        // Last voxel (16,16,16) -> (255,255,255)
        val tail = lut.rgbBytes.size - 3
        assertEquals(255, lut.rgbBytes[tail].toInt() and 0xFF)
        assertEquals(255, lut.rgbBytes[tail + 1].toInt() and 0xFF)
        assertEquals(255, lut.rgbBytes[tail + 2].toInt() and 0xFF)
    }

    @Test
    fun allPresetLutsProduce33CubeBuffers() {
        assertEquals(16, FilmLookPreset.entries.size)
        val expected = 33 * 33 * 33 * 3
        for (preset in FilmLookPreset.entries) {
            val lut = LutGenerator.generatePreset(preset, 33)
            assertEquals(33, lut.size)
            assertEquals(expected, lut.rgbBytes.size)
        }
        // Monochrome presets output R==G==B across every voxel
        for (monoPreset in listOf(FilmLookPreset.CLASSIC_MONO, FilmLookPreset.HIGH_KEY_MONO)) {
            val mono = LutGenerator.generatePreset(monoPreset, 9)
            for (i in mono.rgbBytes.indices step 3) {
                assertEquals(mono.rgbBytes[i], mono.rgbBytes[i + 1])
                assertEquals(mono.rgbBytes[i + 1], mono.rgbBytes[i + 2])
            }
        }
    }

    @Test
    fun parsesStandardAdobeCubeFormat() {
        val cubeText = """
            TITLE "Test 2x2x2"
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()
        val parsed = LutGenerator.parseCube(ByteArrayInputStream(cubeText.toByteArray()))
        assertEquals(2, parsed.size)
        assertEquals(2 * 2 * 2 * 3, parsed.rgbBytes.size)
        assertTrue((parsed.rgbBytes[3].toInt() and 0xFF) == 255)
    }

    @Test
    fun oklabNeutralPresetPreservesAchromaticGrayAndExportsRoundTripCube() {
        val crisp = LutGenerator.generatePreset(FilmLookPreset.CRISP_CLEAN, 9)
        // Neutral diagonal (i, i, i) should remain balanced R≈G≈B
        val mid = 4
        val idx = ((mid * 9 + mid) * 9 + mid) * 3
        val r = crisp.rgbBytes[idx].toInt() and 0xFF
        val g = crisp.rgbBytes[idx + 1].toInt() and 0xFF
        val b = crisp.rgbBytes[idx + 2].toInt() and 0xFF
        assertTrue("Neutral gray drifted: ($r,$g,$b)", kotlin.math.abs(r - g) <= 2 && kotlin.math.abs(g - b) <= 2)

        val recipe = PhotoRecipe(
            id = "export_test",
            sourceUri = "content://test",
            createdAtMs = 1L,
            look = FilmLookPreset.DAYLIGHT_400,
            adjustments = LabAdjustments(exposure = 0.2f, fade = 0.15f)
        )
        val baseLut = LutGenerator.generatePreset(FilmLookPreset.DAYLIGHT_400, 9)
        val cubeStr = LutGenerator.exportToCubeString("My Export", recipe, baseLut, size = 9)
        assertTrue(cubeStr.contains("LUT_3D_SIZE 9"))
        val reparsed = LutGenerator.parseCube(ByteArrayInputStream(cubeStr.toByteArray()))
        assertEquals(9, reparsed.size)
        assertEquals(9 * 9 * 9 * 3, reparsed.rgbBytes.size)
    }

    @Test
    fun allBuiltInPresetsDecomposeIntoValidDistinctEditableSliders() {
        val identity = LabAdjustments()
        assertEquals(identity, LutGenerator.decomposePresetToAdjustments(FilmLookPreset.NONE))
        val nonNone = FilmLookPreset.entries.filter { it != FilmLookPreset.NONE }
        val recipes = nonNone.map { LutGenerator.decomposePresetToAdjustments(it) }
        assertTrue("Every film stock must decompose to non-identity sliders", recipes.all { it != identity })
        assertEquals("Every film stock must decompose to a distinct recipe", nonNone.size, recipes.toSet().size)
        for (adj in recipes) {
            assertTrue(adj.exposure in -2f..2f)
            assertTrue(adj.contrast in -1f..1f)
            assertTrue(adj.saturation in -1f..1f)
            assertTrue(adj.fade in 0f..1f)
        }
    }

    @Test
    fun negativeHighlightsRecoversBrightTonesAndPositiveBrightens() {
        val identity = LutGenerator.generateIdentity(9)
        val linearCurve = FloatArray(256) { it / 255f }
        val zeroWheel = floatArrayOf(0f, 0f, 0f)

        val (rBase, _, _) = LutGenerator.evalDevelopColor(
            0.85f, 0.85f, 0.85f, LabAdjustments(), 1f, 1f,
            linearCurve, linearCurve, linearCurve, linearCurve, zeroWheel, zeroWheel, zeroWheel, identity, 0f
        )
        val (rPulled, _, _) = LutGenerator.evalDevelopColor(
            0.85f, 0.85f, 0.85f, LabAdjustments(highlights = -0.5f), 1f, 1f,
            linearCurve, linearCurve, linearCurve, linearCurve, zeroWheel, zeroWheel, zeroWheel, identity, 0f
        )
        val (rLifted, _, _) = LutGenerator.evalDevelopColor(
            0.85f, 0.85f, 0.85f, LabAdjustments(highlights = 0.5f), 1f, 1f,
            linearCurve, linearCurve, linearCurve, linearCurve, zeroWheel, zeroWheel, zeroWheel, identity, 0f
        )
        assertTrue("Negative highlights ($rPulled) must darken bright pixels below baseline ($rBase)", rPulled < rBase - 0.05f)
        assertTrue("Positive highlights ($rLifted) must brighten bright pixels above baseline ($rBase)", rLifted > rBase + 0.05f)
    }
}
