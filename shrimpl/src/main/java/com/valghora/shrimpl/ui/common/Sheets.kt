package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.valghora.shrimpl.ui.theme.AppShapes

// Bottom sheets and the popups that stand in for them beside two panes (docs/SHRIMPL_SPEC.md R1.1, R1.3).
// [showsPopups] picks between them; the sizes and their reasons are in docs/WINDOW_SIZES.md. Whatever a
// screen keeps in one of them (a choice, a scroll position) is held above both, so it survives a resize
// that swaps them.

/**
 * A bottom sheet's or popup's color (docs/SHRIMPL_SPEC.md R1.3): surfaceContainer, one tone under the
 * surfaceContainerHigh of the items in it, as the web apps' App options are (docs/TEMPLATE_SPEC.md T5.8).
 */
@Composable
fun sheetColor(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * A bottom sheet's state (docs/SHRIMPL_SPEC.md R1.3): it opens at full height and has no half-open
 * stop. Without that stop, content that grows or shrinks while the sheet is open can't leave it
 * resting on a stop that no longer exists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullSheetState(): SheetState =
    rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))

/**
 * Shrimpl's bottom sheet (docs/SHRIMPL_SPEC.md R1.3), at most as tall as the window below its status or
 * title bar, less [SHEET_TOP_GAP] where the window is large enough for the gap. A swipe, Back, Esc
 * or a tap outside calls [onDismiss] once the sheet is gone, and does nothing unless [dismissible].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullSheet(
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberFullSheetState(),
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val gap = isMediumWidth() && isMediumHeight()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetColor(),
        // Invariant: a sheet that can't be dismissed takes no gesture at all. Material slides the sheet
        // away before it asks, so refusing in onDismissRequest would leave it open but out of sight
        // (docs/SHRIMPL_SPEC.md R3.4, BuildSheetHeightTest).
        sheetGesturesEnabled = dismissible,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = dismissible, shouldDismissOnClickOutside = dismissible),
        // The sheet never reaches the bars at the top, so it leaves no room for them inside.
        contentWindowInsets = { BottomSheetDefaults.standardWindowInsets },
    ) {
        val density = LocalDensity.current
        val reserved = WindowInsets.safeDrawing.getTop(density) + if (gap) with(density) { SHEET_TOP_GAP.roundToPx() } else 0
        Column(Modifier.reserveHeight(reserved), content = content)
    }
}

/** Measures the content with [pixels] less room, so the sheet around it ends that much lower. */
private fun Modifier.reserveHeight(pixels: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(maxHeight = (constraints.maxHeight - pixels).coerceAtLeast(constraints.minHeight)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * A popup in the middle of the window (docs/SHRIMPL_SPEC.md R1.3): [title], with [leading] before it and
 * [subtitle] under it, then [content], which scrolls with [scroll], then [buttons] at the end. At most
 * [width] wide and [POPUP_MAX_HEIGHT] tall, and always [POPUP_MARGIN] clear of the window's edges and
 * bars; as tall as its content, or, with [fullHeight], as tall as it can be. Back, Esc or a tap outside
 * calls [onDismiss].
 *
 * Its own dialog rather than Material's, which is never wider than 560 dp (docs/DEVIATIONS.md).
 */
@Composable
fun CenteredPopup(
    title: String,
    onDismiss: () -> Unit,
    width: Dp = POPUP_WIDTH,
    fullHeight: Boolean = false,
    scroll: ScrollState = rememberScrollState(),
    leading: @Composable (RowScope.() -> Unit)? = null,
    subtitle: @Composable (() -> Unit)? = null,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    // The dialog fills the window, so the margins are measured from the window's own edges and bars.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            Box(Modifier.safeDrawingPadding().padding(POPUP_MARGIN), contentAlignment = Alignment.Center) {
                Surface(
                    shape = AppShapes.Surface,
                    color = sheetColor(),
                    modifier = Modifier.widthIn(max = width).fillMaxWidth().heightIn(max = POPUP_MAX_HEIGHT).semantics { paneTitle = title },
                ) {
                    Column {
                        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                leading?.invoke(this)
                                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.asHeading())
                            }
                            subtitle?.invoke()
                        }
                        Column(Modifier.weight(1f, fill = fullHeight).verticalScroll(scroll).padding(horizontal = 24.dp), content = content)
                        Row(
                            Modifier.align(Alignment.End).padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            content = buttons,
                        )
                    }
                }
            }
        }
    }
}

/** How far below the title bar a bottom sheet stops. */
internal val SHEET_TOP_GAP = 56.dp

/** The Changelog's and App icon's popup: as wide as the settings column (R3.5). */
internal val POPUP_WIDTH = 720.dp

/** A popup of a few short lines: build progress and the sources of a custom icon. */
internal val SMALL_POPUP_WIDTH = 480.dp

internal val POPUP_MAX_HEIGHT = 800.dp

/** The least space between a popup and the window's edges and bars. */
internal val POPUP_MARGIN = 56.dp
