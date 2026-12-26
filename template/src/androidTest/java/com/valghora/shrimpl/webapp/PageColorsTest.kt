package com.valghora.shrimpl.webapp

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.profile.HeaderMode
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Dynamic header (docs/TEMPLATE_SPEC.md T3.3) on a phone-sized window: the status bar takes the
 * color the page shows at its top, read from a screenshot of the bar. A page without a background is on white,
 * where its black text can be read, whatever the header's color.
 */
@RunWith(AndroidJUnit4::class)
class PageColorsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun colorAt(place: (Bitmap) -> Pair<Int, Int>): Int {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        return try {
            place(shot).let { (x, y) -> shot.getPixel(x, y) }
        } finally {
            shot.recycle()
        }
    }

    /** The status bar's color, beside the clock and clear of a centred camera cutout. */
    private fun statusBarColor(): Int = colorAt { it.width / 4 to 2 }

    /** What is behind a short page, well below its text. */
    private fun behindThePage(): Int = colorAt { it.width / 2 to it.height * 2 / 3 }

    /** Leaves a picture of the screen for the Emulator workflow, also when [check] fails. */
    private fun keepingPicture(name: String, check: () -> Unit) {
        try {
            check()
        } finally {
            val device = UiDevice.getInstance(instrumentation)
            device.executeShellCommand("mkdir -p /data/local/tmp/evidence")
            device.executeShellCommand("screencap -p /data/local/tmp/evidence/$name.png")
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

    /** Nothing answers at the start page's address, so WebView shows its own error page, in black without a background. */
    @Test
    fun theErrorPageIsOnWhiteUnderADarkTheme() = withDeviceTheme(dark = true) {
        withProfile(WebApp.profile.copy(headerMode = HeaderMode.SYSTEM, startUrl = "https://localhost:1/")) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario)
                page.awaitJs("document.body !== null && document.body.innerText.includes('localhost:1')", "the error page", 30_000)
                keepingPicture("error-page-dark") {
                    awaitUntil("the error page to be on white", 10_000) { near(behindThePage(), Color.WHITE) }
                    // The header still takes the device's theme as it changes, and the page stays on white.
                    setDeviceTheme(false)
                    awaitDeviceTheme(scenario, dark = false)
                    setDeviceTheme(true)
                    awaitDeviceTheme(scenario, dark = true)
                    SystemClock.sleep(1_000)
                    assertTrue("the page took the header's color", near(behindThePage(), Color.WHITE))
                    assertFalse("the header isn't dark", near(statusBarColor(), Color.WHITE))
                }
            }
        }
    }

    /** The start page's address takes the connection and never answers, so no page shows. */
    @Test
    fun theWindowHasTheHeadersColorUntilAPageShows() = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { silent ->
        val profile = WebApp.profile.copy(headerMode = HeaderMode.CUSTOM, headerColor = "#7A1020", startUrl = "https://127.0.0.1:${silent.localPort}/")
        withProfile(profile) {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                silent.soTimeout = 30_000
                silent.accept().use {
                    awaitUntil("the empty window to have the header's color", 10_000) { near(behindThePage(), Color.rgb(0x7A, 0x10, 0x20)) }
                    SystemClock.sleep(1_000)
                    assertTrue("the empty window lost the header's color", near(behindThePage(), Color.rgb(0x7A, 0x10, 0x20)))
                }
            }
        }
    }

    @Test
    fun aPageWithoutABackgroundIsOnWhiteAndADarkOneOnWebViewsDark() =
        withProfile(WebApp.profile.copy(headerMode = HeaderMode.CUSTOM, headerColor = "#7A1020")) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario)
                page.loadTestPage()
                keepingPicture("no-background") {
                    awaitUntil("the page to be on white", 10_000) { near(behindThePage(), Color.WHITE) }
                }
                page.loadTestPage("<style>:root { color-scheme: dark }</style>")
                keepingPicture("no-background-dark-scheme") {
                    awaitUntil("the page to be on WebView's dark color", 10_000) { Color.luminance(behindThePage()) < 0.05f && !near(behindThePage(), Color.rgb(0x7A, 0x10, 0x20)) }
                }
            }
        }

    /** T5.8: Header color is a live setting, so choosing Dynamic in App options colors the bar with the page's color at once. */
    @Test
    fun choosingDynamicInAppOptionsColorsTheStatusBar() {
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val header = context.getString(R.string.option_header_color)
        val dynamic = context.getString(R.string.option_header_dynamic)
        context.deleteSharedPreferences("${WebApp.profile.appId}_session")
        withProfile(WebApp.profile.copy(headerMode = HeaderMode.SYSTEM)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage("<style>html { background: #7A1020 }</style>")
                openAppOptions(scenario)
                openAppOptionsCategory(R.string.option_section_page)
                requireNotNull(device.wait(Until.findObject(By.descStartsWith("$header, ")), 10_000)) { "no Header color" }.click()
                tapText(dynamic)
                assertTrue("the row didn't follow", device.wait(Until.hasObject(By.descStartsWith("$header, $dynamic, ")), 10_000))
                closeAppOptions(scenario)
                awaitUntil("the status bar to take the page's color", 10_000) { near(statusBarColor(), Color.rgb(0x7A, 0x10, 0x20)) }
            }
        }
        context.deleteSharedPreferences("${WebApp.profile.appId}_session")
    }
}
