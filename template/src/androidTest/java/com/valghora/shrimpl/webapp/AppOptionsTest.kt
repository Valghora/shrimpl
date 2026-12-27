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
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.AdBlocking
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8): Ctrl+, opens them, the Site layout menu (T6.11) keeps
 * what was chosen, Back closes them, and they have no context menu switch (T5.5: the menu is always on). Saving the choice to Shrimpl's edit page (docs/SHRIMPL_SPEC.md R11.9) needs Shrimpl's own build of the app, so
 * it isn't tested here.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    /**
     * The Site layout row, which accessibility services hear as one drop-down list named by its value
     * (T5.8).
     */
    private fun siteLayoutRow(): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.descStartsWith(context.getString(R.string.option_site_layout))), 10_000)) {
            "the Site layout row isn't on screen"
        }

    private val desktop get() = context.getString(R.string.option_site_layout_desktop)
    private val mobile get() = context.getString(R.string.option_site_layout_mobile)

    /** The layout the Site layout row shows: Desktop or Mobile. */
    private fun siteLayout(): String = if (siteLayoutRow().contentDescription.endsWith(", $desktop")) desktop else mobile

    /** Picks [layout] from the Site layout menu, and waits for the row to show it. */
    private fun pickSiteLayout(layout: String) = pickFromMenu(context.getString(R.string.option_site_layout), layout)

    @Test
    fun ctrlCommaOpensThemAndTheSiteLayoutChosenIsKept() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
            PageDriver(scenario).loadTestPage()
            openAppOptions(scenario)
            val started = siteLayout()
            val other = if (started == desktop) mobile else desktop
            pickSiteLayout(other)
            closeAppOptions(scenario)

            openAppOptions(scenario)
            assertEquals("the choice wasn't kept", other, siteLayout())
            pickSiteLayout(started) // Back as it was, for the next test.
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
                assertTrue("Dark mode is missing", device.wait(Until.hasObject(By.descStartsWith(context.getString(R.string.option_dark_mode))), 10_000))
                assertTrue("Site layout shows without the toggle", !device.hasObject(By.descStartsWith(context.getString(R.string.option_site_layout))))
                assertTrue("a context menu switch shows", !device.hasObject(By.desc(Pattern.compile("(?i).*context menu.*")).checkable(true)))
                closeAppOptions(scenario)
            }
        }
    }

    /** A menu row (T5.8), which accessibility services hear as one drop-down list named by [title]. */
    private fun menuRow(title: String): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.descStartsWith("$title, ")), 10_000)) { "the $title row isn't on screen" }

    /** Picks [label] from the menu of the row named [title], and waits for the row to say it. */
    private fun pickFromMenu(title: String, label: String) {
        // Read first: while the menu is open, UiAutomator sees nothing but it.
        val tileTop = menuRow(title).run { visibleBounds.top.also { click() } }
        // Its tile says one of the words too.
        val menu = requireNotNull(device.wait(Until.findObject(By.clazz(android.widget.ListView::class.java)), 10_000)) { "$title opened no menu" }
        assertTrue("the menu isn't over its tile", menu.visibleBounds.bottom <= tileTop)
        requireNotNull(menu.findObject(By.text(label))) { "the menu has no $label" }.click()
        awaitUntil("$title to show $label", 10_000) { menuRow(title).contentDescription == "$title, $label" }
    }

    /** What the Ad blocking tile says, and what screen readers hear as its state. */
    private fun adBlockingSays(): List<String> {
        val said = mutableListOf<String>()
        instrumentation.runOnMainSync {
            val tile = WindowInspector.getGlobalWindowViews().filterIsInstance<ViewGroup>().flatMap { it.descendants }
                .firstOrNull { it.contentDescription?.toString() == context.getString(R.string.option_ad_blocking) } as? ViewGroup
            tile?.descendants?.filterIsInstance<TextView>()?.last { it.isShown }?.let { said += it.text.toString() }
            tile?.stateDescription?.let { said += it.toString() }
        }
        return said
    }

    /** T5.8: each press on Ad blocking takes its next level, without a menu, and Back closes App options. */
    @Test
    fun adBlockingStepsThroughItsLevelsAndBackCloses() {
        withProfile(WebApp.profile.copy(uaUserToggle = false, adBlocking = AdBlocking.OFF)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openAppOptions(scenario)
                val off = context.getString(R.string.option_off)
                assertEquals(listOf(off, off), adBlockingSays())
                // Off last, as it was, for the next test.
                listOf(
                    AdBlocking.ADS to R.string.option_ad_blocking_standard,
                    AdBlocking.ADS_AND_TRACKERS to R.string.option_ad_blocking_strict,
                    AdBlocking.OFF to R.string.option_off,
                ).forEach { (level, name) ->
                    findOptionRow(R.string.option_ad_blocking).click()
                    val says = context.getString(name)
                    awaitUntil("Ad blocking to say $says", 10_000) { adBlockingSays() == listOf(says, says) }
                    assertEquals(level, WebApp.profile.adBlocking)
                }
                device.pressBack()
                assertTrue("Back didn't close App options", device.wait(Until.gone(optionRow(context.getString(R.string.option_ad_blocking))), 10_000))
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
}
