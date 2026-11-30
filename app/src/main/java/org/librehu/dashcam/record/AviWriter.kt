package org.librehu.dashcam.record

import java.io.File
import java.io.RandomAccessFile

/**
 * Writes MJPEG frames as they come from a USB camera into an AVI 1.0 file, without re-encoding them: each JPEG is one
 * `00dc` chunk of the `movi` list; with [audioRate] > 0, 16-bit mono PCM sound goes in `01wb` chunks (second stream);
 * then an `idx1` index at the end (Microsoft "AVI RIFF File Reference"). The header is written first with empty counts
 * and fixed by [close] (frame count and frame rate measured over the segment). A file cut by a power loss keeps its
 * frames: [MjpegAviReader] then reads the `movi` chunks one after the other. Kept under 1 GiB per file (AVI 1.0 limit):
 * the recorder starts a new segment before [MAX_BYTES]. Thread-safe (video and sound come from two threads).
 */
class AviWriter(
    val file: File,
    private val width: Int,
    private val height: Int,
    private val audioRate: Int = 0,
) {
    private val raf = RandomAccessFile(file, "rw")
    private val layout = Layout(audioRate > 0)
    private var ids = ByteArray(8192)
    private var offsets = IntArray(8192)
    private var sizes = IntArray(8192)
    private var chunks = 0
    private var maxFrame = 0
    private var firstMs = -1L
    private var lastMs = -1L
    private var audioBytes = 0L
    private val padding = ByteArray(1)

    var frames = 0
        private set

    val bytes: Long
        @Synchronized get() = raf.filePointer

    init {
        raf.setLength(0)
        raf.write(layout.header(width, height, audioRate))
    }

    /** One JPEG ([length] first bytes of [jpeg]) captured at [timeMs] (any monotonic clock, for the frame rate). */
    @Synchronized
    fun write(
        jpeg: ByteArray,
        length: Int,
        timeMs: Long,
    ) {
        chunk(0, "00dc", jpeg, length)
        if (length > maxFrame) maxFrame = length
        if (firstMs < 0) firstMs = timeMs
        lastMs = timeMs
        frames++
    }

    /** Sound: [length] bytes of 16-bit mono PCM at [audioRate]. Ignored before the first picture or without sound. */
    @Synchronized
    fun writeAudio(
        pcm: ByteArray,
        length: Int,
    ) {
        if (audioRate <= 0 || frames == 0) return
        chunk(1, "01wb", pcm, length)
        audioBytes += length
    }

    private fun chunk(
        stream: Int,
        id: String,
        data: ByteArray,
        length: Int,
    ) {
        if (chunks == offsets.size) {
            offsets = offsets.copyOf(chunks * 2)
            sizes = sizes.copyOf(chunks * 2)
            ids = ids.copyOf(chunks * 2)
        }
        val pos = raf.filePointer
        raf.write(int4cc(id))
        raf.write(le32(length))
        raf.write(data, 0, length)
        if (length and 1 == 1) raf.write(padding)
        ids[chunks] = stream.toByte()
        offsets[chunks] = (pos - layout.moviFourcc).toInt()
        sizes[chunks] = length
        chunks++
    }

    /** Measured frame rate (frames per second, 30 until two frames are known). */
    fun fps(): Double {
        val span = lastMs - firstMs
        return if (frames < 2 || span <= 0) 30.0 else (frames - 1) * 1000.0 / span
    }

    /** Duration of the pictures written, in ms. */
    val durationMs: Long
        get() = if (frames < 2) 0 else lastMs - firstMs

    @Synchronized
    fun close() {
        try {
            val idxStart = raf.filePointer
            raf.write(int4cc("idx1"))
            raf.write(le32(chunks * 16))
            val entry = ByteArray(16)
            for (i in 0 until chunks) {
                put4cc(entry, 0, if (ids[i].toInt() == 0) "00dc" else "01wb")
                put32(entry, 4, AVIIF_KEYFRAME)
                put32(entry, 8, offsets[i])
                put32(entry, 12, sizes[i])
                raf.write(entry)
            }
            val end = raf.filePointer
            val fps = fps()
            val scale = 1000
            val rate = Math.round(fps * scale).toInt().coerceAtLeast(1)
            patch(4, (end - 8).toInt()) // RIFF size
            patch(layout.moviListSize, (idxStart - layout.moviFourcc).toInt()) // movi LIST size (from 'movi')
            patch(AVIH + 0, Math.round(1_000_000.0 / fps).toInt()) // dwMicroSecPerFrame
            patch(AVIH + 4, (maxFrame * fps).toInt() + audioRate * 2) // dwMaxBytesPerSec
            patch(AVIH + 16, frames) // dwTotalFrames
            patch(AVIH + 28, maxFrame) // dwSuggestedBufferSize
            patch(STRH + 20, scale) // dwScale
            patch(STRH + 24, rate) // dwRate
            patch(STRH + 32, frames) // dwLength
            patch(STRH + 36, maxFrame) // dwSuggestedBufferSize
            if (audioRate > 0) patch(layout.audioStrh + 32, (audioBytes / 2).toInt()) // dwLength in samples
        } finally {
            raf.close()
        }
    }

    private fun patch(
        pos: Int,
        value: Int,
    ) {
        raf.seek(pos.toLong())
        raf.write(le32(value))
        raf.seek(raf.length())
    }

    /** Positions in the header: one video stream, plus a PCM stream when [audio]. */
    private class Layout(
        val audio: Boolean,
    ) {
        /** hdrl LIST: 'hdrl' + avih chunk (8 + 56) + video strl (8 + 116) [+ audio strl (8 + 94)]. */
        val hdrlSize = 4 + 64 + 124 + (if (audio) 102 else 0)
        val audioStrh = 88 + 124 + 20 // data of the audio strh
        val moviListSize = 20 + hdrlSize + 4
        val moviFourcc = moviListSize + 4L

        fun header(
            width: Int,
            height: Int,
            audioRate: Int,
        ): ByteArray {
            val h = ByteArray(moviFourcc.toInt() + 4)
            put4cc(h, 0, "RIFF")
            put4cc(h, 8, "AVI ")
            put4cc(h, 12, "LIST")
            put32(h, 16, hdrlSize)
            put4cc(h, 20, "hdrl")
            put4cc(h, 24, "avih")
            put32(h, 28, 56)
            put32(h, AVIH + 0, 33333)
            put32(h, AVIH + 12, AVIF_HASINDEX or AVIF_ISINTERLEAVED)
            put32(h, AVIH + 24, if (audio) 2 else 1) // dwStreams
            put32(h, AVIH + 32, width)
            put32(h, AVIH + 36, height)
            // Video stream.
            put4cc(h, 88, "LIST")
            put32(h, 92, 116)
            put4cc(h, 96, "strl")
            put4cc(h, 100, "strh")
            put32(h, 104, 56)
            put4cc(h, STRH + 0, "vids")
            put4cc(h, STRH + 4, "MJPG")
            put32(h, STRH + 20, 1000)
            put32(h, STRH + 24, 30000)
            put32(h, STRH + 40, -1) // dwQuality: default
            put16(h, STRH + 52, width) // rcFrame right
            put16(h, STRH + 54, height) // rcFrame bottom
            put4cc(h, 164, "strf")
            put32(h, 168, 40)
            put32(h, 172, 40) // biSize
            put32(h, 176, width)
            put32(h, 180, height)
            put16(h, 184, 1) // biPlanes
            put16(h, 186, 24) // biBitCount
            put4cc(h, 188, "MJPG")
            put32(h, 192, width * height * 3)
            if (audio) {
                // Audio stream: strh (56) + strf WAVEFORMATEX (18).
                val a = 88 + 124
                put4cc(h, a, "LIST")
                put32(h, a + 4, 94)
                put4cc(h, a + 8, "strl")
                put4cc(h, a + 12, "strh")
                put32(h, a + 16, 56)
                put4cc(h, a + 20, "auds")
                put32(h, a + 20 + 20, 2) // dwScale = block align
                put32(h, a + 20 + 24, audioRate * 2) // dwRate = bytes per second
                put32(h, a + 20 + 36, audioRate / 5) // dwSuggestedBufferSize
                put32(h, a + 20 + 40, -1) // dwQuality
                put32(h, a + 20 + 44, 2) // dwSampleSize
                put4cc(h, a + 76, "strf")
                put32(h, a + 80, 18)
                put16(h, a + 84, 1) // WAVE_FORMAT_PCM
                put16(h, a + 86, 1) // channels
                put32(h, a + 88, audioRate)
                put32(h, a + 92, audioRate * 2) // bytes per second
                put16(h, a + 96, 2) // block align
                put16(h, a + 98, 16) // bits per sample
                put16(h, a + 100, 0) // cbSize
            }
            put4cc(h, moviListSize - 4, "LIST")
            put4cc(h, moviFourcc.toInt(), "movi")
            return h
        }
    }

    companion object {
        /** AVI 1.0 files stay under 1 GiB: a new segment starts before this size. */
        const val MAX_BYTES = 900L * 1024 * 1024
        private const val AVIIF_KEYFRAME = 0x10
        private const val AVIF_HASINDEX = 0x10
        private const val AVIF_ISINTERLEAVED = 0x100

        // Fixed positions of the main header and of the video stream header.
        private const val AVIH = 32 // avih data
        private const val STRH = 108 // video strh data

        /** Bytes read to recognise a file (RIFF header). */
        const val HEADER_BYTES = 224

        fun int4cc(s: String): ByteArray = ByteArray(4) { s[it].code.toByte() }

        fun le32(v: Int): ByteArray = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

        fun put4cc(
            b: ByteArray,
            at: Int,
            s: String,
        ) {
            for (i in 0 until 4) b[at + i] = s[i].code.toByte()
        }

        fun put32(
            b: ByteArray,
            at: Int,
            v: Int,
        ) {
            b[at] = v.toByte()
            b[at + 1] = (v shr 8).toByte()
            b[at + 2] = (v shr 16).toByte()
            b[at + 3] = (v shr 24).toByte()
        }

        fun put16(
            b: ByteArray,
            at: Int,
            v: Int,
        ) {
            b[at] = v.toByte()
            b[at + 1] = (v shr 8).toByte()
        }
    }
}
