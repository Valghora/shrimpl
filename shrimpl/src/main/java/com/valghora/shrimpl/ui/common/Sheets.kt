package com.valghora.shrimpl.ui.common

import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
 * title bar, less [SHEET_TOP_GAP], or [SMALL_SHEET_TOP_GAP] in a narrow window; a short window has no gap. A swipe, Back, Esc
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
    val gap = when {
        !isMediumHeight() -> 0.dp
        isMediumWidth() -> SHEET_TOP_GAP
        else -> SMALL_SHEET_TOP_GAP
    }
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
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
        if (dismissible) OnEsc {
            scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) latestOnDismiss() }
        }
        val density = LocalDensity.current
        val reserved = WindowInsets.safeDrawing.getTop(density) + with(density) { gap.roundToPx() }
        Column(Modifier.reserveHeight(reserved), content = content)
    }
}

/**
 * Runs [onEsc] when an Esc that nothing in this window took is released, wherever the focus is. Material's sheet
 * ignores the key, which closes Compose's own dialogs then too.
 *
 * Invariant: only the release of an Esc pressed here runs it. A key still held once the sheet is gone would go to the
 * page under it, and a release alone comes from a press that a tooltip took or that began before this showed.
 */
@Composable
private fun OnEsc(onEsc: () -> Unit) {
    val view = LocalView.current
    val latest by rememberUpdatedState(onEsc)
    DisposableEffect(view) {
        var pressed = false
        val listener = View.OnUnhandledKeyEventListener { _, event ->
            val esc = event.keyCode == KeyEvent.KEYCODE_ESCAPE
            if (esc && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                pressed = true
            } else if (esc && event.action == KeyEvent.ACTION_UP) {
                if (pressed && !event.isCanceled) latest()
                pressed = false
            }
            esc
        }
        view.addOnUnhandledKeyEventListener(listener)
        onDispose { view.removeOnUnhandledKeyEventListener(listener) }
    }
}

/**
 * A sheet's page whose [buttons] float at the bottom end over its [content], which fades out under them
 * (docs/SHRIMPL_SPEC.md R1.3). The content gets the space to leave under what scrolls, as tall as the buttons and their fade
 * at any text size, so its end scrolls clear of both, and draws the fade there ([fadesUnderButtons]). The page is as
 * tall as it can be.
 */
@Composable
fun FloatingButtonsLayout(
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.(clearance: Dp) -> Unit,
) {
    var floating by remember { mutableIntStateOf(0) }
    val clearance = with(LocalDensity.current) { floating.toDp() }
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp).navigationBarsPadding()) {
        Column { ScrollsClearOf(clearance) { content(clearance) } }
        ButtonRow(
            Modifier
                .align(Alignment.BottomEnd)
                .onSizeChanged { floating = it.height }
                .padding(top = BUTTON_FADE, bottom = BUTTON_MARGIN),
            buttons,
        )
    }
}

/**
 * The buttons of a sheet or a popup at its bottom end, the one that carries on last (docs/SHRIMPL_SPEC.md R1.3). Those
 * that don't fit on a line beside each other, as with large text, go on to the next.
 */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, buttons: @Composable RowScope.() -> Unit) = FlowRow(
    modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
) { buttons() }

/**
 * How much of My Apps' bottom fades out under its buttons ([room]), over the navigation bar (docs/SHRIMPL_SPEC.md R1.3):
 * always with one pane, and beside a page only while they show.
 */
@Composable
fun homeFade(room: PageRoom = LocalPageRoom.current): Dp =
    if (LocalInPane.current && room.buttonHeight == 0.dp) 0.dp else LONG_FADE + room.buttonHeight + BUTTON_MARGIN + room.inset

/**
 * The room a form keeps at its end for its [ActionButtons] ([room]) and what fades out over them, over the navigation bar (docs/SHRIMPL_SPEC.md R1.3). It
 * is there without them as well: they come once something is changed, and would cover the last setting as it is. A page
 * that has its buttons at its end needs none.
 */
fun actionRoom(room: PageRoom): Dp =
    if (room.buttons != null) 0.dp else BUTTON_FADE + maxOf(room.buttonHeight, ACTION_BUTTON_ROOM) + BUTTON_MARGIN + room.inset

