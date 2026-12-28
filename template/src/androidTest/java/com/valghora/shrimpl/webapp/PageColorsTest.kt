package com.valghora.shrimpl.webapp

import android.graphics.Color
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.runtime.AppOptionsSender
import com.valghora.shrimpl.runtime.SiteActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Dynamic header (docs/TEMPLATE_SPEC.md T3.3) on a phone-sized window: the status bar takes the
 * color the page shows at its top, read from a screenshot of the bar.
 */
@RunWith(AndroidJUnit4::class)
class PageColorsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The status bar's color, beside the clock and clear of a centred camera cutout. */
    private fun statusBarColor(): Int {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        return try {
            shot.getPixel(shot.width / 4, 2)
        } finally {
            shot.recycle()
        }
    }

    private fun near(color: Int, expected: Int) =
        listOf(Color::red, Color::green, Color::blue).all { channel -> kotlin.math.abs(channel(color) - channel(expected)) <= 6 }

    @Test
    fun aDarkBackgroundOnlyOnTheBodyColorsTheStatusBar() {
        val dark = Color.rgb(0x10, 0x14, 0x18)
        withProfile(WebApp.profile.copy(headerMode = HeaderMode.DYNAMIC)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
                // The body keeps its default margin, so only the transparent root is under the top edge.
                PageDriver(scenario).loadTestPage("<style>body { background: #101418; color: #fff }</style>")
                val deadline = SystemClock.uptimeMillis() + 10_000
                var color = statusBarColor()
                while (!near(color, dark) && SystemClock.uptimeMillis() < deadline) {
                    SystemClock.sleep(250)
                    color = statusBarColor()
                }
                assertTrue("the status bar is #%06X, not the body's #101418".format(color and 0xFFFFFF), near(color, dark))
            }
        }
    }

    /** T5.9: Header color is a live setting, so Dynamic saved in Shrimpl colors the bar with the page's color at once. */
    @Test
    fun dynamicSavedInShrimplColorsTheStatusBar() = withProfile(WebApp.profile.copy(headerMode = HeaderMode.SYSTEM)) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).loadTestPage("<style>html { background: #7A1020 }</style>")
            val saved = AppOptionsSender.Answer(LiveSettings.of(WebApp.profile.copy(headerMode = HeaderMode.DYNAMIC)), authority = "", listVersions = emptyMap())
            // Through reflection, as no Shrimpl built this app to answer it.
            scenario.onActivity { activity ->
                SiteActivity::class.java.getDeclaredMethod("applyAnswer", AppOptionsSender.Answer::class.java).apply { isAccessible = true }.invoke(activity, saved)
            }
            awaitUntil("the status bar to take the page's color", 10_000) { near(statusBarColor(), Color.rgb(0x7A, 0x10, 0x20)) }
        }
    }
}
