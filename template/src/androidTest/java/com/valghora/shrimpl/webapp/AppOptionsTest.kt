package com.valghora.shrimpl.webapp

import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.SessionPrefs
import com.valghora.shrimpl.runtime.SettingsLink
import com.valghora.shrimpl.runtime.SiteActivity
import java.util.regex.Pattern
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8): Ctrl+, opens them, the Site layout tile (T6.11) keeps
 * what was chosen, Back closes them, and they have no context menu switch (T5.5: the menu is always on). Saving the choice to Shrimpl's edit page (docs/SHRIMPL_SPEC.md R11.9) needs Shrimpl's own build of the app, so
 * it isn't tested here.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    private val desktop get() = context.getString(R.string.site_option_site_layout_desktop)
    private val mobile get() = context.getString(R.string.site_option_site_layout_mobile)

    /** What the tile named [title] says, and what screen readers hear as its state. */
    private fun says(title: Int): List<String> {
        val said = mutableListOf<String>()
        instrumentation.runOnMainSync {
            val tile = WindowInspector.getGlobalWindowViews().filterIsInstance<ViewGroup>().flatMap { it.descendants }
                .firstOrNull { it.contentDescription?.toString() == context.getString(title) } as? ViewGroup
            tile?.descendants?.filterIsInstance<TextView>()?.last { it.isShown }?.let { said += it.text.toString() }
            tile?.stateDescription?.let { said += it.toString() }
        }
        return said
    }

    /** Selects the tile named [title], and waits for it to say [value]: it takes its next one at once, without a menu. */
    private fun step(title: Int, value: String) {
        findOptionRow(title).click()
        awaitUntil("${context.getString(title)} to say $value", 10_000) { says(title) == listOf(value, value) }
    }

    /** What a test chose is kept in the app, and would be the next one's start. */
    @After
    fun forgetWhatWasChosen() {
        SessionPrefs(context).liveChoices = LiveChanges()
    }

    @Test
    fun ctrlCommaOpensThemAndTheSiteLayoutChosenIsKept() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
            PageDriver(scenario).loadTestPage()
            openAppOptions(scenario)
            findOptionRow(R.string.site_option_site_layout)
            val started = says(R.string.site_option_site_layout).first()
            val other = if (started == desktop) mobile else desktop
            step(R.string.site_option_site_layout, other)
            closeAppOptions(scenario)

            openAppOptions(scenario)
            findOptionRow(R.string.site_option_site_layout)
            assertEquals("the choice wasn't kept", listOf(other, other), says(R.string.site_option_site_layout))
            step(R.string.site_option_site_layout, started) // Back as it was, for the next test.
            closeAppOptions(scenario)
        }
    }

    @Test
    fun withoutTheToggleThereIsNoSiteLayoutAndNoContextMenuSwitch() {
        withProfile(WebApp.profile.copy(uaUserToggle = false)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openAppOptions(scenario)
                assertTrue("Dark mode is missing", device.wait(Until.hasObject(By.descStartsWith(context.getString(R.string.site_option_dark_mode))), 10_000))
                assertTrue("Site layout shows without the toggle", !device.hasObject(By.descStartsWith(context.getString(R.string.site_option_site_layout))))
                assertTrue("a context menu switch shows", !device.hasObject(By.desc(Pattern.compile("(?i).*context menu.*")).checkable(true)))
                closeAppOptions(scenario)
            }
        }
    }

    /** T5.8: each press on Ad blocking takes its next level, without a menu, and Back closes App options. */
    @Test
    fun adBlockingStepsThroughItsLevelsAndBackCloses() {
        withProfile(WebApp.profile.copy(uaUserToggle = false, adBlocking = AdBlocking.OFF)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openAppOptions(scenario)
                val off = context.getString(R.string.site_option_off)
                assertEquals(listOf(off, off), says(R.string.site_option_ad_blocking))
                // Off last, as it was, for the next test.
                listOf(
                    AdBlocking.ADS to R.string.site_option_ad_blocking_standard,
                    AdBlocking.ADS_AND_TRACKERS to R.string.site_option_ad_blocking_strict,
                    AdBlocking.OFF to R.string.site_option_off,
                ).forEach { (level, name) ->
                    step(R.string.site_option_ad_blocking, context.getString(name))
                    assertEquals(level, WebApp.profile.adBlocking)
                }
                device.pressBack()
                assertTrue("Back didn't close App options", device.wait(Until.gone(optionRow(context.getString(R.string.site_option_ad_blocking))), 10_000))
            }
        }
    }

    /** T8.4: without Stay connected, the page pauses while the app is hidden and runs again when it comes back. */
    @Test
    fun aPageHiddenWithoutStayConnectedRunsAgainWhenShown() {
        withProfile(WebApp.profile.copy(stayConnected = false)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                page.js("window.ticks = 0; setInterval(() => window.ticks++, 50); 0")
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                val before = page.js("window.ticks").toDouble()
                page.awaitJs("window.ticks > ${before + 5}", "the page's timers to run again", 10_000)
            }
        }
    }

    private fun field(activity: MainActivity, name: String) = SiteActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)

    /** T5.8: Android can end the app without a word once it is off the screen, so what App options changed goes to Shrimpl before. */
    @Test
    fun leavingTheAppWithTheSettingsOpenSendsWhatChanged() {
        withProfile(WebApp.profile.copy(adBlocking = AdBlocking.OFF)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                openAppOptions(scenario)
                step(R.string.site_option_ad_blocking, context.getString(R.string.site_option_ad_blocking_standard))
                // Through reflection, as no Shrimpl built this app to take them.
                scenario.onActivity { assertEquals(LiveChanges(adBlocking = AdBlocking.ADS), field(it, "unsent")) }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                scenario.onActivity { assertEquals(LiveChanges(), field(it, "unsent")) }
            }
        }
    }

    /** T5.9: what Shrimpl answered holds without Shrimpl too, from the next start on; what the build has isn't kept twice. */
    @Test
    fun whatShrimplAnsweredIsKept() {
        val menu = MenuLayout(icons = false)
        val built = WebApp.profile
        withProfile(built) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                fun answer(profile: Profile) = scenario.onActivity { activity ->
                    SiteActivity::class.java.getDeclaredMethod("applyAnswer", SettingsLink.Answer::class.java).apply { isAccessible = true }
                        .invoke(activity, SettingsLink.Answer(LiveSettings.of(profile)))
                }
                answer(built.copy(menu = menu, headerColor = "#112233"))
                assertEquals(LiveChanges(menu = menu, headerColor = "#112233"), SessionPrefs(context).liveChoices)
                answer(built)
                assertEquals(LiveChanges(), SessionPrefs(context).liveChoices)
            }
        }
    }
}
