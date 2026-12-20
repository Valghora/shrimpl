package com.valghora.shrimpl.webapp

import android.graphics.Rect
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pull to refresh (docs/TEMPLATE_SPEC.md T5.12): a finger dragged down at the top of the page reloads
 * it while the setting is on; off, or with a box under the finger scrolled down inside the page, the
 * drag stays the page's.
 */
@RunWith(AndroidJUnit4::class)
class PullToRefreshTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    /** The WebView's place on screen. */
    private fun webViewBounds(scenario: ActivityScenario<MainActivity>): Rect {
        val bounds = Rect()
        scenario.onActivity { activity ->
            val webView = generateSequence(listOf(activity.window.decorView)) { views ->
                views.flatMap { view -> (view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).map(group::getChildAt) }.orEmpty() }
                    .takeIf { it.isNotEmpty() }
            }.flatten().filterIsInstance<WebView>().first()
            webView.getGlobalVisibleRect(bounds)
        }
        return bounds
    }

    /** Drags a finger down the middle of the WebView, from near its top to past its middle, as a pull. */
    private fun pullDown(scenario: ActivityScenario<MainActivity>) {
        val box = webViewBounds(scenario)
        device.swipe(box.centerX(), box.top + box.height() / 8, box.centerX(), box.top + box.height() * 3 / 4, 60)
    }

    /** Marks the page, so a reload shows as the mark gone. */
    private fun mark(page: PageDriver) = page.js("window.__notReloaded = true; 0")

    @Test
    fun aPullAtTheTopReloadsThePage() {
        withProfile(WebApp.profile.copy(pullToRefresh = true)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario)
                page.loadTestPage(atOrigin = true)
                mark(page)
                pullDown(scenario)
                page.awaitJs("window.__notReloaded !== true", "the pull to reload the page")
            }
        }
    }

    @Test
    fun turnedOffAPullScrollsAndNeverReloads() {
        withProfile(WebApp.profile.copy(pullToRefresh = false)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario)
                page.loadTestPage(atOrigin = true)
                mark(page)
                pullDown(scenario)
                Thread.sleep(3_000)
                assertEquals("the page reloaded with pull to refresh off", "true", page.js("String(window.__notReloaded === true)"))
            }
        }
    }

    @Test
    fun aBoxScrolledInsideThePageKeepsTheDrag() {
        // The whole window is a scrolled box, as chat apps lay out, so the page itself is at its top.
        val body = "<style>html, body { margin: 0; height: 100%; overflow: hidden; }</style>" +
            "<div id=\"feed\" style=\"position: fixed; inset: 0; overflow-y: auto;\"><div style=\"height: 5000px;\"></div></div>"
        withProfile(WebApp.profile.copy(pullToRefresh = true)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario)
                page.loadTestPage(body, atOrigin = true)
                page.js("document.getElementById('feed').scrollTop = 2000; 0")
                mark(page)
                pullDown(scenario)
                Thread.sleep(3_000)
                assertEquals("the pull reloaded a page scrolled in its box", "true", page.js("String(window.__notReloaded === true)"))
                assertEquals("the drag didn't scroll the box", "true", page.js("String(document.getElementById('feed').scrollTop < 2000)"))
            }
        }
    }
}
