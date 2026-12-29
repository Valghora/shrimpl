package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.theme.AppShapes

/**
 * The app's main-action button (New app, Create, Save with one pane, Update all): a filled [AppShapes.Control] button
 * in the theme's primary color (or, [secondary], its secondary container color, as Update all), with an icon and a
 * label.
 */
@Composable
fun MainActionButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, secondary: Boolean = false) {
    Button(
        onClick = onClick,
        modifier = modifier.keepsFocus(text).heightIn(min = NEW_APP_BUTTON_HEIGHT),
        shape = AppShapes.Control,
        contentPadding = PaddingValues(start = 16.dp, end = 20.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
        // A secondary action (Update all) beside a primary one takes the secondary container color.
        colors = if (secondary) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else {
            ButtonDefaults.buttonColors()
        },
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text)
    }
}

/** The text button beside a [MainActionButton], or where one would be, that goes back on something: Discard, Cancel. */
@Composable
fun SideActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = TextButton(
    onClick = onClick,
    modifier = modifier.keepsFocus(text).heightIn(min = NEW_APP_BUTTON_HEIGHT),
    shape = AppShapes.Control,
    contentPadding = PaddingValues(horizontal = 20.dp),
) { Text(text) }

/** The one "New app" button, wherever it appears, with its keyboard shortcut in the tooltip. */
@Composable
fun NewWebAppButton(onClick: () -> Unit, modifier: Modifier = Modifier, fillWidth: Boolean = false) {
    WithTooltip(stringResource(R.string.tooltip_new_web_app), modifier) {
        MainActionButton(stringResource(R.string.action_new_web_app), Symbols.Add, onClick, if (fillWidth) Modifier.fillMaxWidth() else Modifier)
    }
}

/** The height of [MainActionButton]s, such as New app. */
val NEW_APP_BUTTON_HEIGHT = 56.dp

/**
 * An empty state (docs/SHRIMPL_SPEC.md R2.1): [center] exactly in the middle of the page, so that those of panes side by
 * side line up, with [below] hanging under it without moving it, and [notice] over both, at the top, after a message that stays (R1.7). [top] is what covers
 * the page there, and [buttons] what floating buttons cover at its end: they fade out what scrolls under them, and the
 * middle is the one over them. What doesn't fit, in a low window or with large text, scrolls.
 */
@Composable
fun CenteredEmptyState(
    modifier: Modifier = Modifier,
    top: Dp = 0.dp,
    buttons: Dp = 0.dp,
    notice: @Composable () -> Unit = {},
    below: @Composable () -> Unit = {},
    center: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    val room = LocalPageRoom.current
    val fade = if (buttons > 0.dp) buttons + BUTTON_FADE else 0.dp
    Box(modifier.fillMaxSize()) {
        ScrollsClearOf(fade, room) {
            Layout(
                contents = listOf(
                    {
                        Column {
                            StayingMessage(Modifier.padding(horizontal = 16.dp).padding(top = NOTICE_MARGIN), bring = { scroll.animateScrollTo(0) }) { it == null }
                            notice()
                        }
                    },
                    center, below,
                ),
                modifier = Modifier.fillMaxSize().focusStaysClearOf(room, scroll).keyboardScroll(scroll, top = top + EMPTY_OUTLINE, bottom = buttons + EMPTY_OUTLINE)
                    // Without more to scroll to, only what is behind the buttons is covered.
                    .fadesUnderButtons(MaterialTheme.colorScheme.surface, fade) { if (scroll.maxValue > 0) 1f else 0f }.verticalScroll(scroll),
            ) { (notices, centers, belows), constraints ->
                // As tall as the page at least, which is the least height a scrolling area gives what is in it.
                val page = constraints.minHeight
                val whole = constraints.copy(minWidth = 0, minHeight = 0)
                val text = whole.offset(horizontal = -2 * EMPTY_SIDE.roundToPx())
                val over = notices.map { it.measure(whole) }
                val middle = centers.map { it.measure(text) }
                val under = belows.map { it.measure(text) }
                val covered = top.roundToPx()
                val from = covered + (over.maxOfOrNull { it.height } ?: 0)
                val height = middle.maxOfOrNull { it.height } ?: 0
                val at = maxOf(from, (page - buttons.roundToPx() - height) / 2)
                val beneath = at + height + EMPTY_GAP.roundToPx()
                val end = under.maxOfOrNull { beneath + it.height } ?: (at + height)
                // A message can cover more of the page's end than the buttons do.
                val message = room.underMessage(this)
                val fits = end <= page - buttons.roundToPx()
                val spare = maxOf(if (fits) 0 else maxOf(fade, EMPTY_GAP).roundToPx(), message)
                layout(constraints.maxWidth, maxOf(page, end + spare)) {
                    over.forEach { it.place(0, covered) }
                    middle.forEach { it.place((constraints.maxWidth - it.width) / 2, at) }
                    under.forEach { it.place((constraints.maxWidth - it.width) / 2, beneath) }
                }
            }
        }
    }
}

/** Under an empty state's text, over its button, and at the end of one that scrolls. */
private val EMPTY_GAP = 24.dp

/** The outline of focus around an empty state that scrolls keeps 4 dp clear of the bar over it, the buttons and the page's end. */
private val EMPTY_OUTLINE = FOCUS_ROOM + 4.dp

/** The least space beside an empty state's text. */
private val EMPTY_SIDE = 32.dp

/** The text of an empty state, centered. */
@Composable
fun EmptyStateText(text: String, title: Boolean = false) {
    StyledEmptyStateText(AnnotatedString(text), title)
}

/** The getting-started text: the pitch, then the tagline in italics on its own line. */
@Composable
fun PitchText() {
    val pitch = stringResource(R.string.home_start_text)
    val tagline = stringResource(R.string.home_start_tagline)
    StyledEmptyStateText(
        buildAnnotatedString {
            append(pitch)
            // The tagline always gets a line of its own.
            append('\n')
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(tagline) }
        },
        title = false,
    )
}

@Composable
private fun StyledEmptyStateText(text: AnnotatedString, title: Boolean) {
    Text(
        text,
        style = if (title) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
        color = if (title) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** The top bar button for backing up or restoring settings (R11.12). */
@Composable
fun BackupButton(onClick: () -> Unit) = TooltipIconButton(stringResource(R.string.backup_or_restore), onClick) {
    Icon(painterResource(R.drawable.ic_section_backup), contentDescription = stringResource(R.string.backup_or_restore))
}
