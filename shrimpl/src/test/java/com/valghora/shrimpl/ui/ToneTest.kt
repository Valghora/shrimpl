package com.valghora.shrimpl.ui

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

    /** What a card shows, in the order of the design standard's table (color.md, "Status"), then a badge and status text elsewhere. */
    private data class Colors(val card: Color, val content: Color, val accent: Color, val badge: BadgeColors, val text: Color)

    private val light = mapOf(
        Tone.CAUTION to pastel(0xFFFFF1BF, 0xFF664A00),
        Tone.ERROR to pastel(0xFFFFDAD6, 0xFF8C1D18),
        Tone.SUCCESS to pastel(0xFFD4F5DC, 0xFF0F5223),
        Tone.UPDATE to pastel(0xFFD6E3FF, 0xFF0B3D7A),
    )

    private val dark = mapOf(
        Tone.CAUTION to muted(0xFF3F2E04, 0xFFFFF1BF, 0xFFEEC061, 0xFF332300),
        Tone.ERROR to muted(0xFF4C2521, 0xFFFFDAD6, 0xFFFFB4AA, 0xFF540002),
        Tone.SUCCESS to muted(0xFF1A361E, 0xFFD4F5DC, 0xFF94D699, 0xFF002D0E),
        Tone.UPDATE to muted(0xFF20304C, 0xFFD6E3FF, 0xFFAAC7FF, 0xFF002551),
    )

    private fun pastel(card: Long, deep: Long) = Colors(Color(card), Color(deep), Color(deep), BadgeColors(Color(card), Color(deep)), Color(deep))

    private fun muted(card: Long, text: Long, bright: Long, darkest: Long) =
        Colors(Color(card), Color(text), Color(bright), BadgeColors(Color(bright), Color(darkest)), Color(text))

    @Test
    fun everyStatusKeepsItsColorsOnEveryWallpaper() {
        val seen = mutableListOf<Triple<Boolean, Tone, Colors>>()
        compose.setContent {
            for (primary in listOf(Color(0xFF6750A4), Color(0xFF1B6EF3), Color(0xFF386A20), Color(0xFFB3261E))) {
                for (isDark in listOf(false, true)) {
                    MaterialTheme(colorScheme = if (isDark) darkColorScheme(primary = primary) else lightColorScheme(primary = primary)) {
                        light.keys.forEach { seen += Triple(isDark, it, Colors(it.container, it.content, it.accent, it.badge, it.text)) }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("not every theme was read", seen.size >= 32)
        seen.forEach { (isDark, tone, colors) -> assertEquals("$tone, dark: $isDark", (if (isDark) dark else light).getValue(tone), colors) }
    }

    @Test
    fun everyStatusShadeMeetsTheHighContrastTarget() {
        fun contrast(a: Color, b: Color): Float {
            val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
            return (hi + 0.05f) / (lo + 0.05f)
        }
        for (theme in listOf(light, dark)) for ((tone, colors) in theme) {
            val pairs = mapOf(
                "text" to contrast(colors.content, colors.card),
                "icon and buttons" to contrast(colors.accent, colors.card),
                "badge" to contrast(colors.badge.content, colors.badge.container),
            )
            pairs.forEach { (what, ratio) -> assertTrue("$tone's $what on ${colors.card} is $ratio:1", ratio >= 7f) }
        }
    }
}
