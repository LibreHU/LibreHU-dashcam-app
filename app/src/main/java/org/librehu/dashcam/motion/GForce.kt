package org.librehu.dashcam.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.librehu.dashcam.car.CarLink
import org.librehu.dashcam.car.ValueSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/** Where the G-force comes from. */
enum class GSource {
    /** An accelerometer when there is one, else computed from the speed and the GPS heading. */
    AUTO,

    /** The head unit's own accelerometer (or gyro-backed linear acceleration). */
    INTERNAL,

    /** Another accelerometer seen by Android (USB / Bluetooth HID sensor, « dynamic sensor »). */
    EXTERNAL,

    /** Computed: braking / acceleration from the speed change, cornering from the speed and the heading change. */
    COMPUTED,
}

/** One reading, in g. [lateral] > 0: pushed to the right side of the car; [longitudinal] > 0: pushed forward (braking). */
data class GSample(
    val lateral: Float = 0f,
    val longitudinal: Float = 0f,
    val source: GSource = GSource.COMPUTED,
    val valid: Boolean = false,
)

/** Highest values since the last reset, in g. */
data class GPeaks(
    val left: Float = 0f,
    val right: Float = 0f,
    val braking: Float = 0f,
    val accel: Float = 0f,
)

/**
 * Pure maths of the G-force meter (unit tested). Accelerometer: the gravity measured at calibration (car stopped)
 * gives « up »; the screen's X axis made horizontal is the car's lateral axis; the screen's Z axis made horizontal is
 * the car's length (the screen faces the driver, so Z points backwards). [invert] swaps forward and backward for a
 * screen mounted the other way. All vectors are in screen axes, see [toScreen].
 */
