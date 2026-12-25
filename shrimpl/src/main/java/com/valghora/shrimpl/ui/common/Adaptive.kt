package com.valghora.shrimpl.ui.common

import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.window.core.layout.WindowSizeClass
import com.valghora.shrimpl.ShrimplActivity

// Adaptive building blocks shared by the screens (R1.1): layout decisions come from the
// window size classes, never from hard-coded widths, and icon-only buttons explain themselves on
// hover and long press (desktop Hover_Parity, Tier 2 Hover_States).

/** The window is at least the Medium width class (600 dp): tablets, unfolded foldables, desktop windows. */
@Composable
fun isMediumWidth(): Boolean =
    currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

/** The window is at least the Medium height class (480 dp): anything but a phone on its side or a very short window. */
@Composable
fun isMediumHeight(): Boolean =
    currentWindowAdaptiveInfoV2().windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

/** Whether the window shares the screen (snapped, split screen, a desktop window); [ShrimplActivity] provides it. */
val LocalSharingScreen = staticCompositionLocalOf { false }

/**
 * Material's pane directive with Shrimpl's rule for when two panes show (docs/SHRIMPL_SPEC.md R1.1). An
 * app filling the screen (a tablet, an unfolded foldable) splits at Material's 840 dp. A window sharing
 * it waits for [SHARED_TWO_PANE_MIN_WIDTH], so a window snapped to half a Googlebook's screen (849 to
 * about 956 dp, docs/GOOGLEBOOKS.md) shows one pane at a time. On a dual-screen phone or a foldable
 * half-open like a book, the default hinge policy splits the panes along the hinge, whatever the width.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun paneDirective(): PaneScaffoldDirective {
    val material = calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())
    val roomForTwo = !LocalSharingScreen.current || windowWidth() >= SHARED_TWO_PANE_MIN_WIDTH || material.excludedBounds.isNotEmpty()
    return if (roomForTwo) material else material.copy(maxHorizontalPartitions = 1)
}

/** Whether the window shows two panes, the list and a page beside it (R1.1). */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun showsTwoPanes(): Boolean = paneDirective().maxHorizontalPartitions > 1

/** The window's width. */
@Composable
fun windowWidth(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

/**
 * Whether the Changelog, App icon, build progress and Custom icon open as popups (R1.1): where the
 * window shows two panes. Elsewhere, and in a window too short for one, they are bottom sheets.
 */
@Composable
fun showsPopups(): Boolean = isMediumHeight() && showsTwoPanes()

/**
 * The narrowest window sharing the screen with two panes, Material's Large width class: the settings then get about
 * 685 dp beside the list, close to their 720 dp column. Wider than any Googlebook window snapped to half the screen,
 * narrower than any full screen (1707 dp at least). Material splits from 840 dp; docs/DEVIATIONS.md records why a
 * shared window waits.
 */
private val SHARED_TWO_PANE_MIN_WIDTH = WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND.dp

/**
 * An icon button with a tooltip naming its action, shown on hover, long press and keyboard focus.
 * [tooltip] defaults to [label], the icon's content description; pass it to add a shortcut hint
 * ("Settings (Ctrl+,)"). The icon keeps its own content description.
 */
@Composable
fun TooltipIconButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tooltip: String = label,
    icon: @Composable () -> Unit,
) {
    WithTooltip(tooltip, modifier) { IconButton(onClick = onClick, enabled = enabled, content = icon) }
}

/** Where [WithTooltip] opens: above its control, or below it in a top bar ([TooltipsBelow]). */
@OptIn(ExperimentalMaterial3Api::class)
private val LocalTooltipPosition = staticCompositionLocalOf { TooltipAnchorPosition.Above }

/**
 * Opens the tooltips in [content], a top bar's buttons, below them (R1.1). Above, they would reach under a
 * desktop window's title bar, and Shrimpl can't rely on being told how tall that is: on a device a tooltip opened
 * above its button there, although [BelowTheTopBars] measures the insets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TooltipsBelow(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTooltipPosition provides TooltipAnchorPosition.Below, content = content)

/** Wraps exactly one icon-only control (a FAB, say) in a plain tooltip above it, or below it near the top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithTooltip(tooltip: String, modifier: Modifier = Modifier, control: @Composable () -> Unit) {
    val above = TooltipDefaults.rememberTooltipPositionProvider(LocalTooltipPosition.current, TOOLTIP_SPACING)
    val density = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.getTop(density)
    val spacing = with(density) { TOOLTIP_SPACING.roundToPx() }
    val positionProvider = remember(above, topInset, spacing) { BelowTheTopBars(above, topInset, spacing) }
    TooltipBox(
        positionProvider = positionProvider,
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
        modifier = modifier,
        content = control,
    )
}

/** Material's gap between a tooltip and its control. */
private val TOOLTIP_SPACING = 4.dp

/**
 * [above]'s position, moved below the control when it would reach into the top [topInset]: the
 * status bar, or a desktop window's caption bar, which the window extends under but popups don't
 * know about, so a tooltip of a top bar button would open beneath the caption (R1.1).
 */
