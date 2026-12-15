package com.sightline.app.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.sightline.app.domain.AttitudeRayProjector

/**
 * Drift-free ~60 Hz 3D attitude tracker backed by Android's TYPE_GAME_ROTATION_VECTOR
 * (gyro + accelerometer fusion without indoor magnetometer interference).
 */
class AttitudeTracker(
    context: Context,
    private val onAttitude: (quat: AttitudeRayProjector.Quaternion, nowMs: Long) -> Unit
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    private var isListening = false
    @Volatile
    var latestQuaternion: AttitudeRayProjector.Quaternion = AttitudeRayProjector.Quaternion.IDENTITY
        private set

    val isAvailable: Boolean
        get() = rotationSensor != null

    fun start() {
        val sensor = rotationSensor ?: return
        if (isListening) return
        isListening = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!isListening) return
        sensorManager.unregisterListener(this)
        isListening = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val q = AttitudeRayProjector.Quaternion.fromRotationVector(event.values)
        latestQuaternion = q
        onAttitude(q, SystemClock.elapsedRealtime())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
