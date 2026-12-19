package com.valghora.shrimpl.core

/**
 * `#RRGGBB` colors, the one form a profile stores its colors in: checking, reading, normalizing what a
 * user types, and whether a color is dark, for white or black on it (docs/TEMPLATE_SPEC.md T2).
 * Discovery's wider parsing of page colors (`Colors.parse`) ends in this form too.
 */
object HexColor {
    private val SIX = Regex("[0-9A-Fa-f]{6}")
    private val THREE = Regex("[0-9A-Fa-f]{3}")

    /** Whether [hex] is exactly `#RRGGBB`, in either case. */
    fun isValid(hex: String): Boolean = hex.length == 7 && hex[0] == '#' && SIX.matches(hex.substring(1))

    /** 0xRRGGBB for a valid `#RRGGBB` [hex], otherwise null. */
    fun rgb(hex: String): Int? = if (isValid(hex)) hex.substring(1).toInt(16) else null

    /** "#abc", "abc123" or " #ABC123 " as `#AABBCC`, `#ABC123`; null for anything else. */
    fun normalize(text: String): String? {
        val digits = text.trim().removePrefix("#")
        return when {
            THREE.matches(digits) -> "#" + expand(digits).uppercase()
            SIX.matches(digits) -> "#" + digits.uppercase()
            else -> null
        }
    }

    /** Three hex digits as six: "abc" -> "aabbcc". */
    fun expand(three: String): String = three.map { "$it$it" }.joinToString("")

    /** Whether white contrasts with [rgb] (0xRRGGBB) at least as well as black does, by WCAG contrast ratio. */
    fun isDark(rgb: Int): Boolean {
        val luminance = relativeLuminance(rgb)
        val vsWhite = 1.05 / (luminance + 0.05)
        val vsBlack = (luminance + 0.05) / 0.05
        return vsWhite >= vsBlack
    }

    /** As [isDark] for a `#RRGGBB` [hex]; throws [IllegalArgumentException] for anything else. */
    fun isDark(hex: String): Boolean = isDark(requireNotNull(rgb(hex)) { "Invalid color: $hex" })

    /** The WCAG contrast ratio of two colors (0xRRGGBB), from 1 (the same) to 21 (black on white). */
    fun contrast(a: Int, b: Int): Double {
        val (light, dark) = listOf(relativeLuminance(a), relativeLuminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun relativeLuminance(rgb: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((rgb shr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /**
     * The loading bar's color on a page whose top is [under] (docs/TEMPLATE_SPEC.md T6.23): the
     * [preferred] header color where it has 3:1 contrast with the page (WCAG 1.4.11), else white or
     * black, whichever contrasts more, which is always at least 4.5:1. All 0xRRGGBB.
     */
    fun loadingBar(preferred: Int, under: Int): Int = when {
        contrast(preferred, under) >= NON_TEXT_CONTRAST -> preferred
        isDark(under) -> WHITE
        else -> BLACK
    }

    /** WCAG 1.4.11's minimum for a control or a graphic against what is around it. */
    const val NON_TEXT_CONTRAST = 3.0

    const val WHITE = 0xFFFFFF
    const val BLACK = 0x000000
}
