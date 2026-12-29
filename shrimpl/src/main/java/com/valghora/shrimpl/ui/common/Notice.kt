package com.valghora.shrimpl.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.discovery.Note

/**
 * Status colors (the design standard, color.md, "Status"). Info follows the Material theme (the secondary container, like
 * tonal buttons), since it carries no urgency. The others are fixed [Shades], so a warning reads as one
 * whatever the wallpaper.
 *
 * In a light theme, a card and a [badge] are the same pastel with a deep shade on it. In a dark theme a card is
 * muted, so that its width doesn't glare, and a badge is bright, so that it is found in spite of its size.
 *
 * Invariant: whatever stands on a card or a badge in these [Shades] has at least 7:1 contrast there, Material's
 * high-contrast target, since they don't follow the system's contrast setting. They don't follow the wallpaper
 * either (ToneTest.everyStatusShadeMeetsTheHighContrastTarget).
 */
enum class Tone(private val shades: Shades?) {
    INFO(null),
    CAUTION(Shades(pastel = Color(0xFFFFF1BF), deep = Color(0xFF664A00), muted = Color(0xFF3F2E04), bright = Color(0xFFEEC061), darkest = Color(0xFF332300))),
    ERROR(Shades(pastel = Color(0xFFFFDAD6), deep = Color(0xFF8C1D18), muted = Color(0xFF4C2521), bright = Color(0xFFFFB4AA), darkest = Color(0xFF540002))),
    SUCCESS(Shades(pastel = Color(0xFFD4F5DC), deep = Color(0xFF0F5223), muted = Color(0xFF1A361E), bright = Color(0xFF94D699), darkest = Color(0xFF002D0E))),

    /** Shrimpl's own update, found or on its way (R14.3). */
    UPDATE(Shades(pastel = Color(0xFFD6E3FF), deep = Color(0xFF0B3D7A), muted = Color(0xFF20304C), bright = Color(0xFFAAC7FF), darkest = Color(0xFF002551))),
    ;

    /** The background of a card, a notice or a message. */
    val container: Color @Composable get() = shades?.let { if (isDarkTheme()) it.muted else it.pastel } ?: MaterialTheme.colorScheme.secondaryContainer

    /** Text on [container]. */
    val content: Color @Composable get() = shades?.let { if (isDarkTheme()) it.pastel else it.deep } ?: MaterialTheme.colorScheme.onSecondaryContainer

    /** The icon and the buttons on [container]. */
    val accent: Color @Composable get() = shades?.let { if (isDarkTheme()) it.bright else it.deep } ?: MaterialTheme.colorScheme.onSecondaryContainer

    /** Something small that shows the status: a home badge, a button, a step's mark. */
    val badge: BadgeColors
        @Composable get() = shades?.let { if (isDarkTheme()) BadgeColors(it.bright, it.darkest) else BadgeColors(it.pastel, it.deep) }
            ?: BadgeColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)

    /** Status text on ordinary surfaces, such as a failure description. */
    val text: Color @Composable get() = shades?.let { if (isDarkTheme()) it.pastel else it.deep } ?: MaterialTheme.colorScheme.secondary
}

/** One status's hue from light to dark: [pastel], [bright], [deep], [muted] and [darkest]. [Tone] says where each goes. */
private class Shades(val pastel: Color, val deep: Color, val muted: Color, val bright: Color, val darkest: Color)

