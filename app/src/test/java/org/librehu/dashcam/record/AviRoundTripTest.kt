package org.librehu.dashcam.record

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AviRoundTripTest {
    private fun fakeJpeg(
        seed: Int,
        size: Int,
    ) = ByteArray(size) { ((it * 31 + seed) and 0xff).toByte() }.also {
        it[0] = 0xFF.toByte()
        it[1] = 0xD8.toByte()
    }

    @Test
    fun framesAndRateSurviveWriteThenRead() {
        val f = File.createTempFile("avi", ".avi")
        val frames = listOf(fakeJpeg(1, 1001), fakeJpeg(2, 2000), fakeJpeg(3, 777))
        val w = AviWriter(f, 1280, 720)
        frames.forEachIndexed { i, j -> w.write(j, j.size, 1000L + i * 40L) } // 25 fps
        w.close()

        MjpegAviReader(f).use { r ->
            assertEquals(3, r.frameCount)
            assertEquals(1280, r.width)
            assertEquals(720, r.height)
            assertEquals(25.0, r.fps, 0.01)
            var buf = ByteArray(16)
            frames.forEachIndexed { i, expected ->
                val (b, n) = r.frame(i, buf)
                buf = b
                assertArrayEquals(expected, b.copyOf(n))
            }
        }
        // RIFF size = file length - 8.
        val raw = f.readBytes()
        val riff = (raw[4].toInt() and 0xff) or ((raw[5].toInt() and 0xff) shl 8) or ((raw[6].toInt() and 0xff) shl 16) or ((raw[7].toInt() and 0xff) shl 24)
        assertEquals(raw.size - 8, riff)
        f.delete()
    }

    @Test
    fun unfinishedFileStillReads() {
        val f = File.createTempFile("avi", ".avi")
        val w = AviWriter(f, 640, 480)
        w.write(fakeJpeg(9, 500), 500, 0)
        w.write(fakeJpeg(8, 501), 501, 33)
        // No close(): a power cut. Truncate half of a third frame too.
        w.write(fakeJpeg(7, 4000), 4000, 66)
        val keep = f.length() - 2000
        java.io.RandomAccessFile(f, "rw").use { it.setLength(keep) }
        MjpegAviReader(f).use { r ->
            assertEquals(2, r.frameCount)
            assertTrue(r.fps > 0)
        }
        f.delete()
    }

    @Test
    fun soundStreamIsWrittenAndRead() {
        val f = File.createTempFile("avi", ".avi")
        val w = AviWriter(f, 640, 360, audioRate = 48_000)
        val pcm = ByteArray(1920) { (it * 3).toByte() } // 20 ms, 16-bit mono
        w.writeAudio(pcm, pcm.size) // before the first picture: ignored
        w.write(fakeJpeg(1, 900), 900, 0)
        repeat(3) { w.writeAudio(pcm, pcm.size) }
        w.write(fakeJpeg(2, 901), 901, 40)
        w.close()
        MjpegAviReader(f).use { r ->
            assertEquals(2, r.frameCount)
            assertEquals(640, r.width)
            assertEquals(48_000, r.audioRate)
            assertEquals(3, r.audioChunks)
            assertArrayEquals(pcm, r.audioChunk(1))
        }
        val raw = f.readBytes()
        val riff = (raw[4].toInt() and 0xff) or ((raw[5].toInt() and 0xff) shl 8) or ((raw[6].toInt() and 0xff) shl 16) or ((raw[7].toInt() and 0xff) shl 24)
        assertEquals(raw.size - 8, riff)
        // Two streams declared in avih (dwStreams at 32 + 24).
        assertEquals(2, raw[56].toInt())
        f.delete()
    }
}
