package org.librehu.dashcam.record

import android.util.Log
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.config.OverlayConfig
import org.librehu.dashcam.overlay.OverlayValues
import java.io.File
import java.io.FileOutputStream

enum class CamState { STARTING, RECORDING, WAITING, STOPPED }

/** Why a camera does not record (shown on its tile, and as a toast). */
enum class CamProblem { NONE, MISSING, NO_ACCESS, BANDWIDTH, ENCODER, BUSY, FAILED }

data class CamStatus(
    val state: CamState = CamState.STOPPED,
    val problem: CamProblem = CamProblem.NONE,
    val detail: String? = null,
    val file: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
)

/** What a recorder needs from the recording service. */
interface RecorderHost {
    /** Name of the current segment (`yyyyMMdd_HHmmss`), shared by every camera. */
    val stamp: String

    /** New file of [camera] for segment [stamp] in the loop folder. */
    fun file(
        stamp: String,
        camera: CameraConfig,
        extension: String,
    ): File

    /** A file is finished: [bytes] written over [durationMs]. */
    fun closed(
        file: File,
        camera: CameraConfig,
        bytes: Long,
        durationMs: Long,
    )

    fun overlayConfig(): OverlayConfig

    fun overlayValues(): OverlayValues

    /** A camera stopped recording or came back (for the toasts). */
    fun statusChanged(
        camera: CameraConfig,
        status: CamStatus,
    )
}

/** A camera that sends no picture for this long is opened again (some USB cameras freeze without any error). */
const val NO_PICTURE_MS = 10_000L

/** One wait for a picture of a USB camera: short, stopping the recording waits for its end. */
const val READ_MS = 250

/** Thrown by a session that cannot go on; [problem] is shown to the user. */
class CameraException(
    val problem: CamProblem,
    message: String,
) : Exception(message)

/**
 * One camera recording in a loop: runs [session] on its own thread and, when the camera goes away (unplugged, taken by
 * the rear view, error), tries again every few seconds until stopped. A new segment starts at [rotate].
 */
abstract class CameraRecorder(
    val config: CameraConfig,
    protected val host: RecorderHost,
) {
    private val _status = MutableStateFlow(CamStatus())
    val status: StateFlow<CamStatus> = _status.asStateFlow()

    @Volatile
    protected var running = false
    private var thread: Thread? = null

    /** Segment the next file belongs to (set by [rotate], read by the session at its next key frame). */
    @Volatile
    protected var wantedStamp: String = ""

    fun start() {
        if (running) return
        running = true
        wantedStamp = host.stamp
        thread = Thread(::loop, "dashcam-${config.id}").also { it.start() }
    }

    /** Asks the session to end without waiting for it: every camera is told first, then [stop] waits for each. */
    fun requestStop() {
        running = false
        interruptSession()
        thread?.interrupt()
    }

    fun stop() {
        requestStop()
        thread?.let { runCatching { it.join(5000) } }
        thread = null
        setStatus(CamStatus(CamState.STOPPED))
    }

    /** The next files belong to segment [stamp]. */
    open fun rotate(stamp: String) {
        wantedStamp = stamp
    }

    /** Live picture of this camera into [surface] (null = none). */
    abstract fun attachPreview(surface: Surface?)

    /** Records until the camera fails or [running] goes false; throws [CameraException] on a known problem. */
    protected abstract fun session()

    /** Unblocks [session] when stopping. */
    protected open fun interruptSession() = Unit

    protected fun setStatus(s: CamStatus) {
        val old = _status.value
        _status.value = s
        if (old.state != s.state || old.problem != s.problem) host.statusChanged(config, s)
    }

    protected fun update(block: (CamStatus) -> CamStatus) = setStatus(block(_status.value))

    private fun loop() {
        var delayMs = 1000L
        while (running) {
            setStatus(_status.value.copy(state = CamState.STARTING))
            try {
                session()
                delayMs = 1000L
            } catch (e: CameraException) {
                Log.w(TAG, "${config.name}: ${e.message}")
                setStatus(CamStatus(CamState.WAITING, e.problem, e.message))
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.w(TAG, "${config.name}", e)
                setStatus(CamStatus(CamState.WAITING, CamProblem.FAILED, e.message ?: e.toString()))
            }
            if (!running) break
            try {
                Thread.sleep(delayMs)
            } catch (_: InterruptedException) {
                break
            }
            delayMs = (delayMs * 2).coerceAtMost(10_000L)
        }
    }

    companion object {
        const val TAG = "Dashcam"
    }
}

/**
 * Current MPEG-TS file of an H.264 recorder: opened at a key frame, timestamps made relative to the file's first
 * picture (so they never wrap inside a file), written to disk and synced every 2 s so that a power cut loses at most
 * that. Video comes from the encoder thread, sound from the audio thread.
 */
class TsFile(
    val file: File,
    private val firstVideoUs: Long,
    audio: Boolean,
) {
    private val stream = FileOutputStream(file)
    private val buffered = java.io.BufferedOutputStream(stream, 256 * 1024)
    private val muxer = TsMuxer(buffered, audio)
    private var lastSync = System.nanoTime()
    var lastVideoUs = firstVideoUs
        private set

    val bytes: Long
        get() = muxer.bytes

    private fun pts(us: Long) = (us - firstVideoUs) * 9 / 100 + OFFSET_90K

    @Synchronized
    fun video(
        data: ByteArray,
        length: Int,
        us: Long,
        key: Boolean,
        config: ByteArray?,
    ) {
        muxer.writeVideo(data, 0, length, pts(us), key, config)
        lastVideoUs = us
        syncIfDue()
    }

    @Synchronized
    fun audio(
        adts: ByteArray,
        length: Int,
        us: Long,
    ) {
        if (us < firstVideoUs - 1_000_000L) return
        muxer.writeAudio(adts, 0, length, pts(us))
    }

    private fun syncIfDue() {
        val now = System.nanoTime()
        if (now - lastSync < 2_000_000_000L) return
        lastSync = now
        buffered.flush()
        runCatching { stream.fd.sync() }
    }

    @Synchronized
    fun close() {
        runCatching {
            buffered.flush()
            stream.fd.sync()
        }
        runCatching { buffered.close() }
    }

    val durationMs: Long
        get() = (lastVideoUs - firstVideoUs) / 1000

    private companion object {
        /** 1.4 s: sound slightly earlier than the first picture keeps a positive timestamp. */
        const val OFFSET_90K = 126_000L
    }
}
