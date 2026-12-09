package com.sightline.app.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Lightweight IMU horizon level tracker supporting both portrait and landscape orientations.
 * Uses TYPE_GRAVITY with TYPE_ACCELEROMETER fallback; zero wake locks.
 */
class HorizonLevelTracker(
    context: Context,
    private val onTiltChanged: (Float) -> Unit
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isListening = false
    private var smoothedTilt = 0f
    private var hasSample = false

    fun start() {
        if (isListening || sensor == null) return
        hasSample = false
        isListening = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!isListening) return
        sensorManager.unregisterListener(this)
        isListening = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        // Ignore readings when phone is laid nearly flat (e.g., flat-lay tabletop shot),
        // because roll around Z becomes unstable; report 0 deg level cleanly instead.
        val planarMag = hypot(x.toDouble(), y.toDouble()).toFloat()
        val totalMag = hypot(planarMag.toDouble(), z.toDouble()).toFloat()
        if (totalMag < 1f || planarMag / totalMag < 0.30f) {
            smoothedTilt = 0f
            onTiltChanged(0f)
            return
        }

        // Raw roll angle in [-180, 180]; 0 = upright portrait, +-90 = landscape, +-180 = upside down
        val rawDeg = (atan2(x.toDouble(), y.toDouble()) * 180.0 / PI).toFloat()
        // Nearest 90-degree cardinal orientation
        val nearestCardinal = (rawDeg / 90f).roundToInt() * 90f
        val relativeTilt = (rawDeg - nearestCardinal).coerceIn(-45f, 45f)

        smoothedTilt = if (!hasSample) {
            hasSample = true
            relativeTilt
        } else {
            smoothedTilt + 0.22f * (relativeTilt - smoothedTilt)
        }

        if (abs(smoothedTilt) < 0.15f) {
            onTiltChanged(0f)
        } else {
            onTiltChanged(smoothedTilt)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
