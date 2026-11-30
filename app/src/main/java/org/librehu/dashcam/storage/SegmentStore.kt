package org.librehu.dashcam.storage

import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A recorded segment and its side files (.srt / .gpx with the GPS track). */
data class Segment(
    val video: File,
    val protected: Boolean,
) {
    val sidecars: List<File>
        get() = listOf("srt", "gpx").map { File(video.parentFile, video.nameWithoutExtension + "." + it) }.filter { it.exists() }
}

/**
 * Where the videos go: the app's own folder on the chosen volume (`Android/data/org.librehu.dashcam/files/DashCam`,
 * no storage permission needed, also on SD cards and USB drives), `Loop/` for the loop, `Protected/` for the segments
 * kept from deletion. Names = start time, `yyyyMMdd_HHmmss`.
 */
class SegmentStore(private val context: Context, private val volumeIndex: Int) {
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

    fun newSegment(extension: String): File {
        val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        var f = File(loop, "$name.$extension")
        var n = 1
        while (f.exists()) f = File(loop, "${name}_${n++}.$extension")
        return f
    }

    fun list(): List<Segment> {
        val videos = { dir: File, p: Boolean ->
            dir.listFiles().orEmpty().filter { it.extension == "avi" || it.extension == "mp4" }.map { Segment(it, p) }
        }
        return (videos(protectedDir, true) + videos(loop, false)).sortedByDescending { it.video.name }
    }

    /** Moves [video] (and its side files) out of the loop so that it is never deleted. */
    fun protect(video: File) {
        if (!video.exists() || video.parentFile == protectedDir) return
        val seg = Segment(video, false)
        (listOf(video) + seg.sidecars).forEach { it.renameTo(File(protectedDir, it.name)) }
    }

    fun delete(segment: Segment) {
        segment.sidecars.forEach { it.delete() }
        segment.video.delete()
    }

    fun freeBytes(): Long = runCatching { StatFs(root.apply { mkdirs() }.path).availableBytes }.getOrDefault(0L)

    fun totalBytes(): Long = runCatching { StatFs(root.path).totalBytes }.getOrDefault(0L)

    /** Deletes the oldest loop segments (never [keep], never protected ones) until [keepFreeBytes] are free. */
    fun enforce(
        keepFreeBytes: Long,
        keep: File?,
    ): Int {
        var deleted = 0
        val oldestFirst = loop.listFiles().orEmpty().filter { it.extension == "avi" || it.extension == "mp4" }.sortedBy { it.name }
        for (f in oldestFirst) {
            if (freeBytes() >= keepFreeBytes) break
            if (f == keep) continue
            delete(Segment(f, false))
            deleted++
        }
        return deleted
    }

    companion object {
        /** A removable volume (SD card / USB drive) when there is one, else internal storage. */
        fun preferred(dirs: List<File>): File? =
            dirs.firstOrNull { runCatching { Environment.isExternalStorageRemovable(it) }.getOrDefault(false) } ?: dirs.firstOrNull()

        /** Human label of each volume of getExternalFilesDirs (path up to Android/). */
        fun volumes(context: Context): List<Pair<Int, String>> =
            context.getExternalFilesDirs(null).toList().mapIndexedNotNull { i, f ->
                f ?: return@mapIndexedNotNull null
                val removable = runCatching { Environment.isExternalStorageRemovable(f) }.getOrDefault(false)
                val path = f.path.substringBefore("/Android/")
                i to (if (removable) "SD / USB: " else "") + path
            }
    }
}
