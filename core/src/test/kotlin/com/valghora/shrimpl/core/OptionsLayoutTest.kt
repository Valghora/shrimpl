package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** docs/TEMPLATE_SPEC.md T5.8: the window's size picks what App options shows in, and how tall it gets (docs/WINDOW_SIZES.md). */
class OptionsLayoutTest {
    @Test
    fun aPhoneHasTheSheetBothWaysUp() {
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(411, 891))
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(915, 412))
    }

    @Test
    fun theDialogStartsAt600By480Dp() {
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(599, 900))
        assertEquals(OptionsLayout.DIALOG, OptionsLayout.of(600, 900))
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(900, 479))
        assertEquals(OptionsLayout.DIALOG, OptionsLayout.of(900, 480))
    }

    @Test
    fun itLeavesAThirdOfTheWindowUnlessThatIsShort() {
        assertEquals(594, OptionsLayout.maxListHeightDp(891))
        assertEquals(320, OptionsLayout.maxListHeightDp(480))
        assertEquals("a phone on its side", 412, OptionsLayout.maxListHeightDp(412))
    }
}
