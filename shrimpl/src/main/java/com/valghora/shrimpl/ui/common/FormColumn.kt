package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R

// The settings column (docs/SHRIMPL_SPEC.md R3.5), shared by every page of settings items: an app's
// settings, the configuration page and Shrimpl's own settings. Beside the list the page is one column,
// with the page title over its section labels and the top bar's last button at its end. One definition
// keeps the pages in step.

/**
 * A scrolling page of settings sections in the settings column. With one pane, or
 * in a pane too narrow for the column, the sections take the full width with a 16 dp margin. [scrollState]
 * is shared with the page's [PageTopBar], which collapses as the page scrolls. It goes in a [PageScaffold]: the last
 * section ends [bottom] above the navigation bar, or higher where the page's [ActionButtons] and their shade come, or a message, and
 * keyboard focus stays clear of them (R1.3). In a low page the buttons come after the last section instead of floating. A
 * page that never has buttons keeps no room for them ([acts]). A message that stays comes first (R1.7), if what it is about is this page as a
 * whole ([about]) and not a section of it, which has its own place for one.
 */
@Composable
fun FormColumnLayout(
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    bottom: Dp = 32.dp,
    acts: Boolean = true,
    about: (Any?) -> Boolean = { it == null },
    content: @Composable ColumnScope.() -> Unit,
) {
    val inPane = LocalInPane.current
    val room = LocalPageRoom.current
    val end = if (acts) actionRoom(room) else 0.dp
    BoxWithConstraints(modifier.fillMaxSize()) {
        val column = formColumn(maxWidth, inPane)
        val margin = if (inPane) FULL_WIDTH_MARGIN else onePaneMargin(maxWidth)
        val usual = LocalBringIntoViewSpec.current
        ScrollsClearOf(end, room) {
            // The scroll area fills the pane; the column inside it gets its own width (a width set after
            // fillMaxSize on the same modifier can't shrink it).
            Column(Modifier.fillMaxSize().focusStaysClearOf(room, scrollState).verticalScroll(scrollState)) {
                val sections = if (column == null) {
                    Modifier.fillMaxWidth().padding(horizontal = margin)
                } else {
                    Modifier.padding(start = column.start).width(column.width)
                }
                val buttons = room.buttons
                Column(if (buttons == null) sections.endsAbove(room, maxOf(end, bottom + room.inset)) else sections) {
                    // Only the page itself is under the button, not a row in it that scrolls sideways.
                    CompositionLocalProvider(LocalBringIntoViewSpec provides usual, LocalPageScroll provides scrollState) {
                        StayingMessage(Modifier.padding(top = NOTICE_MARGIN, bottom = NOTICE_UNDER), bring = { scrollState.animateScrollTo(0) }, holds = about)
                        content()
                    }
                }
                if (buttons != null) {
                    // As far from the edges as the scaffold has a floating one.
                    Box(
                        Modifier.fillMaxWidth().endsAbove(room, BUTTON_MARGIN + room.inset).padding(horizontal = SCAFFOLD_BUTTON_MARGIN).padding(top = BUTTON_MARGIN),
                        contentAlignment = Alignment.CenterEnd,
                    ) { buttons() }
                }
            }
        }
        if (end > 0.dp) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(end).graphicsLayer { alpha = room.shade() }.buttonFade(MaterialTheme.colorScheme.surface))
        }
    }
}

/** Over a notice or a message on a page, and under one that has another or a list under it. */
val NOTICE_MARGIN = 12.dp

/** Under one, before what brings at least 8 dp of its own. */
val NOTICE_UNDER = 4.dp

/**
 * The widest the settings grow beside the list (R3.5): a description beside a value then runs about 70
 * characters a line, within comfortable reading length.
 */
private val MAX_COLUMN = 720.dp

/**
 * The widest the settings grow with one pane (R3.5): the widest Googlebook window snapped to half the
 * screen (about 956 dp, docs/GOOGLEBOOKS.md) less its margins, so the settings fill all of them.
 */
private val MAX_ONE_PANE_COLUMN = 924.dp

/** The margin of a page that takes the full width: with one pane, or in a pane too narrow for the column. */
private val FULL_WIDTH_MARGIN = 16.dp

/**
 * The side margin of a page with one pane [width] wide: 16 dp, or more on a wide window so the page
 * is never wider than [MAX_ONE_PANE_COLUMN] (R3.5).
 */
