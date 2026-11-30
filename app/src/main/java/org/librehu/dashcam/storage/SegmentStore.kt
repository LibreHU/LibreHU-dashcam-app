package org.librehu.dashcam.storage

import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A recorded video and its side files (.srt / .gpx with the GPS track). Name: `<stamp>_<camera>.<ts|avi|mp4>`. */
data class Segment(
    val video: File,
    val protected: Boolean,
) {
    /** Segment start, `yyyyMMdd_HHmmss` (shared by the cameras recording together). */
    val stamp: String
        get() = video.nameWithoutExtension.take(15)

    /** Camera part of the name (empty for v1 files). */
    val camera: String
        get() = video.nameWithoutExtension.drop(16)

    val sidecars: List<File>
        get() = listOf("srt", "gpx").map { File(video.parentFile, video.nameWithoutExtension + "." + it) }.filter { it.exists() }
}

/**
 * Where the videos go: the app's own folder on the chosen volume (`Android/data/org.librehu.dashcam/files/DashCam`,
 * no storage permission needed, also on SD cards and USB drives), `Loop/` for the loop, `Protected/` for the segments
 * kept from deletion.
 */
class SegmentStore(
    private val context: Context,
    private val volumeIndex: Int,
) {
    val root: File
        get() {
            val dirs = context.getExternalFilesDirs(null).filterNotNull()
            val base = dirs.getOrNull(volumeIndex) ?: preferred(dirs) ?: context.filesDir
            return File(base, "DashCam")
        }

    val loop: File
        get() = File(root, "Loop").apply { mkdirs() }

    val protectedDir: File
        get() = File(root, "Protected").apply { mkdirs() }

    /** File of camera [cameraKey] for segment [stamp], in the loop or, for a segment already protected, kept apart. */
    fun file(
        stamp: String,
        cameraKey: String,
        extension: String,
        protected: Boolean = false,
    ): File {
        val dir = if (protected) protectedDir else loop
        var f = File(dir, "${stamp}_$cameraKey.$extension")
        var n = 1
        while (f.exists()) f = File(dir, "${stamp}_$cameraKey-${n++}.$extension")
        return f
    }

    fun list(): List<Segment> {
        val videos = { dir: File, p: Boolean -> dir.listFiles().orEmpty().filter { it.extension in VIDEO }.map { Segment(it, p) } }
        return (videos(protectedDir, true) + videos(loop, false)).sortedByDescending { it.video.name }
    }

    /**
     * Moves every file of segment [stamp] (all cameras, side files too) out of the loop so that it is never deleted.
     * Files still being written keep going: a rename on the same volume keeps the open file.
     */
    fun protect(stamp: String): Int {
        var n = 0
        loop.listFiles().orEmpty().filter { it.name.startsWith(stamp) }.forEach {
            if (it.renameTo(File(protectedDir, it.name))) n++
        }
        return n
    }

    /** Moves [video] (and its side files) back between Loop and Protected. */
    fun toggleProtect(segment: Segment) {
        val to = if (segment.protected) loop else protectedDir
        (listOf(segment.video) + segment.sidecars).forEach { it.renameTo(File(to, it.name)) }
    }

    fun delete(segment: Segment) {
        segment.sidecars.forEach { it.delete() }
        segment.video.delete()
    }

    fun freeBytes(): Long = runCatching { StatFs(root.apply { mkdirs() }.path).availableBytes }.getOrDefault(0L)

    fun totalBytes(): Long = runCatching { StatFs(root.path).totalBytes }.getOrDefault(0L)

    fun loopBytes(): Long = loop.listFiles().orEmpty().sumOf { it.length() }

    fun protectedBytes(): Long = protectedDir.listFiles().orEmpty().sumOf { it.length() }

    /**
     * Deletes the oldest loop segments (all files of a segment together; never segment [keepStamp], never protected
     * ones) until [keepFreeBytes] are free. Returns the number of segments deleted.
     */
    fun enforce(
        keepFreeBytes: Long,
        keepStamp: String?,
    ): Int {
        if (freeBytes() >= keepFreeBytes) return 0
        var deleted = 0
        val byStamp = loop.listFiles().orEmpty().groupBy { it.name.take(15) }.toSortedMap()
        for ((stamp, files) in byStamp) {
            if (freeBytes() >= keepFreeBytes) break
            if (stamp == keepStamp) continue
            files.forEach { it.delete() }
            deleted++
        }
        return deleted
    }

    companion object {
        val VIDEO = setOf("ts", "avi", "mp4")

        fun stamp(time: Long = System.currentTimeMillis()): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date(time))

        /** A removable volume (SD card / USB drive) when there is one, else internal storage. */
        fun preferred(dirs: List<File>): File? =
            dirs.firstOrNull { runCatching { Environment.isExternalStorageRemovable(it) }.getOrDefault(false) } ?: dirs.firstOrNull()

        /** Label of each volume of getExternalFilesDirs: (index, removable, path up to Android/). */
        fun volumes(context: Context): List<Triple<Int, Boolean, String>> =
            context.getExternalFilesDirs(null).toList().mapIndexedNotNull { i, f ->
                f ?: return@mapIndexedNotNull null
                val removable = runCatching { Environment.isExternalStorageRemovable(f) }.getOrDefault(false)
                Triple(i, removable, f.path.substringBefore("/Android/"))
            }
    }
}

/** Storage estimate (pure, unit tested). */
object StorageEstimate {
    /**
     * Seconds of loop the volume can hold: what is free now plus what the loop already uses (it gets reused), minus
     * the space kept free, at [bytesPerSecond] for every camera together. 0 when nothing records.
     */
    fun loopSeconds(
        freeBytes: Long,
        loopBytes: Long,
        keepFreeBytes: Long,
        bytesPerSecond: Long,
    ): Long {
        if (bytesPerSecond <= 0) return 0
        val usable = (freeBytes + loopBytes - keepFreeBytes).coerceAtLeast(0)
        return usable / bytesPerSecond
    }

    /** Bytes per second of one camera: [measured] when known, else from the H.264 bit rate or the MJPEG size. */
    fun cameraRate(
        encode: Boolean,
        bitRate: Int,
        width: Int,
        height: Int,
        fps: Int,
        audio: Boolean,
        measured: Long,
    ): Long {
        if (measured > 0) return measured
        val sound = if (audio) (if (encode) 12_000L else 96_000L) else 0L
        return if (encode) {
            // TS packet headers add about 3 %.
            bitRate / 8L * 103 / 100 + sound
        } else {
            // MJPEG from USB cameras: about 1.5 bits per pixel.
            width.toLong() * height * fps * 3 / 16 + sound
        }
    }
}
