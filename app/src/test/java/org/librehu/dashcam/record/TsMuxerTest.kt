package org.librehu.dashcam.record

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Writes video and audio, then reads the stream back as a demuxer would. */
class TsMuxerTest {
    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0, 0x1F, 0, 0, 0, 1, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte())

    private fun frame(
        n: Int,
        size: Int,
    ) = ByteArray(size) { i -> if (i < 4) (if (i == 3) 1 else 0).toByte() else ((n * 31 + i) and 0xFF).toByte() }

    @Test
    fun packetsPsiCountersAndPayloads() {
        val out = ByteArrayOutputStream()
        val ts = TsMuxer(out, hasAudio = true)
        // Audio before the first key frame is dropped (a file starts with a picture).
        ts.writeAudio(ByteArray(50), 0, 50, 1000)
        ts.writeVideo(frame(9, 300), 0, 300, 5000, key = false, config = null)
        assertEquals(0, out.size())
        val frames = listOf(frame(0, 5000), frame(1, 183), frame(2, 184), frame(3, 1), frame(4, 20000))
        val audio = ByteArray(371) { (it * 7).toByte() }
        frames.forEachIndexed { i, f ->
            ts.writeVideo(f, 0, f.size, 90_000L + i * 3000L, key = i == 0 || i == 4, config = config)
            ts.writeAudio(audio, 0, audio.size, 90_000L + i * 3000L + 100)
        }
        val bytes = out.toByteArray()
        assertEquals(0, bytes.size % TsMuxer.PACKET)
        assertEquals(bytes.size.toLong(), ts.bytes)

        val pesByPid = HashMap<Int, MutableList<ByteArrayOutputStream>>()
        val lastCc = HashMap<Int, Int>()
        var pats = 0
        var pmts = 0
        for (p in 0 until bytes.size / TsMuxer.PACKET) {
            val o = p * TsMuxer.PACKET
            assertEquals(0x47, bytes[o].toInt() and 0xFF)
            val pusi = bytes[o + 1].toInt() and 0x40 != 0
            val pid = ((bytes[o + 1].toInt() and 0x1F) shl 8) or (bytes[o + 2].toInt() and 0xFF)
            val afc = (bytes[o + 3].toInt() shr 4) and 3
            val cc = bytes[o + 3].toInt() and 0x0F
            lastCc[pid]?.let { assertEquals("continuity of PID $pid", (it + 1) and 0x0F, cc) }
            lastCc[pid] = cc
            var i = o + 4
            if (afc == 3) i += 1 + (bytes[i].toInt() and 0xFF)
            assertTrue(i <= o + TsMuxer.PACKET)
            if (pid == 0 || pid == TsMuxer.PID_PMT) {
                val start = i + 1 + (bytes[i].toInt() and 0xFF)
                val len = ((bytes[start + 1].toInt() and 0x0F) shl 8) or (bytes[start + 2].toInt() and 0xFF)
                // The CRC over the section including its CRC is 0.
                assertEquals(0, TsMuxer.crc32(bytes, start, 3 + len))
                if (pid == 0) pats++ else pmts++
                continue
            }
            val list = pesByPid.getOrPut(pid) { mutableListOf() }
            if (pusi) list.add(ByteArrayOutputStream())
            list.last().write(bytes, i, o + TsMuxer.PACKET - i)
        }
        assertEquals(2, pats) // before each key frame
        assertEquals(2, pmts)

        val video = pesByPid.getValue(TsMuxer.PID_VIDEO).map { it.toByteArray() }
        assertEquals(frames.size, video.size)
        video.forEachIndexed { n, pes ->
            assertEquals(0xE0, pes[3].toInt() and 0xFF)
            assertEquals(90_000L + n * 3000L, TsMuxer.readPts(pes, 9))
            val body = pes.copyOfRange(14, pes.size)
            val expected =
                ByteArrayOutputStream().apply {
                    write(byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte()))
                    if (n == 0 || n == 4) write(config)
                    write(frames[n])
                }.toByteArray()
            assertArrayEquals("frame $n", expected, body)
        }
        val audioPes = pesByPid.getValue(TsMuxer.PID_AUDIO).map { it.toByteArray() }
        assertEquals(frames.size, audioPes.size)
        audioPes.forEach { pes ->
            val len = ((pes[4].toInt() and 0xFF) shl 8) or (pes[5].toInt() and 0xFF)
            assertEquals(audio.size + 8, len)
            assertArrayEquals(audio, pes.copyOfRange(14, 14 + audio.size))
        }
    }

    @Test
    fun ptsRoundTrip() {
        val b = ByteArray(5)
        for (v in listOf(0L, 1L, 90_000L, 0x1FFFFFFFFL, 123_456_789L)) {
            TsMuxer.putPts(b, 0, v)
            assertEquals(v, TsMuxer.readPts(b, 0))
        }
    }
}
