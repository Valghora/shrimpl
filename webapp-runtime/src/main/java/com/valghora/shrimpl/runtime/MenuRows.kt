package com.valghora.shrimpl.runtime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.runtime.OptionRows.color
import com.valghora.shrimpl.runtime.OptionRows.dp
import com.valghora.shrimpl.runtime.OptionRows.text
import kotlin.math.abs

/** What the menus and the pages that arrange them call the item. */
@get:StringRes
val MenuAction.label: Int
    get() = when (this) {
        MenuAction.COPY_LINK -> R.string.site_menu_copy_link
        MenuAction.OPEN_LINK -> R.string.site_menu_open_link
        MenuAction.SAVE_IMAGE -> R.string.site_menu_save_image
        MenuAction.HIDE_ELEMENT -> R.string.site_menu_hide_element
        MenuAction.APP_OPTIONS -> R.string.site_menu_settings
    }

/** Its icon there. */
@get:DrawableRes
val MenuAction.icon: Int
    get() = when (this) {
        MenuAction.COPY_LINK -> R.drawable.site_ic_menu_copy_link
        MenuAction.OPEN_LINK -> R.drawable.site_ic_menu_open_link
        MenuAction.SAVE_IMAGE -> R.drawable.site_ic_menu_save_image
        MenuAction.HIDE_ELEMENT -> R.drawable.site_ic_menu_hide_element
        MenuAction.APP_OPTIONS -> R.drawable.site_ic_menu_app_options
    }

/**
 * The Menu page of App options (docs/TEMPLATE_SPEC.md T5.13): the context menu's items in two groups, those in the menu and those out of
 * it. A handle drags its item to any place in either, or opens a menu that moves it, which is what a keyboard and a screen reader use.
 */
internal class MenuRows(context: Context) : LinearLayout(context) {
    /** Gets each new arrangement, a dragged one once the item is let go. */
    var onArrange: (MenuLayout) -> Unit = {}

    private var menu = MenuLayout()
    private val inMenu = title(R.string.site_menu_shown)
    private val outOfMenu = title(R.string.site_menu_out)
    private val nothingOut = text(context, context.getString(R.string.site_menu_out_empty), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
        updatePadding(left = dp(context, TITLE_SIDE_DP), right = dp(context, TITLE_SIDE_DP), bottom = dp(context, TITLE_BOTTOM_DP))
    }
    private val rows = MenuAction.entries.associateWith(::Row)

    private var drag: Drag? = null

    /** The handle a finger or the pointer is down on, and where. */
    private var pressed: Row? = null
    private var pressedAt = 0f

