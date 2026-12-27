package com.valghora.shrimpl.runtime

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import org.json.JSONException
import org.json.JSONObject

/**
 * What the page knows of a right-click or long-press (docs/TEMPLATE_SPEC.md T5.5), so that every press gets
 * exactly one menu: the site's, Android's text menu, or the app's own.
 *
 * A document-start script on the internal origins hears the `contextmenu` event before the site does and
 * answers with a [Press]. A site that blocks the browser's menu (`preventDefault`) often shows none itself,
 * so the script compares what is on screen at a grid of points before and after the press: the site took it
 * only if something changed.
 */
class PressMenuBridge(
    private val session: SiteSession,
    private val controller: DesktopSessionController,
    /** Gets each press on the page, with its point in the WebView, in its own pixels. */
    private val onPress: (press: Press, x: Float, y: Float) -> Unit,
) {
    /** Whose the menu for a press is. */
    enum class Press {
        /** The app's: nothing else shows one. */
        APP,

        /** Android's: a finger selected text, for which its menu always opens, however long a slow device takes. */
        SELECTION,

        /** Android's, if it shows one: the press is in a text field, a mouse's or a key's on selected text, or on text the page can't look into. */
        TEXT,

        /** The site's: it showed something of its own, or draws the page itself. */
        SITE,
    }

    private var webView: WebView? = null

    private val listener = WebViewCompat.WebMessageListener { _, message, sourceOrigin, isMainFrame, _ ->
        val view = webView ?: return@WebMessageListener
        if (!isMainFrame || controller.classify(sourceOrigin.toString()) != UrlClass.INTERNAL) return@WebMessageListener
        try {
            val answer = JSONObject(message.data ?: return@WebMessageListener)
            val press = Press.entries.find { it.name == answer.getString("press") } ?: return@WebMessageListener
            // CSS pixels to the WebView's: the page is as wide as the WebView (width=device-width).
            val scale = view.width / answer.getDouble("w")
            onPress(press, (answer.getDouble("x") * scale).toFloat(), (answer.getDouble("y") * scale).toFloat())
        } catch (_: JSONException) {
            // Not this script's message: nothing to show.
        }
    }

    /** Adds the listener and script to [webView] before its first load, if WebView supports both (T5.5). */
    fun install(webView: WebView) {
        this.webView = webView
        installBridge(session, webView, BRIDGE, SCRIPT, listener)
    }

    private companion object {
        const val BRIDGE = "AndroidPressMenu"

        const val SCRIPT = """
(function () {
  if (window !== window.top || window.__shrimplPressMenu || !window.AndroidPressMenu) return;
  window.__shrimplPressMenu = true;
  var FIELD = 'textarea, [contenteditable]:not([contenteditable="false"]), [role="textbox"], input:not([type="button"])' +
    ':not([type="submit"]):not([type="reset"]):not([type="checkbox"]):not([type="radio"]):not([type="range"])' +
    ':not([type="color"]):not([type="file"]):not([type="image"])';
  // What is on screen at a grid of points, and close around the press, where a site's menu opens.
  function look(x, y) {
    var seen = [];
    for (var i = 1; i < 6; i++) {
      for (var j = 1; j < 6; j++) seen.push(document.elementFromPoint(innerWidth * i / 6, innerHeight * j / 6));
    }
    [[-12, -12], [12, -12], [-12, 12], [12, 12]].forEach(function (d) { seen.push(document.elementFromPoint(x + d[0], y + d[1])); });
    return seen;
  }
  // Whether the selection is where the press is, not left from before somewhere else.
  function at(selection, x, y) {
    return Array.from(selection.getRangeAt(0).getClientRects()).some(function (r) {
      return x > r.left - 24 && x < r.right + 24 && y > r.top - 24 && y < r.bottom + 24;
    });
  }
  // From the press itself: a site may open its menu from a timer, before the contextmenu event.
  var before = null;
  // Whether the last press was a finger's or a pen's. Android asks for the menu again without a press as it widens what one
  // selected, such as to a whole email address, and as the selection's handles are moved.
  var finger = false;
  window.addEventListener('pointerdown', function (event) {
    finger = event.pointerType !== 'mouse';
    before = { x: event.clientX, y: event.clientY, seen: look(event.clientX, event.clientY) };
  }, true);
  window.addEventListener('contextmenu', function (event) {
    var x = event.clientX, y = event.clientY;
    // From what was pressed outwards. The event's own target is only the outermost web component around it.
    var path = event.composedPath();
    var start = before && Math.abs(before.x - x) < 24 && Math.abs(before.y - y) < 24 ? before : { x: x, y: y, seen: look(x, y) };
    before = null;
    // A web component closed to scripts: the page sees only it, not what was pressed in it.
    var closed = path[0].localName && path[0].localName.indexOf('-') > 0 && !path[0].shadowRoot;
    function around(selector) { return path.find(function (element) { return element.matches && element.matches(selector); }); }
    function answer(press) { AndroidPressMenu.postMessage(JSON.stringify({ press: press, x: x, y: y, w: innerWidth })); }
    // By the next task every handler of the site has run.
    setTimeout(function () {
      if (event.defaultPrevented) {
        if (around('canvas')) return answer('SITE');
        setTimeout(function () {
          var now = look(start.x, start.y);
          answer(now.some(function (element, i) { return element !== start.seen[i]; }) ? 'SITE' : 'APP');
        }, 300);
        return;
      }
      var field = around(FIELD);
      var selection = getSelection();
      var selected = selection && !selection.isCollapsed;
      // Fields for an email address or a number don't say where their selection is, but the page's has their text.
      if (finger && (field ? '' + selection || field.selectionStart !== field.selectionEnd : selected && at(selection, x, y))) return answer('SELECTION');
      if (field || selected) return answer('TEXT');
      // A field in it, if anything, has the focus, and the page's selection has its text. Inside another component, only
      // that one says that it has the focus: for the document, the outer one has.
      if (closed && ('' + selection || path[0].getRootNode().activeElement === path[0])) return answer('TEXT');
      // Android opens the menu of a link or image itself, unless it finds nothing to offer for it.
      if (around('a[href], area[href], img')) setTimeout(answer, 300, 'APP'); else answer('APP');
    }, 0);
  }, true);
})();
"""
    }
}
