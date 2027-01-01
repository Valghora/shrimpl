package com.valghora.shrimpl.runtime

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextUtils
import android.view.FocusFinder
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.AnimationUtils
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.animation.doOnEnd
import androidx.core.view.doOnLayout
import kotlin.math.abs
import kotlin.math.sign
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.profile.WidgetColors
import com.valghora.shrimpl.runtime.OptionRows.color
import com.valghora.shrimpl.runtime.OptionRows.dp
import com.valghora.shrimpl.runtime.OptionRows.text

/**
 * The app's context menu (docs/TEMPLATE_SPEC.md T5.5), drawn as Android 17 draws its own menus: Material 3 Expressive's menu on the theme's
 * dynamic colors (T3.1), a 16 dp container on the surface container color with the theme's main color on the icons and pills as item highlights. It opens at the pointer or
 * finger, for right-click and long press alike, and keeps inside the window. The menus of the page that arranges it look the same.
 */
object ContextMenuPopup {
    sealed interface Line

    /** An item: any icon, its label, whether it is the value [checked] among others, and its action. */
    class Item(@param:DrawableRes val icon: Int?, val label: String, val checked: Boolean = false, val onClick: () -> Unit) : Line

    data object Separator : Line

    class Submenu(@param:DrawableRes val icon: Int?, val name: String, val lines: List<Line>) : Line

    /** A row of [buttons], which close the menu. */
    class Buttons(val colors: WidgetColors, val buttons: List<Button>) : Line

    class Button(@param:DrawableRes val icon: Int, val label: String, val enabled: Boolean, val onClick: () -> Unit)

    /** Zoom out, the zoom, which selecting it resets, and zoom in (T5.7). The menu stays open; [change] gets -1, 0 or 1. */
    class Zoom(val colors: WidgetColors, val read: () -> Int, val change: (Int) -> Unit) : Line

    /**
     * Shows [lines] at [x], [y] in [anchor]'s coordinates and returns the popup, to dismiss later. Focusable,
     * so arrow keys move between items, Enter selects and Esc or Back closes it. [title] is what a screen reader hears it called, and
     * [container] its color, a tone over what it opens on. Its colors are those of [themed]: a WebView's own context keeps the ones it was made with when the
     * device changes between light and dark.
     */
    fun show(
        anchor: View,
        x: Float,
        y: Float,
        lines: List<Line>,
        @StringRes title: Int = R.string.site_context_menu_title,
        @AttrRes container: Int = com.google.android.material.R.attr.colorSurfaceContainer,
        themed: Context = anchor.context,
    ): PopupWindow {
        val context = ContextThemeWrapper(themed, R.style.SiteThemeOverlay_Options)
        val popup = PopupWindow(context)
        val origin = IntArray(2).also(anchor::getLocationOnScreen)
        popup.apply {
            contentView = MenuBoard(context, origin[0] + x.toInt(), origin[1] + y.toInt(), lines, context.getString(title), container, ::dismiss)
            setBackgroundDrawable(null)
            isFocusable = true
            // The whole window's: a submenu opens beside its menu, and a press beside both closes them.
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
        }
        popup.showAtLocation(anchor, Gravity.TOP or Gravity.START, 0, 0)
        return popup
    }