/**
 * The fade under floating buttons, from clear at the top to solid [color] where the buttons' upper part
 * is, and solid below, so what scrolls under them doesn't run into their words (docs/SHRIMPL_SPEC.md R1.3).
 * [strength], from 0 to 1, is how much of the fade shows over the buttons, for ones that stay while the page
 * under them changes; behind the buttons themselves it is always solid then. [fade] is how far over the buttons it starts.
 */
fun Modifier.buttonFade(color: Color, fade: Dp = BUTTON_FADE, strength: () -> Float = { 1f }): Modifier = drawBehind { drawButtonFade(color, 0f, fade, strength()) }

/** [buttonFade] over the last [height] of what scrolls, drawn by that itself: the outline of its focus goes over it ([keyboardScroll]). */
fun Modifier.fadesUnderButtons(color: Color, height: Dp, fade: Dp = BUTTON_FADE, strength: () -> Float = { 1f }): Modifier = drawWithContent {
    drawContent()
    if (height > 0.dp) drawButtonFade(color, size.height - height.toPx(), fade, strength())
}

private fun DrawScope.drawButtonFade(color: Color, top: Float, fade: Dp, strength: Float) {
    val end = top + (fade + BUTTON_MARGIN).toPx()
    val gradient = Brush.verticalGradient(0f to color.copy(alpha = 0f), 0.7f to color.copy(alpha = 0.94f), 1f to color, startY = top, endY = end)
    drawRect(gradient, topLeft = Offset(0f, top), alpha = strength)
    if (strength < 1f) drawRect(color, topLeft = Offset(0f, top + fade.toPx()))
}

/**
 * Lists in [content] scroll what gets keyboard focus clear of the last [clearance] of their height, where
 * buttons and their fade are over them, instead of leaving it under those (docs/SHRIMPL_SPEC.md R1.3).
 */
@Composable
fun ScrollsClearOf(clearance: Dp, content: @Composable () -> Unit) {
    val covered = with(LocalDensity.current) { clearance.toPx() }
    KeepsFocusClearOf(remember(covered) { { covered } }, content)
}

/** [ScrollsClearOf], for a page whose [room] a message can take more of than its [fade] while it shows. */
@Composable
fun ScrollsClearOf(fade: Dp, room: PageRoom, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val covered: (Float) -> Float = remember(fade, room, density) { { maxOf(with(density) { fade.toPx() }, room.underMessage(density).toFloat()) } }
    KeepsFocusClearOf(covered, content)
}

/** [ScrollsClearOf], where how many pixels are [covered] depends on the list's height. */
@Composable
private fun KeepsFocusClearOf(covered: (height: Float) -> Float, content: @Composable () -> Unit) {
    val usual = LocalBringIntoViewSpec.current
    val clear = remember(usual, covered) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                usual.calculateScrollDistance(offset, size, (containerSize - covered(containerSize)).coerceAtLeast(0f))
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides clear, content = content)
}

/**
 * What scrolls over the buttons of a sheet, popup or dialog that is as tall as its contents (docs/SHRIMPL_SPEC.md R1.3):
 * [content] in a column [padding] from the edges, with [scroll]. It fades into [color], the one behind it, right over the
 * buttons, as strongly as there is more to scroll to: not at the end, nor where everything fits, so the fade needs no
 * room of its own. What gets keyboard focus scrolls clear of it, and the keyboard scrolls what can't get it
 * ([keyboardScroll], which [beside] and [top] are for).
 */
