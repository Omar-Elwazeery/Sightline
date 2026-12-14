package com.sightline.app.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.sightline.app.domain.OrientationMath
import kotlin.math.hypot

/**
 * High-rate (~50-60 Hz) gyroscope angular velocity tracker mapped into viewer-upright
 * normalized screen deltas for smooth between-frame HUD tracking and stillness detection.
 */
class GyroMotionTracker(
    context: Context,
    private val orientationProvider: () -> Int,
    private val zoomFactorProvider: () -> Float = { 1f },
    private val onGyroDelta: (dx: Float, dy: Float, dtSec: Float, isSteady: Boolean, nowMs: Long) -> Unit
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private var isListening = false
    private var lastTimestampNs: Long = 0L
    private var rollingSpeedRms: Float = 0f

    val isAvailable: Boolean
        get() = gyroSensor != null

    fun start() {
        val sensor = gyroSensor ?: return
        if (isListening) return
        lastTimestampNs = 0L
        rollingSpeedRms = 0f
        isListening = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!isListening) return
        sensorManager.unregisterListener(this)
        isListening = false
        lastTimestampNs = 0L
    }

    override fun onSensorChanged(event: SensorEvent) {
        val ts = event.timestamp
        if (lastTimestampNs == 0L) {
            lastTimestampNs = ts
            return
        }
        val dtSec = (ts - lastTimestampNs) / 1_000_000_000f
        lastTimestampNs = ts
        if (dtSec <= 0f || dtSec > MAX_DT_SEC) return

        // Device sensor frame (portrait upright):
        // wx (pitch around +X) shifts image vertically; wy (yaw around +Y) shifts horizontally.
        val wx = event.values[0]
        val wy = event.values[1]
        val wz = event.values[2]
        val speed = hypot(hypot(wx.toDouble(), wy.toDouble()), wz.toDouble()).toFloat()
        rollingSpeedRms += 0.18f * (speed - rollingSpeedRms)
        val isSteady = rollingSpeedRms < STEADY_RAD_PER_SEC

        val rot = OrientationMath.normalizeQuarterRotation(orientationProvider())
        val (yawUpright, pitchUpright) = mapAngularRatesToUpright(wx, wy, rot)
        val zoom = zoomFactorProvider().coerceAtLeast(1f)

        val dx = (yawUpright * dtSec * zoom) / HORIZ_FOV_RAD
        val dy = (pitchUpright * dtSec * zoom) / VERT_FOV_RAD
        onGyroDelta(dx, dy, dtSec, isSteady, SystemClock.elapsedRealtime())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        internal const val HORIZ_FOV_RAD = 1.2f
        internal const val VERT_FOV_RAD = 1.6f
        internal const val MAX_DT_SEC = 0.2f
        internal const val STEADY_RAD_PER_SEC = 0.08f

        internal fun mapAngularRatesToUpright(wx: Float, wy: Float, rot: Int): Pair<Float, Float> {
            return when (OrientationMath.normalizeQuarterRotation(rot)) {
                90 -> wx to -wy
                180 -> -wy to -wx
                270 -> -wx to wy
                else -> wy to wx
            }
        }
    }
}
