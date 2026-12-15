package com.sightline.app.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Lightweight IMU tracker reporting both fine horizon tilt (-45..+45 deg) and physical
 * cardinal device orientation (0, 90, 180, 270 deg) with hysteresis so portrait-locked
 * Camera apps automatically rotate Sightline's HUD & pill into landscape.
 */
class HorizonLevelTracker(
    context: Context,
    private val onStateChanged: (tiltDegrees: Float, orientationDegrees: Int) -> Unit
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isListening = false
    private var smoothedTilt = 0f
    private var hasSample = false
    private var currentOrientation = 0
    private var lastTimestampNs = 0L

    fun start() {
        if (isListening || sensor == null) return
        hasSample = false
        lastTimestampNs = 0L
        isListening = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!isListening) return
        sensorManager.unregisterListener(this)
        isListening = false
        lastTimestampNs = 0L
    }

    override fun onSensorChanged(event: SensorEvent) {
        val dtSec = if (lastTimestampNs == 0L) {
            0.02f
        } else {
            ((event.timestamp - lastTimestampNs) / 1_000_000_000f).coerceIn(0.004f, 0.12f)
        }
        lastTimestampNs = event.timestamp

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        // Ignore readings when phone is laid nearly flat (e.g., flat-lay tabletop shot)
        val planarMag = hypot(x.toDouble(), y.toDouble()).toFloat()
        val totalMag = hypot(planarMag.toDouble(), z.toDouble()).toFloat()
        if (totalMag < 1f || planarMag / totalMag < 0.30f) {
            smoothedTilt = 0f
            onStateChanged(0f, currentOrientation)
            return
        }

        // Raw roll angle in [-180, 180]; 0 = upright portrait, +90 = landscape CCW, -90 = CW
        val rawDeg = (atan2(x.toDouble(), y.toDouble()) * 180.0 / PI).toFloat()
        val normalizedDeg = ((rawDeg % 360f) + 360f) % 360f

        // Hysteresis: switch cardinal orientation only when >62 deg away from current orientation
        val deltaFromCurrent = angularDiff(normalizedDeg, currentOrientation.toFloat())
        if (deltaFromCurrent > 62f) {
            currentOrientation = ((((rawDeg / 90f).roundToInt() * 90) % 360) + 360) % 360
        }

        val nearestCardinal = (rawDeg / 90f).roundToInt() * 90f
        val relativeTilt = (rawDeg - nearestCardinal).coerceIn(-45f, 45f)

        smoothedTilt = if (!hasSample) {
            hasSample = true
            relativeTilt
        } else {
            val alpha = (1f - exp(-dtSec / 0.055f)).coerceIn(0.08f, 0.48f)
            smoothedTilt + alpha * (relativeTilt - smoothedTilt)
        }

        val outTilt = if (abs(smoothedTilt) < 0.15f) 0f else smoothedTilt
        onStateChanged(outTilt, currentOrientation)
    }

    private fun angularDiff(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