    /**
     * The window over the page that holds a menu opened at [pressX], [pressY] on the screen, and the submenu open beside it. How a submenu opens follows what
     * it is opened with: a mouse or touchpad opens it beside the menu by hovering, a keyboard does with Right or Enter, and a finger, or a window without room
     * beside the menu, has it take the menu's place, with a way back over it.
     *
     * Invariant: the board draws the menu and the submenu beside it as one [shape] with one shadow, and they have no background of their own: two would
     * show where they meet (`JoinedMenuTest`).
     */
    private class MenuBoard(
        context: Context,
        private val pressX: Int,
        private val pressY: Int,
        private val lines: List<ContextMenuPopup.Line>,
        private val title: String,
        @AttrRes container: Int,
        private val dismiss: () -> Unit,
    ) : ViewGroup(context) {
        /** The menu, or the submenu in its place. */
        private var main = Card(title, isBeside = false)

        /** The submenu open beside the menu, and its row there. */
        private var beside: Pair<Card, MenuLine>? = null

        /** The submenu in the menu's place. */
        private var inPlace: ContextMenuPopup.Submenu? = null

        /** Whether the last touch or key was one that a submenu opens beside the menu for. Nothing of the kind comes with a screen reader's select. */
        private var opensBeside = false

        /** What the pointer rests on opens or closes a submenu a moment later, so that it can cross other items on its way into one. */
        private var hover: Runnable? = null

        private val back = OnBackInvokedCallback(::leave)

        // Where this window and a submenu's row are, for each layout.
        private val origin = IntArray(2)
        private val rowPlace = Rect()

        /** The size of what is drawn: the places of the menus themselves, but for while one opens or closes. */
        private val now = Extent()
        private val from = Extent()
        private val to = Extent()
        private var animator: ValueAnimator? = null

        /** Whether a menu opened or closed since the last layout. */
        private var changes = false

        /** The menus that are going, until they are gone. */
        private val leaving = mutableListOf<Card>()

        private val shape = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(context, container) }
        private val corner = dp(context, CORNER_DP).toFloat()

