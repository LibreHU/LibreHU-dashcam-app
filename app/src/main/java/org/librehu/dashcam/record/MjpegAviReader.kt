package org.librehu.dashcam.record

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Reads the JPEG frames of an MJPEG AVI written by [AviWriter] (or by another dashcam). The frame list comes from the
 * `movi` chunks themselves, read one after the other, so a file without its index (power cut while recording) still
 * plays. The frame rate comes from the `avih` header when it was finalised, else 30.
 */
class MjpegAviReader(file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val positions = ArrayList<Long>()
    private val lengths = ArrayList<Int>()
    private val audioPositions = ArrayList<Long>()
    private val audioLengths = ArrayList<Int>()

    /** Sample rate of the 16-bit mono PCM sound (stream `01wb`), 0 without sound. */
    var audioRate = 0
        private set

    val fps: Double
    val width: Int
    val height: Int

    init {
        val head = ByteArray(AviWriter.HEADER_BYTES)
        raf.seek(0)
        val n = raf.read(head)
        require(n >= 12 && fourcc(head, 0) == "RIFF" && fourcc(head, 8) == "AVI ") { "not an AVI file" }
        var micro = 0
        var w = 0
        var h = 0
        var pos = 12L
        var moviData = -1L
        var moviEnd = raf.length()
        // Top level: LIST hdrl, LIST movi, idx1, JUNK… (sizes may be 0 in an unfinished file).
        while (pos + 12 <= raf.length() && moviData < 0) {
            val id = readFourcc(pos)
            val size = readInt(pos + 4).toLong() and 0xffffffffL
            if (id == "LIST") {
                val type = readFourcc(pos + 8)
                if (type == "movi") {
                    moviData = pos + 12
                    if (size > 4) moviEnd = minOf(raf.length(), pos + 8 + size)
                } else if (type == "hdrl") {
                    // avih is the first chunk of hdrl.
                    if (readFourcc(pos + 12) == "avih") {
                        micro = readInt(pos + 20)
                        w = readInt(pos + 20 + 32)
                        h = readInt(pos + 20 + 36)
                    }
                    readAudioFormat(pos + 12, pos + 8 + size)
                    pos += 8 + size + (size and 1)
                } else {
                    pos += 8 + size + (size and 1)
                }
            } else {
                if (size == 0L) break
                pos += 8 + size + (size and 1)
            }
        }
        fps = if (micro in 1000..1_000_000) 1_000_000.0 / micro else 30.0
        width = w
        height = h
        if (moviData > 0) scan(moviData, moviEnd)
    }

    private fun scan(
        start: Long,
        end: Long,
    ) {
        var pos = start
        val len = raf.length()
        while (pos + 8 <= end && pos + 8 <= len) {
            val id = readFourcc(pos)
            val size = readInt(pos + 4).toLong() and 0xffffffffL
            if (id.length == 4 && (id.endsWith("dc") || id.endsWith("db"))) {
                if (pos + 8 + size > len) break // last frame cut by a power loss
                positions.add(pos + 8)
                lengths.add(size.toInt())
            } else if (id.length == 4 && id.endsWith("wb")) {
                if (pos + 8 + size > len) break
                audioPositions.add(pos + 8)
                audioLengths.add(size.toInt())
            } else if (id == "idx1" || size == 0L && id != "LIST") {
                break
            }
            pos += 8 + size + (size and 1)
        }
    }

    val frameCount: Int
        get() = positions.size

    /** Sound chunks (positions in the file, lengths in bytes). */
    val audioChunks: Int
        get() = audioPositions.size

    fun audioChunk(index: Int): ByteArray {
        val b = ByteArray(audioLengths[index])
        synchronized(raf) {
            raf.seek(audioPositions[index])
            raf.readFully(b)
        }
        return b
    }

    fun audioChunkLength(index: Int) = audioLengths[index]

    /** `strl` lists inside hdrl: the `auds` one gives the PCM sample rate (WAVEFORMATEX). */
    private fun readAudioFormat(
        start: Long,
        end: Long,
    ) {
        var p = start
        while (p + 12 <= end) {
            val id = readFourcc(p)
            val size = readInt(p + 4).toLong() and 0xffffffffL
            if (id == "LIST" && readFourcc(p + 8) == "strl" && readFourcc(p + 12) == "strh" && readFourcc(p + 20) == "auds") {
                val strhSize = readInt(p + 16).toLong()
                val strf = p + 20 + strhSize
                if (readFourcc(strf) == "strf") audioRate = readInt(strf + 8 + 4)
            }
            if (size == 0L) break
            p += 8 + size + (size and 1)
        }
    }

    /** Reads frame [index] into [buffer] (grown when too small); returns the buffer and the JPEG length. */
    fun frame(
        index: Int,
        buffer: ByteArray,
    ): Pair<ByteArray, Int> {
        val n = lengths[index]
        val out = if (buffer.size >= n) buffer else ByteArray(n)
        synchronized(raf) {
            raf.seek(positions[index])
            raf.readFully(out, 0, n)
        }
        return out to n
    }

    override fun close() = raf.close()

    private fun readFourcc(at: Long): String {
        val b = ByteArray(4)
        raf.seek(at)
        raf.readFully(b)
        return fourcc(b, 0)
    }

    private fun readInt(at: Long): Int {
        val b = ByteArray(4)
        raf.seek(at)
        raf.readFully(b)
        return (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8) or ((b[2].toInt() and 0xff) shl 16) or ((b[3].toInt() and 0xff) shl 24)
    }

    private fun fourcc(
        b: ByteArray,
        at: Int,
    ): String = String(CharArray(4) { (b[at + it].toInt() and 0xff).toChar() })
}
