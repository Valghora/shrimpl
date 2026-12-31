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
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.profile.MenuDrag
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuSlot
import com.valghora.shrimpl.core.profile.PressMenu
import com.valghora.shrimpl.runtime.OptionRows.color
import com.valghora.shrimpl.runtime.OptionRows.dp
import com.valghora.shrimpl.runtime.OptionRows.text
import kotlin.math.abs

/** What the menus and the pages that arrange them call the item. */
@get:StringRes
val MenuAction.label: Int
    get() = when (this) {
        MenuAction.NAVIGATION -> R.string.site_menu_navigation
        MenuAction.ZOOM -> R.string.site_option_zoom
        MenuAction.COPY_LINK -> R.string.site_menu_copy_link
        MenuAction.OPEN_LINK -> R.string.site_menu_open_link
        MenuAction.SAVE_IMAGE -> R.string.site_menu_save_image
        MenuAction.HIDE_ELEMENT -> R.string.site_menu_hide_element
        MenuAction.BACK -> R.string.site_menu_back
        MenuAction.FORWARD -> R.string.site_menu_forward
        MenuAction.RELOAD -> R.string.site_shortcut_reload
        MenuAction.COPY_PAGE_LINK -> R.string.site_menu_copy_page_link
        MenuAction.SHARE_PAGE -> R.string.site_menu_share_page
        MenuAction.PRINT -> R.string.site_shortcut_print
        MenuAction.APP_OPTIONS -> R.string.site_menu_settings
    }

/** What a widget holds, for the pages that arrange the menus; null for an item, whose name says it. */
@get:StringRes
val MenuAction.detail: Int?
    get() = when (this) {
        MenuAction.NAVIGATION -> R.string.site_menu_navigation_detail
        MenuAction.ZOOM -> R.string.site_menu_zoom_detail
        else -> null
    }

/** Its icon there. */
@get:DrawableRes
val MenuAction.icon: Int
    get() = when (this) {
        MenuAction.NAVIGATION -> R.drawable.site_ic_menu_navigation
        MenuAction.ZOOM -> R.drawable.site_ic_option_zoom
        MenuAction.COPY_LINK, MenuAction.COPY_PAGE_LINK -> R.drawable.site_ic_menu_copy_link
        MenuAction.OPEN_LINK -> R.drawable.site_ic_menu_open_link
        MenuAction.SAVE_IMAGE -> R.drawable.site_ic_menu_save_image
        MenuAction.HIDE_ELEMENT -> R.drawable.site_ic_menu_hide_element
        MenuAction.BACK -> R.drawable.site_ic_back
        MenuAction.FORWARD -> R.drawable.site_ic_forward
        MenuAction.RELOAD -> R.drawable.site_ic_option_pull_to_refresh
        MenuAction.SHARE_PAGE -> R.drawable.site_ic_menu_share
        MenuAction.PRINT -> R.drawable.site_ic_menu_print
        MenuAction.APP_OPTIONS -> R.drawable.site_ic_menu_app_options
    }

/** What a page calls the line, or null for an item that only another version has. */
internal fun MenuEntry.title(context: Context): String = when {
    isSubmenu -> name
    isSeparator -> context.getString(R.string.site_menu_separator)
    else -> context.getString(action?.label ?: R.string.site_menu_unavailable)
}

/** The title of a group of rows on the pages that arrange the menus, a heading. */
internal fun groupTitle(context: Context, @StringRes name: Int): TextView = text(context, context.getString(name), com.google.android.material.R.attr.textAppearanceLabelLarge).apply {
    setTextColor(color(context, androidx.appcompat.R.attr.colorPrimary))
    // Where the page's title starts.
    updatePadding(left = dp(context, 8), right = dp(context, 8), top = dp(context, 12), bottom = dp(context, 8))
    ViewCompat.setAccessibilityHeading(this, true)
}