    /** Where a dragged row goes when it is let go. */
    private val place = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 1).toFloat()
        color = color(context, com.google.android.material.R.attr.colorOutline)
        pathEffect = DashPathEffect(floatArrayOf(dp(context, 4).toFloat(), dp(context, 4).toFloat()), 0f)
    }

    init {
        orientation = VERTICAL
        // The shadow of a dragged row reaches past it.
        clipChildren = false
        setWillNotDraw(false)
        arrange()
    }

    /** Shows [now], unless a row is being dragged: what comes of that is newer. */
    fun show(now: MenuLayout) {
        if (now == menu || drag != null) return
        menu = now
        arrange()
    }

    /** Puts the views in the order of [menu]. Rows stay the same views, so what has focus keeps it where it can. */
    private fun arrange() {
        val items = menu.items
        val others = menu.others
        val order = listOf<View>(inMenu) + items.map(rows::getValue) + outOfMenu + nothingOut + others.map(rows::getValue)
        order.forEachIndexed { index, view ->
            if (getChildAt(index) === view) return@forEachIndexed
            removeView(view)
            addView(view, index, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        nothingOut.isVisible = others.isEmpty()
        listOf(items, others).forEach { group ->
            OptionRows.shapeItems(group.map(rows::getValue))
            group.forEachIndexed { index, item -> rows.getValue(item).show(index, group.size, inMenu = group === items) }
        }
        drag?.row?.lift()
    }

    /** Arranges the rows as [now], those that move sliding there, and hands it on. */
    private fun change(now: MenuLayout) {
        slide { menu = now }
        onArrange(now)
    }

    /** Runs [change] of [menu] and moves each row from where it was to its new place. */
    private fun slide(change: () -> Unit) {
        val before = rows.values.associateWith { it.top + it.translationY }
        change()
        arrange()
        doOnPreDraw {
            rows.values.forEach { row ->
                val from = before.getValue(row) - row.top
                if (row === drag?.row) {
                    row.translationY = from
                    return@forEach
                }
                if (from == 0f && row.translationY == 0f) return@forEach
                row.translationY = from
                row.animate().translationY(0f).setDuration(SLIDE_MS).start()
            }
        }
    }

    private fun title(@StringRes name: Int): TextView = text(context, context.getString(name), com.google.android.material.R.attr.textAppearanceLabelLarge).apply {
        setTextColor(color(context, androidx.appcompat.R.attr.colorPrimary))
        updatePadding(left = dp(context, TITLE_SIDE_DP), right = dp(context, TITLE_SIDE_DP), top = dp(context, TITLE_TOP_DP), bottom = dp(context, TITLE_BOTTOM_DP))
        ViewCompat.setAccessibilityHeading(this, true)
    }

    // ----- Dragging -----

    /** A dragged [row], held [grip] pixels below its top. */
    private class Drag(val row: Row, val grip: Float, var pointerY: Float)

    private val scroll: NestedScrollView? get() = generateSequence(parent) { it.parent }.filterIsInstance<NestedScrollView>().firstOrNull()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val held = drag
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = children.filterIsInstance<Row>().firstOrNull { it.isOnHandle(event.x, event.y) }
                pressedAt = event.y
                // Neither the page nor the sheet moves with a handle.
                if (pressed != null) parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (held != null) held.pointerY = event.rawY else if (startsDrag(event)) cancelHandle(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressed = null
                held?.let(::drop)
            }
        }
        return held != null || drag != null || super.dispatchTouchEvent(event)
    }

    /** Takes the touch [event] belongs to from the handle, which would open its menu at the end of it. */
    private fun cancelHandle(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun startsDrag(event: MotionEvent): Boolean {
        val row = pressed ?: return false
        if (abs(event.y - pressedAt) < ViewConfiguration.get(context).scaledTouchSlop) return false
        row.animate().cancel()
        drag = Drag(row, pressedAt - row.top, event.rawY)
        row.lift()
        invalidate()
        follow()
        return true
    }

    /** On each frame of a drag: keeps the row under the finger, gives it the place it is over, and scrolls at the page's ends. */
    private fun follow() {
        val held = drag ?: return
        if (!isAttachedToWindow) return
        if (!isLayoutRequested) {
            scrollAtTheEnds(held)
            val origin = IntArray(2).also(::getLocationOnScreen)
            val top = (held.pointerY - origin[1] - held.grip).coerceIn(0f, (height - held.row.height).toFloat().coerceAtLeast(0f))
            held.row.translationY = top - held.row.top
            val middle = top + held.row.height / 2f
            target(held.row, middle)?.let { now -> slide { menu = now } }
        }
        postOnAnimation(::follow)
    }

    /** The layout with [row] a place up or down, or in the other group, if its [middle] has passed that of what is there. */
    private fun target(row: Row, middle: Float): MenuLayout? {
        val order = children.filter { it is Row || it === outOfMenu }.toList()
        val at = order.indexOf(row)
        val passed = when {
            at > 0 && middle < order[at - 1].run { top + height / 2f } -> at - 1
            at < order.lastIndex && middle > order[at + 1].run { top + height / 2f } -> at + 1
            else -> return null
        }
        if (row.item == MenuAction.APP_OPTIONS && order[passed] === outOfMenu) return null
        val moved = order.toMutableList().apply { add(passed, removeAt(at)) }
        val split = moved.indexOf(outOfMenu)
        fun items(views: List<View>) = views.filterIsInstance<Row>().map { it.item }
        return menu.with(items(moved.take(split)), items(moved.drop(split + 1)))
    }

    private fun scrollAtTheEnds(held: Drag) {
        val page = scroll ?: return
        val origin = IntArray(2).also(page::getLocationOnScreen)
        val y = held.pointerY - origin[1]
        val edge = dp(context, SCROLL_EDGE_DP)
        val step = dp(context, SCROLL_STEP_DP)
        if (y < edge) page.scrollBy(0, -step) else if (y > page.height - edge) page.scrollBy(0, step)
    }

    private fun drop(held: Drag) {
        drag = null
        pressed = null
        held.row.settle()
        invalidate()
        onArrange(menu)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // The window took another form meanwhile: the row stays where it was last.
        drag?.let(::drop)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val row = drag?.row ?: return
        val half = place.strokeWidth / 2
        val radius = dp(context, OptionRows.OUTER_RADIUS_DP).toFloat()
        canvas.drawRoundRect(row.left + half, row.top + half, row.right - half, row.bottom - half, radius, radius, place)
    }

    // ----- A row -----

    private inner class Row(val item: MenuAction) : LinearLayout(context) {
        private val name = context.getString(item.label)

        private val handle = button(R.drawable.site_ic_drag, R.string.site_menu_move).apply {
            iconTint = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
            contentDescription = context.getString(R.string.site_menu_move_named, name)
            pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_GRAB)
            setOnClickListener { chooseMove() }
        }

        /** Takes the item out, or puts it back; Settings has none. */
        private val toggle = if (item == MenuAction.APP_OPTIONS) null else button(R.drawable.site_ic_close, R.string.site_menu_remove)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, HEIGHT_DP)
            setPaddingRelative(0, dp(context, EDGE_DP), dp(context, 8), dp(context, EDGE_DP))
            addView(handle)
            addView(
                ImageView(context).apply {
                    setImageResource(item.icon)
                    imageTintList = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnSurface))
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LayoutParams(dp(context, 24), dp(context, 24)).apply { marginEnd = dp(context, ICON_GAP_DP) },
            )
            addView(text(context, name, com.google.android.material.R.attr.textAppearanceTitleMedium), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (toggle != null) {
                addView(toggle)
            } else {
                addView(
                    text(context, context.getString(R.string.site_menu_always), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true),
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(context, ICON_GAP_DP); marginEnd = dp(context, 12) },
                )
            }
        }

        private fun button(icon: Int, @StringRes tooltip: Int) = MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(icon)
            tooltipText = context.getString(tooltip)
        }

        /** Whether [x], [y] of the page is on the handle. */
        fun isOnHandle(x: Float, y: Float) = x - left >= handle.left && x - left < handle.right && y >= top && y < bottom

        /** Shows the row as the item [index] of [count] of its group. */
        fun show(index: Int, count: Int, inMenu: Boolean) {
            // Heard as it changes, so a move is told.
            ViewCompat.setStateDescription(handle, context.getString(R.string.site_menu_place, index + 1, count))
            toggle?.run {
                val (icon, tooltip, named) = if (inMenu) {
                    Triple(R.drawable.site_ic_close, R.string.site_menu_remove, R.string.site_menu_remove_named)
                } else {
                    Triple(R.drawable.site_ic_zoom_in, R.string.site_menu_add, R.string.site_menu_add_named)
                }
                setIconResource(icon)
                tooltipText = context.getString(tooltip)
                contentDescription = context.getString(named, name)
                setOnClickListener { if (inMenu) leave(menu.without(item)) else leave(menu.with(item)) }
            }
        }

        /** Takes this row to the other group. Keyboard focus goes to the row that is in its place now, or stays with it. */
        private fun leave(now: MenuLayout) {
            val at = indexOfChild(this)
            val focused = toggle?.isFocused == true
            change(now)
            if (focused) ((getChildAt(at) as? Row)?.toggle ?: toggle)?.requestFocus()
        }

        /** The menu that moves the item without dragging it (accessibility skill). */
        private fun chooseMove() {
            val moves = listOf(Triple(R.drawable.site_ic_move_up, R.string.site_menu_move_up, -1), Triple(R.drawable.site_ic_move_down, R.string.site_menu_move_down, 1))
                .filter { (_, _, by) -> menu.moved(item, by) != menu }
                .map { (icon, label, by) ->
                    ContextMenuPopup.Item(icon, context.getString(label)) {
                        change(menu.moved(item, by))
                        // Its row was taken out of the page for a moment, and the focus with it.
                        if (!isInTouchMode) handle.requestFocus()
                    }
                }
            if (moves.isEmpty()) return
            ContextMenuPopup.show(handle, handle.width / 2f, handle.height / 2f, moves, R.string.site_menu_move, com.google.android.material.R.attr.colorSurfaceContainerHighest)
        }

        /** Raises the row over the others while it is dragged. */
        fun lift() {
            background = OptionRows.itemShape(context, first = true, last = true, com.google.android.material.R.attr.colorSurfaceContainerHighest)
            elevation = dp(context, LIFT_DP).toFloat()
        }

        /** Lets the row down in its place. */
        fun settle() {
            elevation = 0f
            val group = if (item in menu.items) menu.items else menu.others
            background = OptionRows.itemShape(context, first = item == group.first(), last = item == group.last())
            animate().translationY(0f).setDuration(SLIDE_MS).start()
        }
    }

    private companion object {
        /** A row's least height: the lists of one-line items (docs/DESIGN.md), around controls of 48 dp. */
        const val HEIGHT_DP = 56
        const val EDGE_DP = 4
        const val ICON_GAP_DP = 16

        /** Around the groups' titles, which start where the page's does. */
        const val TITLE_SIDE_DP = 8
        const val TITLE_TOP_DP = 12
        const val TITLE_BOTTOM_DP = 8

        const val LIFT_DP = 4
        const val SLIDE_MS = 200L

        /** How near the page's ends a drag scrolls it, and how far on each frame. */
        const val SCROLL_EDGE_DP = 48
        const val SCROLL_STEP_DP = 6
    }
}
