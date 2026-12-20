package com.valghora.shrimpl.webapp

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.UaMode
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zoom (docs/TEMPLATE_SPEC.md T5.7): App options' zoom row and Ctrl+=, Ctrl+- and Ctrl+0 zoom a page laid
 * out at the window's width as a desktop browser does, so it reflows; the zoom is kept across launches,
 * and a zoom change ends a pinch.
 * In a wide overview (desktop on a phone) the page keeps fitting the window and its text zooms instead.
 */
@RunWith(AndroidJUnit4::class)
class ZoomTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    /** Every test starts at 100 %: the zoom is kept across launches, and a failed test may leave one. */
    /**
     * Each test starts at 100 % and with the profile's own layout: a Site layout choice another test left
     * (AppOptionsTest) would otherwise override it, and the overview test would get the window-width layout.
     */
    @Before
    fun startAtTheDefaultZoomAndLayout() {
        SessionPrefs(context).apply {
            clear()
            userChoice = null
        }
    }

    private fun pressCtrl(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, keyCode, 0, meta))
        instrumentation.waitForIdleSync()
    }

    private fun awaitFocus(scenario: ActivityScenario<MainActivity>) {
        awaitUntil("the app's window to have focus", 10_000) {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
    }

    private fun openPanel(scenario: ActivityScenario<MainActivity>) {
        awaitFocus(scenario)
        pressCtrl(KeyEvent.KEYCODE_COMMA)
        assertTrue("Ctrl+, didn't open the panel", awaitText(context.getString(R.string.app_options)))
    }

    private fun closePanel() {
        tapText(context.getString(R.string.action_done))
        device.wait(Until.gone(By.text(context.getString(R.string.app_options))), 10_000)
    }

    private fun webViewIn(view: android.view.View): android.webkit.WebView? = when (view) {
        is android.webkit.WebView -> view
        is android.view.ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { webViewIn(view.getChildAt(it)) }
        else -> null
    }

    private fun percent(zoom: Int) = context.getString(R.string.option_zoom_percent, zoom)

    private fun tapZoomIn() {
        requireNotNull(device.wait(Until.findObject(By.desc(context.getString(R.string.shortcut_zoom_in))), 10_000)) { "no Zoom in button" }.click()
    }

    /** Waits for the page's layout width to be [expected] CSS pixels, give or take rounding. */
    private fun PageDriver.awaitWidth(expected: Int, what: String) {
        try {
            awaitJs("Math.abs(innerWidth - $expected) <= 2", what)
        } catch (failed: AssertionError) {
            val state = jsOrNull("innerWidth + ' wide at scale ' + visualViewport.scale + ', ' + devicePixelRatio + ' px each'")
            throw AssertionError("${failed.message}: expected $expected wide, the page is $state", failed)
        }
    }

    private fun PageDriver.width(): Int = js("innerWidth").toDouble().roundToInt()

    /** Puts the zoom back to 100 %, for the next test. */
    private fun resetZoom(scenario: ActivityScenario<MainActivity>) {
        awaitFocus(scenario)
        pressCtrl(KeyEvent.KEYCODE_0)
    }

    @Test
    fun theZoomRowReflowsThePageAndTheZoomIsKept() {
        withProfile(WebApp.profile.copy(userAgentMode = UaMode.MOBILE)) {
            var full = 0
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                full = page.width()
                openPanel(scenario)
                assertTrue("the zoom doesn't start at 100%", awaitText(percent(100)))
                tapZoomIn()
                assertTrue(awaitText(percent(110)))
                tapZoomIn()
                assertTrue("two steps in aren't 125%", awaitText(percent(125)))
                closePanel()
                page.awaitWidth((full / 1.25).roundToInt(), "the page to lay out narrower at 125%")
                assertTrue(
                    "the page's media queries don't see the zoom",
                    page.js("matchMedia('(max-width: ${full - 10}px)').matches") == "true",
                )
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val page = PageDriver(scenario).also { it.loadTestPage() }
                page.awaitWidth((full / 1.25).roundToInt(), "the zoom to be kept after the app closed")
                // A pinch, like a reload, leaves the page at a scale of its own; zooming out must still shrink it.
                scenario.onActivity { activity -> webViewIn(activity.window.decorView)?.zoomBy(1.5f) }
                page.awaitJs("visualViewport.scale > 1.5", "the pinch to magnify the page")
                openPanel(scenario)
                tapText(percent(125))
                assertTrue("the percentage doesn't reset the zoom", awaitText(percent(100)))
                closePanel()
                page.awaitWidth(full, "the page to lay out at the window's width again")
                page.awaitJs("Math.abs(visualViewport.scale - 1) < 0.02", "the page not to stay magnified after the zoom out")
            }
        }
    }

    @Test
    fun ctrlKeysZoomAPageThatAsksNotToBeScaled() {
        withProfile(WebApp.profile.copy(userAgentMode = UaMode.MOBILE)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                val full = page.width()
                page.js(
                    "document.querySelector('meta[name=viewport]').content = " +
                        "'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no'; 0",
                )
                awaitFocus(scenario)
                pressCtrl(KeyEvent.KEYCODE_EQUALS)
                pressCtrl(KeyEvent.KEYCODE_EQUALS)
                pressCtrl(KeyEvent.KEYCODE_EQUALS)
                try {
                    page.awaitWidth((full / 1.5).roundToInt(), "Ctrl+= three times to zoom to 150%")
                } finally {
                    resetZoom(scenario)
                }
                page.awaitWidth(full, "Ctrl+0 to zoom back to 100%")
            }
        }
    }

    @Test
    fun inAWideOverviewTheTextZoomsAndThePageStillFits() {
        withProfile(WebApp.profile.copy(userAgentMode = UaMode.DESKTOP)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage("<p id=\"t\" style=\"font-size:16px\">Zoomed text</p>") }
                val width = page.width()
                val text = page.js("document.getElementById('t').getBoundingClientRect().height").toDouble()
                awaitFocus(scenario)
                pressCtrl(KeyEvent.KEYCODE_EQUALS)
                pressCtrl(KeyEvent.KEYCODE_EQUALS)
                pressCtrl(KeyEvent.KEYCODE_EQUALS)
                try {
                    page.awaitJs(
                        "document.getElementById('t').getBoundingClientRect().height > ${text * 1.3}",
                        "the text to grow at 150%",
                    )
                    assertTrue("the overview didn't keep its width", abs(page.width() - width) <= 2)
                } finally {
                    resetZoom(scenario)
                }
            }
        }
    }
}
