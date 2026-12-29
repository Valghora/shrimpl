package com.example.app.ui.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** A background and what stands on it. */
data class ColorPair(val container: Color, val content: Color)

/**
 * What something is about, and its colors (the skill's references/color.md, "Status"). Info follows the theme, as it has
 * no urgency. The others are fixed, so a warning reads as one whatever the wallpaper.
 *
 * Invariant: what has these colors on a card or a badge has at least 7:1 contrast there. They follow neither the
 * wallpaper nor the system's contrast setting, so nothing else would raise it.
 */
enum class Status(private val shades: Shades?) {
    INFO(null),
    CAUTION(Shades(pastel = Color(0xFFFFF1BF), deep = Color(0xFF664A00), onCard = Color(0xFF5C4300), bright = Color(0xFFEEC061), darkest = Color(0xFF332300))),
    ERROR(Shades(pastel = Color(0xFFFFDAD6), deep = Color(0xFF8C1D18), onCard = Color(0xFF8C1D18), bright = Color(0xFFFFB4AA), darkest = Color(0xFF540002))),
    SUCCESS(Shades(pastel = Color(0xFFD4F5DC), deep = Color(0xFF0F5223), onCard = Color(0xFF0F5223), bright = Color(0xFF94D699), darkest = Color(0xFF002D0E))),
    UPDATE(Shades(pastel = Color(0xFFD6E3FF), deep = Color(0xFF0B3D7A), onCard = Color(0xFF0B3D7A), bright = Color(0xFFAAC7FF), darkest = Color(0xFF002551))),
    ;

    /** The icon of a notice or a message, the only thing on its card with the status's color. */
    val onCard: Color @Composable get() = shades?.let { if (isDarkTheme()) it.bright else it.onCard } ?: MaterialTheme.colorScheme.onSurfaceVariant

    /** A badge or a small button that shows the status. */
    val badge: ColorPair
        @Composable get() = shades?.let { if (isDarkTheme()) ColorPair(it.bright, it.darkest) else ColorPair(it.pastel, it.deep) }
            ?: ColorPair(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)

    /** Words and marks about the status on an ordinary surface: an error under a field, a finished step's check. */
    val onSurface: Color @Composable get() = shades?.let { if (isDarkTheme()) it.pastel else it.deep } ?: MaterialTheme.colorScheme.secondary

    private class Shades(val pastel: Color, val deep: Color, val onCard: Color, val bright: Color, val darkest: Color)
}
