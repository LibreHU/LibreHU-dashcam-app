package org.librehu.dashcam.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GMathTest {
    private val g = 9.80665f

    @Test
    fun uprightScreenAtRestReadsZero() {
        val m = GMath(floatArrayOf(0f, g, 0f), invert = false)
        val s = m.fromAccelerometer(floatArrayOf(0f, g, 0f))
        assertEquals(0f, s.lateral, 1e-4f)
        assertEquals(0f, s.longitudinal, 1e-4f)
    }

    @Test
    fun brakingPushesForwardAndCorneringSideways() {
        // Screen upright facing the driver: Z points to the back of the car, X to the right.
        val m = GMath(floatArrayOf(0f, g, 0f), invert = false)
        // Braking at 0.5 g: the car accelerates backwards (+Z) → the body is pushed forward (> 0).
        val braking = m.fromAccelerometer(floatArrayOf(0f, g, 0.5f * g))
        assertEquals(0.5f, braking.longitudinal, 1e-3f)
        // Turning right: the car accelerates to the right (+X) → the body is pushed left (< 0).
        val right = m.fromAccelerometer(floatArrayOf(0.3f * g, g, 0f))
        assertEquals(-0.3f, right.lateral, 1e-3f)
        val inverted = GMath(floatArrayOf(0f, g, 0f), invert = true).fromAccelerometer(floatArrayOf(0f, g, 0.5f * g))
        assertEquals(-0.5f, inverted.longitudinal, 1e-3f)
    }

    @Test
    fun tiltedScreenIsCompensated() {
        // Screen leaning back 20°: gravity shared between Y and Z.
        val a = Math.toRadians(20.0)
        val grav = floatArrayOf(0f, (g * Math.cos(a)).toFloat(), (g * Math.sin(a)).toFloat())
        val s = GMath(grav, invert = false).fromAccelerometer(grav)
        assertEquals(0f, s.lateral, 1e-4f)
        assertEquals(0f, s.longitudinal, 1e-4f)
    }

    @Test
    fun computedFromSpeedAndHeading() {
        // 20 → 10 m/s in 1 s: braking at about 1 g.
        val b = GMath.computed(20f, 10f, 0f, 0f, 1f)
        assertEquals(10f / g, b.longitudinal, 1e-3f)
        // 20 m/s turning right 10°/s: lateral = v·ω ≈ 3.49 m/s² ≈ 0.36 g, body pushed left.
        val c = GMath.computed(20f, 20f, 350f, 0f, 1f)
        assertTrue(c.lateral < -0.3f && c.lateral > -0.4f)
        // Slow: heading ignored.
        assertEquals(0f, GMath.computed(1f, 2f, 0f, 90f, 1f).lateral, 0f)
    }
}
