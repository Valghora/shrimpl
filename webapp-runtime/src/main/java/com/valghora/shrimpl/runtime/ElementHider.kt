package com.valghora.shrimpl.runtime

import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.allowedOriginRules
import org.json.JSONException
import org.json.JSONObject

/**
 * Hide element (docs/TEMPLATE_SPEC.md T5.10) and the stylesheet that keeps what the user hid hidden
 * (T6.20). Choosing Hide element outlines the element on the page
 * and shows a bar: Larger and Smaller step to the parent and back, Hide hands the element to [onHide],
 * Cancel or Back leaves it. Only the page knows its elements, so a script there finds the element, outlines it and
 * builds its selector; it runs on demand, never at page start, and the app checks what it returns before
 * the selector goes into a stylesheet.
 */
class ElementHider(
    private val activity: ComponentActivity,
    private val webView: DesktopWebView,
    /** The window's content, which the bar floats over, at its bottom. */
    private val host: FrameLayout,
    private val session: SiteSession,
    private val controller: DesktopSessionController,
    /** Hides the element: the activity saves it and says so. */
    private val onHide: (HiddenElement) -> Unit,
    /** Tells the user nothing on this page can be hidden: it isn't one of the app's own sites. */
    private val onNothing: () -> Unit,
) {
    /** What the page outlines now: its selector, or null when it has no selector that matches it alone. */
    private class Picked(val selector: String?, val label: String, val larger: Boolean, val smaller: Boolean)

    private var bar: Bar? = null
    private var picked: Picked? = null

    /** Whether the bar shows, so a drag on the page picks an element rather than pulling to refresh (T5.12). */
    val isShowing: Boolean get() = bar != null

    /** Back leaves Hide element while the bar shows (T5.6). */
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = cancel()
    }

    init {
        activity.onBackPressedDispatcher.addCallback(activity, back)
    }

    /**
     * Outlines the element at [x], [y] in the WebView's pixels, or, with [fromKey] (the menu key, T5.5),
     * the element in focus, and shows the bar; with nothing there to outline, the bar asks the user to
     * select something. Only on the app's own sites: the rules apply there alone.
     */
    fun start(x: Float, y: Float, fromKey: Boolean) {
        if (controller.classify(webView.url.orEmpty()) != UrlClass.INTERNAL) {
            onNothing()
            return
        }
        run("start($x, $y, ${webView.width}, $fromKey)", starting = true)
    }

    /** Leaves Hide element: the outline and the bar go. */
    fun cancel() {
        if (bar == null) return
        close()
        webView.evaluateJavascript("window.__shrimplPicker && window.__shrimplPicker.cancel();", null)
    }

    /** A new page took the outlined element with it: the bar goes too. */
    fun onPageStarted() {
        if (bar != null) close()
    }

    /**
     * The bar's keys (T5.10): Up is Larger, Down is Smaller, Esc is Cancel, and Enter is Hide unless a
     * button of the bar has focus, which Enter then presses. True when the key was the bar's.
     */
    fun onKey(event: KeyEvent): Boolean {
        val shown = bar ?: return false
        val action: (() -> Unit)? = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> { { run("larger()") } }
            KeyEvent.KEYCODE_DPAD_DOWN -> { { run("smaller()") } }
            KeyEvent.KEYCODE_ESCAPE -> ::cancel
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (shown.view.hasFocus()) null else ::hide
            else -> null
        }
        if (action == null) return false
        if (event.action == KeyEvent.ACTION_UP) action()
        return true
    }

    private fun hide() {
        val selector = picked?.selector ?: return
        val label = picked?.label.orEmpty()
        cancel()
        onHide(HiddenElement(selector, label))
    }

    /**
     * Calls the page script's [call] and shows what it outlines. When [starting] finds nothing, the bar
     * opens with nothing outlined, so a tap can choose; while nothing is outlined, a tap on nothing keeps
     * it so. Once something was outlined, a page without a pick leaves Hide element.
     */
    private fun run(call: String, starting: Boolean = false) {
        if (!starting && bar == null) return
        webView.evaluateJavascript("$PICKER_SCRIPT\nwindow.__shrimplPicker.$call") { result ->
            val next = parse(result)
            when {
                next != null -> show(next)
                starting -> showEmpty()
                picked == null -> Unit
                else -> cancel()
            }
        }
    }

    /**
     * The page's answer, or null for none. The page could be any script of the site's, so a selector
     * that isn't one [HiddenElements] takes counts as none, and the label is cut to size.
     */
    private fun parse(result: String?): Picked? {
        if (result == null || result == "null") return null
        return try {
            val answer = JSONObject(result)
            val selector = if (answer.isNull("selector")) null else answer.getString("selector").takeIf(HiddenElements::isValid)
            val name = HiddenElements.label(if (answer.isNull("name")) "" else answer.getString("name"))
            val kind = if (answer.isNull("kind")) "" else answer.getString("kind")
            Picked(selector, name.ifEmpty { activity.getString(kindLabel(kind)) }, answer.optBoolean("larger"), answer.optBoolean("smaller"))
        } catch (_: JSONException) {
            null
        }
    }

    private fun show(next: Picked) {
        picked = next
        pickByTap()
        showBar().showPicked(next)
    }

    /** The bar with nothing outlined yet: it asks for a tap on the part to hide. */
    private fun showEmpty() {
        picked = null
        pickByTap()
        showBar().showEmpty()
    }

    /** While the bar shows, a tap on the page outlines what is under it instead; a drag still scrolls. */
    private fun pickByTap() {
        webView.tapHandler = { x, y -> run("at($x, $y, ${webView.width})") }
    }

    private fun showBar(): Bar = bar ?: Bar().also {
        bar = it
        host.addView(it.view, it.layoutParams())
        back.isEnabled = true
    }

    private fun close() {
        bar?.let { host.removeView(it.view) }
        bar = null
        picked = null
        webView.tapHandler = null
        back.isEnabled = false
        webView.takeFocusBack()
    }

    // ----- The user's rules (T6.20) -----

    /** The rules' script on the WebView now, replaced whenever the list changes. */
    private var rulesScript: ScriptHandler? = null

    /**
     * Hides [list] on every site of the app from each page's start, and on the page showing now, at once:
     * a stylesheet apart from the lists' (T6.20), so it applies at every ad blocking level and no list's
     * exception shows what the user hid.
     */
    fun installRules(list: List<HiddenElement>) {
        rulesScript?.remove()
        rulesScript = null
        val script = RULES_SCRIPT.replace("\$CSS", JSONObject.quote(HiddenElements.css(list)))
        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
        if (list.isNotEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            rulesScript = WebViewCompat.addDocumentStartJavaScript(webView, script, session.profile.allowedOriginRules)
        }
        if (controller.classify(webView.url.orEmpty()) == UrlClass.INTERNAL) webView.evaluateJavascript(script, null)
    }

    /** The bar of T5.10: what is outlined, and Smaller, Larger, Cancel and Hide. */
    private inner class Bar {
        private val context = activity
        val label = text(com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        private val title = text(com.google.android.material.R.attr.textAppearanceTitleMedium)
        // Tonal, as App options' zoom buttons are, and in their order: Smaller, then Larger.
        val larger = button(R.string.site_hide_larger, com.google.android.material.R.attr.materialButtonTonalStyle) { run("larger()") }
        val smaller = button(R.string.site_hide_smaller, com.google.android.material.R.attr.materialButtonTonalStyle) { run("smaller()") }
        private val cancelButton = button(R.string.site_action_cancel, androidx.appcompat.R.attr.borderlessButtonStyle) { cancel() }
        val hide = button(R.string.site_hide_action, androidx.appcompat.R.attr.borderlessButtonStyle) { hide() }

        // At most MAX_WIDTH_DP wide and centred, as messages are (T3.5), so on a wide window the buttons stay
        // near the words; measured each time, since the window resizes without recreating the activity.
        val view: View = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(dp(MAX_WIDTH_DP))
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.getMode(widthMeasureSpec)), heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            // As Shrimpl's notices space their buttons (docs/SHRIMPL_SPEC.md R3.3): Cancel's and Hide's labels
            // LABEL_SPACE_DP above the bar's bottom, their 48 dp touch areas reaching into that space.
            val labelInset = (dp(TOUCH_TARGET_DP) - hide.lineHeight) / 2
            updatePadding(left = dp(16), right = dp(16), top = dp(12), bottom = (dp(LABEL_SPACE_DP) - labelInset).coerceAtLeast(0))
            elevation = dp(3).toFloat()
            background = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(CORNER_DP).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0))
            }
            accessibilityPaneTitle = context.getString(R.string.site_menu_hide_element)
            isClickable = true
            val words = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(label, wide().apply { topMargin = dp(LABEL_GAP_DP) })
            }
            // The text, then Smaller and Larger, then Cancel and Hide: at 600 dp one row would leave the
            // words too little room.
            addView(words)
            // BUTTONS_GAP_DP from the words to the edges of Smaller and Larger, past their own insets.
            addView(row(smaller, larger, fill = true), wide().apply { topMargin = (dp(BUTTONS_GAP_DP) - larger.insetTop).coerceAtLeast(0) })
            addView(row(cancelButton, hide, fill = false), wide())
        }

        /** An outlined element: its label, and the buttons that can act on it. */
        fun showPicked(next: Picked) {
            // Hide takes focus when the first element is outlined, not on each step after.
            val first = title.text.toString() != context.getString(R.string.site_hide_bar_title)
            title.setText(R.string.site_hide_bar_title)
            label.text = next.label
            label.isVisible = true
            listOf(larger, smaller, hide).forEach { it.isVisible = true }
            larger.isEnabled = next.larger
            smaller.isEnabled = next.smaller
            hide.isEnabled = next.selector != null
            if (first) hide.requestFocus()
        }

        /** Nothing outlined: the bar asks for a selection, and only Cancel acts. */
        fun showEmpty() {
            title.setText(R.string.site_menu_hide_element)
            label.setText(R.string.site_hide_select)
            label.isVisible = true
            listOf(larger, smaller, hide).forEach {
                it.isVisible = true
                it.isEnabled = false
            }
            cancelButton.requestFocus()
        }

        fun layoutParams() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            val margin = dp(MessageHost.MARGIN_DP)
            setMargins(margin, margin, margin, margin)
        }

        private fun row(first: View, second: View, fill: Boolean) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            listOf(first, second).forEach { button ->
                addView(button, if (fill) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) } else gap())
            }
        }

        private fun gap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) }

        private fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        private fun button(text: Int, style: Int, onClick: () -> Unit) =
            MaterialButton(context, null, style).apply {
                setText(text)
                minHeight = dp(TOUCH_TARGET_DP)
                setOnClickListener { onClick() }
            }

        private fun text(appearance: Int, secondary: Boolean = false) = TextView(context).apply {
            setTextAppearance(TypedValue().also { context.theme.resolveAttribute(appearance, it, true) }.resourceId)
            setTextColor(
                MaterialColors.getColor(
                    context,
                    if (secondary) com.google.android.material.R.attr.colorOnSurfaceVariant else com.google.android.material.R.attr.colorOnSurface,
                    0,
                ),
            )
        }
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private companion object {
        const val CORNER_DP = 28

        /** The bar's widest, the same as the app's messages (T3.5). */
        const val MAX_WIDTH_DP = 600

        /** Material's 48 dp touch target (accessibility skill). */
        const val TOUCH_TARGET_DP = 48

        /** The space between the title and the label of what is outlined. */
        const val LABEL_GAP_DP = 4

        /** The space between the words and the tonal buttons below them. */
        const val BUTTONS_GAP_DP = 20

        /** The space below the labels of Cancel and Hide, as on Shrimpl's notices. */
        const val LABEL_SPACE_DP = 12

        /** The label for what the page calls an element with no name of its own. */
        fun kindLabel(kind: String): Int = when (kind) {
            "image" -> R.string.site_hide_kind_image
            "video" -> R.string.site_hide_kind_video
            "frame" -> R.string.site_hide_kind_frame
            "navigation" -> R.string.site_hide_kind_navigation
            "sidebar" -> R.string.site_hide_kind_sidebar
            "header" -> R.string.site_hide_kind_header
            "footer" -> R.string.site_hide_kind_footer
            "dialog" -> R.string.site_hide_kind_dialog
            "form" -> R.string.site_hide_kind_form
            "button" -> R.string.site_hide_kind_button
            "link" -> R.string.site_hide_kind_link
            else -> R.string.site_hide_kind_element
        }

        /**
         * Keeps the user's rules (T6.20) in one stylesheet per page, replaced when the list changes, so
         * Undo and Show again apply without a reload.
         */
        const val RULES_SCRIPT = """
(() => {
  const css = ${'$'}CSS;
  let style = window.__shrimplHidden;
  if (!style) {
    if (!css) return;
    style = window.__shrimplHidden = document.createElement('style');
  }
  style.textContent = css;
  if (!style.isConnected) (document.head || document.documentElement).appendChild(style);
})();
"""

        /**
         * The page side of Hide element (T5.10), defined once per page on first use. `start` takes the
         * element under a point in the WebView's pixels (the visual viewport, so pinch zoom counts) or the
         * one in focus; `at` moves the outline to the element under a later tap, and keeps it where
         * nothing there can be hidden; `larger` steps to the nearest ancestor of another size, `smaller`
         * back down. `start` and `at` take the outermost box that holds nothing else that shows (an ad's
         * slot, a padded wrapper), so hiding it leaves no empty space; it stops below the page's main
         * areas (`main`, a child of the body, or a box over half the window), and `smaller` steps back in.
         * Each returns what the bar needs: a selector that matches the element alone, its name, its kind,
         * and whether it can grow or shrink. The selector uses a hand-written id where there is one, else
         * a short path of tags and classes that don't look generated (state classes and hashes change),
         * with `:nth-of-type` only where siblings would match too.
         */
        const val PICKER_SCRIPT = """
(() => {
  if (window.__shrimplPicker) return;
  const STATE = /^(active|current|selected|open|opened|closed|show|shown|hidden|visible|hover|focus|focused|disabled|expanded|collapsed|loading|loaded|(is|has)-.*)$/i;
  const MIXED = /(?=[A-Za-z]*\d)(?=\d*[A-Za-z])[A-Za-z0-9]{5,}/;
  const GENERATED = /^(css|sc|jsx|svelte|emotion|tw)-/i;
  let current = null, stack = [], box = null, frame = 0;
  const top = (el) => !el || el === document.body || el === document.documentElement;
  const stable = (name, max) => name.length <= max && /^[A-Za-z][A-Za-z0-9_-]*${'$'}/.test(name) &&
    !/\d{3,}/.test(name) && !MIXED.test(name) && !GENERATED.test(name);
  const unique = (selector, el) => {
    try {
      const all = document.querySelectorAll(selector);
      return all.length === 1 && all[0] === el;
    } catch (e) {
      return false;
    }
  };
  const idOf = (el) => {
    if (!el.id || !stable(el.id, 64)) return null;
    const selector = '#' + CSS.escape(el.id);
    return document.querySelectorAll(selector).length === 1 ? selector : null;
  };
  const step = (el) => {
    let selector = CSS.escape(el.localName);
    Array.from(el.classList).filter((c) => stable(c, 40) && !STATE.test(c)).slice(0, 3)
      .forEach((c) => { selector += '.' + CSS.escape(c); });
    const parent = el.parentElement;
    if (!parent) return selector;
    let index = 0, position = 0, alike = 0;
    for (const sibling of parent.children) {
      if (sibling.localName !== el.localName) continue;
      index++;
      if (sibling === el) position = index;
      try { if (sibling.matches(selector)) alike++; } catch (e) { alike++; }
    }
    return alike > 1 ? selector + ':nth-of-type(' + position + ')' : selector;
  };
  const selectorFor = (el) => {
    const own = idOf(el);
    if (own && unique(own, el)) return own;
    const parts = [];
    for (let node = el; node && node !== document.documentElement; node = node.parentElement) {
      if (node === document.body) { parts.unshift('body'); break; }
      const anchor = node !== el ? idOf(node) : null;
      if (anchor) { parts.unshift(anchor); break; }
      parts.unshift(step(node));
      const selector = parts.join(' > ');
      if (unique(selector, el)) return selector;
    }
    const selector = parts.join(' > ');
    return unique(selector, el) ? selector : null;
  };
  const kindOf = (el) => {
    const role = el.getAttribute('role') || '';
    const tag = el.localName;
    if (tag === 'dialog' || role === 'dialog' || role === 'alertdialog') return 'dialog';
    if (tag === 'img' || tag === 'picture' || tag === 'svg' || role === 'img') return 'image';
    if (tag === 'video') return 'video';
    if (tag === 'iframe' || tag === 'frame' || tag === 'embed' || tag === 'object') return 'frame';
    if (tag === 'nav' || role === 'navigation') return 'navigation';
    if (tag === 'aside' || role === 'complementary') return 'sidebar';
    if (tag === 'header' || role === 'banner') return 'header';
    if (tag === 'footer' || role === 'contentinfo') return 'footer';
    if (tag === 'form' || role === 'form') return 'form';
    if (tag === 'button' || role === 'button') return 'button';
    if (tag === 'a') return 'link';
    return 'element';
  };
  const nameOf = (el) => {
    const own = el.getAttribute('aria-label') || el.getAttribute('alt') || el.getAttribute('title') || '';
    if (own.trim()) return own;
    return (el.innerText || el.textContent || '').trim().slice(0, 200);
  };
  const sameBox = (a, b) => a.left === b.left && a.top === b.top && a.width === b.width && a.height === b.height;
  const largerOf = (el) => {
    if (!el) return null;
    const rect = el.getBoundingClientRect();
    for (let node = el.parentElement; !top(node); node = node.parentElement) {
      if (!sameBox(node.getBoundingClientRect(), rect) || top(node.parentElement)) return node;
    }
    return null;
  };
  const shows = (node) => {
    if (node.nodeType === Node.TEXT_NODE) return node.textContent.trim() !== '';
    if (node.nodeType !== Node.ELEMENT_NODE || node === box) return false;
    const r = node.getBoundingClientRect();
    if (r.width === 0 || r.height === 0) return false;
    const style = getComputedStyle(node);
    return style.display !== 'none' && style.visibility !== 'hidden' && style.opacity !== '0';
  };
  const area = (el) => el.localName === 'main' || el.getAttribute('role') === 'main' || top(el.parentElement) ||
    (() => { const r = el.getBoundingClientRect(); return r.width * r.height > innerWidth * innerHeight / 2; })();
  const wrapped = (el) => {
    const steps = [];
    let node = el;
    for (let parent = node.parentElement; !top(parent) && !area(parent); parent = parent.parentElement) {
      if (Array.from(parent.childNodes).some((child) => child !== node && shows(child))) break;
      if (!sameBox(parent.getBoundingClientRect(), node.getBoundingClientRect())) steps.push(node);
      node = parent;
    }
    return { node, steps };
  };
  const pick = (target) => {
    current = target.node;
    stack = target.steps;
    outline();
  };
  const draw = () => {
    frame = 0;
    if (!current || !box) return;
    const r = current.getBoundingClientRect();
    box.style.setProperty('left', r.left + 'px', 'important');
    box.style.setProperty('top', r.top + 'px', 'important');
    box.style.setProperty('width', r.width + 'px', 'important');
    box.style.setProperty('height', r.height + 'px', 'important');
  };
  const schedule = () => { if (!frame) frame = requestAnimationFrame(draw); };
  const outline = () => {
    if (!box) {
      box = document.createElement('div');
      box.setAttribute('aria-hidden', 'true');
      box.style.cssText = 'position:fixed!important;z-index:2147483647!important;pointer-events:none!important;' +
        'box-sizing:border-box!important;margin:0!important;padding:0!important;display:block!important;' +
        'border:2px solid #0B57D0!important;border-radius:4px!important;background:rgba(11,87,208,.18)!important;' +
        'box-shadow:0 0 0 1px #FFFFFF!important;';
      addEventListener('scroll', schedule, true);
      addEventListener('resize', schedule);
    }
    if (!box.isConnected) document.documentElement.appendChild(box);
    draw();
  };
  const clear = () => {
    if (box) {
      box.remove();
      box = null;
      removeEventListener('scroll', schedule, true);
      removeEventListener('resize', schedule);
    }
    current = null;
    stack = [];
  };
  const under = (x, y, width) => {
    const view = window.visualViewport;
    const scale = (view ? view.width : innerWidth) / width;
    let el = document.elementFromPoint((view ? view.offsetLeft : 0) + x * scale, (view ? view.offsetTop : 0) + y * scale);
    while (el instanceof SVGElement && el.ownerSVGElement) el = el.ownerSVGElement;
    return el;
  };
  const state = () => current && {
    selector: selectorFor(current),
    name: nameOf(current),
    kind: kindOf(current),
    larger: !!largerOf(current),
    smaller: stack.length > 0,
  };
  window.__shrimplPicker = {
    start(x, y, width, fromKey) {
      clear();
      const el = fromKey && !top(document.activeElement) ? document.activeElement : under(x, y, width);
      if (top(el)) return null;
      pick(wrapped(el));
      return state();
    },
    at(x, y, width) {
      const el = under(x, y, width);
      if (top(el)) return state();
      const target = wrapped(el);
      if (target.node !== current) pick(target);
      return state();
    },
    larger() {
      const parent = largerOf(current);
      if (parent) {
        stack.push(current);
        current = parent;
        outline();
      }
      return state();
    },
    smaller() {
      if (stack.length) {
        current = stack.pop();
        outline();
      }
      return state();
    },
    cancel() {
      clear();
      return null;
    },
  };
})();
"""
    }
}
