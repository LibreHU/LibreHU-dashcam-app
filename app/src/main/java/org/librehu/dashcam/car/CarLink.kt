package org.librehu.dashcam.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.dashcam.R

/** Where a car value comes from. */
enum class ValueSource {
    /** What LibreHU-service combined from every source (CAN box first, then OBD-II). */
    AUTO,

    /** The OBD-II adapter (ELM327). */
    OBD,

    /** The CAN box. */
    CAN,
}

/**
 * Engine and car values offered for the racing screen and the overlay: [role] in LibreHU-service's CAR_DATA broadcast
 * (org.librehu.core.can.CanRoles), [obd] = PID name in its OBD broadcast (org.librehu.core.obd.ObdPid), null when that
 * source does not give it.
 */
enum class CarValue(
    val role: String?,
    val obd: String?,
    val label: Int,
    val unit: String,
    val decimals: Int = 0,
    val max: Double = 100.0,
) {
    RPM("engine.rpm", "RPM", R.string.value_rpm, "rpm", max = 8000.0),
    COOLANT("engine.coolant_temp", "COOLANT_TEMP", R.string.value_coolant, "°C", max = 130.0),
    OIL("engine.oil_temp", "OIL_TEMP", R.string.value_oil, "°C", max = 150.0),
    INTAKE("engine.intake_temp", "INTAKE_TEMP", R.string.value_intake, "°C", max = 80.0),
    THROTTLE("engine.throttle", "THROTTLE", R.string.value_throttle, "%"),
    LOAD("engine.load", "ENGINE_LOAD", R.string.value_load, "%"),
    MAP("engine.map", "INTAKE_PRESSURE", R.string.value_map, "kPa", max = 250.0),
    BOOST(null, null, R.string.value_boost, "bar", 2, 2.0),
    ADVANCE("engine.timing_advance", "TIMING_ADVANCE", R.string.value_advance, "°", 1, 60.0),
    MAF("engine.maf", "MAF", R.string.value_maf, "g/s", 1, 300.0),
    BATTERY("battery.voltage", "MODULE_VOLTAGE", R.string.value_battery, "V", 1, 16.0),
    FUEL_RATE("fuel.rate", "FUEL_RATE", R.string.value_fuel_rate, "L/h", 1, 40.0),
    FUEL_LEVEL("fuel.level", "FUEL_LEVEL", R.string.value_fuel_level, "%"),
    GEAR("gear.current", null, R.string.value_gear, "", max = 8.0),
    STEERING("steering.angle", null, R.string.value_steering, "°", max = 540.0),
    OUTSIDE("outside.temp", "AMBIENT_TEMP", R.string.value_outside, "°C", max = 50.0),
}

/** Values read at one moment. */
data class CarSnapshot(
    /** CAR_DATA: role → value, role → source (`canbox`, `obd`). */
    val roles: Map<String, Double> = emptyMap(),
    val sources: Map<String, String> = emptyMap(),
    /** OBD broadcast: PID name → value. */
    val obd: Map<String, Double> = emptyMap(),
    val rolesAt: Long = 0L,
    val obdAt: Long = 0L,
) {
    private fun fresh(at: Long) = at > 0 && SystemClock.elapsedRealtime() - at < STALE_MS

    /** Speed in km/h from [source], null when it gives none (or nothing for 5 s). */
    fun speedKmh(source: ValueSource): Double? = value("vehicle.speed", "SPEED", source)

    fun value(
        v: CarValue,
        source: ValueSource,
    ): Double? {
        if (v == CarValue.BOOST) {
            val map = value(CarValue.MAP, source) ?: return null
            val baro = value("outside.pressure", "BAROMETRIC", source) ?: 101.3
            return (map - baro) / 100.0
        }
        return value(v.role, v.obd, source)
    }

    private fun value(
        role: String?,
        obdKey: String?,
        source: ValueSource,
    ): Double? {
        val fromRoles = if (role != null && fresh(rolesAt)) roles[role] else null
        val fromObd = if (obdKey != null && fresh(obdAt)) obd[obdKey] else null
        return when (source) {
            ValueSource.AUTO -> fromRoles ?: fromObd
            ValueSource.OBD -> fromObd ?: fromRoles?.takeIf { sources[role] == "obd" }
            ValueSource.CAN -> fromRoles?.takeIf { sources[role] == "canbox" }
        }
    }

    private companion object {
        const val STALE_MS = 5_000L
    }
}

