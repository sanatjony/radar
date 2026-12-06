package uz.signalradar.app.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tracks the user's walking position (in meters relative to start point 0,0)
 * using hardware STEP_DETECTOR with an automatic accelerometer fallback,
 * combined with the live compass heading.
 */
class WalkTracker(
    context: Context,
    private val getAzimuthDeg: () -> Int,
    private val onPositionMoved: (x: Float, y: Float, stepCount: Int) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val stepSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    var posX: Float = 0f
        private set
    var posY: Float = 0f
        private set
    var stepCount: Int = 0
        private set

    private var isRunning = false
    private var lastStepTimeMs = 0L
    private var gravityFiltered = 9.81f
    private var stepLengthMeters = 0.65f

    fun start() {
        if (isRunning) return
        isRunning = true
        if (stepSensor != null) {
            sensorManager.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_UI)
        }
        // Always register accelerometer as fallback if step sensor isn't firing
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        isRunning = false
        sensorManager.unregisterListener(this)
    }

    fun reset() {
        posX = 0f
        posY = 0f
        stepCount = 0
        lastStepTimeMs = 0L
    }

    fun setPosition(x: Float, y: Float) {
        posX = x
        posY = y
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!isRunning) return
        val now = System.currentTimeMillis()

        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                if (now - lastStepTimeMs > 300L) {
                    lastStepTimeMs = now
                    advanceOneStep()
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                // Only use accelerometer peak detection if hardware step detector hasn't fired recently
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val mag = sqrt(ax * ax + ay * ay + az * az)
                gravityFiltered = gravityFiltered * 0.9f + mag * 0.1f
                val linearPeak = mag - gravityFiltered

                if (linearPeak > 1.75f && now - lastStepTimeMs > 460L) {
                    lastStepTimeMs = now
                    advanceOneStep()
                }
            }
        }
    }

    private fun advanceOneStep() {
        val rad = Math.toRadians(getAzimuthDeg().toDouble())
        // North (0°) is up (-Y), East (90°) is right (+X)
        posX += (sin(rad) * stepLengthMeters).toFloat()
        posY -= (cos(rad) * stepLengthMeters).toFloat()
        stepCount++
        onPositionMoved(posX, posY, stepCount)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }
}
