package com.valghora.shrimpl.runtime

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.hypot

/**
 * WebView that also reports itself hidden while the workspace sleeps (docs/TEMPLATE_SPEC.md T8.2), so
 * rendering stops; awake, the page sees the window's own visibility, so a site knows when it is hidden.
 */
class DesktopWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    private var awake = true

    /**
     * Shows the app's context menu at a point in this view, or returns false for the page to have the
     * press (T5.5). Null leaves the menu to WebView.
     */
    var contextMenuHandler: ((x: Float, y: Float) -> Boolean)? = null

    /**
     * What Settings does in Android's text menu (T5.5), which has it as its last item; null leaves that menu as
     * Android made it.
     */
    var textMenuSettings: (() -> Unit)? = null

    /** Android's text menu is open, or hidden only while the selection moves (T5.5). */
    var textMenuOpen = false
        private set

    /** A finger or mouse button is down. */
    var pressed = false
        private set

    /** Where the last touch or click went down, for a long press, which reports no point of its own. */
    private var lastDownX = 0f
    private var lastDownY = 0f

    /**
     * Takes taps and clicks instead of the page, at a point in this view, while the Hide element bar
     * shows (T5.10), so one outlines another element; null when the page has them all. A drag or a pinch still reaches the page, so it scrolls and zooms.
     */
    var tapHandler: ((x: Float, y: Float) -> Unit)? = null
        set(value) {
            field = value
            heldDown?.recycle()
            heldDown = null
            passing = false
        }

    /** The press held back until it is known to be a tap or a drag. */
    private var heldDown: MotionEvent? = null

    /** The gesture under way went to the page: it moved too far or a second finger came down. */
    private var passing = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            lastDownX = event.x
            lastDownY = event.y
            pressed = true
        } else if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            pressed = false
        }
        val tap = tapHandler ?: return super.dispatchTouchEvent(event)
        return dispatchTap(event, tap)
    }

    /**
     * With [tapHandler] (T5.10): a press goes to the page only once it turns into a drag or a pinch, with its
     * held-back down event first; one that lifts where it started is a tap, which the page never sees.
     */
    private fun dispatchTap(event: MotionEvent, tap: (Float, Float) -> Unit): Boolean {
        if (passing) {
            val handled = super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) passing = false
            return handled
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                heldDown?.recycle()
                heldDown = MotionEvent.obtain(event)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN -> {
                val down = heldDown ?: return true
                val moved = hypot(event.x - down.x, event.y - down.y) > touchSlop
                if (moved || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    passing = true
                    heldDown = null
                    super.dispatchTouchEvent(down)
                    down.recycle()
                    return super.dispatchTouchEvent(event)
                }
            }
            MotionEvent.ACTION_UP -> {
                val down = heldDown ?: return true
                heldDown = null
                down.recycle()
                tap(event.x, event.y)
            }
            MotionEvent.ACTION_CANCEL -> {
                heldDown?.recycle()
                heldDown = null
            }
        }
        return true
    }

    // A long press, a right-click and the menu key all come here, as they would to a registered menu.
    override fun showContextMenu(): Boolean =
        contextMenuHandler?.invoke(lastDownX, lastDownY) ?: super.showContextMenu()

    override fun showContextMenu(x: Float, y: Float): Boolean =
        contextMenuHandler?.invoke(x, y) ?: super.showContextMenu(x, y)

    // WebView opens its text menu, for a selection or a field, through these.
    override fun startActionMode(callback: ActionMode.Callback): ActionMode? = super.startActionMode(TextMenu(callback))

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? = super.startActionMode(TextMenu(callback), type)

    /** WebView's own text menu, [web], with Settings after its items (T5.5). */
    private inner class TextMenu(private val web: ActionMode.Callback) : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean =
            web.onCreateActionMode(mode, menu).also {
                textMenuOpen = it
                if (it) addSettings(menu)
            }

        // WebView fills the menu again each time it is prepared.
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = web.onPrepareActionMode(mode, menu) or addSettings(menu)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            if (item.itemId != R.id.site_text_menu_settings) return web.onActionItemClicked(mode, item)
            mode.finish()
            textMenuSettings?.invoke()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            textMenuOpen = false
            web.onDestroyActionMode(mode)
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (web is ActionMode.Callback2) web.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
        }

        /** Whether it added the item. */
        private fun addSettings(menu: Menu): Boolean {
            if (textMenuSettings == null || menu.findItem(R.id.site_text_menu_settings) != null) return false
            menu.add(Menu.NONE, R.id.site_text_menu_settings, Menu.CATEGORY_SECONDARY, R.string.site_menu_settings)
            return true
        }
    }

    /**
     * Follows the workspace wake state (T8.2): asleep, the page reports itself hidden so it stops rendering.
     */
    fun setWorkspaceAwake(awake: Boolean) {
        if (this.awake == awake) return
        this.awake = awake
        onWindowVisibilityChanged(windowVisibility)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (awake) visibility else GONE)
    }
}
