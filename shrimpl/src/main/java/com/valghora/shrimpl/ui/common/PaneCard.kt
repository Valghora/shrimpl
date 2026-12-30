package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.ui.theme.AppShapes

// Two-pane layouts show each pane as a rounded card on the window's surfaceContainer background,
// separated by a 24 dp gap (or the hinge of a dual-screen or book-posture
// device), as Material 3's list-detail layouts do. With one pane, screens stay edge to edge. (R1.1)

/** True inside a [PaneCard]: screens use the pane's color for their top bars. */
val LocalInPane = staticCompositionLocalOf { false }

/** The background behind pane cards: the window and caption bar color. */
@Composable
fun paneBackground(): Color = MaterialTheme.colorScheme.surfaceContainer

/** Which edge of the window a pane is on; it takes that side's window insets and margin. */
enum class PaneSide { START, END }

/**
 * Shows [content] as a rounded pane card when [twoPane], else across the window. The card takes the window
 * insets on its own side, so the screens inside don't pad for them again.
 */
@Composable
fun PaneCard(twoPane: Boolean, side: PaneSide, content: @Composable () -> Unit) {
    val insets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Vertical + if (side == PaneSide.START) WindowInsetsSides.Start else WindowInsetsSides.End,
    )
    val margins = when (side) {
        PaneSide.START -> PaddingValues(start = PANE_MARGIN, top = PANE_TOP_MARGIN, bottom = PANE_MARGIN)
        PaneSide.END -> PaddingValues(end = PANE_MARGIN, top = PANE_TOP_MARGIN, bottom = PANE_MARGIN)
    }
    // Pads for this pane's own edges; the inner edge's insets are consumed, not padded twice.
    val inCard = Modifier.windowInsetsPadding(insets).consumeWindowInsets(WindowInsets.safeDrawing).padding(margins)
    // Invariant: one composition with one pane or two. Saved state is found by its place in the composition, so
    // a branch without the card would lose what a page saved when the window is resized across the two.
    Surface(color = if (twoPane) paneBackground() else MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Box(if (twoPane) inCard else Modifier) {
            Surface(
                shape = if (twoPane) AppShapes.Pane else RectangleShape,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxSize(),
            ) {
                CompositionLocalProvider(LocalInPane provides twoPane, content = content)
            }
        }
    }
}

/** The space between a pane card and the window's edges. */
internal val PANE_MARGIN = 16.dp
private val PANE_TOP_MARGIN = 8.dp
