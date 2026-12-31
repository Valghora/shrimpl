package com.valghora.shrimpl.ui.form

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.profile.MenuDrag
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuSlot
import com.valghora.shrimpl.core.profile.PressMenu
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.detail
import com.valghora.shrimpl.runtime.icon
import com.valghora.shrimpl.runtime.label
import com.valghora.shrimpl.ui.common.AppMenu
import com.valghora.shrimpl.ui.common.AppMenuItem
import com.valghora.shrimpl.ui.common.LocalPageScroll
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The lines of a [menu], or of a submenu, to arrange (docs/TEMPLATE_SPEC.md T5.13), in the color [container]. A handle drags its line to any place or
 * into a submenu, or opens a menu that moves it, which is what a keyboard and a screen reader use. [onChange] gets each new arrangement, a dragged one
 * once the line is let go; [onOpen] the index of a submenu that is selected.
 */
@Composable
internal fun MenuLines(menu: PressMenu, icons: Boolean, container: Color, onChange: (PressMenu) -> Unit, onOpen: (Int) -> Unit = {}) {
    val board = remember { Board() }
    // What is shown is ahead of [menu] while a line is dragged.
    if (board.held == null) board.show(menu)
    val latestOnChange by rememberUpdatedState(onChange)
    val scope = rememberCoroutineScope()
    val page = LocalPageScroll.current
    val edge = with(LocalDensity.current) { SCROLL_EDGE.toPx() }
    val step = with(LocalDensity.current) { SCROLL_STEP.toPx() }
    LaunchedEffect(board.held, page) {
        while (page != null && board.held != null) withFrameNanos { board.scrollAtTheEnds(page, edge, step) }
    }
    val shown = board.slots
    if (shown.isEmpty()) return
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    Layout(
        content = {
            shown.forEachIndexed { index, slot ->
                key(slot) {
                    var handle by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    MenuLine(
                        slot.entry, board.menu, board.slots.indexOf(slot), Place(index, shown.size), icons, onChange, onOpen,
                        look = when (slot) {
                            board.held -> Look(MaterialTheme.colorScheme.surfaceContainerHighest)
                            board.into -> Look(MaterialTheme.colorScheme.primaryContainer, offered = true)
                            else -> Look(container)
                        },
                        modifier = Modifier.layoutId(slot),
                        handle = Modifier.onGloballyPositioned { handle = it }.pointerInput(slot) {
                            fun at(position: Offset) = handle?.takeIf { it.isAttached }?.let { board.coordinates?.localPositionOf(it, position)?.y }
                            detectVerticalDragGestures(
                                onDragStart = { start -> at(start)?.let { board.take(slot, it) } },
                                onDragEnd = { board.drop(latestOnChange) },
                                onDragCancel = { board.drop(latestOnChange) },
                            ) { change, _ ->
                                change.consume()
                                val y = at(change.position) ?: return@detectVerticalDragGestures
                                board.holdAt(y)
                            }
                        },
                    )
                }
            }
            if (board.held != null && board.into == null) Outline(Modifier.layoutId(OUTLINE))
        },
        modifier = Modifier.fillMaxWidth().onPlaced { board.coordinates = it },
    ) { measurables, constraints ->
        board.gap = LINE_GAP.roundToPx()
        val (outlines, lines) = measurables.partition { it.layoutId == OUTLINE }
        val placed = lines.map { it.layoutId as MenuSlot to it.measure(constraints.copy(minHeight = 0)) }
        placed.forEach { (slot, placeable) -> board.heights[slot] = placeable.height }
        val tops = board.tops(placed.map { it.first })
        val height = placed.last().let { (slot, placeable) -> tops.getValue(slot) + placeable.height }
        val outline = board.held?.let { held -> outlines.firstOrNull()?.measure(Constraints.fixed(constraints.maxWidth, board.heights.getValue(held))) }
        layout(constraints.maxWidth, height) {
            outline?.place(0, tops.getValue(checkNotNull(board.held)))
            placed.forEach { (slot, placeable) ->
                val held = board.held == slot
                val y = if (held) board.heldTop.coerceIn(0f, (height - placeable.height).toFloat().coerceAtLeast(0f)) else board.motion(slot).towards(tops.getValue(slot), spec, scope)
                placeable.placeWithLayer(0, y.toInt(), zIndex = if (held) 1f else 0f) {
                    // The same wherever it is, so that a line stays as it is while others move.
                    shape = AppShapes.Item
                    clip = true
                    shadowElevation = if (held) LIFT.toPx() else 0f
                }
            }
        }
    }
}

private const val OUTLINE = "outline"

/** Between the lines, which are each a shape of their own, unlike the items of a group. */
private val LINE_GAP = 4.dp

/** Where the lines of [MenuLines] are, and the one being dragged. */
private class Board {
    var menu by mutableStateOf(PressMenu(emptyList()))
        private set
    var slots by mutableStateOf<List<MenuSlot>>(emptyList())
        private set

    var coordinates: LayoutCoordinates? = null

