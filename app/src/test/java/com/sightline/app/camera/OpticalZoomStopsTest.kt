package com.sightline.app.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpticalZoomStopsTest {

    @Test
    fun computesMultiLensOpticalStopsFromFocalLengths() {
        // Typical ultra-wide (2.2mm), main (5.5mm), 2x tele (11mm), 5x tele (27.5mm)
        val stops = OpticalZoomStops.computeStops(
            physicalFocalLengthsMm = listOf(2.2f, 5.5f, 11.0f, 27.5f),
            minZoomRatio = 0.5f,
            maxZoomRatio = 10.0f,
            defaultMainFocalMm = 5.5f
        )
        val labels = stops.map { it.label }
        assertTrue(labels.contains("0.5×"))
        assertTrue(labels.contains("1×"))
        assertTrue(labels.contains("2×"))
        assertTrue(labels.contains("5×"))
        assertTrue(stops.all { it.isOptical })
    }

    @Test
    fun snapsWithinToleranceToNearestOpticalStop() {
        val stops = OpticalZoomStops.computeStops(
            physicalFocalLengthsMm = listOf(2.75f, 5.5f, 16.5f),
            minZoomRatio = 0.5f,
            maxZoomRatio = 8.0f,
            defaultMainFocalMm = 5.5f
        )
        assertEquals(3.0f, OpticalZoomStops.snapToNearestOptical(2.9f, stops), 0.05f)
        assertEquals(2.4f, OpticalZoomStops.snapToNearestOptical(2.4f, stops), 0.05f)
    }

    @Test
    fun universalStops_discoversStandaloneUltrawideAndExcludesDepthAndMacro() {
        val descriptors = listOf(
            BackCameraDescriptor("0", focal35mm = 26f, pixelWidth = 4000, pixelHeight = 3000, isDefaultLogical = true),
            BackCameraDescriptor("2", focal35mm = 19f, pixelWidth = 1600, pixelHeight = 1200, isDefaultLogical = false), // 2MP depth
            BackCameraDescriptor("3", focal35mm = 52f, pixelWidth = 2592, pixelHeight = 1944, isDefaultLogical = false), // 5MP macro
            BackCameraDescriptor("4", focal35mm = 15f, pixelWidth = 3280, pixelHeight = 2464, isDefaultLogical = false)  // 8MP ultrawide
        )
        val stops = OpticalZoomStops.computeUniversalStops(
            defaultPhysicalFocalsMm = listOf(6.04f),
            defaultMinZoom = 1.0f,
            defaultMaxZoom = 10.0f,
            defaultMainFocal35mm = 26f,
            allBackCameras = descriptors
        )
        val ultrawide = stops.firstOrNull { it.ratio < 0.85f }
        assertNotNull("Expected standalone 8MP ultrawide stop", ultrawide)
        assertEquals("4", ultrawide!!.standaloneCameraId)
        assertEquals("0.6×", ultrawide.label)
        assertTrue(ultrawide.isOptical)

        // 5MP macro must NOT be promoted to optical tele
        assertFalse("5MP macro must not count as optical tele", OpticalZoomStops.hasOpticalTele(stops))
        assertNull(OpticalZoomStops.bestOpticalStopFor(2.0f, stops))
    }

    @Test
    fun universalStops_discoversStandaloneOpticalTeleAndReplacesDigitalCrop() {
        val descriptors = listOf(
            BackCameraDescriptor("0", focal35mm = 24f, pixelWidth = 4000, pixelHeight = 3000, isDefaultLogical = true),
            BackCameraDescriptor("5", focal35mm = 72f, pixelWidth = 4000, pixelHeight = 3000, isDefaultLogical = false)
        )
        val stops = OpticalZoomStops.computeUniversalStops(
            defaultPhysicalFocalsMm = listOf(5.5f),
            defaultMinZoom = 0.5f,
            defaultMaxZoom = 10.0f,
            defaultMainFocal35mm = 24f,
            allBackCameras = descriptors
        )
        assertTrue(OpticalZoomStops.hasOpticalTele(stops))
        val tele = OpticalZoomStops.bestOpticalStopFor(2.8f, stops)
        assertNotNull(tele)
        assertEquals("5", tele!!.standaloneCameraId)
        assertEquals("3×", tele.label)
        assertTrue(tele.isOptical)
    }

    @Test
    fun universalStops_preservesLogicalMultiCamWithoutDuplicateStandaloneUltrawide() {
        val descriptors = listOf(
            BackCameraDescriptor("0", focal35mm = 24f, pixelWidth = 4000, pixelHeight = 3000, isDefaultLogical = true),
            BackCameraDescriptor("2", focal35mm = 13f, pixelWidth = 4000, pixelHeight = 3000, isDefaultLogical = false)
        )
        val stops = OpticalZoomStops.computeUniversalStops(
            defaultPhysicalFocalsMm = listOf(2.2f, 5.5f),
            defaultMinZoom = 0.5f,
            defaultMaxZoom = 8.0f,
            defaultMainFocal35mm = 24f,
            allBackCameras = descriptors
        )
        val wideStops = stops.filter { it.ratio < 0.85f }
        assertEquals(1, wideStops.size)
        assertNull("Logical ultrawide should remain default camera", wideStops.first().standaloneCameraId)
    }
}
