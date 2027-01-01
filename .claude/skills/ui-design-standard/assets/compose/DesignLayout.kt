package com.example.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The top bar of a list or a page (the skill's references/layout.md, "A page's top bar"): [navigation] (a back arrow, or
 * nothing), the large [title], and [actions] at the end. With one pane, pass how far the page is [scrolled] in px: the title
 * shrinks and the bar takes the container color with it. With two, pass null, and it stays put. [padding]: 4 dp for a list,
 * [pageBarPadding] for a page.
 *
 * For a `ScrollState`: `{ scroll.value }`. For a lazy list:
 * `{ if (list.firstVisibleItemIndex > 0) Int.MAX_VALUE else list.firstVisibleItemScrollOffset }`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LargeTitleBar(
    title: String,
    scrolled: (() -> Int)?,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = Space.space4),
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val distance = with(LocalDensity.current) { Sizes.titleCollapse.toPx() }
    // Derived, so the bar recomposes only while the title is between its two sizes.
    val collapsed by remember(scrolled, distance) { derivedStateOf { scrolled?.let { (it() / distance).coerceIn(0f, 1f) } ?: 0f } }
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(
        modifier
            .fillMaxWidth()
            .background(lerp(scheme.surface, scheme.surfaceContainer, collapsed))
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            // One height, so the arrow and the actions stay where they are.
            .heightIn(min = Sizes.topBar)
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        navigation?.invoke()
        Text(
            title,
            style = lerp(type.headlineLarge, type.titleLarge, collapsed),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = if (navigation != null) Space.space8 else ICON_INSET).semantics { heading() },
        )
        actions()
    }
}

/** How wide a page's column is in [available] width, and where it starts: beside the list, or [onePane]. */
fun pageColumn(available: Dp, onePane: Boolean): Pair<Dp, Dp> {
    val widest = if (onePane) Sizes.columnOnePane else Sizes.columnBesideList
    val side = if (onePane) Sizes.pageMargin else Sizes.columnSide
    val width = minOf(widest, available - side * 2)
    if (!onePane && width < Sizes.columnMin) return available - Sizes.pageMargin * 2 to Sizes.pageMargin
    return width to (available - width) / 2
}

/**
 * The sides of a page's top bar, so that it goes with the page's column. With one pane it reaches 12 dp outside the column.
 * Beside the list the title, or the back arrow before it, starts [Sizes.titleInset] inside the column, and the last icon ends as
 * far inside the other end. [lastIconWidth]: what shows of that icon, 4 dp for the three dots.
 */
fun pageBarPadding(available: Dp, onePane: Boolean, lastIconWidth: Dp = Sizes.icon): PaddingValues {
    val (width, start) = pageColumn(available, onePane)
    if (onePane) return PaddingValues(horizontal = start - ICON_INSET)
    val besideIcon = (Sizes.touchTarget - lastIconWidth) / 2
    return PaddingValues(
        start = start + Sizes.titleInset - ICON_INSET,
        end = (available - start - width + Sizes.titleInset - besideIcon).coerceAtLeast(0.dp),
    )
}

/** An icon starts this far into its touch area. */
private val ICON_INSET = (Sizes.touchTarget - Sizes.icon) / 2

/**
 * What covers a page for a list, a picker or a task: a popup where [popup] (see showsPopups), else a bottom sheet, with the
 * same [title], [content] and [buttons] in both. [buttons] go from Cancel to the one that carries on, which is filled in the
 * sheet and a text button in the popup. [small]: a few short lines. [dismissible] false while a task runs that only its
 * Cancel may end. [sheetTopGap]: see the function of that name.
 *
 * Keep what the user did in it (a choice, a scroll position) above this, so it survives a resize that swaps the two.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetOrPopup(
    title: String,
    popup: Boolean,
    onDismiss: () -> Unit,
    small: Boolean = false,
    dismissible: Boolean = true,
    sheetTopGap: Dp = 0.dp,
    buttons: @Composable (popup: Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val color = MaterialTheme.colorScheme.surfaceContainer
    val dismiss by rememberUpdatedState(onDismiss)
    if (popup) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(dismissible, dismissible, usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // The dialog fills the window, so to Android no press is outside it.
                if (dismissible) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
                Surface(
                    shape = DesignShapes.Surface,
                    color = color,
                    modifier = Modifier
                        .safeDrawingPadding()
                        .padding(Sizes.popupMargin)
                        .widthIn(max = if (small) Sizes.smallPopupWidth else Sizes.popupWidth)
                        .fillMaxWidth()
                        .heightIn(max = Sizes.popupMaxHeight)
                        .semantics { paneTitle = title },
                ) {
                    Column(Modifier.padding(Space.space24)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                        FadingContent(Modifier.weight(1f, fill = false).padding(top = Space.space16), content)
                        ButtonRow(Modifier.padding(top = Space.space16)) { buttons(true) }
                    }
                }
            }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            // Open or gone: no half-open stop.
            sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
            containerColor = color,
            sheetGesturesEnabled = dismissible,
            modifier = Modifier.padding(top = sheetTopGap),
        ) {
            Column(Modifier.navigationBarsPadding().padding(bottom = Sizes.buttonMargin)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = Space.space24).padding(bottom = Space.space12).semantics { heading() },
                )
                FadingContent(Modifier.weight(1f, fill = false).padding(horizontal = Space.space16), content)
                ButtonRow(Modifier.padding(horizontal = Space.space24).padding(top = Space.space16)) { buttons(false) }
            }
        }
    }
}

/** A sheet's or popup's buttons, at the end. Those that don't fit go on to the next line. */
@Composable
private fun ButtonRow(modifier: Modifier, buttons: @Composable () -> Unit) = FlowRow(
    modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Sizes.buttonGap, Alignment.End),
    itemVerticalAlignment = Alignment.CenterVertically,
) { buttons() }

/** [content], which scrolls and fades out at its bottom for as long as there is more to scroll to. */
@Composable
private fun FadingContent(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val color = MaterialTheme.colorScheme.surfaceContainer
    Column(
        modifier
            .drawWithContent {
                drawContent()
                val height = minOf(Sizes.mainButtonFade.toPx(), size.height / 4)
                val strength = ((scroll.maxValue - scroll.value) / height).coerceIn(0f, 1f)
                if (strength > 0f) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to color.copy(alpha = 0f), 1f to color.copy(alpha = strength),
                            startY = size.height - height, endY = size.height,
                        ),
                    )
                }
            }
            .verticalScroll(scroll),
        content = content,
    )
}