    /** As last measured. */
    val heights = mutableMapOf<MenuSlot, Int>()
    var gap = 0
    private val motions = mutableMapOf<MenuSlot, Motion>()

    var held by mutableStateOf<MenuSlot?>(null)
        private set
    var heldTop by mutableFloatStateOf(0f)
        private set

    /** The submenu that takes the held line when it is let go now. */
    var into by mutableStateOf<MenuSlot?>(null)
        private set

    /** How far below the held line's top it is held. */
    private var grip = 0f

    fun show(now: PressMenu) {
        if (now == menu) return
        menu = now
        slots = MenuSlot.of(now.entries, slots)
        motions.keys.retainAll(slots.toSet())
        heights.keys.retainAll(slots.toSet())
    }

    fun motion(slot: MenuSlot) = motions.getOrPut(slot, ::Motion)

    /** The top of each of [lines], in this order, with the gap between them. */
    fun tops(lines: List<MenuSlot>): Map<MenuSlot, Int> {
        var y = 0
        return lines.associateWith { slot -> y.also { y += (heights[slot] ?: 0) + gap } }
    }

    fun take(slot: MenuSlot, y: Float) {
        heldTop = motion(slot).y
        grip = y - heldTop
        pointer = coordinates?.localToWindow(Offset(0f, y))?.y ?: 0f
        held = slot
    }

    /** Where the finger or pointer that holds the line is in the window: it stays there as the page scrolls. */
    private var pointer = 0f

    /** [moveTo] where the finger or pointer is now. */
    fun holdAt(y: Float) {
        pointer = coordinates?.localToWindow(Offset(0f, y))?.y ?: return
        moveTo(y)
    }

    /** Scrolls [page] by [step] while the line is held within [edge] of where the lines go on out of sight, and keeps the line under the finger. */
    fun scrollAtTheEnds(page: ScrollState, edge: Float, step: Float) {
        val all = coordinates?.takeIf { it.isAttached } ?: return
        val sight = all.boundsInWindow()
        val top = all.positionInWindow().y
        val by = when {
            pointer < sight.top + edge && top < sight.top -> -step
            pointer > sight.bottom - edge && top + all.size.height > sight.bottom -> step
            else -> return
        }
        val scrolled = page.dispatchRawDelta(by)
        if (scrolled != 0f) moveTo(pointer - top + scrolled)
    }

    /** Holds the line at [y] and gives it the place it is over, one after the other where it passed several. */
    fun moveTo(y: Float) {
        val slot = held ?: return
        heldTop = y - grip
        val height = heights[slot] ?: return
        repeat(slots.size) {
            val order = slots
            val tops = tops(order)
            val last = order.last().let { tops.getValue(it) + (heights[it] ?: 0) - height }
            val heldAt = heldTop.coerceIn(0f, last.toFloat().coerceAtLeast(0f))
            val lines = order.map { line ->
                val top = tops.getValue(line).toFloat()
                MenuDrag.Line(top, top + (heights[line] ?: 0), takesIt = line.entry.isSubmenu && slot.entry.fitsInSubmenu)
            }
            val step = MenuDrag.step(lines, order.indexOf(slot), heldAt, heldAt + height)
            into = (step as? MenuDrag.Step.Into)?.let { order[it.submenu] }
            if (step !is MenuDrag.Step.Move) return
            val to = slots.indexOf(order[step.to])
            menu = menu.moved(slots.indexOf(slot), to)
            slots = slots.toMutableList().apply {
                remove(slot)
                add(to, slot)
            }
        }
    }

    /** Lets the line go, which slides to its place or into the submenu it is over, and hands on what the menu is now. */
    fun drop(onChange: (PressMenu) -> Unit) {
        val slot = held ?: return
        motion(slot).startAt(heldTop)
        val submenu = into
        held = null
        into = null
        onChange(if (submenu == null) menu else menu.intoSubmenu(slots.indexOf(slot), slots.indexOf(submenu)))
    }

    /** Where a line is on its way to its place. */
    class Motion {
        private var target: Int? = null
        private var shown by mutableStateOf(Animatable(0f))
        val y: Float get() = shown.value

        /** Where it is now on the way to [place]; the first time it is there at once. */
        fun towards(place: Int, spec: FiniteAnimationSpec<Float>, scope: CoroutineScope): Float {
            val before = target
            if (before != place) {
                target = place
                if (before == null) shown = Animatable(place.toFloat()) else shown.let { scope.launch { it.animateTo(place.toFloat(), spec) } }
            }
            return shown.value
        }

        /** Slides to its place from [from]. */
        fun startAt(from: Float) {
            target = NOWHERE
            shown = Animatable(from)
        }

        private companion object {
            /** No place, so that the next one is slid to. */
            const val NOWHERE = -1
        }
    }
}

/** The outline of the place a dragged line goes to. */
@Composable
private fun Outline(modifier: Modifier) {
    val color = MaterialTheme.colorScheme.outline
    Spacer(
        modifier.drawBehind {
            val line = 1.dp.toPx()
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            val radius = CornerRadius(AppShapes.ItemRadius.toPx())
            drawRoundRect(color, Offset(line / 2, line / 2), size.copy(size.width - line, size.height - line), radius, Stroke(line, pathEffect = dash))
        },
    )
}

