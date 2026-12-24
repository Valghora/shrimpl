package com.valghora.shrimpl.webapp

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8): Ctrl+, opens its categories, Page's Site layout menu (T6.11)
 * comes first and keeps what was chosen, Back goes a level at a time, and it has no context menu switch
 * (T5.5: the menu is always on). Saving the choice to Shrimpl's edit page (docs/SHRIMPL_SPEC.md R11.9) needs Shrimpl's own build of the app,
 * so it isn't tested here.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    /** The Site layout row, which accessibility services hear as one drop-down list named by its value and what it does (T5.8). */
    private fun siteLayoutRow(): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.descStartsWith(context.getString(R.string.option_site_layout))), 10_000)) {
            "the Site layout row isn't on screen"
        }

    private val desktop get() = context.getString(R.string.option_site_layout_desktop)
    private val mobile get() = context.getString(R.string.option_site_layout_mobile)

    /** The layout the Site layout row shows: Desktop or Mobile. */
    private fun siteLayout(): String = if (", $desktop, " in siteLayoutRow().contentDescription) desktop else mobile

    /** Picks [layout] from the Site layout menu, and waits for the row to show it. */
    private fun pickSiteLayout(layout: String) = pickFromMenu(context.getString(R.string.option_site_layout), layout)

    @Test
    fun ctrlCommaOpensSiteLayoutFirstAndItsChoiceIsKept() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
            PageDriver(scenario).loadTestPage()
            openAppOptions(scenario)
            openAppOptionsCategory(R.string.option_section_page)
            val zoom = requireNotNull(device.wait(Until.findObject(By.text(context.getString(R.string.option_zoom))), 10_000)) { "Zoom isn't on screen" }
            assertTrue("Site layout isn't above Zoom", siteLayoutRow().visibleBounds.top < zoom.visibleBounds.top)
            val started = siteLayout()
            val other = if (started == desktop) mobile else desktop
            pickSiteLayout(other)
            closeAppOptions(scenario)

            openAppOptions(scenario)
            openAppOptionsCategory(R.string.option_section_page)
            assertEquals("the choice wasn't kept", other, siteLayout())
            pickSiteLayout(started) // Back as it was, for the next test.
            closeAppOptions(scenario)
        }
    }

    @Test
    fun withoutTheTogglePageHasNoSiteLayoutAndNoContextMenuSwitch() {
        withProfile(WebApp.profile.copy(uaUserToggle = false)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openAppOptions(scenario)
                openAppOptionsCategory(R.string.option_section_page)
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
        menuRow(title).click()
        requireNotNull(device.wait(Until.findObject(By.text(label).clazz(android.widget.TextView::class.java)), 10_000)) { "the menu has no $label" }
        device.findObjects(By.text(label)).last().click()
        awaitUntil("$title to show $label", 10_000) { menuRow(title).contentDescription.startsWith("$title, $label, ") }
    }

    /** T5.8: the categories, in order, and the way back from one to them; Back on them closes App options. */
    @Test
    fun theCategoriesOpenTheirSettingsAndBackReturnsToThem() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).loadTestPage()
            openAppOptions(scenario)
            val names = listOf(
                R.string.option_section_general, R.string.option_section_page, R.string.option_section_blocking, R.string.option_section_menu,
                R.string.option_section_permissions, R.string.option_section_power, R.string.option_section_window,
            ).map(context::getString)
            val tops = names.map { requireNotNull(device.findObject(By.descStartsWith("$it, "))) { "no $it" }.visibleBounds.top }
            assertEquals("not $names from the top", tops.sorted(), tops)

            openAppOptionsCategory(R.string.option_section_blocking)
            menuRow(context.getString(R.string.option_ad_blocking))
            assertTrue("the categories still show", device.wait(Until.gone(By.descStartsWith("${names.first()}, ")), 10_000))
            device.pressBack()
            assertTrue("Back didn't return to the categories", device.wait(Until.hasObject(By.descStartsWith("${names.first()}, ")), 10_000))
            device.pressBack()
            assertTrue("Back didn't close App options", device.wait(Until.gone(By.text(context.getString(R.string.app_options))), 10_000))
        }
    }

    /** T5.8: Menu has no settings, and says so. */
    @Test
    fun menuSaysItHasNoSettings() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).loadTestPage()
            openAppOptions(scenario)
            openAppOptionsCategory(R.string.option_section_menu)
            assertTrue("Menu shows nothing", awaitText(context.getString(R.string.option_section_empty)))
            closeAppOptions(scenario)
        }
    }

    /** T5.8: Ad blocking opens Blocking, as a menu whose description says what the selected level does. */
    @Test
    fun adBlockingIsAMenuWhoseDescriptionFollowsItsValue() {
        withProfile(WebApp.profile.copy(uaUserToggle = false, adBlocking = com.valghora.shrimpl.core.AdBlocking.OFF)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                openAppOptions(scenario)
                openAppOptionsCategory(R.string.option_section_blocking)
                val adBlocking = context.getString(R.string.option_ad_blocking)
                val banners = requireNotNull(device.wait(Until.findObject(By.descStartsWith(context.getString(R.string.option_app_banners)).checkable(true)), 10_000))
                assertTrue("Ad blocking isn't above Hide app banners", menuRow(adBlocking).visibleBounds.top < banners.visibleBounds.top)
                val off = context.getString(R.string.option_ad_blocking_off)
                assertEquals("$adBlocking, $off, ${context.getString(R.string.option_ad_blocking_off_detail)}", menuRow(adBlocking).contentDescription)
                pickFromMenu(adBlocking, context.getString(R.string.option_ad_blocking_standard))
                assertTrue("the description didn't follow", awaitText(context.getString(R.string.option_ad_blocking_standard_detail)))
                pickFromMenu(adBlocking, off) // Back as it was, for the next test.
                closeAppOptions(scenario)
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
