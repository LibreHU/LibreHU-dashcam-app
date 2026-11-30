package org.librehu.dashcam.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageEstimateTest {
    private val gib = 1L shl 30

    @Test
    fun loopUsesFreeSpaceAndReusesTheLoop() {
        // 10 GiB free + 5 GiB of loop - 2 GiB kept free, at 1 MiB/s: 13 GiB / 1 MiB = 13312 s.
        assertEquals(13_312L, StorageEstimate.loopSeconds(10 * gib, 5 * gib, 2 * gib, 1L shl 20))
        assertEquals(0L, StorageEstimate.loopSeconds(gib, 0, 2 * gib, 1L shl 20))
        assertEquals(0L, StorageEstimate.loopSeconds(gib, 0, 0, 0))
    }

    @Test
    fun cameraRates() {
        // H.264 at 4 Mbit/s with sound: 500 kB/s + 3 % + 12 kB/s.
        assertEquals(527_000L, StorageEstimate.cameraRate(true, 4_000_000, 1280, 720, 30, true, 0))
        // Measured rate wins.
        assertEquals(123L, StorageEstimate.cameraRate(true, 4_000_000, 1280, 720, 30, true, 123))
        // MJPEG 720p30 without sound: 1.5 bits per pixel.
        assertEquals(1280L * 720 * 30 * 3 / 16, StorageEstimate.cameraRate(false, 0, 1280, 720, 30, false, 0))
    }
}
