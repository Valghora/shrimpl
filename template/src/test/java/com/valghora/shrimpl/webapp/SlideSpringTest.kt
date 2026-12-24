package com.valghora.shrimpl.webapp

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T5.8: App options' pages move on Shrimpl's spring, Material's default spatial one. */
class SlideSpringTest {
    @Test
    fun itGoesFromOnePageToTheOtherWithoutPassingIt() {
        val steps = (0..100).map { SlideSpring.getInterpolation(it / 100f) }
        assertEquals(0f, steps.first())
        assertEquals(1f, steps.last())
        assertTrue("it passes the end: $steps", steps.all { it in 0f..1f })
    }

    /** The last step lands the page, so it must be too small to see on a wide page. */
    @Test
    fun itArrivesWithoutAJump() = assertEquals(1f, SlideSpring.getInterpolation(0.999f), 2f / 1440)

    /** A spring solved step by step from its damping ratio of 0.9 and stiffness of 700 is where the interpolator says. */
    @Test
    fun itFollowsMaterialsSpring() {
        val step = 1e-6
        var left = 1.0
        var speed = 0.0
        repeat(100_000) {
            speed += (-700.0 * left - 2 * 0.9 * sqrt(700.0) * speed) * step
            left += speed * step
        }
        assertEquals((1 - left).toFloat(), SlideSpring.getInterpolation(100f / SlideSpring.DURATION_MS), 0.001f)
    }
}
