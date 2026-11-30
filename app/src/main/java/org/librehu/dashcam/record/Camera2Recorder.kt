package org.librehu.dashcam.record

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import java.io.File

/**
 * Loop recording of an Android camera (Camera2: built-in or AHD / CVBS cameras exposed by the vendor HAL) into H.264
 * MP4 segments with the hardware encoder. Each segment restarts the recorder (about one second without picture
 * between two segments).
 */
@Suppress("DEPRECATION")
class Camera2Recorder(
    private val context: Context,
    private val cameraId: String,
    private val width: Int,
    private val height: Int,
    private val segmentMs: Long,
    private val listener: RecorderListener,
) : Recorder {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("dashcam-camera2")
    private lateinit var handler: Handler
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    @Volatile
    private var running = false

    override fun start() {
        running = true
        thread.start()
        handler = Handler(thread.looper)
        handler.post { open() }
    }

    override fun stop() {
        running = false
        if (!::handler.isInitialized) return
        handler.post {
            stopSegment()
            runCatching { device?.close() }
            device = null
            thread.quitSafely()
        }
        runCatching { thread.join(3000) }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        try {
            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(d: CameraDevice) {
                        device = d
                        if (running) startSegment() else d.close()
                    }

                    override fun onDisconnected(d: CameraDevice) {
                        d.close()
                        listener.error("camera $cameraId disconnected")
                    }

                    override fun onError(
                        d: CameraDevice,
                        error: Int,
                    ) {
                        d.close()
                        listener.error("camera $cameraId error $error")
                    }
                },
                handler,
            )
        } catch (e: Exception) {
            listener.error(e.message ?: e.toString())
        }
    }

    private fun size(): Size {
        val map = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(MediaRecorder::class.java).orEmpty()
        return sizes.minByOrNull { kotlin.math.abs(it.width * it.height - width * height) } ?: Size(width, height)
    }

    private fun startSegment() {
        val d = device ?: return
        try {
            val s = size()
            val out = listener.newFile("mp4")
            val r =
                MediaRecorder().apply {
                    setVideoSource(MediaRecorder.VideoSource.SURFACE)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                    setVideoSize(s.width, s.height)
                    setVideoFrameRate(30)
                    setVideoEncodingBitRate(if (s.height >= 1080) 12_000_000 else 8_000_000)
                    setOutputFile(out.path)
                    prepare()
                }
            recorder = r
            file = out
            d.createCaptureSession(
                listOf(r.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(cs: CameraCaptureSession) {
                        session = cs
                        try {
                            val req = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(r.surface) }
                            cs.setRepeatingRequest(req.build(), null, handler)
                            r.start()
                            listener.segmentStarted(out)
                            handler.postDelayed({ rotate() }, segmentMs)
                        } catch (e: Exception) {
                            listener.error(e.message ?: e.toString())
                        }
                    }

                    override fun onConfigureFailed(cs: CameraCaptureSession) {
                        listener.error("camera $cameraId: session failed")
                    }
                },
                handler,
            )
        } catch (e: Exception) {
            listener.error(e.message ?: e.toString())
        }
    }

    private fun rotate() {
        stopSegment()
        if (running) startSegment()
    }

    private fun stopSegment() {
        handler.removeCallbacksAndMessages(null)
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
        val r = recorder
        val f = file
        recorder = null
        file = null
        if (r != null) {
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        if (f != null) listener.segmentClosed(f)
    }
}
