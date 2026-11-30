package org.librehu.dashcam

import android.content.Context
import android.content.SharedPreferences

/** The dashcam's settings (one SharedPreferences file). */
class Settings(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("dashcam", Context.MODE_PRIVATE)

    /** `uvc:<port>` for a USB camera, else a Camera2 id; empty = none chosen yet. */
    var camera: String
        get() = p.getString("camera", "") ?: ""
        set(v) = p.edit().putString("camera", v).apply()

    /** Length of a loop segment, in minutes. */
    var segmentMinutes: Int
        get() = p.getInt("segment_minutes", 3)
        set(v) = p.edit().putInt("segment_minutes", v).apply()

    /** Requested picture height: 720 or 1080 (the camera may give another size). */
    var height: Int
        get() = p.getInt("height", 720)
        set(v) = p.edit().putInt("height", v).apply()

    val width: Int
        get() = if (height >= 1080) 1920 else 1280

    /** Space always left free on the volume, in MiB: the oldest loop segments are deleted to keep it. */
    var keepFreeMb: Int
        get() = p.getInt("keep_free_mb", 2048)
        set(v) = p.edit().putInt("keep_free_mb", v).apply()

    /** Index in Context.getExternalFilesDirs (0 = internal storage, then SD cards / USB drives). */
    var volume: Int
        get() = p.getInt("volume", -1)
        set(v) = p.edit().putInt("volume", v).apply()

    /** Starts recording when the head unit starts. */
    var autoStart: Boolean
        get() = p.getBoolean("auto_start", true)
        set(v) = p.edit().putBoolean("auto_start", v).apply()

    /** Keeps recording while the screen is off (standby with the ignition on). */
    var recordScreenOff: Boolean
        get() = p.getBoolean("record_screen_off", false)
        set(v) = p.edit().putBoolean("record_screen_off", v).apply()

    /** Writes the GPS track (.srt subtitles and .gpx) next to each segment. */
    var gps: Boolean
        get() = p.getBoolean("gps", true)
        set(v) = p.edit().putBoolean("gps", v).apply()
}
