package org.librehu.dashcam.record

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.opengl.EGLSurface
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.config.OverlayKind
import org.librehu.dashcam.overlay.OverlayRenderer
import org.librehu.dashcam.record.gl.EglCore
import org.librehu.dashcam.record.gl.FrameRenderer
import org.librehu.dashcam.uvc.NativeUvc
import org.librehu.dashcam.uvc.UvcCameras
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * H.264 recording of one camera: the picture goes through the GPU (flip / mirror, text overlay drawn on top, live
 * preview drawn from the same frame) into the hardware encoder's input surface, then into MPEG-TS files ([TsFile]),
 * with the AAC sound of [AudioHub]. Sources: a Camera2 camera (SurfaceTexture, no copy) or a USB camera (MJPEG frames
 * decoded by Android's JPEG decoder, or YUYV converted in native code).
 */
@SuppressLint("MissingPermission")
class EncodeRecorder(
    private val context: Context,
    config: CameraConfig,
    host: RecorderHost,
) : CameraRecorder(config, host) {
    private var glThread: HandlerThread? = null
    private var gl: Handler? = null
    private var egl: EglCore? = null
    private var renderer: FrameRenderer? = null
    private var encoderSurface: EGLSurface? = null
    private var previewSurface: EGLSurface? = null
    private var previewTarget: Surface? = null
    private var codec: MediaCodec? = null
    private var width = 0
    private var height = 0
    private var frameTex = 0
    private var frameTexAllocated = false
    private var overlayTex = 0
    private var overlayBitmap: Bitmap? = null
    private var overlayRenderer: OverlayRenderer? = null
    private var overlayAt = 0L
    private var overlayUploaded = false
    private var lastDrawNs = 0L
    private var lastPreviewNs = 0L
    private var frameCount = 0
    private var countSince = 0L
    private var texMatrix = FloatArray(16)
    private var external = false

    @Volatile
    private var failure: CameraException? = null
    private var ended = CountDownLatch(1)

    @Volatile
    private var tsFile: TsFile? = null
    private var uvcFd = -1

    private val audioSink =
        object : AudioSink {
            override val wantsAac: Boolean
                get() = config.audio

            override fun aac(
                adts: ByteArray,
                length: Int,
                ptsUs: Long,
            ) {
                tsFile?.audio(adts, length, ptsUs)
            }
        }

    override fun rotate(stamp: String) {
        super.rotate(stamp)
        runCatching { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    override fun attachPreview(surface: Surface?) {
        previewTarget = surface
        gl?.post { setPreview(surface) }
    }

    /** When the camera last sent a picture (Camera2). */
    @Volatile
    private var pictureAt = 0L

    override fun interruptSession() {
        ended.countDown()
    }

    override fun session() {
        failure = null
        ended = CountDownLatch(1)
        if (config.isUsb) uvcSession() else camera2Session()
    }

    // --- Camera2 ---

    private fun camera2Session() {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = config.source.removePrefix(CameraConfig.CAM2)
        val chars =
            runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
                ?: throw CameraException(CamProblem.MISSING, "Camera2 $id")
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: throw CameraException(CamProblem.FAILED, "no stream map")
        val size = pickSize(map.getOutputSizes(SurfaceTexture::class.java).orEmpty().toList(), config.width, config.height)
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        val range = ranges.filter { it.upper <= config.fps }.maxWithOrNull(compareBy({ it.upper }, { it.lower })) ?: ranges.firstOrNull()
        val camThread = HandlerThread("cam-${config.id}").also { it.start() }
        val camHandler = Handler(camThread.looper)
        var device: CameraDevice? = null
        var captureSession: CameraCaptureSession? = null
        var texture: SurfaceTexture? = null
        try {
            startGl(size.width, size.height, external = true)
            val st = glCall { SurfaceTexture(frameTex).apply { setDefaultBufferSize(size.width, size.height) } }
            texture = st
            val startOffset = AtomicReference<Long?>(null)
            pictureAt = SystemClock.elapsedRealtime()
            st.setOnFrameAvailableListener({ t ->
                pictureAt = SystemClock.elapsedRealtime()
                t.updateTexImage()
                t.getTransformMatrix(texMatrix)
                // Camera time may be CLOCK_BOOTTIME: put it on System.nanoTime like the sound.
                val camNs = t.timestamp
                val off = startOffset.get() ?: (System.nanoTime() - camNs).also { startOffset.set(it) }
                drawFrame(camNs + off)
            }, gl)
            val surface = Surface(st)
            val opened = CountDownLatch(1)
            manager.openCamera(
                id,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(d: CameraDevice) {
                        device = d
                        opened.countDown()
                    }

                    override fun onDisconnected(d: CameraDevice) {
                        fail(CameraException(CamProblem.MISSING, "disconnected"))
                        opened.countDown()
                    }

                    override fun onError(
                        d: CameraDevice,
                        error: Int,
                    ) {
                        val busy = error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE || error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE
                        val p = if (busy) CamProblem.BUSY else CamProblem.FAILED
                        fail(CameraException(p, "camera error $error"))
                        opened.countDown()
                    }
                },
                camHandler,
            )
            if (!opened.await(8, TimeUnit.SECONDS)) throw CameraException(CamProblem.FAILED, "open timeout")
            failure?.let { throw it }
            val d = device ?: throw CameraException(CamProblem.FAILED, "not opened")
            @Suppress("DEPRECATION")
            d.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        captureSession = s
                        runCatching {
                            val r = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                            r.addTarget(surface)
                            if (range != null) r.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(range.lower, range.upper))
                            s.setRepeatingRequest(r.build(), null, camHandler)
                        }.onFailure { fail(CameraException(CamProblem.FAILED, it.message ?: "request")) }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        fail(CameraException(CamProblem.FAILED, "session"))
                    }
                },
                camHandler,
            )
            waitUntilEnded()
        } finally {
            runCatching { captureSession?.close() }
            runCatching { device?.close() }
            stopEncoderAndGl { texture?.release() }
            camThread.quitSafely()
        }
    }

    private fun pickSize(
        sizes: List<Size>,
        w: Int,
        h: Int,
    ): Size {
        if (sizes.isEmpty()) return Size(w, h)
        return sizes.minByOrNull { abs(it.width * it.height - w * h) + if (it.width * 9 == it.height * 16) 0 else w * h / 4 }!!
    }

    // --- USB camera ---

    private fun uvcSession() {
        val dev = UvcCameras.resolve(config.source) ?: throw CameraException(CamProblem.MISSING, config.source)
        UvcCameras.grantAccess(dev.node)
        val fd = NativeUvc.open(dev.node, config.width, config.height, config.fps)
        if (fd < 0) throw uvcError(-fd, dev.node)
        uvcFd = fd
        try {
            val fmt = NativeUvc.format(fd)
            val fourcc = fmt[0]
            val w = fmt[1]
            val h = fmt[2]
            startGl(w, h, external = false)
            val free = java.util.concurrent.ArrayBlockingQueue<Bitmap>(2)
            repeat(2) { free.add(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)) }
            val options =
                BitmapFactory.Options().apply {
                    inMutable = true
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            var buf = ByteArray(maxOf(4 shl 20, w * h * 2))
            var failures = 0
            val minIntervalNs = 1_000_000_000L / config.fps.coerceAtLeast(1) * 85 / 100
            var lastNs = 0L
            var pictureAt = SystemClock.elapsedRealtime()
            while (running && ended.count > 0L) {
                val target = free.peek()
                val n = NativeUvc.read(fd, buf, if (fourcc == NativeUvc.YUYV) target else null, READ_MS)
                if (n == -EAGAIN) {
                    if (SystemClock.elapsedRealtime() - pictureAt > NO_PICTURE_MS) throw CameraException(CamProblem.FAILED, "${dev.node}: no picture")
                    continue
                }
                if (n == -ENOSPC) {
                    buf = ByteArray(buf.size * 2)
                    continue
                }
                if (n < 0) {
                    if (++failures > 20) throw uvcError(-n, dev.node)
                    continue
                }
                failures = 0
                pictureAt = SystemClock.elapsedRealtime()
                val now = System.nanoTime()
                if (now - lastNs < minIntervalNs) continue
                val bitmap = free.poll() ?: continue // GPU still busy with both: drop this frame
                if (fourcc == NativeUvc.MJPEG) {
                    options.inBitmap = bitmap
                    val decoded = runCatching { BitmapFactory.decodeByteArray(buf, 0, n, options) }.getOrNull()
                    if (decoded == null) {
                        free.add(bitmap)
                        continue
                    }
                }
                lastNs = now
                gl?.post {
                    renderer?.let { r ->
                        r.upload(frameTex, bitmap, frameTexAllocated)
                        frameTexAllocated = true
                        texMatrix = r.bitmapMatrix.copyOf()
                    }
                    free.add(bitmap)
                    drawFrame(now)
                } ?: free.add(bitmap)
            }
            failure?.let { throw it }
        } finally {
            NativeUvc.close(fd)
            uvcFd = -1
            stopEncoderAndGl {}
        }
    }

    private fun uvcError(
        errno: Int,
        node: String,
    ): CameraException =
        when (errno) {
            ENOENT, ENODEV, ENXIO -> CameraException(CamProblem.MISSING, "$node: errno $errno")
            EACCES, EPERM -> CameraException(CamProblem.NO_ACCESS, "$node: errno $errno")
            ENOSPC -> CameraException(CamProblem.BANDWIDTH, "$node: errno $errno")
            EBUSY -> CameraException(CamProblem.BUSY, "$node: errno $errno")
            else -> CameraException(CamProblem.FAILED, "$node: errno $errno")
        }

    // --- GPU and encoder ---

    private fun startGl(
        w: Int,
        h: Int,
        external: Boolean,
    ) {
        width = w
        height = h
        this.external = external
        val t = HandlerThread("gl-${config.id}").also { it.start() }
        glThread = t
        gl = Handler(t.looper)
        val format =
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, config.bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
        val c =
            try {
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply { configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
            } catch (e: Exception) {
                throw CameraException(CamProblem.ENCODER, e.message ?: "H.264 encoder")
            }
        codec = c
        val input = c.createInputSurface()
        c.start()
        glCall {
            val core = EglCore()
            egl = core
            encoderSurface = core.windowSurface(input)
            core.makeCurrent(encoderSurface!!)
            val r = FrameRenderer()
            renderer = r
            frameTex = r.newTexture(external)
            frameTexAllocated = false
            overlayTex = r.newTexture(false)
            overlayUploaded = false
            overlayBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            overlayRenderer = OverlayRenderer(config.name)
            texMatrix = if (external) FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) } else r.bitmapMatrix.copyOf()
            previewTarget?.let { setPreview(it) }
        }
        AudioHub.add(audioSink)
        val latch = CountDownLatch(1)
        drained = latch
        Thread({ drain(c, latch) }, "enc-${config.id}").start()
        update { it.copy(width = w, height = h) }
    }

    /** Draws the current frame into the encoder (and the preview), on the GL thread. */
    private fun drawFrame(timeNs: Long) {
        val core = egl ?: return
        val r = renderer ?: return
        val enc = encoderSurface ?: return
        val minInterval = 1_000_000_000L / config.fps.coerceAtLeast(1) * 85 / 100
        if (timeNs - lastDrawNs < minInterval) return
        lastDrawNs = timeNs
        refreshOverlay(r)
        val matrix = FrameRenderer.userMatrix(texMatrix, config.flip, config.mirror)
        val withOverlay = config.overlay && overlayUploaded
        try {
            core.makeCurrent(enc)
            r.viewport(width, height, width, height)
            r.drawFrame(frameTex, external, matrix)
            if (withOverlay) r.drawOverlay(overlayTex)
            core.presentationTime(enc, timeNs)
            core.swap(enc)
            val p = previewSurface
            // Preview at 15 frames per second at most.
            if (p != null && timeNs - lastPreviewNs >= 66_000_000L) {
                lastPreviewNs = timeNs
                core.makeCurrent(p)
                val (pw, ph) = core.surfaceSize(p)
                r.viewport(pw, ph, width, height)
                r.drawFrame(frameTex, external, matrix)
                if (withOverlay) r.drawOverlay(overlayTex)
                if (!core.swap(p)) setPreview(null)
            }
        } catch (e: Exception) {
            fail(CameraException(CamProblem.FAILED, "GL: ${e.message}"))
        }
        frameCount++
        val now = System.nanoTime()
        if (countSince == 0L) countSince = now
        if (now - countSince >= 2_000_000_000L) {
            val fps = frameCount * 1e9 / (now - countSince)
            frameCount = 0
            countSince = now
            update { it.copy(fps = fps) }
        }
    }

    private fun refreshOverlay(r: FrameRenderer) {
        if (!config.overlay) return
        val now = System.nanoTime()
        val cfg = host.overlayConfig()
        val fast = cfg.element(OverlayKind.GFORCE).enabled || cfg.element(OverlayKind.ENGINE).enabled
        val period = if (fast) 250_000_000L else 500_000_000L
        if (now - overlayAt < period) return
        overlayAt = now
        val b = overlayBitmap ?: return
        runCatching {
            overlayRenderer?.render(b, cfg, host.overlayValues())
            r.upload(overlayTex, b, overlayUploaded)
            overlayUploaded = true
        }
    }

    private fun setPreview(surface: Surface?) {
        val core = egl ?: return
        previewSurface?.let {
            core.makeNothingCurrent()
            core.release(it)
        }
        previewSurface = null
        if (surface != null && surface.isValid) previewSurface = runCatching { core.windowSurface(surface) }.getOrNull()
    }

    /** Encoder output → MPEG-TS files, a new file at the first key frame of each new segment. */
    private fun drain(
        c: MediaCodec,
        done: CountDownLatch,
    ) {
        val info = MediaCodec.BufferInfo()
        var cfg: ByteArray? = null
        var data = ByteArray(512 * 1024)
        var fileStamp = ""
        try {
            while (true) {
                val idx =
                    try {
                        c.dequeueOutputBuffer(info, 100_000)
                    } catch (e: IllegalStateException) {
                        break
                    }
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    val sps = f.getByteBuffer("csd-0")
                    val pps = f.getByteBuffer("csd-1")
                    if (sps != null) {
                        val a = ByteArray(sps.remaining() + (pps?.remaining() ?: 0))
                        sps.get(a, 0, sps.remaining())
                        pps?.get(a, a.size - pps.remaining(), pps.remaining())
                        cfg = a
                    }
                    continue
                }
                if (idx < 0) continue
                val buf = c.getOutputBuffer(idx)
                if (buf != null && info.size > 0) {
                    if (data.size < info.size) data = ByteArray(info.size + info.size / 2)
                    buf.position(info.offset)
                    buf.get(data, 0, info.size)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        cfg = data.copyOf(info.size)
                    } else {
                        val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                        if (key && (tsFile == null || fileStamp != wantedStamp)) {
                            fileStamp = wantedStamp
                            openFile(fileStamp, info.presentationTimeUs)
                        }
                        tsFile?.video(data, info.size, info.presentationTimeUs, key, cfg)
                    }
                }
                c.releaseOutputBuffer(idx, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } catch (e: Exception) {
            fail(CameraException(CamProblem.FAILED, "encoder: ${e.message}"))
        } finally {
            closeFile()
            done.countDown()
        }
    }

    private var drained = CountDownLatch(1)

    private fun openFile(
        stamp: String,
        firstUs: Long,
    ) {
        closeFile()
        val f = host.file(stamp, config, "ts")
        tsFile = TsFile(f, firstUs, config.audio)
        update { it.copy(state = CamState.RECORDING, problem = CamProblem.NONE, detail = null, file = f.name) }
    }

    private fun closeFile() {
        val t = tsFile ?: return
        tsFile = null
        t.close()
        host.closed(t.file, config, t.bytes, t.durationMs)
    }

    private fun fail(e: CameraException) {
        if (failure == null) failure = e
        ended.countDown()
    }

    private fun waitUntilEnded() {
        while (running && !ended.await(500, TimeUnit.MILLISECONDS)) {
            if (SystemClock.elapsedRealtime() - pictureAt > NO_PICTURE_MS) throw CameraException(CamProblem.FAILED, "no picture")
        }
        failure?.let { throw it }
    }

    private fun stopEncoderAndGl(onGl: () -> Unit) {
        AudioHub.remove(audioSink)
        val c = codec
        codec = null
        if (c != null) {
            runCatching { c.signalEndOfInputStream() }
            drained.await(3, TimeUnit.SECONDS)
            runCatching { c.stop() }
            c.release()
        }
        val h = gl
        if (h != null) {
            runCatching {
                glCall {
                    onGl()
                    renderer?.let { r ->
                        r.deleteTexture(frameTex)
                        r.deleteTexture(overlayTex)
                    }
                    egl?.let { core ->
                        previewSurface?.let { core.release(it) }
                        encoderSurface?.let { core.release(it) }
                        core.release()
                    }
                    previewSurface = null
                    encoderSurface = null
                    renderer = null
                    egl = null
                }
            }
        }
        overlayBitmap?.recycle()
        overlayBitmap = null
        glThread?.quitSafely()
        glThread = null
        gl = null
    }

    /** Runs [block] on the GL thread and waits for it. */
    private fun <T> glCall(block: () -> T): T {
        val h = gl ?: throw CameraException(CamProblem.FAILED, "no GL thread")
        val result = AtomicReference<Any?>()
        val error = AtomicReference<Throwable?>()
        val done = CountDownLatch(1)
        h.post {
            try {
                result.set(block())
            } catch (t: Throwable) {
                error.set(t)
            } finally {
                done.countDown()
            }
        }
        if (!done.await(10, TimeUnit.SECONDS)) throw CameraException(CamProblem.FAILED, "GL timeout")
        error.get()?.let { throw CameraException(CamProblem.FAILED, "GL: ${it.message}") }
        @Suppress("UNCHECKED_CAST")
        return result.get() as T
    }

    private companion object {
        const val EPERM = 1
        const val ENOENT = 2
        const val ENXIO = 6
        const val EAGAIN = 11
        const val EACCES = 13
        const val EBUSY = 16
        const val ENODEV = 19
        const val ENOSPC = 28
    }
}
