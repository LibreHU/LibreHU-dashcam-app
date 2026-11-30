package org.librehu.dashcam.record

import java.io.File
import java.io.RandomAccessFile

/**
 * Writes MJPEG frames as they come from a USB camera into an AVI 1.0 file, without re-encoding them: each JPEG is one
 * `00dc` chunk of the `movi` list, then an `idx1` index at the end (Microsoft "AVI RIFF File Reference"). The header
 * is written first with empty counts and fixed by [close] (frame count and frame rate measured over the segment).
 * A file cut by a power loss keeps its frames: [MjpegAviReader] then reads the `movi` chunks one after the other.
 * Kept under 1 GiB per file (AVI 1.0 limit): the recorder starts a new segment before [MAX_BYTES].
 */
class AviWriter(
    val file: File,
    private val width: Int,
    private val height: Int,
) {
    private val raf = RandomAccessFile(file, "rw")
    private var offsets = IntArray(4096)
    private var sizes = IntArray(4096)
    private var maxFrame = 0
    private var firstMs = -1L
    private var lastMs = -1L
    private val padding = ByteArray(1)

    var frames = 0
        private set

    val bytes: Long
        get() = raf.filePointer

    init {
        raf.setLength(0)
        raf.write(header(width, height))
    }

    /** One JPEG ([length] first bytes of [jpeg]) captured at [timeMs] (any monotonic clock, for the frame rate). */
    fun write(
        jpeg: ByteArray,
        length: Int,
        timeMs: Long,
    ) {
        if (frames == offsets.size) {
            offsets = offsets.copyOf(frames * 2)
            sizes = sizes.copyOf(frames * 2)
        }
        val pos = raf.filePointer
        raf.write(int4cc("00dc"))
        raf.write(le32(length))
        raf.write(jpeg, 0, length)
        if (length and 1 == 1) raf.write(padding)
        offsets[frames] = (pos - MOVI_FOURCC).toInt()
        sizes[frames] = length
        if (length > maxFrame) maxFrame = length
        if (firstMs < 0) firstMs = timeMs
        lastMs = timeMs
        frames++
    }

    /** Measured frame rate (frames per second, 30 until two frames are known). */
    fun fps(): Double {
        val span = lastMs - firstMs
        return if (frames < 2 || span <= 0) 30.0 else (frames - 1) * 1000.0 / span
    }

    fun close() {
        try {
            val idxStart = raf.filePointer
            raf.write(int4cc("idx1"))
            raf.write(le32(frames * 16))
            val entry = ByteArray(16)
            for (i in 0 until frames) {
                put4cc(entry, 0, "00dc")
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
            patch(MOVI_LIST_SIZE, (idxStart - MOVI_FOURCC).toInt()) // movi LIST size (from its 'movi' fourcc)
            patch(AVIH + 0, Math.round(1_000_000.0 / fps).toInt()) // dwMicroSecPerFrame
            patch(AVIH + 4, (maxFrame * fps).toInt()) // dwMaxBytesPerSec
            patch(AVIH + 16, frames) // dwTotalFrames
            patch(AVIH + 28, maxFrame) // dwSuggestedBufferSize
            patch(STRH + 20, scale) // dwScale
            patch(STRH + 24, rate) // dwRate
            patch(STRH + 32, frames) // dwLength
            patch(STRH + 36, maxFrame) // dwSuggestedBufferSize
        } finally {
            raf.close()
        }
    }

    private fun patch(
        pos: Long,
        value: Int,
    ) {
        raf.seek(pos)
        raf.write(le32(value))
        raf.seek(raf.length())
    }

    private fun patch(
        pos: Int,
        value: Int,
    ) = patch(pos.toLong(), value)

    companion object {
        /** AVI 1.0 files stay under 1 GiB: a new segment starts before this size. */
        const val MAX_BYTES = 900L * 1024 * 1024
        private const val AVIIF_KEYFRAME = 0x10
        private const val AVIF_HASINDEX = 0x10

        // Layout of the header written by header(): positions of the fields patched by close().
        private const val AVIH = 32 // avih data
        private const val STRH = 108 // strh data
        private const val MOVI_LIST_SIZE = 216
        const val MOVI_FOURCC = 220L
        const val HEADER_BYTES = 224

        fun header(
            width: Int,
            height: Int,
        ): ByteArray {
            val h = ByteArray(HEADER_BYTES)
            put4cc(h, 0, "RIFF")
            put4cc(h, 8, "AVI ")
            put4cc(h, 12, "LIST")
            put32(h, 16, 192)
            put4cc(h, 20, "hdrl")
            put4cc(h, 24, "avih")
            put32(h, 28, 56)
            put32(h, AVIH + 0, 33333)
            put32(h, AVIH + 12, AVIF_HASINDEX)
            put32(h, AVIH + 24, 1) // dwStreams
            put32(h, AVIH + 32, width)
            put32(h, AVIH + 36, height)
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
            put4cc(h, 212, "LIST")
            put4cc(h, 220, "movi")
            return h
        }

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
