package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * A page of Shrimpl: its [topBar] over its [content], with its [buttons] floating at the bottom end and [messages] that go by
 * themselves above those (docs/SHRIMPL_SPEC.md R1.3, R1.7), all of it above the on-screen keyboard. A message that stays is for [content] to show, in a
 * [StayingMessage]: a [FormColumnLayout] and a [CenteredEmptyState] do so by themselves. [topBar] and [buttons] get the width of the page's pane.
 *
 * What floats covers the end of the page, so what scrolls in [content] ends above it and keeps what gets keyboard focus
 * clear of it, by [LocalPageRoom]: a [FormColumnLayout] does so by itself. In a page too low for [buttons] to float over,
 * such as a phone's on its side with the keyboard open, it has them at its end instead; with [alwaysFloats], for other
 * contents, they float at any height. [focus] keeps the keyboard focus on the page when a message goes with the button
 * that has it, and on a button of the page as it goes from floating to the end or back.
 */
@Composable
fun PageScaffold(
    messages: MessageState,
    topBar: @Composable (paneWidth: Dp) -> Unit,
    focus: PageFocus = remember { PageFocus() },
    showsShared: Boolean = !LocalInPane.current,
    alwaysFloats: Boolean = false,
    buttons: @Composable (paneWidth: Dp) -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val density = LocalDensity.current
    var buttonHeight by remember { mutableIntStateOf(0) }
    var messageHeight by remember { mutableIntStateOf(0) }
    val shade = remember { ButtonShade() }
    val shown = rememberPageMessages(messages, focus, showsShared)
    // Padding, not fitInside with the IME rulers: those size the page by where it sits in the window, so a page sliding
    // in from beyond its edge (R1.1) would be measured with no room and stay blank.
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding().then(focus.modifier)) {
        val paneWidth = maxWidth
        val floats = alwaysFloats || maxHeight >= FLOATING_MIN_HEIGHT
        // Runs before the buttons are taken from one place and built in the other.
        DisposableEffect(floats) {
            focus.holdForButton()
            onDispose {}
        }
        val current by rememberUpdatedState(buttons)
        val placed: @Composable () -> Unit = remember(paneWidth, focus) {
            { CompositionLocalProvider(LocalButtonFocus provides focus, LocalButtonShade provides shade) { current(paneWidth) } }
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { topBar(paneWidth) },
            floatingActionButton = { Box(Modifier.onSizeChanged { buttonHeight = it.height }) { if (floats) placed() } },
            // The scaffold's space over the buttons goes at once with the last of them, so a message takes it by then.
            snackbarHost = {
                val gone = Modifier.offset { IntOffset(0, if (buttonHeight == 0) 0 else ((1 - shade.strength) * BUTTON_MARGIN.toPx()).roundToInt()) }
                Box(gone.onSizeChanged { messageHeight = it.height }) { MessageHost(shown) }
            },
        ) { padding ->
            val inset = padding.calculateBottomPadding()
            // While they fade the height of their place changes with every frame, which the page isn't composed again for.
            val tall by remember { derivedStateOf { if (shade.height > 0) shade.height else buttonHeight } }
            val buttonRoom = with(density) { tall.toDp() }
            val atEnd = if (floats) null else placed
            val room = remember(buttonRoom, inset, atEnd, density) {
                PageRoom(
                    buttonRoom, inset, atEnd, shade = { shade.strength },
                    covers = { if (buttonHeight == 0) 0 else buttonHeight + with(density) { BUTTON_MARGIN.toPx() * shade.strength }.roundToInt() },
                ) { messageHeight }
            }
            CompositionLocalProvider(LocalPageRoom provides room, LocalPageMessages provides shown) { content(padding) }
        }
    }
}

/**
 * The lowest page its buttons float over (docs/WINDOW_SIZES.md): any lower, and with the top bar and their fade they would
 * leave less than a setting's height of it to read.
 */
private val FLOATING_MIN_HEIGHT = 320.dp

/**
 * What covers the end of a page (docs/SHRIMPL_SPEC.md R1.3): floating buttons [buttonHeight] tall, 0 while there are none,
 * over the [inset] of the navigation bar, and a message above both, [messageHeight] pixels tall with the space around it.
 * [buttons]: those of a page too low for them to float, which go at the end of what scrolls in it. [shade] is how much of the floating
 * ones shows ([ButtonShade.strength]), and [covers] how many pixels they and the space under them take at that.
 */
@Stable
class PageRoom(
    val buttonHeight: Dp = 0.dp,
    val inset: Dp = 0.dp,
    val buttons: (@Composable () -> Unit)? = null,
    val shade: () -> Float = { 1f },
    private val covers: (() -> Int)? = null,
    private val messageHeight: () -> Int = { 0 },
) {
    /**
     * How many pixels of the page's end are under a message, 0 while none shows. It changes with every frame as one comes
     * or goes, so read it in layout, not in composition.
     */
    fun underMessage(density: Density): Int {
        val height = messageHeight()
        if (height == 0) return 0
        val buttons = covers?.invoke() ?: with(density) { (if (buttonHeight > 0.dp) buttonHeight + BUTTON_MARGIN else 0.dp).roundToPx() }
        return height + buttons + with(density) { inset.roundToPx() }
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

/**
 * What has the keyboard focus in [scroll], this area, scrolls clear of a message that comes over it (docs/SHRIMPL_SPEC.md
 * R1.7). By itself a list scrolls only for what gets the focus.
 */
fun Modifier.focusStaysClearOf(room: PageRoom, scroll: ScrollableState): Modifier = this then FocusClearElement(room, scroll)

private data class FocusClearElement(val room: PageRoom, val scroll: ScrollableState) : ModifierNodeElement<FocusClearNode>() {
    override fun create() = FocusClearNode(room, scroll)
    override fun update(node: FocusClearNode) = node.follow(room, scroll)
}

private class FocusClearNode(private var room: PageRoom, private var scroll: ScrollableState) : DelegatingNode() {
    /** Knows what has the focus in the area, and takes none itself. */
    private val target = delegate(FocusTargetModifierNode(Focusability.Never))
    private var following: Job? = null

    override fun onAttach() = follow(room, scroll)

    fun follow(room: PageRoom, scroll: ScrollableState) {
        this.room = room
        this.scroll = scroll
        following?.cancel()
        following = coroutineScope.launch { snapshotFlow { room.underMessage(requireDensity()) }.collectLatest(::clear) }
    }

    private suspend fun clear(covered: Int) {
        val focused = target.getFocusedRect()
        if (covered == 0 || focused == null) return
        val height = requireLayoutCoordinates().size.height
        val under = focused.bottom - (height - covered)
        // What the user has scrolled out of sight stays there, and the start of what is taller than the room for it shows.
        if (under > 0 && focused.top < height) scroll.animateScrollBy(minOf(under, focused.top))
    }
}
