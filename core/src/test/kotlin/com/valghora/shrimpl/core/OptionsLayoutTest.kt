package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** docs/TEMPLATE_SPEC.md T5.8: the window's size picks how App options shows (docs/WINDOW_SIZES.md). */
class OptionsLayoutTest {
    @Test
    fun aPhoneFillsItsWindowBothWaysUp() {
        assertEquals(OptionsLayout.FULL_WINDOW, OptionsLayout.of(411, 891))
        assertEquals(OptionsLayout.FULL_WINDOW, OptionsLayout.of(915, 412))
    }

    @Test
    fun aPopupStartsAt600By480Dp() {
        assertEquals(OptionsLayout.FULL_WINDOW, OptionsLayout.of(599, 900))
        assertEquals(OptionsLayout.ONE_PAGE, OptionsLayout.of(600, 900))
        assertEquals(OptionsLayout.FULL_WINDOW, OptionsLayout.of(900, 479))
        assertEquals(OptionsLayout.ONE_PAGE, OptionsLayout.of(900, 480))
    }

    @Test
    fun twoPanesStartAt1200Dp() {
        assertEquals(OptionsLayout.ONE_PAGE, OptionsLayout.of(1199, 900))
        assertEquals(OptionsLayout.TWO_PANES, OptionsLayout.of(1200, 900))
        assertEquals("too short for any popup", OptionsLayout.FULL_WINDOW, OptionsLayout.of(1920, 479))
    }
}
