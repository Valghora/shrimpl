package com.valghora.shrimpl.webapp

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * The App options panel (docs/TEMPLATE_SPEC.md T5.8): Ctrl+, opens it, its Site layout menu (T6.11)
 * comes first and keeps what was chosen, and it has no context menu switch (T5.5 is set on Shrimpl's edit page). Saving
 * the choice to Shrimpl's edit page (docs/SHRIMPL_SPEC.md R11.9) needs Shrimpl's own build of the app,
 * so it isn't tested here.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    private fun pressCtrlComma() {
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, meta))
        instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_COMMA, 0, meta))
    }

    /** The Site layout row, which accessibility services hear as one drop-down list named by its value (T5.8). */
    private fun siteLayoutRow(): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.descStartsWith(context.getString(R.string.option_site_layout))), 10_000)) {
            "the Site layout row isn't on screen"
        }

    private val desktop get() = context.getString(R.string.option_site_layout_desktop)
    private val mobile get() = context.getString(R.string.option_site_layout_mobile)

    /** The layout the Site layout row shows: Desktop or Mobile. */
    private fun siteLayout(): String = if (siteLayoutRow().contentDescription.contains(", $desktop,")) desktop else mobile

    /** Picks [layout] from the Site layout menu, and waits for the row to show it. */
    private fun pickSiteLayout(layout: String) = pickFromMenu(context.getString(R.string.option_site_layout), layout)

    /**
     * Ctrl+, goes to the focused window, so the press waits until the app's window has focus again: just
     * after the panel closes, the closing dialog still has it and the key is lost (found in CI, 2026-11-22).
     */
    private fun openPanel(scenario: ActivityScenario<MainActivity>) {
        awaitUntil("the app's window to have focus", 10_000) {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        pressCtrlComma()
        assertTrue("Ctrl+, didn't open the panel", awaitText(context.getString(R.string.app_options)))
    }

    private fun closePanel() {
        tapText(context.getString(R.string.action_done))
        device.wait(Until.gone(By.text(context.getString(R.string.app_options))), 10_000)
    }

    @Test
    fun ctrlCommaOpensSiteLayoutFirstAndItsChoiceIsKept() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
            PageDriver(scenario).loadTestPage()
            openPanel(scenario)
            val zoom = requireNotNull(device.findObject(By.text(context.getString(R.string.option_zoom))))
            assertTrue("Site layout isn't above Zoom", siteLayoutRow().visibleBounds.top < zoom.visibleBounds.top)
            val started = siteLayout()
            val other = if (started == desktop) mobile else desktop
            val detail = if (other == desktop) R.string.option_site_layout_desktop_detail else R.string.option_site_layout_mobile_detail
            pickSiteLayout(other)
            assertTrue("the description didn't follow the choice", awaitText(context.getString(detail)))
            closePanel()

            openPanel(scenario)
            assertEquals("the choice wasn't kept", other, siteLayout())
            pickSiteLayout(started) // Back as it was, for the next test.
            closePanel()
        }
    }

    @Test
    fun withoutTheToggleThePanelHasNoSiteLayoutAndNoContextMenuSwitch() {
        withProfile(WebApp.profile.copy(uaUserToggle = false)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openPanel(scenario)
                assertTrue("Dark mode is missing", device.wait(Until.hasObject(By.descStartsWith(context.getString(R.string.option_dark_mode))), 10_000))
                assertTrue("Site layout shows without the toggle", !device.hasObject(By.descStartsWith(context.getString(R.string.option_site_layout))))
                assertTrue("a context menu switch shows", !device.hasObject(By.desc(Pattern.compile("(?i).*context menu.*")).checkable(true)))
                closePanel()
            }
        }
    }

    /** A menu row (T5.8), which accessibility services hear as one drop-down list named by [title]. */
    private fun menuRow(title: String): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.descStartsWith("$title, ")), 10_000)) { "the $title row isn't on screen" }

    /** Picks [label] from the menu of the row named [title], and waits for the row to say it. */
    private fun pickFromMenu(title: String, label: String) {
        menuRow(title).click()
        requireNotNull(device.wait(Until.findObject(By.text(label).clazz(android.widget.TextView::class.java)), 10_000)) { "the menu has no $label" }
        device.findObjects(By.text(label)).last().click()
        awaitUntil("$title to show $label", 10_000) { menuRow(title).contentDescription.startsWith("$title, $label, ") }
    }

    /**
     * T5.8: the panel is grouped, Page (with Zoom and Dark mode) above Blocking, and Ad blocking opens
     * Blocking as a menu whose description names the selected level.
     */
    @Test
    fun adBlockingIsAMenuThatOpensBlockingUnderPage() {
        withProfile(WebApp.profile.copy(uaUserToggle = false, adBlocking = com.valghora.shrimpl.core.AdBlocking.OFF)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openPanel(scenario)
                val adBlocking = context.getString(R.string.option_ad_blocking)
                val page = requireNotNull(device.findObject(By.text(context.getString(R.string.option_section_page))))
                val zoom = requireNotNull(device.findObject(By.text(context.getString(R.string.option_zoom))))
                val dark = requireNotNull(device.findObject(By.descStartsWith(context.getString(R.string.option_dark_mode)).checkable(true)))
                val blocking = requireNotNull(device.findObject(By.text(context.getString(R.string.option_section_blocking))))
                val tops = listOf(page, zoom, dark, blocking, menuRow(adBlocking)).map { it.visibleBounds.top }
                assertEquals("not Page, Zoom, Dark mode, Blocking, Ad blocking from the top", tops.sorted(), tops)
                assertTrue(menuRow(adBlocking).contentDescription.endsWith(context.getString(R.string.option_ad_blocking_off_detail)))
                val standard = context.getString(R.string.option_ad_blocking_standard)
                pickFromMenu(adBlocking, standard)
                assertTrue("the description didn't follow the choice", awaitText(context.getString(R.string.option_ad_blocking_standard_detail)))
                pickFromMenu(adBlocking, context.getString(R.string.option_ad_blocking_off)) // Back as it was, for the next test.
                closePanel()
            }
        }
    }

    /**
     * T8.4, T5.9: with Run in background off, the page pauses while the app is hidden and runs again when
     * it comes back, whatever the live settings say by then.
     */
    @Test
    fun aPageHiddenWithoutRunInBackgroundRunsAgainWhenShown() {
        withProfile(WebApp.profile.copy(keepAliveWhenHidden = false)) {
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
