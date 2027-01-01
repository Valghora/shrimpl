package com.valghora.shrimpl.webapp

import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.valghora.shrimpl.runtime.SiteActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Drives the template's real WebView in its real [MainActivity] (docs/TESTING.md, "The emulator's environment"): it
 * replaces the start page with a test page whose origin is the web app's own (https://example.com, the
 * neutral template's internal domain), so the document-start scripts and message listeners of the
 * bridges (T6.15 to T6.18) apply exactly as they do for a real site, then runs JavaScript in it.
 */
class PageDriver(private val scenario: ActivityScenario<MainActivity>) {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    init {
        // The App options hint (T5.8) shows on each launch until it is dealt with, and would sit over
        // every test's page: deal with it as the user would, so it goes and never shows again here.
        // OptionsHintTest clears this to see it. Through reflection, as production code has no test hook.
        scenario.onActivity { activity ->
            SiteActivity::class.java.getDeclaredMethod("optionsHintSeen").apply { isAccessible = true }.invoke(activity)
        }
    }

    private fun findWebView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findWebView(view.getChildAt(i))?.let { return it }
        return null
    }

    private val webView: WebView
        get() {
            var found: WebView? = null
            scenario.onActivity { found = findWebView(it.window.decorView) }
            return requireNotNull(found) { "MainActivity has no WebView" }
        }

    /**
     * Cancels the start page's load and loads a page of our own at the same origin. Waiting for the start page
     * to finish first took 10 to 20 s of every test; MainActivity has issued its load by the time the
     * scenario is resumed, so stopping it can't be overtaken by a later one.
     *
     * The WebView's URL is about:blank unless [atOrigin]: then it reads as the origin's, as after a real
     * load, for what the app decides by the URL showing (Hide element works on the app's sites alone, T5.10).
     */
    fun loadTestPage(body: String = "", atOrigin: Boolean = false) {
        val page = "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head>" +
            "<body><p id=\"marker\">test page</p>$body</body></html>"
        instrumentation.runOnMainSync {
            webView.stopLoading()
            webView.loadDataWithBaseURL(ORIGIN, page, "text/html", "utf-8", if (atOrigin) "$ORIGIN/" else null)
        }
        awaitJs("document.getElementById('marker') !== null && location.origin === '$ORIGIN'", "the test page to load at $ORIGIN")
        // Let the swap of the old page for ours finish, then check ours is still the one showing.
        Thread.sleep(1_000)
        awaitJs("document.getElementById('marker') !== null", "the test page to stay loaded")
        // The bridges inject objects named Android*; a missing one means the origin rules didn't match.
        val bridges = js("Object.keys(window).filter(k => k.startsWith('Android')).sort().join(',')")
        check(bridges.contains("AndroidDownload") && bridges.contains("AndroidShare") && bridges.contains("AndroidFiles")) {
            "the test page is missing a bridge; it has: '$bridges'"
        }
    }

    /** Loads the page that shows again, as pulling to refresh does. */
    fun reload() = instrumentation.runOnMainSync { webView.reload() }

    /**
     * Taps the middle of the element [selector] finds with touch events sent to the WebView, as a finger
     * would, and waits for the page to see the click. Scripts can't stand in for it where the page needs
     * a user gesture, such as opening a file chooser (T6.4).
     */
    fun tap(selector: String) {
        js("window.__tapped = false; document.querySelector('$selector').addEventListener('click', () => { window.__tapped = true; }, { once: true }); 0")
        val box = JSONObject(js("JSON.stringify((() => { const r = document.querySelector('$selector').getBoundingClientRect(); " +
            "return { x: r.left + r.width / 2, y: r.top + r.height / 2, width: window.innerWidth }; })())"))
        instrumentation.runOnMainSync {
            // CSS pixels to the WebView's own pixels: the page is as wide as the WebView (width=device-width).
            val scale = webView.width / box.getDouble("width")
            val x = (box.getDouble("x") * scale).toFloat()
            val y = (box.getDouble("y") * scale).toFloat()
            val start = SystemClock.uptimeMillis()
            for ((action, at) in listOf(MotionEvent.ACTION_DOWN to start, MotionEvent.ACTION_UP to start + 80)) {
                val event = MotionEvent.obtain(start, at, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                webView.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        awaitJs("window.__tapped === true", "the page to see the tap on $selector", 10_000)
    }

    /**
     * Taps the middle of the element [selector] finds with touch events sent to the WebView, without
     * waiting for the page to see it: while the Hide element bar shows (T5.10) the app takes the tap, and
     * the page never does.
     */
    fun touch(selector: String) {
        val box = JSONObject(js("JSON.stringify((() => { const r = document.querySelector('$selector').getBoundingClientRect(); " +
            "return { x: r.left + r.width / 2, y: r.top + r.height / 2, width: window.innerWidth }; })())"))
        instrumentation.runOnMainSync {
            val scale = webView.width / box.getDouble("width")
            val x = (box.getDouble("x") * scale).toFloat()
            val y = (box.getDouble("y") * scale).toFloat()
            val start = SystemClock.uptimeMillis()
            for ((action, at) in listOf(MotionEvent.ACTION_DOWN to start, MotionEvent.ACTION_UP to start + 80)) {
                val event = MotionEvent.obtain(start, at, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                webView.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    /**
     * Holds a finger on the middle of the element [selector] finds for [holdMs], as a long press: the
     * events go to the WebView as touches, so WebView itself decides what the press is (T5.5).
     */
    fun longPress(selector: String, holdMs: Long = 1_000) {
        val box = JSONObject(js("JSON.stringify((() => { const r = document.querySelector('$selector').getBoundingClientRect(); " +
            "return { x: r.left + r.width / 2, y: r.top + r.height / 2, width: window.innerWidth }; })())"))
        var x = 0f
        var y = 0f
        val start = SystemClock.uptimeMillis()
        instrumentation.runOnMainSync {
            val scale = webView.width / box.getDouble("width")
            x = (box.getDouble("x") * scale).toFloat()
            y = (box.getDouble("y") * scale).toFloat()
            val down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            webView.dispatchTouchEvent(down)
            down.recycle()
        }
        Thread.sleep(holdMs)
        instrumentation.runOnMainSync {
            val up = MotionEvent.obtain(start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            webView.dispatchTouchEvent(up)
            up.recycle()
        }
    }

    /**
     * Evaluates [script] in the page and returns its JSON-decoded value as text ("null" for no value), or
     * null when WebView never answers: it drops the callback of a script that was running when its page
     * was replaced, so a poll must treat silence as "not yet".
     */
    fun jsOrNull(script: String, timeoutMs: Long = 15_000): String? {
        val latch = CountDownLatch(1)
        var raw: String? = null
        instrumentation.runOnMainSync {
            webView.evaluateJavascript(script) {
                raw = it
                latch.countDown()
            }
        }
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) return null
        val value = JSONTokener(raw ?: "null").nextValue()
        return if (value == JSONObject.NULL) "null" else value.toString()
    }

    /** Like [jsOrNull], but silence is a failure. */
    fun js(script: String): String = checkNotNull(jsOrNull(script)) { "JavaScript didn't answer: $script" }

    fun awaitJs(condition: String, what: String, timeoutMs: Long = 20_000) {
        awaitUntil(what, timeoutMs) { jsOrNull(condition, 3_000) == "true" }
    }

    /**
     * Runs the async [body] in the page and returns the text it put in `window.__r`; an exception
     * becomes "error:Name:message", so a test can assert on the web standard's error types.
     */
    fun runAsync(body: String, timeoutMs: Long = 30_000): String {
        js("window.__r = undefined; (async () => { try { $body } catch (e) { window.__r = 'error:' + e.name + ':' + e.message; } })(); 0")
        awaitJs("window.__r !== undefined", "the page's async script to finish: $body", timeoutMs)
        return js("window.__r")
    }

    private companion object {
        const val ORIGIN = "https://example.com"
    }
}

/**
 * Runs [block] with animations [scale] times as long as usual. Call it once a window of the app is open:
 * Android tells only processes that have one.
 */
fun withAnimatorScale(scale: Int, block: () -> Unit) {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val setting = "global animator_duration_scale"
    val before = device.executeShellCommand("settings get $setting").trim()
    device.executeShellCommand("settings put $setting $scale")
    try {
        awaitUntil("animations to be $scale times as long, not ${ValueAnimator.getDurationScale()} (the setting was $before)", 10_000) {
            ValueAnimator.getDurationScale() == scale.toFloat()
        }
        block()
    } finally {
        device.executeShellCommand(if (before == "null") "settings delete $setting" else "settings put $setting $before")
    }
}

/**
 * Runs [act] and waits until screen readers are told of [text]: a change in a polite live region that holds it
 * (docs/TEMPLATE_SPEC.md T3.5). What a region comes with when it appears is no change, and isn't said.
 */
fun awaitSaid(text: String, act: () -> Unit) {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    automation.executeAndWaitForEvent(act, { event ->
        val source = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) event.source else null
        source?.liveRegion == View.ACCESSIBILITY_LIVE_REGION_POLITE && source.findAccessibilityNodeInfosByText(text).isNotEmpty()
    }, 30_000)
}

/** Runs [body] with the device's theme [dark], then puts the emulator's back. */
fun withDeviceTheme(dark: Boolean, body: () -> Unit) {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val before = device.executeShellCommand("cmd uimode night").trim().substringAfterLast(' ')
    setDeviceTheme(dark)
    try {
        body()
    } finally {
        device.executeShellCommand("cmd uimode night ${before.takeIf { it in setOf("yes", "no", "auto") } ?: "no"}")
    }
}

/** Makes the device's theme [dark], for a change inside [withDeviceTheme], which puts the emulator's back. */
fun setDeviceTheme(dark: Boolean) {
    UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).executeShellCommand("cmd uimode night ${if (dark) "yes" else "no"}")
}

/** Waits until the app has taken the device's theme, [dark] or light. */
fun awaitDeviceTheme(scenario: ActivityScenario<MainActivity>, dark: Boolean) = awaitUntil("the app to take the device's theme", 10_000) {
    var night = !dark
    scenario.onActivity { night = it.resources.configuration.isNightModeActive }
    night == dark
}

/** Polls [condition] until it holds, failing with a message naming [what] after [timeoutMs]. */
fun awaitUntil(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (condition()) return
        Thread.sleep(200)
    }
    throw AssertionError("Timed out after ${timeoutMs / 1000} s waiting for $what")
}