/** The line is the [index]th of [count] in sight. */
private class Place(val index: Int, val count: Int)

/** How a line looks: [offered], it is a submenu that takes the line held over it. */
private class Look(val container: Color, val offered: Boolean = false)

/** [entry], at [at] of [menu]: its [handle], any icon, its name, and an X that takes it out, which Settings doesn't have. Selecting a submenu opens it. */
@Composable
private fun MenuLine(
    entry: MenuEntry,
    menu: PressMenu,
    at: Int,
    place: Place,
    icons: Boolean,
    onChange: (PressMenu) -> Unit,
    onOpen: (Int) -> Unit,
    look: Look,
    modifier: Modifier,
    handle: Modifier,
) {
    val action = entry.action
    val name = if (entry.isSubmenu) entry.name else stringResource(action?.label ?: if (entry.isSeparator) R.string.site_menu_separator else R.string.site_menu_unavailable)
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(
        modifier.fillMaxWidth().background(look.container)
            .then(if (look.offered) Modifier.border(2.dp, colors.primary, AppShapes.Item) else Modifier)
            .then(if (entry.isSubmenu) Modifier.clickable(role = Role.Button) { onOpen(at) } else Modifier)
            .heightIn(min = if (entry.isSeparator) 48.dp else 56.dp).padding(vertical = if (entry.isSeparator) 0.dp else 4.dp).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Handle(entry, name, menu, at, place, onChange, handle)
        val icon = if (entry.isSubmenu) R.drawable.site_ic_menu_submenu else action?.icon
        if (icons && icon != null) Icon(painterResource(icon), contentDescription = null, Modifier.padding(end = 16.dp).size(24.dp), tint = colors.onSurface)
        when {
            entry.isSeparator -> Box(Modifier.weight(1f)) { HorizontalDivider(Modifier.width(SEPARATOR_WIDTH), color = colors.outline) }
            entry.isSubmenu -> {
                NameAndMore(name, pluralStringResource(R.plurals.site_menu_submenu_items, entry.items.size, entry.items.size), Modifier.weight(1f))
                Icon(Symbols.KeyboardArrowRight, contentDescription = null, tint = colors.onSurface)
            }
            entry.isUnavailable -> NameAndMore(name, null, Modifier.weight(1f), Tone.ERROR.text)
            else -> NameAndMore(name, action?.detail?.let { stringResource(it) }, Modifier.weight(1f))
        }
        if (action == MenuAction.APP_OPTIONS) {
            val always = stringResource(R.string.site_menu_always)
            WithTooltip(always) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.site_ic_lock), always, tint = colors.onSurfaceVariant) }
            }
        } else {
            val label = stringResource(R.string.site_menu_remove_named, name)
            var focused by remember { mutableStateOf(false) }
            TooltipIconButton(label, {
                // Else it would go to the window's first control as this button goes.
                if (focused) focus.moveFocus(FocusDirection.Next)
                onChange(menu.without(at))
            }, Modifier.onFocusChanged { focused = it.hasFocus }, tooltip = stringResource(R.string.site_menu_remove)) { Icon(Symbols.Close, label) }
        }
    }
}

@Composable
private fun Handle(entry: MenuEntry, name: String, menu: PressMenu, at: Int, place: Place, onChange: (PressMenu) -> Unit, modifier: Modifier) = Box(modifier) {
    var moving by remember { mutableStateOf(false) }
    val says = stringResource(R.string.site_menu_place, place.index + 1, place.count)
    val moves = buildList {
        if (place.index > 0) add(stringResource(R.string.site_menu_move_up) to menu.moved(at, at - 1))
        if (place.index < place.count - 1) add(stringResource(R.string.site_menu_move_down) to menu.moved(at, at + 1))
        if (entry.fitsInSubmenu) menu.entries.forEachIndexed { index, other -> if (other.isSubmenu) add(stringResource(R.string.site_menu_move_to, other.name) to menu.intoSubmenu(at, index)) }
    }
    val label = stringResource(R.string.site_menu_move_named, name)
    TooltipIconButton(
        label, { moving = moves.isNotEmpty() },
        // Heard as it changes, so a move is told.
        Modifier.semantics(mergeDescendants = true) { stateDescription = says }, tooltip = stringResource(R.string.site_menu_move),
    ) { Icon(Symbols.DragIndicator, label, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    AppMenu(moving, { moving = false }) {
        moves.forEach { (what, moved) ->
            AppMenuItem({ Text(what) }, onClick = {
                moving = false
                onChange(moved)
            })
        }
    }
}

/** How near the end of what is in sight a dragged line scrolls the page, and by how much in a frame, as in the app itself. */
private val SCROLL_EDGE = 48.dp
private val SCROLL_STEP = 6.dp

/** The shadow of a line while it is dragged. */
private val LIFT = 4.dp

/** The line of a separator's row, about as long as in the menu itself. */
private val SEPARATOR_WIDTH = 120.dp