class GMath(
    gravity: FloatArray,
    private val invert: Boolean,
) {
    private val up = norm(gravity)
    private val right = norm(horizontal(floatArrayOf(1f, 0f, 0f)))
    private val back = norm(horizontal(floatArrayOf(0f, 0f, 1f)))

    /** Felt force from raw accelerometer values (m/s², gravity included). */
    fun fromAccelerometer(a: FloatArray): GSample {
        val g = SensorManager.GRAVITY_EARTH
        val lin = floatArrayOf(a[0] - up[0] * g, a[1] - up[1] * g, a[2] - up[2] * g)
        // The body is pushed opposite to the car's acceleration.
        val lateral = -dot(lin, right) / g
        var longitudinal = dot(lin, back) / g
        if (invert) longitudinal = -longitudinal
        return GSample(lateral, longitudinal, valid = true)
    }

    private fun horizontal(v: FloatArray): FloatArray {
        val d = dot(v, up)
        return floatArrayOf(v[0] - d * up[0], v[1] - d * up[1], v[2] - d * up[2])
    }

    companion object {
        fun dot(
            a: FloatArray,
            b: FloatArray,
        ) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

        fun norm(v: FloatArray): FloatArray {
            val l = sqrt(dot(v, v))
            return if (l < 1e-6f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }

        /**
         * Sensor axes to screen axes (X to the right of the picture, Y to its top). Android gives the sensor values in
         * the natural orientation of the device: portrait on many tablets, so X is vertical once they are in landscape.
         * [rotation] is a Surface.ROTATION_* value.
         */
        fun toScreen(
            v: FloatArray,
            rotation: Int,
        ): FloatArray =
            when (rotation) {
                Surface.ROTATION_90 -> floatArrayOf(-v[1], v[0], v[2])
                Surface.ROTATION_180 -> floatArrayOf(-v[0], -v[1], v[2])
                Surface.ROTATION_270 -> floatArrayOf(v[1], -v[0], v[2])
                else -> floatArrayOf(v[0], v[1], v[2])
            }

        /**
         * Felt force from two speed / heading readings: speeds in m/s, headings in degrees (clockwise), [dt] in s.
         * Below 3 m/s the heading of a GPS is noise: cornering is then 0.
         */
        fun computed(
            v0: Float,
            v1: Float,
            heading0: Float?,
            heading1: Float?,
            dt: Float,
        ): GSample {
            if (dt <= 0f) return GSample()
            val g = SensorManager.GRAVITY_EARTH
            val longitudinal = -(v1 - v0) / dt / g
            var lateral = 0f
            if (heading0 != null && heading1 != null && v1 > 3f) {
                var d = heading1 - heading0
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                val yaw = d * PI.toFloat() / 180f / dt
                // Turning right (heading growing) pushes the body to the left.
                lateral = -(v1 * yaw) / g
            }
            return GSample(lateral.coerceIn(-3f, 3f), longitudinal.coerceIn(-3f, 3f), GSource.COMPUTED, true)
        }
    }
}

/**
 * The G-force meter: an accelerometer (internal or external) when chosen and present, else computed from the car's
 * or the GPS speed and the GPS heading. Smoothed, with peaks.
 */
object GForce {
    private val _sample = MutableStateFlow(GSample())
    val sample: StateFlow<GSample> = _sample.asStateFlow()

    private val _peaks = MutableStateFlow(GPeaks())
    val peaks: StateFlow<GPeaks> = _peaks.asStateFlow()

    /** Last accelerometer values, in screen axes (for the calibration). */
    @Volatile
    var lastRaw: FloatArray? = null
        private set

    private var users = 0
    private var sensorManager: SensorManager? = null
    private var display: Display? = null
    private var math: GMath? = null
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var smoothLat = 0f
    private var smoothLon = 0f

    private val listener =
        object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                // An external sensor does not turn with the screen: its own axes are kept.
                val rotation = if (current == GSource.INTERNAL) display?.rotation ?: Surface.ROTATION_0 else Surface.ROTATION_0
                val a = GMath.toScreen(e.values, rotation)
                lastRaw = a
                val m = math ?: return
                val s = m.fromAccelerometer(a)
                smoothLat += (s.lateral - smoothLat) * 0.15f
                smoothLon += (s.longitudinal - smoothLon) * 0.15f
                publish(GSample(smoothLat, smoothLon, current, true))
            }

            override fun onAccuracyChanged(
                sensor: Sensor?,
                accuracy: Int,
            ) = Unit
        }

    private var current = GSource.COMPUTED

    /** Accelerometers Android sees: the default one first, then the others (external / dynamic sensors). */
    fun accelerometers(context: Context): List<Sensor> {
        val sm = context.getSystemService(SensorManager::class.java) ?: return emptyList()
        val all = sm.getSensorList(Sensor.TYPE_ACCELEROMETER) + sm.getDynamicSensorList(Sensor.TYPE_ACCELEROMETER)
        val def = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        return (listOfNotNull(def) + all.filter { it != def }).distinctBy { it.name + it.vendor }
    }

    @Synchronized
    fun start(
        context: Context,
        source: GSource,
        gravity: FloatArray?,
        invert: Boolean,
        carSpeed: ValueSource?,
    ) {
        if (users++ > 0) return
        val sensors = accelerometers(context)
        val sensor =
            when (source) {
                GSource.INTERNAL -> sensors.firstOrNull()
                GSource.EXTERNAL -> sensors.drop(1).firstOrNull()
                GSource.AUTO -> sensors.firstOrNull()
                GSource.COMPUTED -> null
            }
        // Without calibration, assume a screen standing upright (gravity along Y).
        math = GMath(gravity ?: floatArrayOf(0f, SensorManager.GRAVITY_EARTH, 0f), invert)
        if (sensor != null) {
            current = if (sensor == sensors.firstOrNull()) GSource.INTERNAL else GSource.EXTERNAL
            display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            sensorManager = context.getSystemService(SensorManager::class.java)
            sensorManager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            current = GSource.COMPUTED
            job = scope.launch { computeLoop(carSpeed) }
        }
    }

    @Synchronized
    fun stop() {
        if (users == 0 || --users > 0) return
        sensorManager?.unregisterListener(listener)
        sensorManager = null
        display = null
        job?.cancel()
        job = null
    }

    /** Restarts with new settings (racing settings changed). */
    fun restart(
        context: Context,
        source: GSource,
        gravity: FloatArray?,
        invert: Boolean,
        carSpeed: ValueSource?,
    ) {
        synchronized(this) {
            if (users == 0) return
            val n = users
            users = 1
            stop()
            start(context, source, gravity, invert, carSpeed)
            users = n
        }
    }

    fun resetPeaks() {
        _peaks.value = GPeaks()
    }

    private fun publish(s: GSample) {
        _sample.value = s
        val p = _peaks.value
        _peaks.value =
            GPeaks(
                left = maxOf(p.left, s.lateral.coerceAtMost(0f).let(::abs)),
                right = maxOf(p.right, s.lateral.coerceAtLeast(0f)),
                braking = maxOf(p.braking, s.longitudinal.coerceAtLeast(0f)),
                accel = maxOf(p.accel, s.longitudinal.coerceAtMost(0f).let(::abs)),
            )
    }

    private suspend fun computeLoop(carSpeed: ValueSource?) {
        var lastV: Float? = null
        var lastHeading: Float? = null
        var lastAt = 0L
        while (true) {
            kotlinx.coroutines.delay(500)
            val fix: Location? = LocationHub.fix.value
            val car = carSpeed?.let { CarLink.car.value.speedKmh(it) }?.toFloat()?.div(3.6f)
            val v = car ?: fix?.takeIf { it.hasSpeed() }?.speed ?: continue
            val heading = fix?.takeIf { it.hasBearing() && SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 3_000_000_000L }?.bearing
            val now = SystemClock.elapsedRealtime()
            val v0 = lastV
            if (v0 != null && now - lastAt >= 900) {
                val s = GMath.computed(v0, v, lastHeading, heading, (now - lastAt) / 1000f)
                smoothLat += (s.lateral - smoothLat) * 0.5f
                smoothLon += (s.longitudinal - smoothLon) * 0.5f
                publish(GSample(smoothLat, smoothLon, GSource.COMPUTED, true))
                lastV = v
                lastHeading = heading
                lastAt = now
            } else if (v0 == null) {
                lastV = v
                lastHeading = heading
                lastAt = now
            }
        }
    }
}
