package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The minimum time a search step (R3.2) or build stage (R3.4) stays on screen. */
class MinDurationTest {
    private var clock = 1_000L
    private val pacer = MinDuration(500L) { clock }

    @Test
    fun theFirstStepShowsAtOnce() {
        assertEquals(0L, pacer.remaining())
    }

    @Test
    fun aStepStaysUntilItsTimeIsUp() {
        pacer.shown()
        clock += 200
        assertEquals(300L, pacer.remaining())
        clock += 300
        assertEquals(0L, pacer.remaining())
    }

    @Test
    fun aSlowStepIsNotHeldBack() {
        pacer.shown()
        clock += 2_000
        assertEquals(0L, pacer.remaining())
    }
}