/** A row of the pages that arrange the menus (docs/DESIGN.md): any [icon], [name] over any [says], and what is added after them. */
internal open class MenuPageRow @JvmOverloads constructor(
    context: Context,
    @DrawableRes icon: Int? = null,
    name: String = "",
    says: String? = null,
    before: View? = null,
) : LinearLayout(context) {
    protected val nameView: TextView = text(context, name, com.google.android.material.R.attr.textAppearanceTitleMedium)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(context, HEIGHT_DP)
        setPaddingRelative(if (before == null) dp(context, SIDE_DP) else 0, dp(context, EDGE_DP), dp(context, 8), dp(context, EDGE_DP))
        before?.let(::addView)
        icon?.let { addImage(it, com.google.android.material.R.attr.colorOnSurface, ICON_GAP_DP) }
        addView(
            LinearLayout(context).apply {
                orientation = VERTICAL
                addView(nameView)
                says?.let { addView(text(context, it, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)) }
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
    }

    fun addImage(@DrawableRes icon: Int, tint: Int, gapEnd: Int = 0): ImageView = ImageView(context).also { image ->
        image.setImageResource(icon)
        image.imageTintList = ColorStateList.valueOf(color(context, tint))
        image.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(image, LayoutParams(dp(context, 24), dp(context, 24)).apply { marginEnd = dp(context, gapEnd) })
    }

    /** Makes the whole row one button. */
    fun selects(onSelect: () -> Unit) {
        foreground = OptionRows.selectableBackground(context)
        isFocusable = true
        setOnClickListener { onSelect() }
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
    }

    companion object {
        /** A row's least height: the lists of one-line items (docs/DESIGN.md), around controls of 48 dp. */
        const val HEIGHT_DP = 56
        const val EDGE_DP = 4
        const val ICON_GAP_DP = 16
        const val SIDE_DP = 20

        fun iconButton(context: Context, icon: Int, @StringRes tooltip: Int) = MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(icon)
            tooltipText = context.getString(tooltip)
        }
    }
}

/**
 * The lines of one menu, or of a submenu in it, to arrange (docs/TEMPLATE_SPEC.md T5.13). A handle drags its line to any place or into a submenu, or
 * opens a menu that moves it, which is what a keyboard and a screen reader use.
 */
internal class MenuRows(context: Context) : LinearLayout(context) {
    /** Gets each new arrangement, a dragged one once the line is let go. */
    var onArrange: (PressMenu) -> Unit = {}

    /** Opens the submenu at an index. */
    var onOpen: (Int) -> Unit = {}

