package com.valghora.shrimpl.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A color as hue (0 to 360 degrees), saturation and brightness (0 to 1): what the color dialog's
 * Spectrum and Sliders tabs move (docs/SHRIMPL_SPEC.md R3.3).
 */
data class Hsv(val hue: Float, val saturation: Float, val brightness: Float) {
    /** This color as `#RRGGBB`. */
    fun toHex(): String {
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val c = brightness * saturation
        val x = c * (1 - abs(h % 2 - 1))
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = brightness - c
        return "#%02X%02X%02X".format(channel(r + m), channel(g + m), channel(b + m))
    }

    private fun channel(value: Float): Int = (value * 255).roundToInt().coerceIn(0, 255)

    companion object {
        /** [hex] (`#RRGGBB`) as hue, saturation and brightness; null when it isn't one. Grays get hue 0. */
        fun of(hex: String): Hsv? {
            val rgb = HexColor.rgb(hex) ?: return null
            val r = (rgb shr 16 and 0xFF) / 255f
            val g = (rgb shr 8 and 0xFF) / 255f
            val b = (rgb and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val delta = max - minOf(r, g, b)
            val hue = when {
                delta == 0f -> 0f
                max == r -> 60f * (((g - b) / delta) % 6f)
                max == g -> 60f * ((b - r) / delta + 2f)
                else -> 60f * ((r - g) / delta + 4f)
            }
            return Hsv((hue + 360f) % 360f, if (max == 0f) 0f else delta / max, max)
        }
    }
}

/**
 * The color dialog's Spectrum (docs/SHRIMPL_SPEC.md R3.3): hue across, and down from white through
 * the full color to black. Positions run from 0 to 1 on both axes.
 */
object Spectrum {
    /** The color at ([x], [y]). */
    fun at(x: Float, y: Float): Hsv {
        val across = x.coerceIn(0f, 1f)
        val down = y.coerceIn(0f, 1f)
        // Invariant: the top half fades in saturation at full brightness, the bottom half fades in
        // brightness at full saturation, meeting at the full color halfway down.
        return if (down <= HALF) {
            Hsv(across * 360f, down / HALF, 1f)
        } else {
            Hsv(across * 360f, 1f, 1 - (down - HALF) / HALF)
        }
    }

    /**
     * Where [color] sits: exact for the colors the spectrum shows. The spectrum has no muted colors, so
     * any other sits at its hue, in the top half by its saturation when its brightness is nearer full,
     * else in the bottom half by its brightness.
     */
    fun positionOf(color: Hsv): Pair<Float, Float> {
        val x = color.hue / 360f
        val y = if (1 - color.saturation <= 1 - color.brightness) {
            HALF + (1 - color.brightness) * HALF
        } else {
            color.saturation * HALF
        }
        return x to y
    }

    private const val HALF = 0.5f
}

/**
 * The color dialog's Swatches (docs/SHRIMPL_SPEC.md R3.3): [COLUMNS] by [ROWS], grays from white to
 * black along the top row, then one column per hue in [HUES], from pale to deep down the rows.
 */
object Swatches {
    const val COLUMNS = 12
    const val ROWS = 10

    /** Each column's hue in degrees: red, orange, amber, yellow, lime, green, teal, cyan, blue, indigo, purple, pink. */
    val HUES = listOf(0f, 25f, 45f, 60f, 80f, 120f, 165f, 190f, 210f, 235f, 270f, 310f)

    /** The swatch at [row] and [column] as `#RRGGBB`. */
    fun color(row: Int, column: Int): String {
        require(row in 0 until ROWS && column in 0 until COLUMNS) { "No swatch at $row, $column" }
        if (row == 0) return Hsv(0f, 0f, 1f - column / (COLUMNS - 1f)).toHex()
        val depth = (row - 1) / (ROWS - 2f)
        val saturation = minOf(PALEST + minOf(depth, DEEPENS_AT) * SATURATES, 1f)
        val brightness = if (depth > DEEPENS_AT) maxOf(1 - (depth - DEEPENS_AT) * DARKENS, DEEPEST) else 1f
        return Hsv(HUES[column], saturation, brightness).toHex()
    }

    /** The swatch that is exactly [hex], as row and column; null when none is. */
    fun find(hex: String): Pair<Int, Int>? {
        val target = HexColor.normalize(hex) ?: return null
        for (row in 0 until ROWS) {
            for (column in 0 until COLUMNS) {
                if (color(row, column) == target) return row to column
            }
        }
        return null
    }

    private const val PALEST = 0.15f
    private const val DEEPENS_AT = 0.5f
    private const val SATURATES = 1.7f
    private const val DARKENS = 1.6f
    private const val DEEPEST = 0.18f
}
