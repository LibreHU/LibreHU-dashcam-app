package org.librehu.dashcam

import android.content.Context
import android.content.SharedPreferences
import org.librehu.dashcam.car.CarValue
import org.librehu.dashcam.car.ValueSource
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.config.OverlayConfig
import org.librehu.dashcam.config.SpeedSource
import org.librehu.dashcam.config.SpeedUnit
import org.librehu.dashcam.motion.GSource

/** Microphone used for the sound of the recordings. */
enum class MicChoice {
    /** The microphone of a USB camera when one is plugged in, else the head unit's own. */
    AUTO,
    BUILTIN,
    USB,
    OFF,
}

/** The dashcam's settings (one SharedPreferences file; cameras and overlay as JSON). */
class Settings(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("dashcam", Context.MODE_PRIVATE)

    var cameras: List<CameraConfig>
        get() = CameraConfig.listFromJson(p.getString("cameras", null))
        set(v) = p.edit().putString("cameras", CameraConfig.listToJson(v)).apply()

    fun camera(id: String): CameraConfig? = cameras.firstOrNull { it.id == id }

    fun saveCamera(c: CameraConfig) {
        val list = cameras
        cameras = if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c
    }

    fun removeCamera(id: String) {
        cameras = cameras.filterNot { it.id == id }
    }

    var overlay: OverlayConfig
        get() = OverlayConfig.fromJson(p.getString("overlay", null))
        set(v) = p.edit().putString("overlay", v.toJson()).apply()

    /** Length of a loop segment, in minutes. */
    var segmentMinutes: Int
        get() = p.getInt("segment_minutes", 3)
        set(v) = p.edit().putInt("segment_minutes", v).apply()

    /** Space always left free on the volume, in MiB: the oldest loop segments are deleted to keep it. */
    var keepFreeMb: Int
        get() = p.getInt("keep_free_mb", 2048)
        set(v) = p.edit().putInt("keep_free_mb", v).apply()

    /** Index in Context.getExternalFilesDirs (0 = internal storage, then SD cards / USB drives); -1 = removable first. */
    var volume: Int
        get() = p.getInt("volume", -1)
        set(v) = p.edit().putInt("volume", v).apply()

    var mic: MicChoice
        get() = runCatching { MicChoice.valueOf(p.getString("mic", "AUTO")!!) }.getOrDefault(MicChoice.AUTO)
        set(v) = p.edit().putString("mic", v.name).apply()

    /** Product name of the USB microphone chosen (MicChoice.USB). */
    var usbMic: String
        get() = p.getString("usb_mic", "") ?: ""
        set(v) = p.edit().putString("usb_mic", v).apply()

    /** Starts recording when the head unit starts. */
    var autoStart: Boolean
        get() = p.getBoolean("auto_start", true)
        set(v) = p.edit().putBoolean("auto_start", v).apply()

    /** Starts recording when the ignition goes on (LibreHU-service). */
    var startOnAcc: Boolean
        get() = p.getBoolean("start_on_acc", true)
        set(v) = p.edit().putBoolean("start_on_acc", v).apply()

    /** Minutes of recording kept after the ignition goes off (0 = stop at once, -1 = never stop). */
    var afterAccMinutes: Int
        get() = p.getInt("after_acc_minutes", 0)
        set(v) = p.edit().putInt("after_acc_minutes", v).apply()

    /** Keeps recording while the screen is off (standby with the ignition on). */
    var recordScreenOff: Boolean
        get() = p.getBoolean("record_screen_off", true)
        set(v) = p.edit().putBoolean("record_screen_off", v).apply()

    /** With root: battery-saving whitelist and background rights, so that Android never stops the recording. */
    var keepAliveRoot: Boolean
        get() = p.getBoolean("keep_alive_root", true)
        set(v) = p.edit().putBoolean("keep_alive_root", v).apply()

    /** Short messages on the screen (camera lost, recording started…). */
    var toasts: Boolean
        get() = p.getBoolean("toasts", true)
        set(v) = p.edit().putBoolean("toasts", v).apply()

    /** Writes the GPS track (.srt subtitles and .gpx) next to each video. */
    var gps: Boolean
        get() = p.getBoolean("gps", true)
        set(v) = p.edit().putBoolean("gps", v).apply()

    /** Recording wanted (survives the process: the watchdog starts it again). */
    var wanted: Boolean
        get() = p.getBoolean("wanted", false)
        set(v) = p.edit().putBoolean("wanted", v).commit().let { }

    // --- Racing ---

    var racingSpeed: SpeedSource
        get() = runCatching { SpeedSource.valueOf(p.getString("racing_speed", "AUTO")!!) }.getOrDefault(SpeedSource.AUTO)
        set(v) = p.edit().putString("racing_speed", v.name).apply()

    var unit: SpeedUnit
        get() = overlay.unit
        set(v) {
            overlay = overlay.copy(unit = v)
        }

    /** Up to six engine values: value and source. */
    var gauges: List<Pair<CarValue, ValueSource>>
        get() =
            (p.getString("gauges", null) ?: "RPM:AUTO,COOLANT:AUTO,THROTTLE:AUTO,BOOST:AUTO")
                .split(',')
                .mapNotNull { e ->
                    val (v, s) = e.split(':').let { it[0] to it.getOrElse(1) { "AUTO" } }
                    val value = runCatching { CarValue.valueOf(v) }.getOrNull() ?: return@mapNotNull null
                    value to runCatching { ValueSource.valueOf(s) }.getOrDefault(ValueSource.AUTO)
                }.take(6)
        set(v) = p.edit().putString("gauges", v.take(6).joinToString(",") { "${it.first.name}:${it.second.name}" }).apply()

    var gSource: GSource
        get() = runCatching { GSource.valueOf(p.getString("g_source", "AUTO")!!) }.getOrDefault(GSource.AUTO)
        set(v) = p.edit().putString("g_source", v.name).apply()

    /** Gravity measured at calibration (x, y, z), null before. */
    var gravity: FloatArray?
        get() = p.getString("gravity", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 3 }?.toFloatArray()
        set(v) = p.edit().putString("gravity", v?.joinToString(",")).apply()

    var gInvert: Boolean
        get() = p.getBoolean("g_invert", false)
        set(v) = p.edit().putBoolean("g_invert", v).apply()

    /** Measured bytes per second of a camera's last segment (storage estimate). */
    fun measuredRate(cameraId: String): Long = p.getLong("rate_$cameraId", 0L)

    fun setMeasuredRate(
        cameraId: String,
        bytesPerSecond: Long,
    ) = p.edit().putLong("rate_$cameraId", bytesPerSecond).apply()

    fun register(l: SharedPreferences.OnSharedPreferenceChangeListener) = p.registerOnSharedPreferenceChangeListener(l)

    fun unregister(l: SharedPreferences.OnSharedPreferenceChangeListener) = p.unregisterOnSharedPreferenceChangeListener(l)

    /** v1 kept one camera in « camera » (uvc:… or a Camera2 id): becomes the first camera of the list. */
    fun migrate() {
        val old = p.getString("camera", null) ?: return
        if (old.isNotEmpty() && cameras.isEmpty()) {
            val source = if (old.startsWith(CameraConfig.UVC)) old else CameraConfig.CAM2 + old
            cameras = listOf(CameraConfig(id = "c1", name = "1", source = source, height = p.getInt("height", 720)))
        }
        p.edit().remove("camera").apply()
    }

    /** New camera id: c1, c2… */
    fun newCameraId(): String {
        val used = cameras.map { it.id }.toSet()
        return generateSequence(1) { it + 1 }.map { "c$it" }.first { it !in used }
    }
}
