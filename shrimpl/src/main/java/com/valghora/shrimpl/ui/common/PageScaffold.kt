package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/**
 * A page of Shrimpl: its [topBar] over its [content], with its [buttons] floating at the bottom end and [messages] above
 * those (docs/SHRIMPL_SPEC.md R1.3, R1.7), all of it above the on-screen keyboard. [topBar] and [buttons] get the width
 * of the page's pane.
 *
 * What floats covers the end of the page, so what scrolls in [content] ends above it and keeps what gets keyboard focus
 * clear of it, by [LocalPageRoom]: a [FormColumnLayout] does so by itself. [focus] keeps the keyboard focus on the page
 * when a message goes with the button that has it.
 */
@Composable
fun PageScaffold(
    messages: MessageState,
    topBar: @Composable (paneWidth: Dp) -> Unit,
    focus: PageFocus = remember { PageFocus() },
    showsShared: Boolean = !LocalInPane.current,
    buttons: @Composable (paneWidth: Dp) -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val density = LocalDensity.current
    var buttonHeight by remember { mutableIntStateOf(0) }
    var messageHeight by remember { mutableIntStateOf(0) }
    // Padding, not fitInside with the IME rulers: those size the page by where it sits in the window, so a page sliding
    // in from beyond its edge (R1.1) would be measured with no room and stay blank.
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding().then(focus.modifier)) {
        val paneWidth = maxWidth
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { topBar(paneWidth) },
            floatingActionButton = { Box(Modifier.onSizeChanged { buttonHeight = it.height }) { buttons(paneWidth) } },
            snackbarHost = { Box(Modifier.onSizeChanged { messageHeight = it.height }) { MessageHost(messages, focus, showsShared) } },
        ) { padding ->
            val inset = padding.calculateBottomPadding()
            val buttonRoom = with(density) { buttonHeight.toDp() }
            val room = remember(buttonRoom, inset) { PageRoom(buttonRoom, inset) { messageHeight } }
            CompositionLocalProvider(LocalPageRoom provides room) { content(padding) }
        }
    }
}

/**
 * What covers the end of a page (docs/SHRIMPL_SPEC.md R1.3): floating buttons [buttonHeight] tall, 0 while there are none,
 * over the [inset] of the navigation bar, and a message above both, [messageHeight] pixels tall with the space around it.
 */
@Stable
class PageRoom(val buttonHeight: Dp = 0.dp, val inset: Dp = 0.dp, private val messageHeight: () -> Int = { 0 }) {
    /**
     * How many pixels of the page's end are under a message, 0 while none shows. It changes with every frame as one comes
     * or goes, so read it in layout, not in composition.
     */
    fun underMessage(density: Density): Int {
        val height = messageHeight()
        if (height == 0) return 0
        return height + with(density) { (if (buttonHeight > 0.dp) buttonHeight + BUTTON_MARGIN + inset else inset).roundToPx() }
    }
}

/** The room to leave at the end of the page that is open; none outside a [PageScaffold]. */
val LocalPageRoom = compositionLocalOf { PageRoom() }

/** Leaves [least] under this, the last of a page, or as much as [room]'s message covers where that is more. */
fun Modifier.endsAbove(room: PageRoom, least: Dp): Modifier = layout { measurable, constraints ->
    val end = maxOf(least.roundToPx(), room.underMessage(this))
    val placeable = measurable.measure(constraints.offset(vertical = -end))
    layout(placeable.width, constraints.constrainHeight(placeable.height + end)) { placeable.place(0, 0) }
}
