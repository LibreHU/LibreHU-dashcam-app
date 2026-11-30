package org.librehu.dashcam.gps

import android.location.Location
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * GPS track of one segment, written next to the video: `.srt` subtitles (date, speed, position, one line per second,
 * shown by most players) and `.gpx` (route for maps). Nothing is drawn into the video itself (MJPEG frames are kept
 * as the camera made them).
 */
class TrackLogger(video: File) {
    private val start = System.currentTimeMillis()
    private val srt = FileWriter(File(video.parentFile, video.nameWithoutExtension + ".srt"))
    private val gpxFile = File(video.parentFile, video.nameWithoutExtension + ".gpx")
    private val gpx = StringBuilder()
    private var index = 1
    private val day = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** One line per second: [location] = last fix (null = no fix yet). */
    fun tick(location: Location?) {
        val now = System.currentTimeMillis()
        val from = now - start
        val text =
            buildString {
                append(day.format(Date(now)))
                if (location != null) {
                    append("  ")
                    append(if (location.hasSpeed()) "${(location.speed * 3.6f).toInt()} km/h" else "-- km/h")
                    append(String.format(Locale.ROOT, "  %.5f, %.5f", location.latitude, location.longitude))
                }
            }
        srt.write("${index++}\n${stamp(from)} --> ${stamp(from + 1000)}\n$text\n\n")
        srt.flush()
        if (location != null) {
            gpx.append(
                String.format(
                    Locale.ROOT,
                    "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>%s</time>%s</trkpt>\n",
                    location.latitude,
                    location.longitude,
                    iso.format(Date(location.time)),
                    if (location.hasSpeed()) String.format(Locale.ROOT, "<speed>%.2f</speed>", location.speed) else "",
                ),
            )
        }
    }

    fun close() {
        runCatching { srt.close() }
        if (gpx.isNotEmpty()) {
            runCatching {
                gpxFile.writeText(
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                        "<gpx version=\"1.1\" creator=\"LibreHU Dashcam\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" +
                        "<trk><name>${gpxFile.nameWithoutExtension}</name><trkseg>\n$gpx</trkseg></trk></gpx>\n",
                )
            }
        }
    }

    private fun stamp(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms / 60_000 % 60
        val s = ms / 1000 % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", h, m, s, ms % 1000)
    }
}
