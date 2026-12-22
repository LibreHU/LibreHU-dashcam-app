package org.librehu.dashcam.record

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.Surface
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.uvc.NativeUvc
import org.librehu.dashcam.uvc.UvcCameras
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * USB camera, « copy » mode: its MJPEG frames go as they are into AVI files (no decoding, no encoding: the head
 * unit's CPU stays free), with the sound as PCM; no text in the picture (the .srt subtitles carry it). A camera that
 * only gives YUYV is converted to JPEG at 10 frames per second. The live preview decodes a few frames a second, only
 * while it is shown.
 */
class CopyRecorder(
    config: CameraConfig,
    host: RecorderHost,
) : CameraRecorder(config, host) {
    @Volatile
    private var writer: AviWriter? = null

    @Volatile
    private var preview: Surface? = null
    private val latest = AtomicReference<ByteArray?>(null)
    private var previewThread: Thread? = null

    private val audioSink =
        object : AudioSink {
            override val wantsAac = false

            override fun pcm(
                pcm: ByteArray,
                length: Int,
                ptsUs: Long,
            ) {
                if (config.audio) writer?.writeAudio(pcm, length)
            }
        }

    override fun attachPreview(surface: Surface?) {
        preview = surface
        if (surface != null && previewThread?.isAlive != true) {
            previewThread = Thread(::previewLoop, "preview-${config.id}").also { it.start() }
        }
    }

    override fun session() {
        val dev = UvcCameras.resolve(config.source) ?: throw CameraException(CamProblem.MISSING, config.source)
        UvcCameras.grantAccess(dev.node)
        val fd = NativeUvc.open(dev.node, config.width, config.height, config.fps)
        if (fd < 0) {
            throw when (-fd) {
                2, 6, 19 -> CameraException(CamProblem.MISSING, "${dev.node}: errno ${-fd}")
                1, 13 -> CameraException(CamProblem.NO_ACCESS, "${dev.node}: errno ${-fd}")
                28 -> CameraException(CamProblem.BANDWIDTH, "${dev.node}: errno ${-fd}")
                16 -> CameraException(CamProblem.BUSY, "${dev.node}: errno ${-fd}")
                else -> CameraException(CamProblem.FAILED, "${dev.node}: errno ${-fd}")
            }
        }
        AudioHub.add(audioSink)
        var fileStamp = ""
        try {
            val fmt = NativeUvc.format(fd)
            val fourcc = fmt[0]
            val w = fmt[1]
            val h = fmt[2]
            update { it.copy(width = w, height = h) }
            var buf = ByteArray(maxOf(4 shl 20, w * h * 2))
            val bitmap = if (fourcc == NativeUvc.YUYV) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) else null
            val jpegOut = ByteArrayOutputStream(1 shl 20)
            var lastYuyv = 0L
            var lastPreview = 0L
            var failures = 0
            var frames = 0
            var since = SystemClock.elapsedRealtime()
            var pictureAt = since
            while (running) {
                val n = NativeUvc.read(fd, buf, bitmap, READ_MS)
                if (n == -11) { // EAGAIN
                    if (SystemClock.elapsedRealtime() - pictureAt > NO_PICTURE_MS) throw CameraException(CamProblem.FAILED, "${dev.node}: no picture")
                    continue
                }
                if (n == -28) { // ENOSPC: bigger JPEG than the buffer
                    buf = ByteArray(buf.size * 2)
                    continue
                }
                if (n < 0) {
                    if (++failures > 20) throw CameraException(CamProblem.MISSING, "${dev.node}: read errno ${-n}")
                    continue
                }
                failures = 0
                val now = SystemClock.elapsedRealtime()
                pictureAt = now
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
                if (current == null || fileStamp != wantedStamp || current.bytes > AviWriter.MAX_BYTES) {
                    fileStamp = wantedStamp
                    current?.let(::close)
                    val f = host.file(fileStamp, config, "avi")
                    current = AviWriter(f, w, h, if (config.audio) AudioHub.RATE else 0)
                    writer = current
                    update { it.copy(state = CamState.RECORDING, problem = CamProblem.NONE, detail = null, file = f.name) }
                }
                current.write(data, len, now)
                if (preview != null && now - lastPreview >= 120) {
                    lastPreview = now
                    latest.set(data.copyOf(len))
                }
                frames++
                if (now - since >= 2000) {
                    val fps = frames * 1000.0 / (now - since)
                    frames = 0
                    since = now
                    update { it.copy(fps = fps) }
                }
            }
        } finally {
            AudioHub.remove(audioSink)
            writer?.let(::close)
            writer = null
            NativeUvc.close(fd)
        }
    }

    private fun close(w: AviWriter) {
        val dur = w.durationMs
        runCatching { w.close() }
        host.closed(w.file, config, w.file.length(), dur)
    }

    /** Draws the latest frame into the preview surface, about 8 times a second. */
    private fun previewLoop() {
        val options = BitmapFactory.Options().apply { inSampleSize = 2 }
        val dst = Rect()
        while (true) {
            val s = preview ?: break
            val jpeg = latest.getAndSet(null)
            if (jpeg == null) {
                try {
                    Thread.sleep(40)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }
            val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: continue
            runCatching {
                if (!s.isValid) return@runCatching
                val c = s.lockCanvas(null)
                try {
                    c.drawColor(Color.BLACK)
                    val scale = minOf(c.width.toFloat() / b.width, c.height.toFloat() / b.height)
                    val w = (b.width * scale).toInt()
                    val h = (b.height * scale).toInt()
                    dst.set((c.width - w) / 2, (c.height - h) / 2, (c.width + w) / 2, (c.height + h) / 2)
                    c.drawBitmap(b, null, dst, null)
                } finally {
                    s.unlockCanvasAndPost(c)
                }
            }
            b.recycle()
        }
    }
}