internal class BelowTheTopBars(private val above: PopupPositionProvider, private val topInset: Int, private val spacing: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val position = above.calculatePosition(anchorBounds, windowSize, layoutDirection, popupContentSize)
        return if (position.y < topInset) position.copy(y = anchorBounds.bottom + spacing) else position
    }
}

/**
 * Keyboard focus for a page whose controls come and go. Focus that a control loses by going away, or by
 * being turned off, goes to the window's first control, which can be in the other pane and opens its
 * tooltip (R1.1). [hold] keeps it on the page instead, from where Tab goes on to the page's controls.
 */
class PageFocus {
    private val requester = FocusRequester()

    /** Only while it holds focus can the page have it, so it is never a Tab stop of its own. */
    private var canHold by mutableStateOf(false)
    private var holding = false

    /** The label of the floating button that has focus, and of the one the page holds it for. */
    private var button: String? = null
    private var heldFor: String? = null

    /** Whether the page or a control in it has focus. */
    var isInPage = false
        private set

    val modifier: Modifier = Modifier
        .focusRequester(requester)
        .onFocusChanged(::onFocus)
        .focusProperties { canFocus = canHold }
        .focusTarget()

    /** Takes the focus. Call it before the control that has it goes away. */
    fun hold() = holdFor(null)

    /** Holds the focus of the page's button that has it, if one does, until that button is built again ([keepsFocus]). */
    fun holdForButton() {
        button?.let(::holdFor)
    }

    // Invariant: each hold says anew which button it is for. One left from an earlier hold would take the focus as soon as
    // it shows again, and Enter would do what it does.
    private fun holdFor(label: String?) {
        heldFor = label
        canHold = true
        if (!requester.requestFocus()) canHold = false
    }

    internal fun isHeldFor(label: String) = holding && heldFor == label

    internal fun onButtonFocus(label: String, focused: Boolean) {
        if (focused) button = label else if (button == label) button = null
    }

    // Invariant: only focus the page has had can be lost. As it moves here from a control in the page,
    // Compose first reports the page without focus; letting go then sends it to the other pane
    // (CreateFocusTest).
    private fun onFocus(state: FocusState) {
        isInPage = state.hasFocus
        if (state.isFocused) {
            holding = true
        } else if (holding) {
            holding = false
            canHold = false
        }
    }
}

/** The focus of the page whose buttons these are, for [keepsFocus]; none outside a [PageScaffold]'s buttons. */
val LocalButtonFocus = compositionLocalOf<PageFocus?> { null }

/**
 * Keeps the focus on the page's button named [label] when the page builds it again somewhere else (docs/SHRIMPL_SPEC.md
 * R1.1). On this one, not on the first of them: Enter on Save must not become Enter on Discard.
 */
@Composable
fun Modifier.keepsFocus(label: String): Modifier {
    val page = LocalButtonFocus.current ?: return this
    val requester = remember { FocusRequester() }
    LaunchedEffect(page, label) { if (page.isHeldFor(label)) requester.requestFocus() }
    return focusRequester(requester).onFocusChanged { page.onButtonFocus(label, it.hasFocus) }
}

/**
 * These paddings without the bottom one. A scrolling screen pads its content for the bottom inset
 * instead, inside the scroll, so the content scrolls behind the navigation bar (edge-to-edge skill:
 * insets as content padding) and still ends above it.
 */
@Composable
fun PaddingValues.withoutBottom(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(start = calculateStartPadding(direction), top = calculateTopPadding(), end = calculateEndPadding(direction))
}

/**
 * Whether a mouse or trackpad is connected: a fine pointer, as the adaptive guidance's pointer precision
 * has it, kept current as devices come and go. It picks pull to refresh's default (T5.12), as the web
 * app's own `hasFinePointer` does.
 */
@Composable
fun rememberFinePointer(): Boolean {
    val context = LocalContext.current
    val input = remember(context) { context.getSystemService(InputManager::class.java) }
    var fine by remember(input) { mutableStateOf(hasFinePointer(input)) }
    DisposableEffect(input) {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) { fine = hasFinePointer(input) }
            override fun onInputDeviceRemoved(deviceId: Int) { fine = hasFinePointer(input) }
            override fun onInputDeviceChanged(deviceId: Int) { fine = hasFinePointer(input) }
        }
        input?.registerInputDeviceListener(listener, null)
        onDispose { input?.unregisterInputDeviceListener(listener) }
    }
    return fine
}

/** Whether [input] has an enabled mouse or trackpad that isn't virtual. */
private fun hasFinePointer(input: InputManager?): Boolean = input != null && input.inputDeviceIds.any { id ->
    val device = input.getInputDevice(id) ?: return@any false
    !device.isVirtual && device.isEnabled &&
        (device.supportsSource(InputDevice.SOURCE_MOUSE) || device.supportsSource(InputDevice.SOURCE_TOUCHPAD))
}
