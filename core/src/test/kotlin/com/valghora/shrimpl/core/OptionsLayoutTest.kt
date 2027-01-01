package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** docs/TEMPLATE_SPEC.md T5.8: the window's size picks what App options shows in (docs/WINDOW_SIZES.md). */
class OptionsLayoutTest {
    @Test
    fun aPhoneHasTheSheetBothWaysUp() {
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(411, 891, shares = false))
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(915, 412, shares = false))
    }

    @Test
    fun theDialogStartsAt600By480Dp() {
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(599, 900, shares = true))
        assertEquals(OptionsLayout.DIALOG, OptionsLayout.of(600, 900, shares = true))
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(900, 479, shares = true))
        assertEquals(OptionsLayout.DIALOG, OptionsLayout.of(900, 480, shares = true))
    }

    @Test
    fun thePopupStartsWhereShrimplShowsItsOwn() {
        assertEquals(OptionsLayout.DIALOG, OptionsLayout.of(839, 900, shares = false))
        assertEquals(OptionsLayout.POPUP, OptionsLayout.of(840, 900, shares = false))
        assertEquals(OptionsLayout.DIALOG, OptionsLayout.of(1199, 900, shares = true))
        assertEquals(OptionsLayout.POPUP, OptionsLayout.of(1200, 480, shares = true))
        assertEquals(OptionsLayout.SHEET, OptionsLayout.of(1200, 479, shares = true))
    }
}
