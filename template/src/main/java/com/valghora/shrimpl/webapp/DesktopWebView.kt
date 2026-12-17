package com.valghora.shrimpl.webapp

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.hypot

/**
 * WebView whose visibility follows the workspace wake state instead of the window (docs/TEMPLATE_SPEC.md T8.2):
 * asleep reports GONE so rendering stops; awake with KEEP_ALIVE_WHEN_HIDDEN reports VISIBLE
 * so the page keeps running while minimized or covered.
 */
class DesktopWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    private var awake = true

    /**
     * Shows the app's context menu at a point in this view, or returns false for the page to have the
     * press (T5.5). Null when the profile leaves the menu to the site.
     */
    var contextMenuHandler: ((x: Float, y: Float) -> Boolean)? = null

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

    /**
     * Follows the workspace wake state (T8.2): asleep, the page reports itself hidden so it stops rendering.
     */
    fun setWorkspaceAwake(awake: Boolean) {
        if (this.awake == awake) return
        this.awake = awake
        onWindowVisibilityChanged(windowVisibility)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        when {
            !awake -> super.onWindowVisibilityChanged(GONE)
            WebApp.profile.keepAliveWhenHidden -> super.onWindowVisibilityChanged(VISIBLE)
            else -> super.onWindowVisibilityChanged(visibility)
        }
    }
}
