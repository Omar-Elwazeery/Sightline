package com.sightline.app.camera

import org.junit.Assert.assertEquals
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
}