    private var menu = PressMenu(emptyList())
    private var icons = true
    private var slots: List<MenuSlot> = emptyList()
    private val rows = mutableMapOf<MenuSlot, Row>()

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
    }

    /** Shows [now], with the [icons] its menu has, unless a row is being dragged: what comes of that is newer. */
    fun show(now: PressMenu, icons: Boolean) {
        if (now == menu && icons == this.icons || drag != null) return
        if (icons != this.icons) rows.clear()
        this.icons = icons
        menu = now
        arrange()
    }

    /** Puts the views in the order of [menu]. Rows stay the same views, so what has focus keeps it where it can. */
    private fun arrange() {
        slots = MenuSlot.of(menu.entries, slots)
        rows.keys.retainAll(slots.toSet())
        val order = slots.map { slot -> rows.getOrPut(slot) { Row(slot) } }
        children.toList().filter { it !in order }.forEach(::removeView)
        order.forEachIndexed { index, view ->
            if (getChildAt(index) === view) return@forEachIndexed
            removeView(view)
            addView(view, index, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        order.forEachIndexed { index, row ->
            row.takeShape()
            (row.layoutParams as MarginLayoutParams).topMargin = if (index > 0) dp(context, GAP_DP) else 0
        }
        order.forEachIndexed { index, row -> row.tellPlace(index, order.size) }
        drag?.row?.lift()
    }

    /** Arranges the rows as [now], those that move sliding there, and hands it on. */
    private fun change(now: PressMenu) {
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
                val from = (before[row] ?: return@forEach) - row.top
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

    // ----- Dragging -----

    /** A dragged [row], held [grip] pixels below its top, over the submenu [into] would put it in. */
    private class Drag(val row: Row, val grip: Float, var pointerY: Float, var into: Row? = null)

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
            step(held, top)
        }
        postOnAnimation(::follow)
    }

    private fun step(held: Drag, top: Float) {
        val order = children.filterIsInstance<Row>().toList()
        val lines = order.map { MenuDrag.Line(it.top.toFloat(), it.bottom.toFloat(), takesIt = it.slot.entry.isSubmenu && held.row.slot.entry.fitsInSubmenu) }
        val step = MenuDrag.step(lines, order.indexOf(held.row), top, top + held.row.height)
        val into = (step as? MenuDrag.Step.Into)?.let { order[it.submenu] }
        if (into !== held.into) {
            held.into?.offer(false)
            into?.offer(true)
            held.into = into
            invalidate()
        }
        if (step is MenuDrag.Step.Move) slide { menu = menu.moved(held.row.index, order[step.to].index) }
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
        invalidate()
        held.into?.let { submenu ->
            submenu.offer(false)
            change(menu.intoSubmenu(held.row.index, submenu.index))
            return
        }
        held.row.settle()
        onArrange(menu)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // The window took another form meanwhile: the row stays where it was last.
        drag?.run {
            into = null
            drop(this)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val held = drag ?: return
        // Over a submenu that is where it goes.
        if (held.into != null) return
        val row = held.row
        val half = place.strokeWidth / 2
        val radius = dp(context, OptionRows.OUTER_RADIUS_DP).toFloat()
        canvas.drawRoundRect(row.left + half, row.top + half, row.right - half, row.bottom - half, radius, radius, place)
    }

    // ----- A row -----

    private fun handle(name: String) = MenuPageRow.iconButton(context, R.drawable.site_ic_drag, R.string.site_menu_move).apply {
        iconTint = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
        contentDescription = context.getString(R.string.site_menu_move_named, name)
        pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_GRAB)
    }

    private fun says(entry: MenuEntry): String? =
        if (entry.isSubmenu) resources.getQuantityString(R.plurals.site_menu_submenu_items, entry.items.size, entry.items.size) else entry.action?.detail?.let(context::getString)

    private fun iconOf(entry: MenuEntry): Int? = if (entry.isSubmenu) R.drawable.site_ic_menu_submenu else entry.action?.icon

    private inner class Row(
        val slot: MenuSlot,
        private val entry: MenuEntry = slot.entry,
        private val name: String = entry.title(context),
        private val handle: MaterialButton = handle(name),
    ) : MenuPageRow(context, iconOf(entry).takeIf { icons && !entry.isSeparator }, if (entry.isSeparator) "" else name, says(entry), handle) {
        /** Where it is in [menu]. */
        val index: Int get() = slots.indexOf(slot)
        private val remove = if (entry.action == MenuAction.APP_OPTIONS) null else iconButton(context, R.drawable.site_ic_close, R.string.site_menu_remove)
        private val offered by lazy {
            (OptionRows.itemShape(context, first = true, last = true, com.google.android.material.R.attr.colorPrimaryContainer)).apply {
                setStroke(dp(context, OFFER_LINE_DP).toFloat(), color(context, androidx.appcompat.R.attr.colorPrimary))
            }
        }
        private var usual: android.graphics.drawable.Drawable? = null

        init {
            handle.setOnClickListener { chooseMove() }
            if (entry.isUnavailable) nameView.setTextColor(MessageHost.errorText(context))
            if (entry.isSeparator) {
                minimumHeight = 0
                updatePadding(top = 0, bottom = 0)
                removeViewAt(1)
                addView(
                    View(context).apply { setBackgroundColor(color(context, com.google.android.material.R.attr.colorOutline)) },
                    LayoutParams(dp(context, SEPARATOR_DP), dp(context, 1)),
                )
                addView(View(context), LayoutParams(0, 0, 1f))
            }
            if (entry.isSubmenu) {
                addImage(R.drawable.site_ic_chevron_right, com.google.android.material.R.attr.colorOnSurface)
                selects { onOpen(index) }
            }
            if (remove != null) {
                remove.contentDescription = context.getString(R.string.site_menu_remove_named, name)
                remove.setOnClickListener { leave() }
                addView(remove)
            } else {
                val always = context.getString(R.string.site_menu_always)
                val lock = ImageView(context).apply {
                    setImageResource(R.drawable.site_ic_lock)
                    imageTintList = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
                    scaleType = ImageView.ScaleType.CENTER
                    contentDescription = always
                    tooltipText = always
                }
                addView(lock, LayoutParams(dp(context, LOCK_DP), dp(context, LOCK_DP)))
            }
        }

        /** Whether [x], [y] of the page is on the handle. */
        fun isOnHandle(x: Float, y: Float) = x - left >= handle.left && x - left < handle.right && y >= top && y < bottom

        /** Heard as it changes, so a move is told. */
        fun tellPlace(at: Int, count: Int) = ViewCompat.setStateDescription(handle, context.getString(R.string.site_menu_place, at + 1, count))

        /** Takes this line out of the menu. Keyboard focus goes to the row that is in its place now. */
        private fun leave() {
            val at = indexOfChild(this)
            val focused = remove?.isFocused == true
            change(menu.without(index))
            if (focused) (getChildAt(minOf(at, this@MenuRows.childCount - 1)) as? Row)?.run { (remove ?: handle).requestFocus() }
        }

        /** The menu that moves the line without dragging it (accessibility skill). */
        private fun chooseMove() {
            val at = index
            val lines = listOf(Triple(R.drawable.site_ic_move_up, R.string.site_menu_move_up, at - 1), Triple(R.drawable.site_ic_move_down, R.string.site_menu_move_down, at + 1))
                .filter { (_, _, to) -> to in menu.entries.indices }
                .map { (icon, label, to) -> ContextMenuPopup.Item(icon, context.getString(label)) { move(menu.moved(at, to)) } }
            val submenus = if (!entry.fitsInSubmenu) emptyList() else menu.entries.withIndex().filter { it.value.isSubmenu }.map { (submenu, there) ->
                ContextMenuPopup.Item(R.drawable.site_ic_menu_submenu, context.getString(R.string.site_menu_move_to, there.name)) { move(menu.intoSubmenu(at, submenu)) }
            }
            if (lines.isEmpty() && submenus.isEmpty()) return
            ContextMenuPopup.show(handle, handle.width / 2f, handle.height / 2f, lines + submenus, R.string.site_menu_move, com.google.android.material.R.attr.colorSurfaceContainerHighest)
        }

        private fun move(now: PressMenu) {
            change(now)
            // Its row was taken out of the page for a moment, and the focus with it.
            if (!isInTouchMode) (if (isAttachedToWindow) handle else this@MenuRows).requestFocus()
        }

        /** As round at its top as at its end, wherever it is, so that it stays as it is while lines move. */
        fun takeShape() {
            background = OptionRows.itemShape(context, first = true, last = true)
            // The ripple stays inside.
            clipToOutline = true
        }

        /** Raises the row over the others while it is dragged. */
        fun lift() {
            background = OptionRows.itemShape(context, first = true, last = true, com.google.android.material.R.attr.colorSurfaceContainerHighest)
            elevation = dp(context, LIFT_DP).toFloat()
        }

        /** Shows that the dragged line would go into this submenu. */
        fun offer(on: Boolean) {
            if (on) usual = background
            background = if (on) offered else usual
        }

        /** Lets the row down in its place. */
        fun settle() {
            elevation = 0f
            takeShape()
            animate().translationY(0f).setDuration(SLIDE_MS).start()
        }
    }

    private companion object {
        /** The line of a separator's row, about as long as in the menu itself. */
        const val SEPARATOR_DP = 120

        /** Between the lines, which are each a shape of their own, unlike the items of a group. */
        const val GAP_DP = 4

        /** The place of the lock of a line that stays: the X's of the others. */
        const val LOCK_DP = 48

        const val LIFT_DP = 4
        const val SLIDE_MS = 200L

        /** Around a submenu that would take the dragged line. */
        const val OFFER_LINE_DP = 2

        /** How near the page's ends a drag scrolls it, and how far on each frame. */
        const val SCROLL_EDGE_DP = 48
        const val SCROLL_STEP_DP = 6
    }
}
