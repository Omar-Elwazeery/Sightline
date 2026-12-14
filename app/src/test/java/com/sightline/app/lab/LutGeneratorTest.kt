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
}