/**
 * Car data from LibreHU-service: ignition ([acc]) and the values of its CAR_DATA (CAN box and OBD-II combined) and OBD
 * broadcasts. The service sends them by name to this app (signed with the LibreHU apps key 2026); the receiver only
 * accepts them from a holder of `org.librehu.permission.VEHICLE` (the service), so no other app can fake them.
 */
object CarLink {
    const val PERMISSION_VEHICLE = "org.librehu.permission.VEHICLE"
    const val ACTION_ACC = "org.librehu.action.ACC"
    const val ACTION_VEHICLE_STATE = "org.librehu.action.VEHICLE_STATE"
    const val ACTION_CAR_DATA = "org.librehu.action.CAR_DATA"
    const val ACTION_OBD = "org.librehu.action.OBD"
    const val ACTION_REVERSE = "org.librehu.action.REVERSE"

    private val _car = MutableStateFlow(CarSnapshot())
    val car: StateFlow<CarSnapshot> = _car.asStateFlow()

    /** Ignition state last reported by the service, null before the first report. */
    val acc = MutableStateFlow<Boolean?>(null)

    /** Reverse gear engaged (the service's rear view may then take a camera away). */
    val reverse = MutableStateFlow(false)

    private var users = 0
    private var receiver: BroadcastReceiver? = null

    /** Starts listening (counted: the service and the screens may both need it). */
    @Synchronized
    fun start(context: Context) {
        if (users++ > 0) return
        val app = context.applicationContext
        val r =
            object : BroadcastReceiver() {
                override fun onReceive(
                    c: Context,
                    i: Intent,
                ) = handle(i)
            }
        receiver = r
        val filter =
            IntentFilter().apply {
                addAction(ACTION_CAR_DATA)
                addAction(ACTION_OBD)
                addAction(ACTION_ACC)
                addAction(ACTION_VEHICLE_STATE)
                addAction(ACTION_REVERSE)
            }
        ContextCompat.registerReceiver(app, r, filter, PERMISSION_VEHICLE, null, ContextCompat.RECEIVER_EXPORTED)
    }

    @Synchronized
    fun stop(context: Context) {
        if (users == 0 || --users > 0) return
        receiver?.let { runCatching { context.applicationContext.unregisterReceiver(it) } }
        receiver = null
    }

    @Suppress("DEPRECATION")
    fun handle(i: Intent) {
        val extras = i.extras ?: return
        when (i.action) {
            ACTION_CAR_DATA -> {
                val roles = HashMap<String, Double>()
                val sources = HashMap<String, String>()
                for (k in extras.keySet()) {
                    when {
                        k.startsWith("role:") -> (extras.get(k) as? Double)?.let { roles[k.substring(5)] = it }
                        k.startsWith("src:") -> extras.getString(k)?.let { sources[k.substring(4)] = it }
                    }
                }
                _car.value = _car.value.copy(roles = roles, sources = sources, rolesAt = SystemClock.elapsedRealtime())
            }
            ACTION_OBD -> {
                val obd = HashMap<String, Double>()
                for (k in extras.keySet()) {
                    if (k.contains(':')) continue
                    (extras.get(k) as? Double)?.let { obd[k] = it }
                }
                _car.value = _car.value.copy(obd = obd, obdAt = SystemClock.elapsedRealtime())
            }
            ACTION_ACC -> acc.value = extras.getBoolean("acc")
            ACTION_VEHICLE_STATE -> {
                acc.value = extras.getBoolean("acc")
                reverse.value = extras.getBoolean("reverse")
            }
            ACTION_REVERSE -> reverse.value = extras.getBoolean("reverse")
        }
    }
}
