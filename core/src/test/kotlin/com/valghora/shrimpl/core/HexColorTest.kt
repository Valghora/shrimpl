package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `#RRGGBB` colors as the form takes them (docs/SHRIMPL_SPEC.md R3.3) and profiles store them, and dark
 * or light for white or black on them: the icon colors (R10.1) and the template's (docs/TEMPLATE_SPEC.md T2).
 */
class HexColorTest {
    @Test
    fun onlySixDigitsWithAHashAreValid() {
        assertTrue(HexColor.isValid("#1e1F22"))
        assertFalse(HexColor.isValid("1E1F22"))
        assertFalse(HexColor.isValid("#FFF"))
        assertFalse(HexColor.isValid("#GGGGGG"))
        assertFalse(HexColor.isValid("#1E1F2233"))
        assertEquals(0x1E1F22, HexColor.rgb("#1E1F22"))
        assertEquals(0xFFFFFF, HexColor.rgb("#ffffff"))
        assertNull(HexColor.rgb("red"))
        assertNull(HexColor.rgb(""))
    }

    @Test
    fun typedColorsAreNormalized() {
        assertEquals("#AABBCC", HexColor.normalize("abc"))
        assertEquals("#AABBCC", HexColor.normalize(" #aBc "))
        assertEquals("#A1B2C3", HexColor.normalize("a1b2c3"))
        assertNull(HexColor.normalize("red"))
        assertNull(HexColor.normalize("#abcd"))
        assertNull(HexColor.normalize(""))
        assertEquals("aabbcc", HexColor.expand("abc"))
    }

    @Test
    fun darkIsWhereWhiteContrastsBetter() {
        assertTrue(HexColor.isDark(0x000000))
        assertTrue(HexColor.isDark("#1E1F22"))
        assertTrue(HexColor.isDark("#5865F2"))
        assertFalse(HexColor.isDark(0xFFFFFF))
        assertFalse(HexColor.isDark("#FFEB3B"))
        assertFalse(HexColor.isDark("#777777"))
        assertThrows(IllegalArgumentException::class.java) { HexColor.isDark("nope") }
    }

    @Test
    fun contrastIsTheWcagRatioEitherWayRound() {
        assertEquals(21.0, HexColor.contrast(0x000000, 0xFFFFFF), 0.01)
        assertEquals(21.0, HexColor.contrast(0xFFFFFF, 0x000000), 0.01)
        assertEquals(1.0, HexColor.contrast(0x1B5E9E, 0x1B5E9E), 0.001)
        assertEquals(6.7, HexColor.contrast(0x1B5E9E, 0xFFFFFF), 0.1)
    }

    /** T6.23: the header color where it stands out from the page's top, else white or black, whichever stands out more. */
    @Test
    fun theLoadingBarKeepsTheHeaderColorOnlyWhereItStandsOut() {
        assertEquals("a dark header on a white page", 0x1B5E9E, HexColor.loadingBar(0x1B5E9E, 0xFFFFFF))
        assertEquals("a Dynamic header on its own color", HexColor.WHITE, HexColor.loadingBar(0x1B5E9E, 0x1B5E9E))
        assertEquals("a light header on a light page", HexColor.BLACK, HexColor.loadingBar(0xF1F3F4, 0xFFFFFF))
        // Every gray, the hardest case: white or black always clears 4.5:1, so the bar always shows.
        (0..255).map { it * 0x010101 }.forEach { gray ->
            val bar = HexColor.loadingBar(gray, gray)
            assertTrue("gray ${Integer.toHexString(gray)}", HexColor.contrast(bar, gray) >= 4.5)
        }
    }
}
