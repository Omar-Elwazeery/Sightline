package com.sightline.app.domain

import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin coordinate transforms mapping between portrait-locked Android screen space
 * (used by WindowManager & ImageReader when OEM Camera apps lock display rotation) and
 * viewer-upright space for physical orientations 0, 90, 180, and 270 degrees.
 */
object OrientationMath {

    fun normalizeQuarterRotation(rot: Int): Int {
        val mod = ((rot % 360) + 360) % 360
        return when (mod) {
            90, 180, 270 -> mod
            else -> 0
        }
    }

    /**
     * Maps a normalized point [0..1]^2 from portrait-locked screen coordinates into
     * viewer-upright coordinates.
     */
    fun screenToUpright(p: NormPoint, rot: Int): NormPoint {
        return when (normalizeQuarterRotation(rot)) {
            90 -> NormPoint(p.y, 1f - p.x)
            180 -> NormPoint(1f - p.x, 1f - p.y)
            270 -> NormPoint(1f - p.y, p.x)
            else -> p
        }
    }

    /**
     * Maps a normalized point [0..1]^2 from viewer-upright coordinates back into
     * portrait-locked screen coordinates.
     */
    fun uprightToScreen(p: NormPoint, rot: Int): NormPoint {
        return when (normalizeQuarterRotation(rot)) {
            90 -> NormPoint(1f - p.y, p.x)
            180 -> NormPoint(1f - p.x, 1f - p.y)
            270 -> NormPoint(p.y, 1f - p.x)
            else -> p
        }
    }

    fun screenBoxToUpright(box: NormBox, rot: Int): NormBox {
        val corners = listOf(
            screenToUpright(NormPoint(box.left, box.top), rot),
            screenToUpright(NormPoint(box.right, box.top), rot),
            screenToUpright(NormPoint(box.right, box.bottom), rot),
            screenToUpright(NormPoint(box.left, box.bottom), rot)
        )
        return NormBox(
            left = corners.minOf { it.x }.coerceIn(0f, 1f),
            top = corners.minOf { it.y }.coerceIn(0f, 1f),
            right = corners.maxOf { it.x }.coerceIn(0f, 1f),
            bottom = corners.maxOf { it.y }.coerceIn(0f, 1f)
        )
    }

    fun uprightBoxToScreen(box: NormBox, rot: Int): NormBox {
        val corners = listOf(
            uprightToScreen(NormPoint(box.left, box.top), rot),
            uprightToScreen(NormPoint(box.right, box.top), rot),
            uprightToScreen(NormPoint(box.right, box.bottom), rot),
            uprightToScreen(NormPoint(box.left, box.bottom), rot)
        )
        return NormBox(
            left = corners.minOf { it.x }.coerceIn(0f, 1f),
            top = corners.minOf { it.y }.coerceIn(0f, 1f),
            right = corners.maxOf { it.x }.coerceIn(0f, 1f),
            bottom = corners.maxOf { it.y }.coerceIn(0f, 1f)
        )
    }

    /**
     * Clockwise rotation degrees required by ML Kit InputImage.fromBitmap() to make the
     * portrait-captured bitmap upright for the viewer.
     */
    fun mlKitRotationDegrees(rot: Int): Int {
        val r = normalizeQuarterRotation(rot)
        return (360 - r) % 360
    }

    /**
     * View rotation property (degrees) applied to FloatingControlPillView so it reads upright.
     */
    fun pillViewRotationDegrees(rot: Int): Float = when (normalizeQuarterRotation(rot)) {
        90 -> 90f
        180 -> 180f
        270 -> -90f
        else -> 0f
    }

    fun isLandscape(rot: Int): Boolean {
        val r = normalizeQuarterRotation(rot)
        return r == 90 || r == 270
    }
}
