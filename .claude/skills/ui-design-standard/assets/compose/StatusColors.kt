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
 * Invariant: what stands on a card or a badge in these colors has at least 7:1 contrast there. They follow neither the
 * wallpaper nor the system's contrast setting, so nothing else would raise it.
 */
enum class Status(private val shades: Shades?) {
    INFO(null),
    CAUTION(Shades(pastel = Color(0xFFFFF1BF), deep = Color(0xFF664A00), muted = Color(0xFF3F2E04), bright = Color(0xFFEEC061), darkest = Color(0xFF332300))),
    ERROR(Shades(pastel = Color(0xFFFFDAD6), deep = Color(0xFF8C1D18), muted = Color(0xFF4C2521), bright = Color(0xFFFFB4AA), darkest = Color(0xFF540002))),
    SUCCESS(Shades(pastel = Color(0xFFD4F5DC), deep = Color(0xFF0F5223), muted = Color(0xFF1A361E), bright = Color(0xFF94D699), darkest = Color(0xFF002D0E))),
    UPDATE(Shades(pastel = Color(0xFFD6E3FF), deep = Color(0xFF0B3D7A), muted = Color(0xFF20304C), bright = Color(0xFFAAC7FF), darkest = Color(0xFF002551))),
    ;

    /** The background of a notice or a message. */
    val card: Color @Composable get() = shades?.let { if (isDarkTheme()) it.muted else it.pastel } ?: MaterialTheme.colorScheme.secondaryContainer

    /** Text on [card]. */
    val cardText: Color @Composable get() = shades?.let { if (isDarkTheme()) it.pastel else it.deep } ?: MaterialTheme.colorScheme.onSecondaryContainer

    /** The icon and the buttons on [card]. */
    val cardAccent: Color @Composable get() = shades?.let { if (isDarkTheme()) it.bright else it.deep } ?: MaterialTheme.colorScheme.onSecondaryContainer

    /** A badge or a small button that shows the status. */
    val badge: ColorPair
        @Composable get() = shades?.let { if (isDarkTheme()) ColorPair(it.bright, it.darkest) else ColorPair(it.pastel, it.deep) }
            ?: ColorPair(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)

    /** Words and marks about the status on an ordinary surface: an error under a field, a finished step's check. */
    val onSurface: Color @Composable get() = shades?.let { if (isDarkTheme()) it.pastel else it.deep } ?: MaterialTheme.colorScheme.secondary

    private class Shades(val pastel: Color, val deep: Color, val muted: Color, val bright: Color, val darkest: Color)
}
