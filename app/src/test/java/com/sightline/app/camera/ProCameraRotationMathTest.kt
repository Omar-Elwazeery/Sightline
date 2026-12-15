package com.sightline.app.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ProCameraRotationMathTest {

    @Test
    fun mapsAllQuarterRotationsAndFrontMirrorIntoUprightBuffer() {
        // 3x2 buffer:
        // (0,0)=A (1,0)=B (2,0)=C
        // (0,1)=D (1,1)=E (2,1)=F
        val w = 3
        val h = 2

        // 0 deg: identical
        assertEquals(0, ProCameraController.mapToUprightIndex(0, 0, w, h, rot = 0, mirrorHoriz = false))
        assertEquals(2, ProCameraController.mapToUprightIndex(2, 0, w, h, rot = 0, mirrorHoriz = false))
        assertEquals(5, ProCameraController.mapToUprightIndex(2, 1, w, h, rot = 0, mirrorHoriz = false))

        // 90 deg CW -> upright width = h = 2, height = w = 3
        // (0,0) top-left moves to top-right (rx=1, ry=0) -> idx 1
        assertEquals(1, ProCameraController.mapToUprightIndex(0, 0, w, h, rot = 90, mirrorHoriz = false))
        // (0,1) bottom-left moves to top-left (rx=0, ry=0) -> idx 0
        assertEquals(0, ProCameraController.mapToUprightIndex(0, 1, w, h, rot = 90, mirrorHoriz = false))
        // Front camera mirrors horizontally: (0,0) -> rx=1 -> fx=0 -> idx 0
        assertEquals(0, ProCameraController.mapToUprightIndex(0, 0, w, h, rot = 90, mirrorHoriz = true))

        // 180 deg: (0,0) -> (2,1) -> idx 5
        assertEquals(5, ProCameraController.mapToUprightIndex(0, 0, w, h, rot = 180, mirrorHoriz = false))

        // 270 deg CW -> upright width = 2, height = 3: (0,0) moves to bottom-left (rx=0, ry=2) -> idx 4
        assertEquals(4, ProCameraController.mapToUprightIndex(0, 0, w, h, rot = 270, mirrorHoriz = false))
    }
}
