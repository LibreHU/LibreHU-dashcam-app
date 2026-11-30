package org.librehu.dashcam.config

import org.json.JSONArray
import org.json.JSONObject

/** How a camera is written. */
enum class RecordMode {
    /** USB camera only: its MJPEG frames copied as they are into AVI (almost no CPU, big files, text in .srt only). */
    COPY,

    /** H.264 through the GPU and the hardware encoder into MPEG-TS: text drawn into the picture, files 3-5× smaller. */
    ENCODE,
}

/** Bit rate of the H.264 modes, in bits per pixel and frame. */
enum class Quality(val bitsPerPixel: Double) {
    ECO(0.06),
    NORMAL(0.10),
    HIGH(0.15),
}

/**
 * One camera set up by the user. [source] = `uvc:<USB port>` (USB camera, stable while it stays on the same port) or a
 * Camera2 id (`cam2:<id>`); [key] = short name used in the file names.
 */
data class CameraConfig(
    val id: String,
    val name: String,
    val source: String,
    val enabled: Boolean = true,
    val mode: RecordMode = RecordMode.ENCODE,
    val height: Int = 720,
    val fps: Int = 30,
    val quality: Quality = Quality.NORMAL,
    val overlay: Boolean = true,
    val audio: Boolean = true,
    val flip: Boolean = false,
    val mirror: Boolean = false,
) {
    val isUsb: Boolean
        get() = source.startsWith(UVC)

    /** Mode actually used: Camera2 cameras have no MJPEG stream to copy. */
    val effectiveMode: RecordMode
        get() = if (isUsb) mode else RecordMode.ENCODE

    val width: Int
        get() =
            when {
                height >= 1080 -> 1920
                height >= 720 -> 1280
                else -> 640
            }

    /** H.264 bit rate (bits per second). */
    val bitRate: Int
        get() = (width * height * fps * quality.bitsPerPixel).toInt().coerceIn(500_000, 20_000_000)

    /** File name part: letters and digits of [name], else the id. */
    val key: String
        get() = name.filter { it.isLetterOrDigit() }.take(16).ifEmpty { id }

    fun toJson(): JSONObject =
        JSONObject()
            .put("id", id)
            .put("name", name)
            .put("source", source)
            .put("enabled", enabled)
            .put("mode", mode.name)
            .put("height", height)
            .put("fps", fps)
            .put("quality", quality.name)
            .put("overlay", overlay)
            .put("audio", audio)
            .put("flip", flip)
            .put("mirror", mirror)

    companion object {
        const val UVC = "uvc:"
        const val CAM2 = "cam2:"

        fun fromJson(o: JSONObject): CameraConfig =
            CameraConfig(
                id = o.getString("id"),
                name = o.optString("name", o.getString("id")),
                source = o.getString("source"),
                enabled = o.optBoolean("enabled", true),
                mode = runCatching { RecordMode.valueOf(o.optString("mode")) }.getOrDefault(RecordMode.ENCODE),
                height = o.optInt("height", 720),
                fps = o.optInt("fps", 30),
                quality = runCatching { Quality.valueOf(o.optString("quality")) }.getOrDefault(Quality.NORMAL),
                overlay = o.optBoolean("overlay", true),
                audio = o.optBoolean("audio", true),
                flip = o.optBoolean("flip", false),
                mirror = o.optBoolean("mirror", false),
            )

        fun listToJson(list: List<CameraConfig>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(s: String?): List<CameraConfig> {
            if (s.isNullOrBlank()) return emptyList()
            return runCatching {
                val a = JSONArray(s)
                (0 until a.length()).mapNotNull { i -> runCatching { fromJson(a.getJSONObject(i)) }.getOrNull() }
            }.getOrDefault(emptyList())
        }
    }
}