@Composable
fun FadingColumn(
    color: Color,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    padding: PaddingValues = PaddingValues(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    beside: Dp = 0.dp,
    top: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val full = with(LocalDensity.current) { LONG_FADE.toPx() }
    val fade = remember(full) { { height: Float -> minOf(full, height / FADE_SHARE) } }
    KeepsFocusClearOf(fade) {
        Column(
            // Buttons are right under what ends in a space of its own, so the outline of focus takes that.
            modifier.keyboardScroll(scroll, beside, top, bottom = minOf(padding.calculateBottomPadding(), FOCUS_ROOM)).drawWithContent {
                drawContent()
                val height = fade(size.height)
                val strength = ((scroll.maxValue - scroll.value) / full).coerceIn(0f, 1f)
                val top = Offset(0f, size.height - height)
                val gradient = Brush.verticalGradient(0f to color.copy(alpha = 0f), 0.9f to color.copy(alpha = 0.94f), 1f to color, startY = top.y)
                if (strength > 0f) drawRect(gradient, topLeft = top, alpha = strength)
            }.verticalScroll(scroll).padding(padding),
            verticalArrangement = verticalArrangement,
        ) { CompositionLocalProvider(LocalPageScroll provides scroll) { content() } }
    }
}

/**
 * The keyboard scrolls [scroll]'s contents, which nothing in them would do that can't be selected, such as a long text or
 * the apps of a build (docs/SHRIMPL_SPEC.md R1.3, WCAG 2.1.1). While there is more than fits, the area takes keyboard
 * focus and the arrow keys scroll it, on to its end and then to the next control. Page Up, Page Down, Home and End do
 * so from the controls in it too.
 *
 * An outline shows the focus (WCAG 1.4.11), [FOCUS_SIDE] from the sides of the sheet, popup, dialog or page, which the
 * area is [beside] from, and as far over its top and bottom as the contents need to stay clear of it. [top] and [bottom]
 * are how much of the area to leave out there: what buttons cover, and [FOCUS_ROOM] where nothing is drawn beyond it.
 */
@Composable
fun Modifier.keyboardScroll(scroll: ScrollState, beside: Dp = 0.dp, top: Dp = 0.dp, bottom: Dp = 0.dp): Modifier {
    val scope = rememberCoroutineScope()
    val inputMode = LocalInputModeManager.current
    val line = with(LocalDensity.current) { KEY_SCROLL.roundToPx() }
    val outline = MaterialTheme.colorScheme.primary
    // A popup opens with the focus on its first stop, also for a mouse, so the focus shows from the first key on. The
    // Tab that brings it here is let go here too.
    var showsFocus by remember { mutableStateOf(false) }
    // Neither is shown, so not state: whether the area has the focus, and where the last key press is scrolling to, for as
    // long as it does.
    val focused = remember { booleanArrayOf(false) }
    val going = remember { arrayOfNulls<Pair<Job, Int>>(1) }
    return onKeyEvent { event ->
        if (focused[0]) showsFocus = true
        if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onKeyEvent false
        // A held key goes on from there. Anything else that scrolls, such as a fling, stops where it is.
        val from = going[0]?.takeIf { (job, _) -> job.isActive }?.second ?: scroll.value
        val page = scroll.viewportSize * 4 / 5
        val to = when (event.key) {
            Key.DirectionDown -> if (focused[0]) from + line else return@onKeyEvent false
            Key.DirectionUp -> if (focused[0]) from - line else return@onKeyEvent false
            Key.PageDown -> from + page
            Key.PageUp -> from - page
            Key.MoveHome -> 0
            Key.MoveEnd -> scroll.maxValue
            else -> return@onKeyEvent false
        }.coerceIn(0, scroll.maxValue)
        if (to == from) return@onKeyEvent false
        going[0] = scope.launch { scroll.animateScrollTo(to) } to to
        true
    }
        .onFocusChanged {
            focused[0] = it.isFocused
            if (!it.isFocused) showsFocus = false
        }
        // As a button is, by touch it is no target for focus.
        .focusProperties { canFocus = inputMode.inputMode == InputMode.Keyboard && scroll.maxValue > 0 }
        .focusable()
        .drawWithContent {
            drawContent()
            if (!showsFocus) return@drawWithContent
            // The middle of the line.
            val from = Offset((FOCUS_SIDE - beside).toPx(), (top - FOCUS_ROOM).toPx()) + Offset(FOCUS_LINE.toPx() / 2, FOCUS_LINE.toPx() / 2)
            val to = Offset(size.width - from.x, size.height - (bottom - FOCUS_ROOM + FOCUS_LINE / 2).toPx())
            drawRoundRect(outline, from, Size(to.x - from.x, to.y - from.y), CornerRadius((FOCUS_CORNER - FOCUS_LINE / 2).toPx()), Stroke(FOCUS_LINE.toPx()))
        }
}

/** What a Material dialog says or holds: it scrolls where the window is too short for it, as a [FadingColumn] does. */
@Composable
fun DialogBody(modifier: Modifier = Modifier, verticalArrangement: Arrangement.Vertical = Arrangement.Top, content: @Composable ColumnScope.() -> Unit) =
    FadingColumn(AlertDialogDefaults.containerColor, modifier, verticalArrangement = verticalArrangement, beside = 24.dp, content = content)

/** Measures the content with [pixels] less room, so the sheet around it ends that much lower. */
private fun Modifier.reserveHeight(pixels: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(maxHeight = (constraints.maxHeight - pixels).coerceAtLeast(constraints.minHeight)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * A popup in the middle of the window (docs/SHRIMPL_SPEC.md R1.3): [title], with [leading] before it and
 * [subtitle] under it, then [message], then [content], which scrolls with [scroll] and fades out over what is under it (a
 * [FadingColumn]), then [buttons] at the end. At most
 * [width] wide and [POPUP_MAX_HEIGHT] tall, and always [POPUP_MARGIN] clear of the window's edges and
 * bars; as tall as its content, or, with [fullHeight], as tall as it can be. Back, Esc or a tap outside
 * calls [onDismiss].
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
    message: @Composable () -> Unit = {},
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PopupWindow(title, onDismiss, width) {
        Column {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    leading?.invoke(this)
                    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.asHeading())
                }
                subtitle?.invoke()
            }
            message()
            FadingColumn(
                sheetColor(), Modifier.weight(1f, fill = fullHeight), scroll,
                PaddingValues(start = 24.dp, end = 24.dp, bottom = BUTTON_MARGIN), content = content,
            )
            ButtonRow(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp), buttons)
        }
    }
}

