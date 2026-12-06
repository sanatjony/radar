package uz.signalradar.app.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class CompassTracker(
    context: Context,
    private val onAzimuthChanged: (Int) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val lastAccel = FloatArray(3)
    private val lastMagnet = FloatArray(3)
    private var hasAccel = false
    private var hasMagnet = false

    private var smoothSin = 0.0
    private var smoothCos = 1.0
    private var initialized = false

    var currentAzimuth: Int = 0
        private set

    val isSupported: Boolean
        get() = rotationSensor != null || (accelSensor != null && magnetSensor != null)

    fun start() {
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            accelSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
            magnetSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        var rawAzimuthRad: Double? = null

        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                rawAzimuthRad = orientationAngles[0].toDouble()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, lastAccel, 0, 3)
                hasAccel = true
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, lastMagnet, 0, 3)
                hasMagnet = true
            }
        }

        if (rawAzimuthRad == null && hasAccel && hasMagnet) {
            if (SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, lastMagnet)) {
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                rawAzimuthRad = orientationAngles[0].toDouble()
            }
        }

        val rad = rawAzimuthRad ?: return
        val alpha = 0.22
        if (!initialized) {
            smoothSin = sin(rad)
            smoothCos = cos(rad)
            initialized = true
        } else {
            smoothSin = smoothSin * (1 - alpha) + sin(rad) * alpha
            smoothCos = smoothCos * (1 - alpha) + cos(rad) * alpha
        }

        val deg = ((Math.toDegrees(atan2(smoothSin, smoothCos)).roundToInt()) + 360) % 360
        if (deg != currentAzimuth) {
            currentAzimuth = deg
            onAzimuthChanged(deg)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }
}
