package org.librehu.dashcam.gps

import android.location.Location
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Track of one video, written next to it while recording: `.srt` subtitles (one line per second: date, speed,
 * position, engine values, text — what the overlay shows, read by most players, the only text of MJPEG copies) and
 * `.gpx` (route for maps). Both files stay open: when the segment is protected (moved to `Protected/`), the writes
 * follow the renamed files.
 */
class TrackLogger(
    video: File,
    gpx: Boolean,
) {
    private val start = System.currentTimeMillis()
    private val srt = FileWriter(File(video.parentFile, video.nameWithoutExtension + ".srt"))
    private val track = if (gpx) FileWriter(File(video.parentFile, video.nameWithoutExtension + ".gpx")) else null
    private var index = 1
    private var points = 0
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    init {
        track?.write(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<gpx version=\"1.1\" creator=\"LibreHU Dashcam\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" +
                "<trk><name>${video.nameWithoutExtension}</name><trkseg>\n",
        )
    }

    /** One subtitle [line] per second; [location] = last fix (null = no fix yet). */
    fun tick(
        location: Location?,
        line: String,
    ) {
        val from = System.currentTimeMillis() - start
        runCatching {
            srt.write("${index++}\n${stamp(from)} --> ${stamp(from + 1000)}\n$line\n\n")
            srt.flush()
        }
        val t = track ?: return
        if (location == null) return
        runCatching {
            t.write(
                String.format(
                    Locale.ROOT,
                    "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>%s</time>%s</trkpt>\n",
                    location.latitude,
                    location.longitude,
                    iso.format(Date(location.time)),
                    if (location.hasSpeed()) String.format(Locale.ROOT, "<speed>%.2f</speed>", location.speed) else "",
                ),
            )
            if (++points % 10 == 0) t.flush()
        }
    }

    fun close() {
        runCatching { srt.close() }
        runCatching {
            track?.write("</trkseg></trk></gpx>\n")
            track?.close()
        }
    }

    private fun stamp(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms / 60_000 % 60
        val s = ms / 1000 % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", h, m, s, ms % 1000)
    }
}