        init {
            setWillNotDraw(false)
            elevation = dp(context, 3).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setPath(shape)
            }
            addView(main)
            main.fill(lines)
            main.focusFirst()
        }

        // ----- Submenus -----

        private fun open(row: MenuLine, submenu: ContextMenuPopup.Submenu, hovered: Boolean) {
            if (beside?.second === row) return
            closeBeside()
            val card = Card(submenu.name, isBeside = true).apply { fill(submenu.lines) }
            card.fit(width, height)
            if (maxOf(width - main.right, main.left) >= card.measuredWidth && (hovered || opensBeside)) {
                beside = card to row
                row.isActivated = true
                come(card)
            } else if (!hovered) {
                enter(submenu)
            }
        }

        private fun closeBeside() {
            val (card, row) = beside ?: return
            val focused = card.hasFocus()
            beside = null
            row.isActivated = false
            if (focused) row.requestFocus()
            go(card)
        }

        private fun enter(submenu: ContextMenuPopup.Submenu) {
            inPlace = submenu
            replaceMain(Card(submenu.name, isBeside = false).apply { fill(submenu.lines, submenu) }, deeper = true)
            main.focusFirst()
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back)
        }

        /** Shows the menu again in the place of its submenu. */
        private fun leave() {
            val submenu = inPlace ?: return
            inPlace = null
            findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(back)
            replaceMain(Card(title, isBeside = false).apply { fill(lines) }, deeper = false)
            main.focus(lines.indexOf(submenu))
        }

        // ----- Motion -----

        /** What is drawn of the menu, and of the part of it beside it that a submenu is. */
        private class Extent {
            val main = RectF()
            var sideTop = 0f
            var sideBottom = 0f
            var sideWidth = 0f

            /** Whether the submenu is on the menu's right. */
            var after = true

            fun set(other: Extent) = between(other, other, 0f)

            fun between(one: Extent, other: Extent, done: Float) {
                main.set(lerp(one.main.left, other.main.left, done), lerp(one.main.top, other.main.top, done), lerp(one.main.right, other.main.right, done), lerp(one.main.bottom, other.main.bottom, done))
                sideTop = lerp(one.sideTop, other.sideTop, done)
                sideBottom = lerp(one.sideBottom, other.sideBottom, done)
                sideWidth = lerp(one.sideWidth, other.sideWidth, done)
                after = other.after
            }
        }

        /** A submenu without a width ends between the menu's corners. Else the menu's own would be gone, or back, in one step (`JoinedMenuTest`). */
        private fun Extent.keepCorners() {
            sideTop = sideTop.coerceAtLeast(main.top + corner)
            sideBottom = sideBottom.coerceAtMost(main.bottom - corner)
        }

        private fun come(card: Card) {
            card.presence = 0f
            addView(card)
            changes = true
        }

        /** Nothing in [card] can be selected, reached or heard from here on. */
        private fun go(card: Card) {
            card.retire()
            leaving += card
            changes = true
            requestLayout()
        }

        /** [card] comes from the end where it is [deeper], and the menu goes to the start; else the other way round. */
        private fun replaceMain(card: Card, deeper: Boolean) {
            val way = if (deeper == (layoutDirection == LAYOUT_DIRECTION_LTR)) 1 else -1
            card.shiftFrom = way * SHIFT
            main.shiftTo = -way * SHIFT
            val old = main
            main = card
            come(card)
            go(old)
        }

        /** Goes from what is drawn to where the menus are now, if one opened or closed; else follows them. */
        private fun move() {
            to.main.set(main.left.toFloat(), main.top.toFloat(), main.right.toFloat(), main.bottom.toFloat())
            val side = beside?.first
            to.sideWidth = side?.width?.toFloat() ?: 0f
            if (side != null) {
                to.sideTop = side.top.toFloat()
                to.sideBottom = side.bottom.toFloat()
                to.after = side.left >= main.right
            } else {
                to.keepCorners()
            }
            if (!changes) return show(animator?.animatedFraction ?: 1f)
            changes = false
            animator?.removeAllListeners()
            animator?.cancel()
            animator = null
            from.set(now)
            if (side != null && (from.sideWidth == 0f || from.after != to.after)) {
                from.sideWidth = 0f
                from.sideTop = to.sideTop
                from.sideBottom = to.sideBottom
                from.keepCorners()
            }
            cards().forEach { it.presenceFrom = it.presence }
            if (!ValueAnimator.areAnimatorsEnabled() || from.main.isEmpty) return settle()
            show(0f)
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = CHANGE_MS
                interpolator = AnimationUtils.loadInterpolator(context, android.R.interpolator.fast_out_slow_in)
                addUpdateListener { show(it.animatedFraction) }
                doOnEnd { settle() }
                start()
            }
        }

        private fun settle() {
            animator = null
            show(1f)
            // Not in a layout, which may be what ended it.
            val gone = leaving.toList()
            leaving.clear()
            if (gone.isNotEmpty()) post { gone.forEach(::removeView) }
        }

        private fun cards() = children.filterIsInstance<Card>()

        private fun show(done: Float) {
            now.between(from, to, done)
            if (done == 1f) now.set(to)
            cards().forEach { it.show(done) }
            shape.rewind()
            shape.outline()
            invalidateOutline()
            invalidate()
        }

        /** Each menu shows only in its own part of the [shape], which can be smaller than it is. */
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            val saved = canvas.save()
            if ((child as Card).isBeside) {
                val meet = if (now.after) now.main.right else now.main.left
                canvas.clipRect(if (now.after) meet else meet - now.sideWidth, now.sideTop, if (now.after) meet + now.sideWidth else meet, now.sideBottom)
            } else {
                canvas.clipRect(now.main)
            }
            return super.drawChild(canvas, child, drawingTime).also { canvas.restoreToCount(saved) }
        }

        private fun onHover(row: MenuLine?, inMain: Boolean) {
            hover?.let(::removeCallbacks)
            hover = null
            if (!inMain) return
            val submenu = row?.submenu
            hover = Runnable { if (submenu != null) open(row, submenu, hovered = true) else closeBeside() }.also { postDelayed(it, HOVER_MS) }
        }

        // ----- Input -----

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            opensBeside = event.isFromSource(InputDevice.SOURCE_MOUSE)
            return super.dispatchTouchEvent(event)
        }

        /** What is on neither menu closes them; the press itself does nothing else. */
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) performClick()
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            dismiss()
            return true
        }

        /** Before the window has it, which closes everything with Esc. */
        override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_ESCAPE || beside == null && inPlace == null) return super.dispatchKeyEventPreIme(event)
            if (event.action == KeyEvent.ACTION_UP) closeSubmenu()
            return true
        }

        private fun closeSubmenu() {
            if (beside != null) closeBeside() else leave()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            opensBeside = true
            val focused = findFocus()
            val into = if (layoutDirection == LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            val out = if (into == KeyEvent.KEYCODE_DPAD_LEFT) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            if (event.action == KeyEvent.ACTION_DOWN && focused != null) {
                if (event.keyCode == into && focused is MenuLine && focused.submenu != null) return focused.performClick()
                val card = beside?.first?.takeIf { it.hasFocus() } ?: main.takeIf { inPlace != null }
                // Left also moves between a widget's buttons.
                val widget = (focused.parent as? ViewGroup)?.takeIf { focused !is MenuLine }
                val beforeIt = widget?.let { FocusFinder.getInstance().findNextFocus(it, focused, if (out == KeyEvent.KEYCODE_DPAD_LEFT) FOCUS_LEFT else FOCUS_RIGHT) }
                if (event.keyCode == out && card != null && beforeIt == null) {
                    closeSubmenu()
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }

        // ----- Places -----

        /** What it was opened on is elsewhere in a window of another size, and in another theme its colors are wrong. */
        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            dismiss()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = MeasureSpec.getSize(heightMeasureSpec)
            main.fit(width, height)
            beside?.first?.fit(width, height)
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            getLocationOnScreen(origin)
            var left = pressX - origin[0]
            var top = pressY - origin[1]
            // It opens below and after the point, and flips when it would run past an edge.
            if (left + main.measuredWidth > width) left -= main.measuredWidth
            if (top + main.measuredHeight > height) top -= main.measuredHeight
            // The point itself can be outside, beside a bar or in a window that got smaller.
            main.placeAt(left.coerceIn(0, width - main.measuredWidth), top.coerceIn(0, height - main.measuredHeight))
            beside?.let { (card, row) -> place(card, row) }
            // Where they were, as they go.
            leaving.forEach { it.layout(it.left, it.top, it.right, it.bottom) }
            move()
        }

        private fun place(card: Card, row: MenuLine) {
            rowPlace.setEmpty()
            offsetDescendantRectToMyCoords(row, rowPlace)
            val roomAfter = width - main.right >= card.measuredWidth
            val roomBefore = main.left >= card.measuredWidth
            val after = roomAfter && (layoutDirection == LAYOUT_DIRECTION_LTR || !roomBefore)
            // Its first item beside the submenu.
            card.placeAt(if (after) main.right else main.left - card.measuredWidth, (rowPlace.top - card.paddingTop).coerceIn(0, height - card.measuredHeight))
        }

        override fun onDraw(canvas: Canvas) = canvas.drawPath(shape, fill)

        /** The outline of the menu, with any submenu beside it as a part of it that sticks out where they meet. */
        private fun Path.outline() {
            val menu = now.main
            if (now.sideWidth <= 0f) return addRoundRect(menu, corner, corner, Path.Direction.CW)
            // From the menu to the submenu, on whichever side that is.
            val on = if (now.after) 1f else -1f
            val start = if (now.after) menu.left else menu.right
            val meet = if (now.after) menu.right else menu.left
            val end = meet + on * now.sideWidth
            // While it is narrow there is no room for whole corners.
            val round = minOf(corner, now.sideWidth / 2)
            moveTo(start, menu.top + corner)
            turn(start, menu.top, start + on * corner, menu.top)
            step(meet, menu.top, now.sideTop, on, corner, round)
            lineTo(end - on * round, now.sideTop)
            turn(end, now.sideTop, end, now.sideTop + round)
            lineTo(end, now.sideBottom - round)
            turn(end, now.sideBottom, end - on * round, now.sideBottom)
            step(meet, now.sideBottom, menu.bottom, -on, round, corner)
            lineTo(start + on * corner, menu.bottom)
            turn(start, menu.bottom, start, menu.bottom - corner)
            close()
        }

        /**
         * Goes from an edge at the height [from] to one at [to], at [x], with a corner of [first] and then one of [last], one out and one in; both are smaller
         * where the edges are close.
         */
        private fun Path.step(x: Float, from: Float, to: Float, on: Float, first: Float, last: Float) {
            // The smaller one leaves the other its room.
            val room = abs(to - from)
            val before = minOf(first, maxOf(room / 2, room - last))
            val after = minOf(last, maxOf(room / 2, room - first))
            val down = sign(to - from)
            lineTo(x - on * before, from)
            turn(x, from, x, from + down * before)
            lineTo(x, to - down * after)
            turn(x, to, x + on * after, to)
        }

        /** A quarter of a circle to [x], [y] around the corner at [cornerX], [cornerY], which is as far from here as from there. */
        private fun Path.turn(cornerX: Float, cornerY: Float, x: Float, y: Float) = conicTo(cornerX, cornerY, x, y, QUARTER_CIRCLE)

        override fun onDetachedFromWindow() {
            hover?.let(::removeCallbacks)
            animator?.removeAllListeners()
            animator?.cancel()
            super.onDetachedFromWindow()
        }

        // ----- A menu -----

        /** One menu, as wide as its longest line and scrolling where the window is too short for it; a submenu beside the menu ([isBeside]) or what is in its place. */
        private inner class Card(name: String, val isBeside: Boolean) : ScrollView(context) {
            /** How much of it shows, from 0 to 1. */
            var presence = 1f
            var presenceFrom = 1f

            /** Where it comes from and goes to, in its widths. */
            var shiftFrom = 0f
            var shiftTo = 0f
            private var leaves = false

            private val list = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                minimumWidth = dp(context, MIN_WIDTH_DP)
            }

            init {
                isFocusable = false
                isVerticalScrollBarEnabled = false
                updatePadding(top = dp(context, END_DP), bottom = dp(context, END_DP))
                clipToPadding = false
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, corner)
                }
                clipToOutline = true
                // Between its items too, a press isn't one beside the menu.
                isClickable = true
                accessibilityPaneTitle = name
                addView(list)
            }

            fun retire() {
                leaves = true
                descendantFocusability = FOCUS_BLOCK_DESCENDANTS
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }

            /** Moves with the edge of what is drawn, or by its shift, [done] from 0 to 1 of the way. */
            fun show(done: Float) {
                presence = lerp(presenceFrom, if (leaves) 0f else 1f, done)
                // One is nearly gone before the other shows, so their texts don't mix. Accessibility services skip what is fully transparent.
                alpha = ((presence - MIX) / (1 - MIX)).coerceIn(LEAST_ALPHA, 1f)
                list.translationX = if (isBeside) (now.sideWidth - width).coerceAtMost(0f) * (if (now.after) 1 else -1)
                else width * (if (leaves) shiftTo else shiftFrom) * (1 - presence)
            }

            /** Nothing is selected in one that goes, nor does a press on it go on to what is under it. */
            override fun dispatchTouchEvent(event: MotionEvent) = leaves || super.dispatchTouchEvent(event)

            override fun dispatchHoverEvent(event: MotionEvent) = !leaves && super.dispatchHoverEvent(event)

            /** Shows [lines], under the way back from [submenu] where they are what it holds. */
            fun fill(lines: List<ContextMenuPopup.Line>, submenu: ContextMenuPopup.Submenu? = null) {
                if (submenu != null) {
                    val name = submenu.name
                    list.addView(MenuLine(R.drawable.site_ic_back, name) { leave() }.apply { contentDescription = "${context.getString(R.string.site_menu_back)}, $name" })
                    list.addView(separator())
                }
                lines.forEach { list.addView(line(it)) }
            }

            private fun line(line: ContextMenuPopup.Line): View = when (line) {
                is ContextMenuPopup.Separator -> separator()
                is ContextMenuPopup.Item -> MenuLine(line.icon, line.label, trailing = if (line.checked) R.drawable.site_ic_check else null) { close(line.onClick) }
                    .apply { isSelected = line.checked }
                is ContextMenuPopup.Submenu -> MenuLine(line.icon, line.name, trailing = R.drawable.site_ic_chevron_right, submenu = line) { row ->
                    open(row, line, hovered = false)
                    beside?.first?.focusFirst()
                }
                is ContextMenuPopup.Buttons -> widget(line.buttons.map { button(it.icon, it.label, line.colors) { close(it.onClick) }.apply { isEnabled = it.enabled } })
                is ContextMenuPopup.Zoom -> zoom(line)
            }.also { view ->
                val over = View.OnHoverListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER && event.isFromSource(InputDevice.SOURCE_MOUSE)) onHover(view as? MenuLine, inMain = this === main)
                    false
                }
                // A widget's buttons have the pointer to themselves.
                if (view is MenuLine) view.setOnHoverListener(over) else (view as? ViewGroup)?.children?.forEach { it.setOnHoverListener(over) }
            }

            /** As wide as its longest line, measured unbounded so that nothing in it takes the window's width, and no taller than the window. */
            fun fit(width: Int, height: Int) {
                measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
                val widest = minOf(measuredWidth, dp(context, MAX_WIDTH_DP), width)
                measure(MeasureSpec.makeMeasureSpec(widest, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            }

            fun placeAt(left: Int, top: Int) = layout(left, top, left + measuredWidth, top + measuredHeight)

            /** Once it has its place, as a line without a size can't have the focus. */
            fun focusFirst() = doOnLayout { if (!isInTouchMode) next(null, FOCUS_DOWN)?.requestFocus() }

            fun focus(index: Int) = doOnLayout { if (!isInTouchMode) list.getChildAt(index)?.requestFocus() }

            fun next(from: View?, direction: Int): View? = FocusFinder.getInstance().findNextFocus(list, from, direction)

            /** Arrow keys stay in the menu they are in. */
            override fun focusSearch(focused: View?, direction: Int): View? = next(focused, direction) ?: focused
        }

        private fun close(then: () -> Unit) {
            dismiss()
            then()
        }

        private fun separator() = View(context).apply {
            setBackgroundColor(color(context, com.google.android.material.R.attr.colorOutlineVariant))
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(context, 1)).apply { setMargins(dp(context, SEPARATOR_INSET_DP), dp(context, EDGE_DP), dp(context, SEPARATOR_INSET_DP), dp(context, EDGE_DP)) }
        }

        /** One line that is selected as a whole. */
        private inner class MenuLine(
            icon: Int?,
            label: String,
            trailing: Int? = null,
            val submenu: ContextMenuPopup.Submenu? = null,
            onSelect: (MenuLine) -> Unit,
        ) : LinearLayout(context) {
            init {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, ITEM_HEIGHT_DP)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(dp(context, ITEM_INSET_DP), 0, dp(context, ITEM_INSET_DP), 0) }
                setPaddingRelative(dp(context, SIDE_DP - ITEM_INSET_DP), 0, dp(context, SIDE_DP - ITEM_INSET_DP), 0)
                isClickable = true
                isFocusable = true
                // An open submenu's line keeps the highlight.
                background = OptionRows.selectableBackground(context, rounded(ITEM_CORNER_DP, onHighlight(com.google.android.material.R.attr.colorSecondaryContainer, Color.TRANSPARENT))) { rounded(ITEM_CORNER_DP, ColorStateList.valueOf(it)) }
                icon?.let { addView(image(it), LayoutParams(dp(context, ICON_DP), dp(context, ICON_DP)).apply { marginEnd = dp(context, ICON_GAP_DP) }) }
                addView(
                    text(context, label, com.google.android.material.R.attr.textAppearanceLabelLarge).apply {
                        setTextColor(onHighlight(com.google.android.material.R.attr.colorOnSecondaryContainer, color(context, com.google.android.material.R.attr.colorOnSurface)))
                        isDuplicateParentStateEnabled = true
                        // The user names submenus.
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
                )
                trailing?.let { addView(image(it), LayoutParams(dp(context, ICON_DP), dp(context, ICON_DP)).apply { marginStart = dp(context, ICON_GAP_DP) }) }
                setOnClickListener { onSelect(this) }
            }

            private fun image(icon: Int) = ImageView(context).apply {
                setImageResource(icon)
                imageTintList = onHighlight(com.google.android.material.R.attr.colorOnSecondaryContainer, color(context, androidx.appcompat.R.attr.colorPrimary))
                isDuplicateParentStateEnabled = true
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }

            /** The theme's color [on] while the line is highlighted, else [off]. */
            private fun onHighlight(@AttrRes on: Int, off: Int): ColorStateList {
                val states = listOf(android.R.attr.state_activated, android.R.attr.state_hovered, android.R.attr.state_focused, android.R.attr.state_pressed)
                return ColorStateList((states.map { intArrayOf(it) } + intArrayOf()).toTypedArray(), IntArray(states.size) { color(context, on) } + off)
            }
        }

        // ----- Widgets -----

        /** [parts] beside each other, as wide as each other. The buttons are 40 dp pills in targets of 48, so 8 apart. */
        private fun widget(parts: List<View>) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            updatePadding(left = dp(context, EDGE_DP), right = dp(context, EDGE_DP))
            parts.forEach { addView(it, LinearLayout.LayoutParams(0, dp(context, ITEM_HEIGHT_DP), 1f)) }
        }

        private fun button(@DrawableRes icon: Int, label: String, colors: WidgetColors, onClick: () -> Unit) =
            MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonFilledTonalStyle).apply {
                setIconResource(icon)
                // In the middle, however wide the button is.
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                contentDescription = label
                tooltipText = label
                minimumWidth = dp(context, WIDGET_PART_DP)
                val (fill, front) = when (colors) {
                    WidgetColors.THEME -> com.google.android.material.R.attr.colorPrimaryContainer to com.google.android.material.R.attr.colorOnPrimaryContainer
                    WidgetColors.TONAL -> com.google.android.material.R.attr.colorSurfaceContainerHighest to com.google.android.material.R.attr.colorOnSurface
                }
                val off = color(context, com.google.android.material.R.attr.colorOnSurface)
                backgroundTintList = whileOn(color(context, fill), ColorUtils.setAlphaComponent(off, OFF_FILL))
                iconTint = whileOn(color(context, front), ColorUtils.setAlphaComponent(off, OFF_ICON))
                setOnClickListener { onClick() }
            }

        private fun whileOn(on: Int, off: Int) = ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(off, on))

        private fun zoom(line: ContextMenuPopup.Zoom): View {
            val percent = OptionTiles.percentButton(context, WIDGET_PART_DP, com.google.android.material.R.attr.textAppearanceLabelLarge)
            var show = {}
            fun change(direction: Int) {
                line.change(direction)
                show()
            }
            val zoomOut = button(R.drawable.site_ic_menu_zoom_out, context.getString(R.string.site_shortcut_zoom_out), line.colors) { change(-1) }
            val zoomIn = button(R.drawable.site_ic_option_zoom, context.getString(R.string.site_shortcut_zoom_in), line.colors) { change(1) }
            percent.setOnClickListener { change(0) }
            show = {
                val zoom = line.read()
                OptionTiles.showPercent(percent, context.getString(R.string.site_option_zoom), zoom)
                // Focus goes on where the button that had it is off now.
                zoomOut.isEnabled = zoom > DesktopSessionController.ZOOM_LEVELS.first()
                zoomIn.isEnabled = zoom < DesktopSessionController.ZOOM_LEVELS.last()
                if (!isInTouchMode && findFocus() == null && isAttachedToWindow) percent.requestFocus()
            }
            show()
            return widget(listOf(zoomOut, percent, zoomIn))
        }

        private fun rounded(corner: Int, fill: ColorStateList) = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, corner).toFloat()).build()).apply {
            fillColor = fill
        }

        private companion object {
            fun lerp(from: Float, to: Float, done: Float) = from + (to - from) * done

            const val CORNER_DP = 16

            /** The weight that makes a conic a quarter of a circle: half of the root of 2. */
            const val QUARTER_CIRCLE = 0.70710677f

            /** Half of an item's height, and how far it is from the menu's sides. */
            const val ITEM_CORNER_DP = 24
            const val ITEM_INSET_DP = 6

            /** Material's menu widths: at least 112 dp, at most 280 dp, otherwise as wide as the longest item. */
            const val MIN_WIDTH_DP = 112
            const val MAX_WIDTH_DP = 280

            /** Item height: Material's 48 dp touch target (accessibility skill), for fingers as well as pointers. */
            const val ITEM_HEIGHT_DP = 48

            /** Over the first and under the last line. */
            const val END_DP = 8

            /** Around a separator, and beside a widget's targets. */
            const val EDGE_DP = 4

            /** From the menu's sides to an item's icon, or its name without one. An icon is then as far from the highlight's end as from its top and bottom. */
            const val SIDE_DP = 18

            /** Between an icon and the name. */
            const val ICON_GAP_DP = 12

            const val SEPARATOR_INSET_DP = 12
            const val ICON_DP = 24

            /** The least width of a widget's parts. */
            const val WIDGET_PART_DP = 64

            /** Material's disabled button: 10 % and 38 % of what is on the surface. */
            const val OFF_FILL = 26
            const val OFF_ICON = 97

            const val HOVER_MS = 150L

            /** What grows and shrinks in web apps takes this long (`Unfolding`). */
            const val CHANGE_MS = 200L

            /** A quarter of its width, as a page that is left. */
            const val SHIFT = 0.25f
            const val MIX = 0.3f
            const val LEAST_ALPHA = 0.01f
        }
    }
}
