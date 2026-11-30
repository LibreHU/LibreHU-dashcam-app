package org.librehu.dashcam.record

import android.graphics.Bitmap
import android.os.SystemClock
import org.librehu.dashcam.uvc.NativeUvc
import org.librehu.dashcam.uvc.UvcCameras
import org.librehu.dashcam.uvc.UvcDevice
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Loop recording of a USB camera: MJPEG frames copied as they are into AVI segments (no decoding, no encoding: the
 * CPU of the head unit stays free). A camera that only gives YUYV is converted to JPEG at 10 frames per second.
 */
class UvcRecorder(
    private val device: UvcDevice,
    private val width: Int,
    private val height: Int,
    private val segmentMs: Long,
    private val listener: RecorderListener,
) : Recorder {
    @Volatile
    private var running = false
    private var thread: Thread? = null

    override fun start() {
        running = true
        thread = Thread(::loop, "dashcam-uvc").also { it.start() }
    }

    override fun stop() {
        running = false
        thread?.let {
            it.interrupt()
            runCatching { it.join(3000) }
        }
        thread = null
    }

    private fun loop() {
        UvcCameras.grantAccess(device.node)
        val fd = NativeUvc.open(device.node, width, height, 30)
        if (fd < 0) {
            listener.error("${device.node}: errno ${-fd}")
            return
        }
        var writer: AviWriter? = null
        try {
            val fmt = NativeUvc.format(fd)
            val fourcc = fmt[0]
            val w = fmt[1]
            val h = fmt[2]
            var buf = ByteArray(maxOf(4 shl 20, w * h * 2))
            val bitmap = if (fourcc == NativeUvc.YUYV) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) else null
            val jpegOut = ByteArrayOutputStream(1 shl 20)
            var segStart = 0L
            var lastPreview = 0L
            var lastYuyv = 0L
            var failures = 0
            while (running) {
                val n = NativeUvc.read(fd, buf, bitmap, 1000)
                if (n == -EAGAIN) continue
                if (n == -ENOSPC) {
                    buf = ByteArray(buf.size * 2)
                    continue
                }
                if (n < 0) {
                    if (++failures > 20) {
                        listener.error("${device.node}: read errno ${-n}")
                        break
                    }
                    continue
                }
                failures = 0
                val now = SystemClock.elapsedRealtime()
                val data: ByteArray
                val len: Int
                if (fourcc == NativeUvc.MJPEG) {
                    data = buf
                    len = n
                } else {
                    if (now - lastYuyv < 100) continue
                    lastYuyv = now
                    jpegOut.reset()
                    bitmap?.compress(Bitmap.CompressFormat.JPEG, 85, jpegOut)
                    data = jpegOut.toByteArray()
                    len = data.size
                }
                var current = writer
                if (current == null || now - segStart >= segmentMs || current.bytes > AviWriter.MAX_BYTES) {
                    current?.let { close(it) }
                    val file = listener.newFile("avi")
                    current = AviWriter(file, w, h)
                    writer = current
                    segStart = now
                    listener.segmentStarted(file)
                }
                current.write(data, len, now)
                if (now - lastPreview >= 200) {
                    lastPreview = now
                    listener.preview(data.copyOf(len))
                }
            }
        } catch (e: Exception) {
            listener.error(e.message ?: e.toString())
        } finally {
            writer?.let { close(it) }
            NativeUvc.close(fd)
        }
    }

    private fun close(w: AviWriter) {
        val file: File = w.file
        runCatching { w.close() }
        listener.segmentClosed(file)
    }

    private companion object {
        const val EAGAIN = 11
        const val ENOSPC = 28
    }
}