/**
 * The window of a popup (docs/SHRIMPL_SPEC.md R1.3), for one that lays out its own [content]: named [title]
 * for screen readers, at most [width] wide and [POPUP_MAX_HEIGHT] tall, and otherwise as tall as that is.
 *
 * Its own dialog rather than Material's, which is never wider than 560 dp (docs/DEVIATIONS.md).
 */
@Composable
fun PopupWindow(
    title: String,
    onDismiss: () -> Unit,
    width: Dp,
    content: @Composable () -> Unit,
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
                    content = content,
                )
            }
        }
    }
}

/** How far below the status or title bar a bottom sheet stops, and in a window narrower than Material's Medium width class. */
internal val SHEET_TOP_GAP = 56.dp
internal val SMALL_SHEET_TOP_GAP = 24.dp

/** How far above floating buttons the content starts to fade: as far as they are tall. */
val BUTTON_FADE = 40.dp

/** [BUTTON_FADE] over the taller buttons of My Apps, and for what is as tall as its contents, over the buttons under it. */
val LONG_FADE = 56.dp

/** The height of [ActionButtons] at the usual text size, with the space around them that can be touched. */
private val ACTION_BUTTON_ROOM = 48.dp

/** The space under a page's or a sheet's buttons, and over them in what is as tall as its contents. */
val BUTTON_MARGIN = 16.dp

/** How far an arrow key scrolls: most of a row, so what was half in sight is whole. */
private val KEY_SCROLL = 64.dp

/** The outline of an area that has the focus: its line, that of a text field's edge, and its corner, around that of the items in it. */
private val FOCUS_LINE = 2.dp
private val FOCUS_CORNER = 26.dp

/** The outline from the sides of the sheet, popup, dialog or page: 4 dp outside items that are 16 dp in. */
private val FOCUS_SIDE = 10.dp

/** The room the outline takes over and under what it is around: its line, and 4 dp. */
val FOCUS_ROOM = 6.dp

/** A [FadingColumn] fades across at most this part of its height, so what has focus stays readable over the keyboard. */
private const val FADE_SHARE = 4

/** The Changelog's and App icon's popup: as wide as the settings column (R3.5). */
internal val POPUP_WIDTH = 720.dp

/** A popup of a few short lines: build progress, the sources of a custom icon and a backup (R11.12). */
internal val SMALL_POPUP_WIDTH = 480.dp

internal val POPUP_MAX_HEIGHT = 800.dp

/** The least space between a popup and the window's edges and bars. */
internal val POPUP_MARGIN = 56.dp
