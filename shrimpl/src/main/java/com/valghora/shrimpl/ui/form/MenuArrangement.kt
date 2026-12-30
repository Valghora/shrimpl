package com.valghora.shrimpl.ui.form

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.icon
import com.valghora.shrimpl.runtime.label
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.ui.common.AppMenu
import com.valghora.shrimpl.ui.common.AppMenuItem
import com.valghora.shrimpl.ui.common.ITEM_GAP
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.asHeading
import com.valghora.shrimpl.ui.common.groupShape
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The context menu of a web app, to arrange (docs/SHRIMPL_SPEC.md R3.3, docs/TEMPLATE_SPEC.md T5.13): its items in two groups, those in the menu and
 * those out of it. A handle drags its item to any place in either, or opens a menu that moves it, which is what a keyboard and a
 * screen reader use. [onChange] gets each new arrangement, a dragged one once the item is let go.
 */
@Composable
internal fun MenuArrangement(menu: MenuLayout, onChange: (MenuLayout) -> Unit, modifier: Modifier = Modifier) {
    // What is shown: ahead of [menu] while an item is dragged, and until the page has taken that.
    var arranged by remember(menu) { mutableStateOf(menu) }
    val latest by rememberUpdatedState(arranged)
    val latestOnChange by rememberUpdatedState(onChange)
    val scope = rememberCoroutineScope()
    val board = remember { Board() }
    val change = { now: MenuLayout ->
        arranged = now
        latestOnChange(now)
    }
    val items = arranged.items
    val others = arranged.others
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    Layout(
        content = {
            GroupTitle(R.string.site_menu_shown, Modifier.layoutId(Part.SHOWN)) {
                TextButton(onClick = { change(MenuLayout()) }, enabled = arranged != MenuLayout()) { Text(stringResource(R.string.site_action_reset)) }
            }
            @Composable
            fun Items(group: List<MenuAction>, inMenu: Boolean) = group.forEachIndexed { index, item ->
                key(item) {
                    val into = remember { BringIntoViewRequester() }
                    var handle by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    ArrangedItem(
                        item, arranged, index, group.size, inMenu, change,
                        dragged = board.held == item,
                        modifier = Modifier.layoutId(item).bringIntoViewRequester(into),
                        handle = Modifier.onGloballyPositioned { handle = it }.pointerInput(item) {
                            fun at(position: Offset) = handle?.takeIf { it.isAttached }?.let { board.coordinates?.localPositionOf(it, position)?.y }
                            detectVerticalDragGestures(
                                onDragStart = { start -> at(start)?.let { board.take(item, it) } },
                                onDragEnd = { board.drop { latestOnChange(latest) } },
                                onDragCancel = { board.drop { latestOnChange(latest) } },
                            ) { change, _ ->
                                change.consume()
                                val y = at(change.position) ?: return@detectVerticalDragGestures
                                board.moveTo(y, latest)?.let { arranged = it }
                                scope.launch { into.bringIntoView() }
                            }
                        },
                    )
                }
            }
            Items(items, inMenu = true)
            GroupTitle(R.string.site_menu_out, Modifier.layoutId(Part.OUT))
            if (others.isEmpty()) {
                Text(
                    stringResource(R.string.site_menu_out_empty), Modifier.layoutId(Part.NOTHING_OUT).padding(horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
            }
            Items(others, inMenu = false)
            if (board.held != null) Place(Modifier.layoutId(Part.PLACE))
        },
        modifier = modifier.fillMaxWidth().onPlaced { board.coordinates = it },
    ) { measurables, constraints ->
        val gap = ITEM_GAP.roundToPx()
        val (places, parts) = measurables.partition { it.layoutId == Part.PLACE }
        val placed = parts.map { it.layoutId to it.measure(constraints.copy(minHeight = 0)) }
        placed.forEach { (id, placeable) -> board.heights[id] = placeable.height }
        board.gap = gap
        val tops = board.tops(placed.map { it.first })
        val height = placed.last().let { (id, placeable) -> tops.getValue(id) + placeable.height }
        val place = board.held?.let { held -> places.firstOrNull()?.measure(Constraints.fixed(constraints.maxWidth, board.heights.getValue(held))) }
        layout(constraints.maxWidth, height) {
            place?.place(0, tops.getValue(checkNotNull(board.held)))
            placed.forEach { (id, placeable) ->
                if (id !is MenuAction) return@forEach placeable.placeRelative(0, tops.getValue(id))
                val held = board.held == id
                val group = if (id in items) items else others
                val y = if (held) board.heldTop.coerceIn(0f, (height - placeable.height).toFloat().coerceAtLeast(0f)) else board.motion(id).towards(tops.getValue(id), spec, scope)
                placeable.placeWithLayer(0, y.toInt(), zIndex = if (held) 1f else 0f) {
                    shape = if (held) groupShape(0, 1) else groupShape(group.indexOf(id), group.size)
                    clip = true
                    shadowElevation = if (held) LIFT.toPx() else 0f
                }
            }
        }
    }
}

/** What stands between the items of [MenuArrangement], and where a dragged item goes when it is let go. */
private enum class Part { SHOWN, OUT, NOTHING_OUT, PLACE }

/** Where the parts of [MenuArrangement] are, and the item being dragged. */
private class Board {
    var coordinates: LayoutCoordinates? = null

    /** As last measured, by layout ID. */
    val heights = mutableMapOf<Any?, Int>()
    var gap = 0
    private val motions = mutableMapOf<MenuAction, Motion>()

    var held by mutableStateOf<MenuAction?>(null)
        private set
    var heldTop by mutableFloatStateOf(0f)
        private set

    /** How far below the held item's top it is held. */
    private var grip = 0f

    fun motion(item: MenuAction) = motions.getOrPut(item, ::Motion)

    /** The top of each of [ids], in this order: items next to each other have a gap between them. */
    fun tops(ids: List<Any?>): Map<Any?, Int> {
        var y = 0
        return ids.withIndex().associate { (index, id) ->
            if (id is MenuAction && ids.getOrNull(index - 1) is MenuAction) y += gap
            (id to y).also { y += heights[id] ?: 0 }
        }
    }

    fun take(item: MenuAction, y: Float) {
        heldTop = motion(item).y
        grip = y - heldTop
        held = item
    }

    /** Holds the item at [y], and returns [menu] with it in the place nearest to that, or null where it is there already. */
    fun moveTo(y: Float, menu: MenuLayout): MenuLayout? {
        val item = held ?: return null
        heldTop = y - grip
        val rest = listOf(Part.SHOWN) + (menu.items - item) + Part.OUT + (menu.others - item)
        // Never over the first title, and Settings never out of the menu.
        val last = if (item == MenuAction.APP_OPTIONS) rest.indexOf(Part.OUT) else rest.size
        val at = (1..last).minBy { place -> abs(tops(rest.toMutableList<Any?>().apply { add(place, item) }).getValue(item) - heldTop) }
        val order = rest.toMutableList<Any?>().apply { add(at, item) }
        val out = order.indexOf(Part.OUT)
        return menu.with(order.take(out).filterIsInstance<MenuAction>(), order.drop(out).filterIsInstance<MenuAction>()).takeIf { it != menu }
    }

    /** Lets the item go, which slides to its place, and then runs [onDropped]. */
    fun drop(onDropped: () -> Unit) {
        val item = held ?: return
        motion(item).startAt(heldTop)
        held = null
        onDropped()
    }

    /** Where an item is on its way to its place. */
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

/** The title of a group, a heading, with [end] at its end. */
@Composable
private fun GroupTitle(@StringRes name: Int, modifier: Modifier, end: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(stringResource(name), Modifier.weight(1f).asHeading(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    end()
}

/** The outline of the place a dragged item goes to. */
@Composable
private fun Place(modifier: Modifier) {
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

/**
 * [item] as the [index]th of [count] of its group in [menu]: its [handle], icon and name, and a button that takes it out of the menu or puts it back,
 * which Settings doesn't have.
 */
@Composable
private fun ArrangedItem(
    item: MenuAction,
    menu: MenuLayout,
    index: Int,
    count: Int,
    inMenu: Boolean,
    onChange: (MenuLayout) -> Unit,
    dragged: Boolean,
    modifier: Modifier,
    handle: Modifier,
) {
    val name = stringResource(item.label)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(if (dragged) colors.surfaceContainerHighest else colors.surfaceContainer).heightIn(min = 56.dp).padding(top = 4.dp, bottom = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var moving by remember { mutableStateOf(false) }
        val place = stringResource(R.string.site_menu_place, index + 1, count)
        val moves = listOf(-1 to R.string.site_menu_move_up, 1 to R.string.site_menu_move_down).map { (by, label) -> label to menu.moved(item, by) }.filter { it.second != menu }
        Box(handle) {
            TooltipIconButton(
                stringResource(R.string.site_menu_move_named, name), { moving = moves.isNotEmpty() },
                // Heard as it changes, so a move is told.
                Modifier.semantics(mergeDescendants = true) { stateDescription = place }, tooltip = stringResource(R.string.site_menu_move),
            ) { Icon(Symbols.DragIndicator, stringResource(R.string.site_menu_move_named, name), tint = colors.onSurfaceVariant) }
            AppMenu(moving, { moving = false }) {
                moves.forEach { (label, moved) ->
                    AppMenuItem({ Text(stringResource(label)) }, onClick = {
                        moving = false
                        onChange(moved)
                    })
                }
            }
        }
        Icon(painterResource(item.icon), contentDescription = null, Modifier.size(24.dp), tint = colors.onSurface)
        Text(name, Modifier.weight(1f).padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        when {
            item == MenuAction.APP_OPTIONS ->
                Text(stringResource(R.string.site_menu_always), Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            inMenu -> stringResource(R.string.site_menu_remove_named, name).let { label ->
                TooltipIconButton(label, { onChange(menu.without(item)) }, tooltip = stringResource(R.string.site_menu_remove)) { Icon(Symbols.Close, label) }
            }
            else -> stringResource(R.string.site_menu_add_named, name).let { label ->
                TooltipIconButton(label, { onChange(menu.with(item)) }, tooltip = stringResource(R.string.site_menu_add)) { Icon(Symbols.Add, label) }
            }
        }
    }
}

/** The shadow of an item while it is dragged. */
private val LIFT = 4.dp