/** Whether the app is showing its dark theme (set in Settings or by the system). */
@Composable
fun isDarkTheme(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/**
 * An in-app notification: what kind it is and what it says. [openInBrowser] is an address its Open in
 * Chrome button opens (R3.3), for a site that needs a Google sign-in.
 */
data class Notice(val kind: Kind, val text: String, val openInBrowser: String? = null) {
    /** Each kind has its own icon and tone. */
    enum class Kind(val tone: Tone) {
        INFO(Tone.INFO),
        CAUTION(Tone.CAUTION),

        /** A newer Shrimpl (R14.4). */
        UPDATE(Tone.UPDATE),
    }

    companion object {
        fun of(note: Note) = Notice(if (note.level == Note.Level.CAUTION) Kind.CAUTION else Kind.INFO, note.text, note.openInBrowser)
    }
}

/**
 * Keeps a notice in its place until it has left it (docs/SHRIMPL_SPEC.md R3.3): [shown] is the notice that holds, or
 * the last one while its card shrinks away, whether it was dismissed, swiped or no longer holds.
 */
@Stable
class NoticePresence<T : Any> internal constructor(notice: T?) {
    var shown by mutableStateOf(notice)
        private set

    internal var visible by mutableStateOf(MutableTransitionState(notice != null))
        private set

    /** Whether there is a notice that holds; false as soon as one starts to leave. */
    val holds: Boolean get() = visible.targetState

    /** Whether its card has come or gone all the way. */
    internal val settled: Boolean get() = visible.isIdle

    /** Whether a card shows it. One that is scrolled out of a list has nothing to shrink, so it goes at once. */
    internal var hasCard by mutableStateOf(false)

    internal fun update(notice: T?) {
        if (notice != null) {
            shown = notice
        } else if (shown != null && (!hasCard || visible.isIdle && !visible.currentState)) {
            shown = null
            visible = MutableTransitionState(false)
        }
        visible.targetState = notice != null
    }
}

/** The presence of [notice], which is null while there is none. One there from the start doesn't grow into place. */
@Composable
fun <T : Any> rememberNoticePresence(notice: T?): NoticePresence<T> = remember { NoticePresence(notice) }.also { it.update(notice) }

/**
 * A notification card (docs/SHRIMPL_SPEC.md R3.3): the kind's icon and text, Dismiss, and an optional [action] button
 * (such as Open settings) after it, laid out as [ToneCard] says. It also goes when swiped left or right; the Dismiss
 * button is the way for keyboards, mice and accessibility services. [onDismiss] runs at once and ends what [presence]
 * holds, and the card then shrinks away with its [modifier]'s spacing, so what follows slides up into its place rather
 * than jumping. One that turns up grows into place the same way. Screen readers hear a card once, as it appears.
 */
@Composable
fun NoticeCard(
    notice: Notice,
    presence: NoticePresence<*>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    action: Pair<String, () -> Unit>? = null,
) {
    // A second select can still reach the buttons while the card shrinks away.
    fun once(run: () -> Unit) = { if (presence.holds) run() }
    PresentCard(presence) {
        SwipeAway(notice, once(onDismiss), modifier) { NoticeContent(notice, once(onDismiss), action?.let { (label, run) -> label to once(run) }) }
    }
}

/** Shows [card], that of [presence], growing into its place and shrinking away again. */
@Composable
internal fun PresentCard(presence: NoticePresence<*>, card: @Composable () -> Unit) {
    DisposableEffect(presence) {
        presence.hasCard = true
        onDispose { presence.hasCard = false }
    }
    AnimatedVisibility(presence.visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { card() }
}

@Composable
private fun NoticeContent(notice: Notice, onDismiss: () -> Unit, action: Pair<String, () -> Unit>?) {
    // Saved, so a card that scrolls back into a list or comes back with its window isn't announced again.
    var heard by rememberSaveable(notice.text) { mutableStateOf(false) }
    val announces = remember(notice.text) { !heard }
    LaunchedEffect(notice.text) { heard = true }
    val dismissLabel = stringResource(R.string.action_dismiss)
    ToneCard(
        tone = notice.kind.tone,
        icon = notice.kind.icon(),
        iconLabel = stringResource(notice.kind.label()),
        text = notice.text,
        buttons = listOfNotNull(dismissLabel to onDismiss, action),
        textModifier = Modifier.semantics { if (announces) liveRegion = LiveRegionMode.Polite },
    )
}

private fun Notice.Kind.icon(): ImageVector = when (this) {
    Notice.Kind.INFO, Notice.Kind.UPDATE -> Symbols.Info
    Notice.Kind.CAUTION -> CautionIcon
}

private fun Notice.Kind.label() = when (this) {
    Notice.Kind.INFO, Notice.Kind.UPDATE -> R.string.notice_info
    Notice.Kind.CAUTION -> R.string.notice_caution
}

/**
 * Material's rounded "dangerous" symbol, a cross in an octagon: neither its shape nor its mark is another tone's, so an
 * error is told apart without its color.
 */
internal val ErrorIcon: ImageVector = toneIcon("Error", "M14.9 3H9.1c-.53 0-1.04.21-1.42.59l-4.1 4.1C3.21 8.06 3 8.57 3 9.1v5.8c0 .53.21 1.04.59 1.41l4.1 4.1c.37.38.88.59 1.41.59h5.8c.53 0 1.04-.21 1.41-.59l4.1-4.1c.38-.37.59-.88.59-1.41V9.1c0-.53-.21-1.04-.59-1.41l-4.1-4.1c-.37-.38-.88-.59-1.41-.59zm.64 12.54a.996.996 0 0 1-1.41 0L12 13.41l-2.12 2.12a.996.996 0 1 1-1.41-1.41L10.59 12 8.46 9.88a.996.996 0 1 1 1.41-1.41L12 10.59l2.12-2.12a.996.996 0 1 1 1.41 1.41L13.41 12l2.12 2.12c.4.39.4 1.03.01 1.42z")

/** Material's older rounded "warning" icon, whose corners are rounder than the one in Material Symbols. */
internal val CautionIcon: ImageVector = toneIcon("Caution", "M4.47 21h15.06c1.54 0 2.5-1.67 1.73-3L13.73 4.99c-.77-1.33-2.69-1.33-3.46 0L2.74 18c-.77 1.33.19 3 1.73 3zM12 14c-.55 0-1-.45-1-1v-2c0-.55.45-1 1-1s1 .45 1 1v2c0 .55-.45 1-1 1zm1 4h-2v-2h2v2z")

private fun toneIcon(name: String, path: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
    .build()
