package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.valghora.shrimpl.core.DarkMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dark mode (docs/TEMPLATE_SPEC.md T6.21): the page hears it in `prefers-color-scheme` whatever the
 * device's theme, which the app's own screens keep (T3.1); a light site gets Dark Reader, and a site
 * with its own dark design is left as it is. How a darkened site looks is confirmed on the owner's
 * devices (docs/TESTING.md).
 */
@RunWith(AndroidJUnit4::class)
class DarkModeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** A Dark mode choice an earlier test made in the panel would override the test's profile. */
    @Before
    @After
    fun forgetThePanelsChoice() {
        context.getSharedPreferences("${WebApp.profile.appId}_session", Context.MODE_PRIVATE).edit { remove("dark_mode") }
    }

    private fun withDarkMode(mode: DarkMode, body: String = "", check: (PageDriver) -> Unit) =
        withProfile(WebApp.profile.copy(darkMode = mode)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
                check(PageDriver(scenario).also { it.loadTestPage(body) })
            }
        }

    @Test
    fun darkModeOnTellsThePageAndDarkensALightSite() = withDarkMode(DarkMode.DARK) { page ->
        page.awaitJs("matchMedia('(prefers-color-scheme: dark)').matches", "the page to hear the dark theme")
        page.awaitJs("document.querySelector('style.darkreader') !== null", "Dark Reader to darken the page")
    }

    @Test
    fun aSiteWithItsOwnDarkDesignIsLeftAsItIs() = withDarkMode(
        DarkMode.DARK,
        "<style>html { background-color: rgb(17, 17, 17); color: #eee; }</style>",
    ) { page ->
        page.awaitJs("matchMedia('(prefers-color-scheme: dark)').matches", "the page to hear the dark theme")
        Thread.sleep(1_000) // Dark Reader would have started by now.
        assertEquals("false", page.js("document.querySelector('style.darkreader') !== null"))
        assertEquals("rgb(17, 17, 17)", page.js("getComputedStyle(document.documentElement).backgroundColor"))
    }

    @Test
    fun darkModeOffKeepsTheSiteLight() = withDarkMode(DarkMode.LIGHT) { page ->
        Thread.sleep(1_000)
        assertEquals("false", page.js("matchMedia('(prefers-color-scheme: dark)').matches"))
        assertEquals("false", page.js("document.querySelector('style.darkreader') !== null"))
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    /** Runs [body] with the device's theme [dark], then puts the emulator's back. */
    private fun withDeviceTheme(dark: Boolean, body: () -> Unit) {
        val before = device.executeShellCommand("cmd uimode night").trim().substringAfterLast(' ')
        device.executeShellCommand("cmd uimode night ${if (dark) "yes" else "no"}")
        try {
            body()
        } finally {
            device.executeShellCommand("cmd uimode night ${before.takeIf { it in setOf("yes", "no", "auto") } ?: "no"}")
        }
    }

    /** [attr] in the device's theme ([dark]) with the wallpaper's colors: what the app's own screens show. */
    private fun deviceColor(dark: Boolean, attr: Int): Int {
        val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val config = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
        val themed = ContextThemeWrapper(context.createConfigurationContext(config), R.style.Theme_Wrapper)
        return MaterialColors.getColor(DynamicColors.wrapContextIfAvailable(themed), attr, 0)
    }

    /**
     * T3.1, T5.8, T6.21: the app's own theme is the device's whatever Dark mode is, with the wallpaper's
     * colors, and the page hears Dark mode alone; [dark] is the device's theme, Dark mode the opposite.
     */
    private fun theAppFollowsTheDeviceAndThePageDarkMode(dark: Boolean) = withDeviceTheme(dark) {
        withProfile(WebApp.profile.copy(darkMode = if (dark) DarkMode.LIGHT else DarkMode.DARK)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                awaitUntil("the app to take the device's theme", 10_000) {
                    var night = !dark
                    scenario.onActivity { night = it.resources.configuration.isNightModeActive }
                    night == dark
                }
                val surface = com.google.android.material.R.attr.colorSurfaceContainerHigh
                var app = 0
                scenario.onActivity { app = MaterialColors.getColor(it, surface, 0) }
                assertEquals("App options' surface isn't the device theme's", "%08X".format(deviceColor(dark, surface)), "%08X".format(app))
                assertEquals("the page didn't hear Dark mode", (!dark).toString(), page.js("matchMedia('(prefers-color-scheme: dark)').matches"))
            }
        }
    }

    @Test
    fun underADarkDeviceThemeWithDarkModeOffTheAppIsDarkAndThePageLight() = theAppFollowsTheDeviceAndThePageDarkMode(dark = true)

    @Test
    fun underALightDeviceThemeWithDarkModeOnTheAppIsLightAndThePageDark() = theAppFollowsTheDeviceAndThePageDarkMode(dark = false)

    /** T5.8, T6.21: the Dark mode switch of App options reloads the page, which then hears dark. */
    @Test
    fun switchingDarkModeOnInAppOptionsTellsThePage() = withDeviceTheme(dark = false) {
        withProfile(WebApp.profile.copy(darkMode = DarkMode.LIGHT)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                assertEquals("false", page.js("matchMedia('(prefers-color-scheme: dark)').matches"))
                awaitUntil("the app's window to have focus", 10_000) {
                    var focused = false
                    scenario.onActivity { focused = it.hasWindowFocus() }
                    focused
                }
                val now = SystemClock.uptimeMillis()
                val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, meta))
                instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_COMMA, 0, meta))
                // The panel slides up as it opens: tap the switch row once it has settled, or the tap lands
                // where the row was a moment before (found in CI, 2026-12-17).
                assertTrue("Ctrl+, didn't open the panel", awaitText(context.getString(R.string.app_options)))
                device.waitForIdle()
                val row = By.desc(context.getString(R.string.option_dark_mode)).checkable(true)
                requireNotNull(device.wait(Until.findObject(row), 10_000)) { "the Dark mode switch isn't on screen" }.click()
                try {
                    page.awaitJs("matchMedia('(prefers-color-scheme: dark)').matches", "the page to hear the dark theme")
                } catch (e: AssertionError) {
                    // What the page and the app had then, to tell a switch that didn't take from a page that missed it.
                    val state = page.js("JSON.stringify([location.href, document.readyState, typeof window.__shrimplDark, document.body ? document.body.innerHTML.length : -1])")
                    throw AssertionError("${e.message}; Dark mode is ${WebApp.profile.darkMode}; the page: $state", e)
                }
            }
        }
    }

    /** The page's scripts can't reach Dark Reader: it runs inside the app's script, not as a global. */
    @Test
    fun darkReaderStaysOutOfThePagesGlobals() = withDarkMode(DarkMode.DARK) { page ->
        page.awaitJs("document.querySelector('style.darkreader') !== null", "Dark Reader to darken the page")
        assertEquals("true", page.js("typeof window.DarkReader === 'undefined'"))
    }
}