private fun onePaneMargin(width: Dp): Dp = maxOf(FULL_WIDTH_MARGIN, (width - MAX_ONE_PANE_COLUMN) / 2)

/** Narrower than this, the page takes the full width instead. */
private val MIN_COLUMN = 360.dp

/** The least space on either side of the column. */
private val SIDE_MARGIN = 24.dp

/** Where the form's column sits in a pane: [start] from the pane's start edge, [width] wide (R3.5). */
data class FormColumn(val start: Dp, val width: Dp)

/**
 * The form's column in a pane [paneWidth] wide beside the list ([inPane]): at most 720 dp, centred. Null
 * with one pane, or a pane too narrow: the form then takes the full width.
 */
fun formColumn(paneWidth: Dp, inPane: Boolean): FormColumn? {
    if (!inPane) return null
    val width = minOf(MAX_COLUMN, paneWidth - SIDE_MARGIN * 2)
    if (width < MIN_COLUMN) return null
    return FormColumn((paneWidth - width) / 2, width)
}

/**
 * Puts a page's floating button at the end of what [FormColumnLayout] shows in a pane [paneWidth] wide, not
 * of the pane (R3.5). For the scaffold's floating button, which has a margin of its own.
 */
@Composable
fun Modifier.atContentEnd(paneWidth: Dp): Modifier {
    val inPane = LocalInPane.current
    val side = formColumn(paneWidth, inPane)?.start ?: if (inPane) FULL_WIDTH_MARGIN else onePaneMargin(paneWidth)
    // At the start as well, so buttons that need all the width end at the column's other edge.
    return padding(start = side + SCAFFOLD_BUTTON_MARGIN, end = (side - SCAFFOLD_BUTTON_MARGIN).coerceAtLeast(0.dp))
}

/**
 * One of the pages that slide within a [PageScaffold], from which its buttons and messages float over each of them: a settings column
 * ([FormColumnLayout], which says what [about] is) under its [title]. [onBack] and [onClose] are those of [PageTopBar].
 */
@Composable
fun FormPage(
    title: String,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    lastIconHalfWidth: Dp = MORE_ICON_HALF_WIDTH,
    acts: Boolean = true,
    about: (Any?) -> Boolean = { it == null },
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = BarredPage(title, onBack, onClose, lastIconHalfWidth, actions) { padding, scroll ->
    FormColumnLayout(Modifier.padding(padding).then(modifier), scroll, acts = acts, about = about, content = content)
}

/** [FormPage] with any [content], which gets the space of the bar over it, and what its bar collapses with. */
@Composable
fun BarredPage(
    title: String,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    lastIconHalfWidth: Dp = MORE_ICON_HALF_WIDTH,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues, ScrollState) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val paneWidth = maxWidth
    val scroll = rememberScrollState()
    Scaffold(topBar = { PageTopBar(title, paneWidth, onBack, onClose, scroll = scroll, lastIconHalfWidth = lastIconHalfWidth, actions = actions) }) { padding ->
        content(padding.withoutBottom(), scroll)
    }
}

/** What the page, sheet, popup or dialog around scrolls with, for what is dragged in it to scroll it; null where it doesn't. */
val LocalPageScroll = compositionLocalOf<ScrollState?> { null }

/** The space Material's scaffold leaves beside a floating button. */
private val SCAFFOLD_BUTTON_MARGIN = 16.dp

