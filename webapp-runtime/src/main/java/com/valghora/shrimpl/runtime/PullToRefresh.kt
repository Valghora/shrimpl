package com.valghora.shrimpl.runtime

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebViewCompat
import com.google.android.material.color.MaterialColors
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass

/**
 * Pull to refresh (docs/TEMPLATE_SPEC.md T5.12): a finger dragged down while the page is at its top
 * pulls Material's refresh circle out under the header, and letting go past the threshold reloads.
 *
 * Only a finger starts it: a mouse, trackpad or stylus drag reaches the page as before, so a PC's
 * pointer keeps selecting text at the top of a page. [canPull] says whether the gesture may start at
 * all (the setting is on, and neither full-screen video nor the Hide element bar shows); it is read
 * once per touch, so a gesture never changes hands halfway.
 *
 * The page's own scrolling comes first: the WebView scrolled down, or an element under the finger
 * scrolled down inside the page (a chat list, a feed in a box), keeps the drag as a scroll. WebView
 * can only tell the first, so [PageScrollBridge] asks the page about the second on every touch.
 */
class PullToRefreshLayout(context: Context) : SwipeRefreshLayout(context) {
    /** Whether a pull may start now; read when a finger touches down. */
    var canPull: () -> Boolean = { false }

    /** This touch may become a pull: a finger, with [canPull] true when it touched down. */
    private var pullable = false

    /** When the touch went down, in [MotionEvent.getEventTime]'s clock. */
    private var downAt = 0L

    /** The event the layout is deciding on, so the down event itself is never held back. */
    private var deciding: MotionEvent? = null

    /**
     * The page's answer for this touch: true when something under the finger is scrolled down inside the
     * page, false when nothing is, null until it answers. A page off the app's own sites never answers.
     */
    var pageScrolledInside: Boolean? = null

    init {
        setOnChildScrollUpCallback { _, target -> target?.canScrollVertically(-1) == true || pageHolds() }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downAt = ev.eventTime
            pageScrolledInside = null
            pullable = ev.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER && canPull()
            // T5.12: the device's theme now, as App options takes it, whatever the site's colors.
            if (pullable) applyThemeColors()
        }
        if (!pullable) return false
        deciding = ev
        return try {
            super.onInterceptTouchEvent(ev)
        } finally {
            deciding = null
        }
    }

    /**
     * Whether the page keeps the drag: it said something under the finger is scrolled, or it hasn't
     * answered yet and may still. Never on the down event, which the layout must see to start a pull
     * later; a page that stays silent past [ANSWER_WAIT_MS] is taken to have nothing scrolled.
     */
    private fun pageHolds(): Boolean {
        val event = deciding ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) return false
        return pageScrolledInside ?: (event.eventTime - downAt < ANSWER_WAIT_MS)
    }

    /** The circle in the device's Material colors: the primary color on a high surface container. */
    private fun applyThemeColors() {
        setColorSchemeColors(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
        setProgressBackgroundColorSchemeColor(
            MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh),
        )
    }

    private companion object {
        /**
         * How long a pull waits for the page's answer. It comes back within a frame or two; a drag past
         * the touch slop rarely takes less, so a pull seldom waits at all.
         */
        const val ANSWER_WAIT_MS = 150L
    }
}

/**
 * Whether a mouse or trackpad is connected: a fine pointer, as the adaptive guidance's pointer
 * precision has it. Pull to refresh with no choice stored is off then (T5.12). Read when needed, so a
 * mouse plugged in or out counts from the next touch; Android keeps the device list in the process.
 */
fun hasFinePointer(context: Context): Boolean {
    val input = context.getSystemService(InputManager::class.java) ?: return false
    return input.inputDeviceIds.any { id ->
        val device = input.getInputDevice(id) ?: return@any false
        !device.isVirtual && device.isEnabled &&
            (device.supportsSource(InputDevice.SOURCE_MOUSE) || device.supportsSource(InputDevice.SOURCE_TOUCHPAD))
    }
}

/**
 * Tells [PullToRefreshLayout] whether the element under a touch is scrolled down inside the page
 * (T5.12), or won't let the page scroll vertically (`touch-action`, as maps and drawing canvases set):
 * either way, a drag down there belongs to the page. A document-start script on the internal origins
 * answers every `touchstart`, before the drag passes the touch slop.
 */
class PageScrollBridge(
    private val session: SiteSession,
    private val controller: DesktopSessionController,
    private val layout: PullToRefreshLayout,
) {
    private val listener = WebViewCompat.WebMessageListener { _, message, sourceOrigin, isMainFrame, _ ->
        if (!isMainFrame || controller.classify(sourceOrigin.toString()) != UrlClass.INTERNAL) return@WebMessageListener
        when (message.data) {
            "1" -> layout.pageScrolledInside = true
            "0" -> layout.pageScrolledInside = false
        }
    }

    /** Adds the listener and script to [webView] before its first load, if WebView supports both. */
    fun install(webView: WebView) {
        installBridge(session, webView, BRIDGE, SCRIPT, listener)
    }

    private companion object {
        const val BRIDGE = "AndroidPageScroll"

        const val SCRIPT = """
(function () {
  if (window !== window.top || window.__shrimplPageScroll || !window.AndroidPageScroll) return;
  window.__shrimplPageScroll = true;
  // Whether a drag down at this element belongs to the page: a box around it is scrolled down, or
  // touch-action leaves the page no vertical panning.
  function holds(node) {
    for (var el = node; el && el.nodeType === Node.ELEMENT_NODE; el = el.parentElement) {
      var style = getComputedStyle(el);
      var action = style.touchAction;
      if (action && action !== 'auto' && action !== 'manipulation' &&
          action.indexOf('pan-y') < 0 && action.indexOf('pan-down') < 0) return true;
      if (el.scrollTop > 0 && el.scrollHeight > el.clientHeight) return true;
    }
    var page = document.scrollingElement;
    return !!page && page.scrollTop > 0;
  }
  window.addEventListener('touchstart', function (event) {
    if (event.touches.length !== 1) return;
    AndroidPageScroll.postMessage(holds(event.target) ? '1' : '0');
  }, { capture: true, passive: true });
})();
"""
    }
}
