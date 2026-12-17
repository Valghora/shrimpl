package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.valghora.shrimpl.core.DarkMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dark mode (docs/TEMPLATE_SPEC.md T6.21): the page hears the app's theme in `prefers-color-scheme`, a
 * light site gets Dark Reader, and a site with its own dark design is left as it is. How a darkened site
 * looks is confirmed on the owner's devices (docs/TESTING.md).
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

    /**
     * T3.1: Dark mode set against the device changes the app's night mode, and the app keeps the
     * wallpaper's colors through it instead of Material's baseline purple (found on a device,
     * 2026-11-23).
     */
    @Test
    fun aDarkModeAgainstTheDeviceKeepsTheWallpaperColors() {
        val deviceDark = DarkTheme.deviceDark(context)
        val mode = if (deviceDark) DarkMode.LIGHT else DarkMode.DARK
        withProfile(WebApp.profile.copy(darkMode = mode)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val night = if (deviceDark) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
                val config = Configuration(context.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                }
                val themed = ContextThemeWrapper(context.createConfigurationContext(config), R.style.Theme_Wrapper)
                val primary = androidx.appcompat.R.attr.colorPrimary
                val expected = MaterialColors.getColor(DynamicColors.wrapContextIfAvailable(themed), primary, 0)
                var actual = 0
                scenario.onActivity { actual = MaterialColors.getColor(it, primary, 0) }
                assertEquals("the app's primary color isn't the wallpaper's", "%08X".format(expected), "%08X".format(actual))
            }
        }
    }

    /**
     * T5.8: App options keeps the device's light or dark theme, with the wallpaper's colors, when the
     * app's Dark mode is set against the device (found on a device, 2026-12-14).
     */
    @Test
    fun appOptionsFollowsTheDeviceWhateverDarkModeIs() {
        val deviceDark = DarkTheme.deviceDark(context)
        val mode = if (deviceDark) DarkMode.LIGHT else DarkMode.DARK
        withProfile(WebApp.profile.copy(darkMode = mode)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val night = if (deviceDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                val config = Configuration(context.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                }
                val device = ContextThemeWrapper(context.createConfigurationContext(config), R.style.Theme_Wrapper)
                val surface = com.google.android.material.R.attr.colorSurfaceContainerHigh
                val expected = MaterialColors.getColor(DynamicColors.wrapContextIfAvailable(device), surface, 0)
                var panelNight = false
                var actual = 0
                var app = 0
                scenario.onActivity {
                    val panel = AppOptionsPanel.deviceThemed(it)
                    panelNight = panel.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                    actual = MaterialColors.getColor(panel, surface, 0)
                    app = MaterialColors.getColor(it, surface, 0)
                }
                assertEquals("the panel's theme isn't the device's", deviceDark, panelNight)
                assertEquals("the panel's surface isn't the device theme's", "%08X".format(expected), "%08X".format(actual))
                assertNotEquals("the app's own theme didn't follow Dark mode", "%08X".format(expected), "%08X".format(app))
            }
        }
    }

    /**
     * T5.8: under a dark device theme, App options is dark while the app's Dark mode is off. The device's
     * theme comes from the window's configuration: the system's own resources reported light under a
     * dark device theme (found on a device, 2026-12-17).
     */
    @Test
    fun appOptionsIsDarkUnderADarkDeviceThemeWithDarkModeOff() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val before = device.executeShellCommand("cmd uimode night").trim().substringAfterLast(' ')
        device.executeShellCommand("cmd uimode night yes")
        try {
            withProfile(WebApp.profile.copy(darkMode = DarkMode.LIGHT)) {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    answerPermissionPrompt("^allow$", 5_000)
                    awaitUntil("the app to see the device's dark theme", 10_000) {
                        var dark = false
                        scenario.onActivity { dark = DarkTheme.deviceDark(it) }
                        dark
                    }
                    var panelNight = false
                    var appNight = true
                    scenario.onActivity {
                        panelNight = AppOptionsPanel.deviceThemed(it).resources.configuration.isNightModeActive
                        appNight = it.resources.configuration.isNightModeActive
                    }
                    assertTrue("App options isn't in the device's dark theme", panelNight)
                    assertFalse("the app's own theme didn't keep Dark mode off", appNight)
                }
            }
        } finally {
            device.executeShellCommand("cmd uimode night ${before.takeIf { it in setOf("yes", "no", "auto") } ?: "no"}")
        }
    }

    /** The page's scripts can't reach Dark Reader: it runs inside the app's script, not as a global. */
    @Test
    fun darkReaderStaysOutOfThePagesGlobals() = withDarkMode(DarkMode.DARK) { page ->
        page.awaitJs("document.querySelector('style.darkreader') !== null", "Dark Reader to darken the page")
        assertEquals("true", page.js("typeof window.DarkReader === 'undefined'"))
    }
}
