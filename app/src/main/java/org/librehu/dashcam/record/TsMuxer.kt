package org.librehu.dashcam.record

import java.io.OutputStream

/**
 * MPEG-2 transport stream writer (ISO/IEC 13818-1) for one H.264 stream and, optionally, one AAC stream (ADTS).
 *
 * Why TS and not MP4: a TS file is a plain sequence of 188-byte packets with no index to write at the end, so a file
 * cut by a power loss (accident) still plays up to its last packet; an MP4 cut before its `moov` box does not play.
 *
 * Layout: PAT (PID 0) and PMT ([PID_PMT]) before every key frame, video PES on [PID_VIDEO] (stream type 0x1B, with the
 * PCR, an access unit delimiter and SPS / PPS before each key frame), audio PES on [PID_AUDIO] (stream type 0x0F,
 * ADTS). Timestamps are 90 kHz values chosen by the caller.
 */
class TsMuxer(
    private val out: OutputStream,
    private val hasAudio: Boolean,
) {
    private val packet = ByteArray(PACKET)
    private val counters = IntArray(3)
    private var pes = ByteArray(256 * 1024)
    private var started = false

    /** Bytes written so far. */
    var bytes = 0L
        private set

    /**
     * One H.264 access unit in Annex B form ([data], [offset], [length]), presented at [pts] (90 kHz). [key]: an IDR
     * frame; [config] (SPS + PPS, Annex B) is written before it.
     */
    fun writeVideo(
        data: ByteArray,
        offset: Int,
        length: Int,
        pts: Long,
        key: Boolean,
        config: ByteArray?,
    ) {
        if (!started && !key) return
        if (key) {
            writePat()
            writePmt()
            started = true
        }
        val cfg = if (key) config else null
        val payload = AUD.size + (cfg?.size ?: 0) + length
        val header = pesHeader(0, STREAM_VIDEO, pts)
        ensure(header.size + payload)
        var p = 0
        System.arraycopy(header, 0, pes, p, header.size)
        p += header.size
        System.arraycopy(AUD, 0, pes, p, AUD.size)
        p += AUD.size
        if (cfg != null) {
            System.arraycopy(cfg, 0, pes, p, cfg.size)
            p += cfg.size
        }
        System.arraycopy(data, offset, pes, p, length)
        p += length
        // PCR a little before the presentation time, on every video PES (at least 25 times a second).
        packetize(PID_VIDEO, pes, p, pcr = (pts - PCR_LEAD).coerceAtLeast(0), randomAccess = key)
    }

    /** One AAC frame with its ADTS header ([data], [offset], [length]), presented at [pts] (90 kHz). */
    fun writeAudio(
        data: ByteArray,
        offset: Int,
        length: Int,
        pts: Long,
    ) {
        if (!hasAudio || !started) return
        val header = pesHeader(length, STREAM_AUDIO, pts)
        ensure(header.size + length)
        System.arraycopy(header, 0, pes, 0, header.size)
        System.arraycopy(data, offset, pes, header.size, length)
        packetize(PID_AUDIO, pes, header.size + length, pcr = null, randomAccess = false)
    }

    private fun ensure(n: Int) {
        if (pes.size < n) pes = ByteArray(n + n / 2)
    }

    private fun counter(pid: Int): Int {
        val i =
            when (pid) {
                PID_VIDEO -> 0
                PID_AUDIO -> 1
                else -> 2
            }
        return counters[i].also { counters[i] = (it + 1) and 0x0F }
    }

    private var patCounter = 0
    private var pmtCounter = 0

    private fun writePat() {
        val s = ByteArray(12)
        s[0] = 0x00 // table_id: program_association_section
        s[1] = 0xB0.toByte() // section_syntax_indicator, '0', reserved, section_length high bits
        s[2] = 13 // section_length (5 + 4 + 4)
        s[3] = 0x00
        s[4] = 0x01 // transport_stream_id
        s[5] = 0xC1.toByte() // reserved, version 0, current_next_indicator
        s[6] = 0x00 // section_number
        s[7] = 0x00 // last_section_number
        s[8] = 0x00
        s[9] = 0x01 // program_number 1
        s[10] = (0xE0 or (PID_PMT shr 8)).toByte()
        s[11] = (PID_PMT and 0xFF).toByte()
        writeSection(0, s, patCounter.also { patCounter = (it + 1) and 0x0F })
    }

    private fun writePmt() {
        val streams = if (hasAudio) 2 else 1
        val sectionLength = 9 + 5 * streams + 4
        val s = ByteArray(3 + sectionLength - 4)
        s[0] = 0x02 // table_id: TS_program_map_section
        s[1] = (0xB0 or (sectionLength shr 8)).toByte()
        s[2] = (sectionLength and 0xFF).toByte()
        s[3] = 0x00
        s[4] = 0x01 // program_number 1
        s[5] = 0xC1.toByte()
        s[6] = 0x00
        s[7] = 0x00
        s[8] = (0xE0 or (PID_VIDEO shr 8)).toByte() // PCR_PID
        s[9] = (PID_VIDEO and 0xFF).toByte()
        s[10] = 0xF0.toByte() // program_info_length 0
        s[11] = 0x00
        var i = 12
        i = stream(s, i, TYPE_H264, PID_VIDEO)
        if (hasAudio) stream(s, i, TYPE_AAC_ADTS, PID_AUDIO)
        writeSection(PID_PMT, s, pmtCounter.also { pmtCounter = (it + 1) and 0x0F })
    }

    private fun stream(
        s: ByteArray,
        at: Int,
        type: Int,
        pid: Int,
    ): Int {
        s[at] = type.toByte()
        s[at + 1] = (0xE0 or (pid shr 8)).toByte()
        s[at + 2] = (pid and 0xFF).toByte()
        s[at + 3] = 0xF0.toByte() // ES_info_length 0
        s[at + 4] = 0x00
        return at + 5
    }

    /** A PSI section in one packet: pointer_field 0, the section, its CRC, 0xFF stuffing. */
    private fun writeSection(
        pid: Int,
        section: ByteArray,
        cc: Int,
    ) {
        val p = packet
        p.fill(0xFF.toByte())
        p[0] = SYNC
        p[1] = (0x40 or (pid shr 8)).toByte()
        p[2] = (pid and 0xFF).toByte()
        p[3] = (0x10 or cc).toByte()
        p[4] = 0x00 // pointer_field
        System.arraycopy(section, 0, p, 5, section.size)
        val crc = crc32(section, 0, section.size)
        var i = 5 + section.size
        p[i++] = (crc ushr 24).toByte()
        p[i++] = (crc ushr 16).toByte()
        p[i++] = (crc ushr 8).toByte()
        p[i] = crc.toByte()
        emit()
    }

    /** Splits a PES into packets: PUSI on the first, adaptation field for the PCR / random access / stuffing. */
    private fun packetize(
        pid: Int,
        data: ByteArray,
        length: Int,
        pcr: Long?,
        randomAccess: Boolean,
    ) {
        var off = 0
        var first = true
        while (off < length) {
            val p = packet
            p[0] = SYNC
            p[1] = ((if (first) 0x40 else 0) or (pid shr 8)).toByte()
            p[2] = (pid and 0xFF).toByte()
            var flags = 0
            var afBody = 0 // adaptation field bytes after its length byte
            val withPcr = first && pcr != null
            if (withPcr) {
                flags = 0x10
                afBody = 7
            }
            if (first && randomAccess) {
                flags = flags or 0x40
                if (afBody == 0) afBody = 1
            }
            var afTotal = if (afBody > 0) 1 + afBody else 0
            var payload = PACKET - 4 - afTotal
            val remaining = length - off
            if (remaining < payload) {
                val stuff = payload - remaining
                if (afTotal == 0) {
                    afTotal = stuff
                    afBody = stuff - 1
                } else {
                    afTotal += stuff
                    afBody += stuff
                }
                payload = remaining
            }
            p[3] = ((if (afTotal > 0) 0x30 else 0x10) or counter(pid)).toByte()
            var i = 4
            if (afTotal > 0) {
                p[i++] = afBody.toByte()
                if (afBody > 0) {
                    val end = i + afBody
                    p[i++] = flags.toByte()
                    if (withPcr) {
                        val base = pcr!! and 0x1FFFFFFFFL
                        p[i++] = (base ushr 25).toByte()
                        p[i++] = (base ushr 17).toByte()
                        p[i++] = (base ushr 9).toByte()
                        p[i++] = (base ushr 1).toByte()
                        p[i++] = (((base and 1L) shl 7) or 0x7EL).toByte() // extension 0
                        p[i++] = 0x00
                    }
                    while (i < end) p[i++] = 0xFF.toByte()
                }
            }
            System.arraycopy(data, off, p, i, payload)
            off += payload
            first = false
            emit()
        }
    }

    private fun emit() {
        out.write(packet)
        bytes += PACKET
    }

    companion object {
        const val PACKET = 188
        const val PID_PMT = 0x1000
        const val PID_VIDEO = 0x0100
        const val PID_AUDIO = 0x0101
        const val STREAM_VIDEO = 0xE0
        const val STREAM_AUDIO = 0xC0
        const val TYPE_H264 = 0x1B
        const val TYPE_AAC_ADTS = 0x0F
        private const val SYNC = 0x47.toByte()
        private const val PCR_LEAD = 9_000L // 100 ms

        /** Access unit delimiter (any slice type). */
        private val AUD = byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte())

        /** PES header with a PTS; [payload] > 0 sets PES_packet_length (0 = unbounded, allowed for video only). */
        fun pesHeader(
            payload: Int,
            streamId: Int,
            pts: Long,
        ): ByteArray {
            val h = ByteArray(14)
            h[0] = 0
            h[1] = 0
            h[2] = 1
            h[3] = streamId.toByte()
            val len = if (payload > 0) payload + 8 else 0
            val l = if (len > 0xFFFF) 0 else len
            h[4] = (l shr 8).toByte()
            h[5] = l.toByte()
            h[6] = 0x80.toByte() // '10', no scrambling, no priority, no alignment, no copyright
            h[7] = 0x80.toByte() // PTS only
            h[8] = 5 // PES_header_data_length
            putPts(h, 9, pts)
            return h
        }

        fun putPts(
            b: ByteArray,
            at: Int,
            ts: Long,
        ) {
            val pts = ts and 0x1FFFFFFFFL
            b[at] = (0x21L or ((pts ushr 29) and 0x0EL)).toByte()
            b[at + 1] = (pts ushr 22).toByte()
            b[at + 2] = (((pts ushr 14) and 0xFEL) or 1L).toByte()
            b[at + 3] = (pts ushr 7).toByte()
            b[at + 4] = (((pts shl 1) and 0xFEL) or 1L).toByte()
        }

        fun readPts(
            b: ByteArray,
            at: Int,
        ): Long =
            ((b[at].toLong() and 0x0E) shl 29) or
                ((b[at + 1].toLong() and 0xFF) shl 22) or
                ((b[at + 2].toLong() and 0xFE) shl 14) or
                ((b[at + 3].toLong() and 0xFF) shl 7) or
                ((b[at + 4].toLong() and 0xFE) ushr 1)

        private val CRC_TABLE =
            IntArray(256) { n ->
                var c = n shl 24
                repeat(8) { c = if (c and 0x80000000.toInt() != 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
                c
            }

        /** CRC-32/MPEG-2 (no reflection, initial 0xFFFFFFFF, no final xor). */
        fun crc32(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            var crc = -1
            for (i in off until off + len) crc = (crc shl 8) xor CRC_TABLE[((crc ushr 24) xor (b[i].toInt() and 0xFF)) and 0xFF]
            return crc
        }
    }
}
