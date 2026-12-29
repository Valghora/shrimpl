package com.valghora.shrimpl.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.valghora.shrimpl.ui.common.BadgeColors
import com.valghora.shrimpl.ui.common.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every status but Info has fixed colors for a light and a dark theme (docs/DESIGN.md, "Values in the code"), whatever
 * the wallpaper: those of notices (docs/SHRIMPL_SPEC.md R3.3), messages (R1.7), and home badges and row buttons (R2.2).
 */
@RunWith(RobolectricTestRunner::class)
class ToneTest {
    @get:Rule
    val compose = createComposeRule()

    /** The icon on a card, then a badge and status text elsewhere, as in the design standard (color.md, "Status"). */
    private data class Colors(val icon: Color, val badge: BadgeColors, val text: Color)

    private val light = mapOf(
        Tone.CAUTION to light(0xFFFFF1BF, 0xFF664A00, onCard = 0xFF5C4300),
        Tone.ERROR to light(0xFFFFDAD6, 0xFF8C1D18),
        Tone.SUCCESS to light(0xFFD4F5DC, 0xFF0F5223),
        Tone.UPDATE to light(0xFFD6E3FF, 0xFF0B3D7A),
    )

    private val dark = mapOf(
        Tone.CAUTION to dark(0xFFFFF1BF, 0xFFEEC061, 0xFF332300),
        Tone.ERROR to dark(0xFFFFDAD6, 0xFFFFB4AA, 0xFF540002),
        Tone.SUCCESS to dark(0xFFD4F5DC, 0xFF94D699, 0xFF002D0E),
        Tone.UPDATE to dark(0xFFD6E3FF, 0xFFAAC7FF, 0xFF002551),
    )

    private fun light(pastel: Long, deep: Long, onCard: Long = deep) = Colors(Color(onCard), BadgeColors(Color(pastel), Color(deep)), Color(deep))

    private fun dark(pastel: Long, bright: Long, darkest: Long) = Colors(Color(bright), BadgeColors(Color(bright), Color(darkest)), Color(pastel))

    @Test
    fun everyStatusKeepsItsHighContrastColorsOnEveryWallpaper() {
        val seen = mutableListOf<Triple<ColorScheme, Tone, Colors>>()
        compose.setContent {
            for (primary in listOf(Color(0xFF6750A4), Color(0xFF1B6EF3), Color(0xFF386A20), Color(0xFFB3261E))) {
                for (isDark in listOf(false, true)) {
                    MaterialTheme(colorScheme = if (isDark) darkColorScheme(primary = primary) else lightColorScheme(primary = primary)) {
                        light.keys.forEach { seen += Triple(MaterialTheme.colorScheme, it, Colors(it.icon, it.badge, it.text)) }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("not every theme was read", seen.size >= 32)
        seen.forEach { (scheme, tone, colors) ->
            val isDark = scheme.surface.luminance() < 0.5f
            assertEquals("$tone, dark: $isDark", (if (isDark) dark else light).getValue(tone), colors)
            val pairs = mapOf(
                "icon" to contrast(colors.icon, scheme.surfaceContainerHighest),
                "badge" to contrast(colors.badge.content, colors.badge.container),
            )
            pairs.forEach { (what, ratio) -> assertTrue("$tone's $what is $ratio:1, dark: $isDark", ratio >= 7f) }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
