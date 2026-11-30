package org.librehu.dashcam.record

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import org.librehu.dashcam.MicChoice
import java.util.concurrent.CopyOnWriteArrayList

/** Receives the sound: 16-bit mono PCM (AVI) and / or AAC frames with their ADTS header (MPEG-TS). */
interface AudioSink {
    /** [pcm] = [length] bytes of 16-bit little-endian mono samples at [AudioHub.RATE], the first one at [ptsUs]. */
    fun pcm(
        pcm: ByteArray,
        length: Int,
        ptsUs: Long,
    ) = Unit

    /** One AAC frame with its 7-byte ADTS header. */
    fun aac(
        adts: ByteArray,
        length: Int,
        ptsUs: Long,
    ) = Unit

    /** Wants AAC frames (else only PCM). */
    val wantsAac: Boolean
}

/**
 * One microphone for every camera: the USB camera's microphone when there is one (or the one chosen), else the head
 * unit's own. Read in 20 ms blocks; timestamps on the System.nanoTime clock (/1000), like the video. AAC-LC 48 kHz mono
 * 96 kbit/s through the hardware encoder, made only when a sink wants it.
 */
object AudioHub {
    const val RATE = 48_000
    private const val TAG = "Dashcam-Audio"
    private const val AAC_BITRATE = 96_000

    private val sinks = CopyOnWriteArrayList<AudioSink>()

    /** Microphone in use (name), or null; [error] when it could not be opened. */
    val device = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)

    @Volatile
    private var running = false
    private var thread: Thread? = null

    fun add(s: AudioSink) {
        sinks.add(s)
    }

    fun remove(s: AudioSink) {
        sinks.remove(s)
    }

    fun allowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** USB microphones Android sees (product names). */
    fun usbInputs(context: Context): List<AudioDeviceInfo> =
        context.getSystemService(AudioManager::class.java)
            ?.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .orEmpty()
            .filter { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }

    @Synchronized
    fun start(
        context: Context,
        choice: MicChoice,
        usbName: String,
    ) {
        if (running || choice == MicChoice.OFF || !allowed(context)) return
        running = true
        val app = context.applicationContext
        thread = Thread({ loop(app, choice, usbName) }, "dashcam-audio").also { it.start() }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.let {
            runCatching { it.join(2000) }
        }
        thread = null
        device.value = null
    }

    @SuppressLint("MissingPermission")
    private fun loop(
        context: Context,
        choice: MicChoice,
        usbName: String,
    ) {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record =
            runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE / 5 * 2))
            }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            error.value = "AudioRecord"
            running = false
            return
        }
        val usb = usbInputs(context)
        val preferred =
            when (choice) {
                MicChoice.AUTO -> usb.firstOrNull()
                MicChoice.USB -> usb.firstOrNull { it.productName?.toString() == usbName } ?: usb.firstOrNull()
                else -> null
            }
        if (preferred != null) record.preferredDevice = preferred
        var encoder: MediaCodec? = null
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                error.value = "startRecording"
                return
            }
            device.value = (record.routedDevice ?: preferred)?.productName?.toString() ?: "MIC"
            error.value = null
            val block = RATE / 50 * 2 // 20 ms
            val buf = ByteArray(block)
            var samples = 0L
            var t0 = -1L
            val info = MediaCodec.BufferInfo()
            val adts = ByteArray(8192)
            while (running) {
                val n = record.read(buf, 0, block)
                if (n <= 0) {
                    if (n < 0) Thread.sleep(20)
                    continue
                }
                if (t0 < 0) t0 = System.nanoTime() / 1000 - n / 2 * 1_000_000L / RATE
                val ptsUs = t0 + samples * 1_000_000L / RATE
                samples += n / 2
                val wantAac = sinks.any { it.wantsAac }
                for (s in sinks) s.pcm(buf, n, ptsUs)
                if (wantAac && encoder == null) encoder = aacEncoder()
                val enc = encoder ?: continue
                val inIndex = enc.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    enc.getInputBuffer(inIndex)?.let {
                        it.clear()
                        it.put(buf, 0, minOf(n, it.remaining()))
                    }
                    enc.queueInputBuffer(inIndex, 0, n, ptsUs, 0)
                }
                while (true) {
                    val out = enc.dequeueOutputBuffer(info, 0)
                    if (out < 0) break
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && info.size + 7 <= adts.size) {
                        val b = enc.getOutputBuffer(out)
                        if (b != null) {
                            b.position(info.offset)
                            b.get(adts, 7, info.size)
                            writeAdtsHeader(adts, info.size + 7)
                            for (s in sinks) if (s.wantsAac) s.aac(adts, info.size + 7, info.presentationTimeUs)
                        }
                    }
                    enc.releaseOutputBuffer(out, false)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "audio", e)
            error.value = e.message ?: e.toString()
        } finally {
            runCatching { record.stop() }
            record.release()
            runCatching { encoder?.stop() }
            encoder?.release()
            device.value = null
            running = false
        }
    }

    private fun aacEncoder(): MediaCodec? =
        runCatching {
            val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1)
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            f.setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        }.onFailure { Log.w(TAG, "AAC encoder", it) }.getOrNull()

    /** ADTS header for AAC-LC, 48 kHz (index 3), mono, [frameLength] bytes including the header. */
    fun writeAdtsHeader(
        b: ByteArray,
        frameLength: Int,
    ) {
        b[0] = 0xFF.toByte()
        b[1] = 0xF1.toByte() // MPEG-4, layer 0, no CRC
        b[2] = ((1 shl 6) or (3 shl 2) or (1 shr 2)).toByte() // AAC LC (2 - 1), 48 kHz, channels high bit
        b[3] = (((1 and 3) shl 6) or (frameLength shr 11)).toByte()
        b[4] = ((frameLength shr 3) and 0xFF).toByte()
        b[5] = (((frameLength and 7) shl 5) or 0x1F).toByte()
        b[6] = 0xFC.toByte()
    }
}
