package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The color dialog's Spectrum, Swatches and Sliders (docs/SHRIMPL_SPEC.md R3.3). */
class ColorPickingTest {
    @Test
    fun hsvRoundTripsThroughHex() {
        assertEquals("#FF0000", Hsv(0f, 1f, 1f).toHex())
        assertEquals("#00FF00", Hsv(120f, 1f, 1f).toHex())
        assertEquals("#0000FF", Hsv(240f, 1f, 1f).toHex())
        assertEquals("#FF0000", Hsv(360f, 1f, 1f).toHex())
        assertEquals("#808080", Hsv(0f, 0f, 0.5f).toHex())
        assertEquals("#000000", Hsv(200f, 1f, 0f).toHex())
        for (hex in listOf("#3D9ADB", "#CC5500", "#FFFFFF", "#000000", "#7F3FBF", "#12AB34", "#FF00FF", "#FFFF00", "#00FFFF")) {
            assertEquals(hex, Hsv.of(hex)!!.toHex())
        }
        val blue = Hsv.of("#3D9ADB")!!
        assertEquals(205f, blue.hue, 1f)
        assertEquals(0.72f, blue.saturation, 0.01f)
        assertEquals(0.86f, blue.brightness, 0.01f)
        assertEquals(Hsv(0f, 0f, 0f), Hsv.of("#000000"))
        assertNull(Hsv.of("blue"))
    }

    @Test
    fun spectrumRunsFromWhiteThroughTheHueToBlack() {
        assertEquals("#FFFFFF", Spectrum.at(0.3f, 0f).toHex())
        assertEquals("#FF0000", Spectrum.at(0f, 0.5f).toHex())
        assertEquals("#000000", Spectrum.at(0.7f, 1f).toHex())
        assertEquals(Hsv(180f, 1f, 1f), Spectrum.at(0.5f, 0.5f))
        // Positions outside are held to the edges.
        assertEquals(Spectrum.at(1f, 1f), Spectrum.at(2f, 3f))
        assertEquals(Spectrum.at(0f, 0f), Spectrum.at(-1f, -1f))
    }

    @Test
    fun spectrumFindsItsOwnColorsAndTheNearestForOthers() {
        for ((x, y) in listOf(0.25f to 0.2f, 0.6f to 0.5f, 0.9f to 0.8f)) {
            val (px, py) = Spectrum.positionOf(Spectrum.at(x, y))
            assertEquals(x, px, 0.001f)
            assertEquals(y, py, 0.001f)
        }
        // A muted color sits at its hue: a bright one in the top half by its saturation, a saturated
        // one in the bottom half by its brightness.
        val (_, pale) = Spectrum.positionOf(Hsv(30f, 0.4f, 0.95f))
        assertEquals(0.2f, pale, 0.001f)
        val (_, dull) = Spectrum.positionOf(Hsv(30f, 0.9f, 0.3f))
        assertEquals(0.85f, dull, 0.001f)
    }

    @Test
    fun swatchesRunFromGraysToEachHueFromPaleToDeep() {
        assertEquals("#FFFFFF", Swatches.color(0, 0))
        assertEquals("#000000", Swatches.color(0, Swatches.COLUMNS - 1))
        // Each hue column gets deeper down the rows: saturation rises, then brightness falls.
        for (column in 0 until Swatches.COLUMNS) {
            val shades = (1 until Swatches.ROWS).map { Hsv.of(Swatches.color(it, column))!! }
            shades.zipWithNext().forEach { (a, b) -> assert(a.saturation <= b.saturation && a.brightness >= b.brightness) }
            assertEquals(Swatches.HUES[column], shades[4].hue, 2f)
        }
        assertEquals(Swatches.ROWS * Swatches.COLUMNS, (0 until Swatches.ROWS).flatMap { r -> (0 until Swatches.COLUMNS).map { Swatches.color(r, it) } }.toSet().size)
        assertThrows(IllegalArgumentException::class.java) { Swatches.color(Swatches.ROWS, 0) }
        assertThrows(IllegalArgumentException::class.java) { Swatches.color(0, -1) }
    }

    @Test
    fun aSwatchIsFoundByItsColor() {
        val hex = Swatches.color(4, 8)
        assertEquals(4 to 8, Swatches.find(hex))
        assertEquals(4 to 8, Swatches.find(hex.lowercase()))
        assertEquals(0 to 0, Swatches.find("#fff"))
        assertNull(Swatches.find("#123457"))
        assertNull(Swatches.find("not a color"))
    }
}
