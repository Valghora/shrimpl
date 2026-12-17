package com.valghora.shrimpl.webapp

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The loading bar (docs/TEMPLATE_SPEC.md T6.23): it shows while a page is still loading, and Esc stops the
 * load and takes it away. The page runs a script that holds its parser for a few seconds, so it stays
 * loading for as long as the test needs on any network (an address that never answers fails at once
 * on the emulator's).
 */
@RunWith(AndroidJUnit4::class)
class LoadingBarTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun <T : View> find(view: View, type: Class<T>): T? {
        if (type.isInstance(view)) return type.cast(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), type)?.let { return it }
        return null
    }

    private fun barShows(scenario: ActivityScenario<MainActivity>): Boolean {
        var shows = false
        scenario.onActivity { shows = find(it.window.decorView, LinearProgressIndicator::class.java)?.isShown == true }
        return shows
    }

    @Test
    fun theBarShowsWhileAPageLoadsAndEscStopsIt() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).loadTestPage()
            awaitUntil("the test page's load to end", 10_000) { !barShows(scenario) }
            val slow = "<!doctype html><p>slow</p><script>const end = Date.now() + 8000; while (Date.now() < end) {}</script>"
            scenario.onActivity { find(it.window.decorView, WebView::class.java)?.loadDataWithBaseURL("https://example.com", slow, "text/html", "utf-8", null) }
            awaitUntil("the bar to show while the page loads", 5_000) { barShows(scenario) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE)
            awaitUntil("Esc to stop the load and take the bar away", 5_000) { !barShows(scenario) }
        }
    }
}