/**
 * The top bar of every settings page (R3.5): the page's large [title], with [actions] at its end.
 *
 * With one pane a back arrow starts the bar, which goes to the page before, [onBack], or closes this one,
 * [onClose]. As [scroll] moves the page, the title shrinks to the usual top bar size and the bar takes the
 * container color, as Material's large top app bar does.
 *
 * Beside the list the bar stays as it is while the page scrolls under it, and nothing in it closes the page,
 * as the list is never covered. The title starts where the section labels do, and the last of [actions] ends as far
 * inside the column's other end, going by what shows of its icon: [lastIconHalfWidth]. A back arrow takes the
 * title's place at the start and moves it along, only where there is a page to go back to ([onBack] isn't null).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageTopBar(
    title: String,
    paneWidth: Dp,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState? = null,
    lastIconHalfWidth: Dp = MORE_ICON_HALF_WIDTH,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val inPane = LocalInPane.current
    val column = formColumn(paneWidth, inPane)
    val density = LocalDensity.current
    // 0 at the top of the page, 1 once it has scrolled by COLLAPSE_DISTANCE (one pane only). Derived, so
    // the bar recomposes only while the title is between sizes, not on every scrolled pixel.
    val distance = with(density) { COLLAPSE_DISTANCE.toPx() }
    // Invariant: only a page with one pane collapses. A pane too narrow for the column has no column
    // either, but its bar stays put in the pane's color (PageTopBarTest).
    val collapsing = !inPane && scroll != null
    // With one pane on a wide window the page is narrower than the window; the bar moves in with it.
    val onePaneShift = if (inPane) 0.dp else onePaneMargin(paneWidth) - FULL_WIDTH_MARGIN
    val collapsed by remember(scroll, distance, collapsing) {
        derivedStateOf { if (collapsing) (scroll.value / distance).coerceIn(0f, 1f) else 0f }
    }
    // What starts the bar beside the list, the arrow's icon or the title, lines up with the section labels.
    val inPaneInset = if (onBack == null) TITLE_GAP else ICON_INSET
    LargeTitleBar(
        title = title,
        collapsed = collapsed,
        navigation = { (onBack ?: onClose.takeIf { !inPane })?.let { BackButton(it) } },
        modifier = modifier,
        start = if (inPane) (column?.start ?: FULL_WIDTH_MARGIN) + SECTION_LABEL_INSET - inPaneInset else BAR_EDGE + onePaneShift,
        end = if (inPane) {
            val columnEnd = column?.let { paneWidth - (it.start + it.width) } ?: FULL_WIDTH_MARGIN
            (columnEnd + SECTION_LABEL_INSET + lastIconHalfWidth - BUTTON_HALF).coerceAtLeast(0.dp)
        } else {
            BAR_EDGE + onePaneShift
        },
        actions = actions,
    )
}

@Composable
private fun BackButton(onBack: () -> Unit) = TooltipIconButton(stringResource(R.string.action_back), onBack) {
    Icon(Symbols.ArrowBack, contentDescription = stringResource(R.string.action_back))
}

/**
 * The large-title bar every Shrimpl page uses (Home and the settings pages, R2.1, R3.5): [navigation]
 * (a back arrow, or Home's glyph), the [title] in large type, and [actions] at the end. [collapsed] runs
 * from 0 (large title on the page's background) to 1 (the usual title size on the container color),
 * as the page scrolls; a bar that stays put passes 0. The bar keeps one height, so only the title
 * moves.
 *
 * Invariant: [navigation] and [actions] don't move as the bar collapses. They are centered in it, so a bar that got
 * shorter would move the back arrow up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LargeTitleBar(
    title: String,
    collapsed: Float,
    navigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    start: Dp = BAR_EDGE,
    end: Dp = BAR_EDGE,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val typography = MaterialTheme.typography
    Row(
        modifier
            .fillMaxWidth()
            .background(lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceContainer, collapsed))
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            // One height whether expanded or collapsed: only the title changes size, so the arrow and
            // the actions centred beside it stay where they are as the page scrolls.
            .heightIn(min = BAR_HEIGHT)
            .padding(start = start, end = end),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TooltipsBelow(navigation)
        Text(
            title,
            style = lerp(typography.headlineLarge, typography.titleLarge, collapsed),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = TITLE_GAP).asHeading(),
        )
        TooltipsBelow { actions() }
    }
}

/** How far a list must scroll before a collapsing bar is fully collapsed. */
val COLLAPSE_DISTANCE = 56.dp

/** The bar's height; the large title's 40 dp line fits in it. */
private val BAR_HEIGHT = 64.dp

/** The bar's start and end padding with one pane, as Material's top app bar has. */
private val BAR_EDGE = 4.dp

/** Before the title, after the back arrow's button where there is one. */
private val TITLE_GAP = 8.dp

/** The section labels sit 4 dp in from the column's edge (SettingsSection). */
val SECTION_LABEL_INSET = 4.dp

/** Half an icon button's 48 dp touch target. */
private val BUTTON_HALF = 24.dp

/** A 24 dp icon starts this far into its 48 dp button. */
private val ICON_INSET = 12.dp

/** Half of what shows of the three dots in their 24 dp icon. */
val MORE_ICON_HALF_WIDTH = 2.dp

/** From the middle of [BackupButton]'s 24 dp icon to the end of its circle. */
val BACKUP_ICON_HALF_WIDTH = 9.dp
