package com.valghora.shrimpl.webapp

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.adblock.HiddenElement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Hide element (docs/TEMPLATE_SPEC.md T5.10), the Hidden elements page (T5.11) and the stylesheet of
 * what the user hid (T6.20), in the real activity and WebView: the context menu's Hide element hides
 * the pressed element and Undo shows it again, Larger hides its parent, which stays hidden on the next
 * page load with ad blocking Off, an element alone in a slot hides the slot with it, Esc leaves the
 * bar, a tap while it shows outlines another element the page never hears of, a press on nothing opens
 * the bar to select something, and the Hidden elements page shows one again.
 */
@RunWith(AndroidJUnit4::class)
class HideElementTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context: Context = instrumentation.targetContext

    private val page = "<div id=\"banner\" style=\"padding:32px;background:#EEEEEE\">" +
        "<a id=\"offer\" href=\"https://example.com/offer\" style=\"display:block;font-size:24px\">Get the app</a></div>" +
        "<a id=\"report\" href=\"https://example.com/report\" style=\"display:block;padding:24px;font-size:24px\">The report</a>" +
        "<p id=\"words\" style=\"font-size:24px;padding:24px\">Plain words to hide</p>" +
        // Presses pass through it to the page's body, which Hide element never outlines.
        "<div id=\"empty\" style=\"height:200px;pointer-events:none\"></div>"

    /** No list, and the menu on: what shows hidden comes from Hide element alone. */
    private fun profile(hidden: List<HiddenElement> = emptyList()) =
        WebApp.profile.copy(nativeContextMenu = true, adBlocking = AdBlocking.OFF, hideAppBanners = false, hiddenElements = hidden)

    @Before
    @After
    fun forget() {
        context.deleteSharedPreferences("${WebApp.profile.appId}_session")
    }

    private fun hidden(driver: PageDriver, id: String) = driver.js("getComputedStyle(document.getElementById('$id')).display === 'none'") == "true"

    private fun awaitHidden(driver: PageDriver, id: String, hidden: Boolean = true) =
        driver.awaitJs("(getComputedStyle(document.getElementById('$id')).display === 'none') === $hidden", "#$id to be ${if (hidden) "hidden" else "shown"}")

    private fun startFromMenu(driver: PageDriver, selector: String) {
        driver.longPress(selector)
        tapText(context.getString(R.string.menu_hide_element))
        assertTrue("the bar didn't show", awaitText(context.getString(R.string.hide_bar_title)))
    }

    /** Ctrl+, opens App options once the app's window has focus again (as AppOptionsTest does). */
    private fun openPanel(scenario: ActivityScenario<MainActivity>) {
        awaitUntil("the app's window to have focus", 10_000) {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, meta))
        instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_COMMA, 0, meta))
        assertTrue("Ctrl+, didn't open the panel", awaitText(context.getString(R.string.app_options)))
    }

    /** A row of App options that opens something: one button, heard by its title and detail. */
    private fun tapPanelRow(title: Int) {
        requireNotNull(device.wait(Until.findObject(By.descStartsWith(context.getString(title))), 10_000)) {
            "the ${context.getString(title)} row isn't on screen"
        }.click()
    }

    /** The bar's view: the one titled as the Hide element pane. */
    private fun bar(root: View): View? {
        if (root.accessibilityPaneTitle == context.getString(R.string.menu_hide_element)) return root
        return (root as? ViewGroup)?.children?.firstNotNullOfOrNull(::bar)
    }

    @Test
    fun theBarIsAtMost600DpWideAndCentred() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                startFromMenu(driver, "#report")
                scenario.onActivity { activity ->
                    val view = requireNotNull(bar(activity.window.decorView)) { "no bar" }
                    val parent = view.parent as View
                    val density = activity.resources.displayMetrics.density
                    assertTrue("the bar is ${view.width} px wide", view.width <= (600 * density).toInt())
                    val centre = (view.left + view.right) / 2
                    assertTrue("the bar isn't centred", kotlin.math.abs(centre - parent.width / 2) <= 1)
                }
            }
        }
    }

    @Test
    fun smallerComesBeforeLargerAndBothHaveIcons() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                startFromMenu(driver, "#report")
                scenario.onActivity { activity ->
                    val buttons = generateSequence(listOf(requireNotNull(bar(activity.window.decorView)) { "no bar" })) { level ->
                        level.flatMap { (it as? ViewGroup)?.children?.toList().orEmpty() }.ifEmpty { null }
                    }.flatten().filterIsInstance<com.google.android.material.button.MaterialButton>().toList()
                    val smaller = buttons.single { it.text == context.getString(R.string.hide_smaller) }
                    val larger = buttons.single { it.text == context.getString(R.string.hide_larger) }
                    assertTrue("Smaller isn't before Larger", smaller.left < larger.left)
                    assertTrue("Smaller or Larger has no icon", smaller.icon != null && larger.icon != null)
                }
            }
        }
    }

    @Test
    fun hideElementHidesThePressedElementAndUndoShowsItAgain() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                startFromMenu(driver, "#report")
                tapText(context.getString(R.string.hide_action))
                awaitHidden(driver, "report")
                assertEquals(listOf("#report"), SessionPrefs(context).hiddenElementsChoice?.map { it.selector })
                assertEquals(listOf("The report"), SessionPrefs(context).hiddenElementsChoice?.map { it.label })

                tapText(context.getString(R.string.action_undo))
                awaitHidden(driver, "report", hidden = false)
                assertEquals(emptyList<HiddenElement>(), SessionPrefs(context).hiddenElementsChoice)
            }
        }
    }

    @Test
    fun largerHidesTheParentWhichStaysHiddenOnTheNextLoadWithAdBlockingOff() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                startFromMenu(driver, "#offer")
                tapText(context.getString(R.string.hide_larger))
                // Larger reached the top: only Smaller goes on from the banner, whose parent is the page's body.
                awaitUntil("Larger to reach the banner", 10_000) {
                    device.findObject(By.text(context.getString(R.string.hide_larger)))?.isEnabled == false
                }
                tapText(context.getString(R.string.hide_action))
                awaitHidden(driver, "banner")
                assertEquals(listOf("#banner"), SessionPrefs(context).hiddenElementsChoice?.map { it.selector })

                driver.loadTestPage(page, atOrigin = true)
                assertTrue("the banner showed on the next load", hidden(driver, "banner"))
                assertTrue("something else was hidden", !hidden(driver, "report"))
            }
        }
    }

    /** An ad alone in a padded slot that keeps its height: picking the ad picks the slot, so no gap stays. */
    @Test
    fun anElementAloneInASlotHidesTheSlotAndLeavesNoGap() {
        val slotted = "<div id=\"column\"><div id=\"slot\" style=\"min-height:250px;padding:16px\">" +
            "<div id=\"ad\" style=\"height:90px;font-size:24px\">Sponsored</div></div>" +
            "<p id=\"story\" style=\"font-size:24px\">The story goes on</p></div>"
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(slotted, atOrigin = true) }
                startFromMenu(driver, "#ad")
                assertTrue("Smaller can't step back in to the ad", device.findObject(By.text(context.getString(R.string.hide_smaller)))?.isEnabled == true)
                tapText(context.getString(R.string.hide_action))
                awaitHidden(driver, "slot")
                assertEquals(listOf("#slot"), SessionPrefs(context).hiddenElementsChoice?.map { it.selector })
                assertTrue("the story was hidden too", !hidden(driver, "story"))
                assertEquals("a gap stayed above the story", "true", driver.js("document.getElementById('story').getBoundingClientRect().top < 120"))
            }
        }
    }

    @Test
    fun escLeavesTheBarAndItsOutline() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                startFromMenu(driver, "#report")
                assertEquals("the outline isn't on the page", "true", driver.js("document.documentElement.lastElementChild !== document.body"))
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE)
                assertTrue("the bar stayed", device.wait(Until.gone(By.text(context.getString(R.string.hide_bar_title))), 10_000))
                driver.awaitJs("document.documentElement.lastElementChild === document.body", "the outline to go")
                assertTrue("Esc hid the element", !hidden(driver, "report"))
                assertEquals(null, SessionPrefs(context).hiddenElementsChoice)
            }
        }
    }

    @Test
    fun aTapWhileTheBarShowsOutlinesAnotherElementAndThePageNeverSeesIt() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                driver.js("window.__clicked = false; document.getElementById('words').addEventListener('click', () => { window.__clicked = true; }); 0")
                startFromMenu(driver, "#report")
                driver.touch("#words")
                assertTrue("the tap didn't outline the text", awaitText("Plain words to hide"))
                tapText(context.getString(R.string.hide_action))
                awaitHidden(driver, "words")
                assertTrue("the first element was hidden too", !hidden(driver, "report"))
                assertEquals(listOf("#words"), SessionPrefs(context).hiddenElementsChoice?.map { it.selector })
                assertEquals("the page saw the tap", "false", driver.js("window.__clicked"))
            }
        }
    }

    @Test
    fun aPressOnNothingOpensTheBarToSelectAndATapThenOutlines() {
        withProfile(profile()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                driver.longPress("#empty")
                tapText(context.getString(R.string.menu_hide_element))
                assertTrue("the bar didn't ask for a selection", awaitText(context.getString(R.string.hide_select)))
                assertTrue("a message said nothing can be hidden", !device.hasObject(By.text(context.getString(R.string.hide_nothing))))
                driver.touch("#words")
                assertTrue("the tap didn't outline the text", awaitText("Plain words to hide"))
                tapText(context.getString(R.string.hide_action))
                awaitHidden(driver, "words")
            }
        }
    }

    @Test
    fun theHiddenElementsPageListsWhatIsHiddenAndShowsAnElementAgain() {
        val hidden = listOf(HiddenElement("#banner", "Banner"), HiddenElement("#gone", "Gone"))
        withProfile(profile(hidden)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario).also { it.loadTestPage(page, atOrigin = true) }
                assertTrue("the banner shows", hidden(driver, "banner"))
                openPanel(scenario)
                assertTrue(device.hasObject(By.descStartsWith(context.getString(R.string.hidden_elements))))
                tapPanelRow(R.string.hidden_elements)
                assertTrue("the page didn't open", awaitText("Banner"))
                assertTrue(awaitText("Gone"))

                device.findObject(By.desc(context.getString(R.string.hidden_show_again_named, "Banner"))).click()
                awaitHidden(driver, "banner", hidden = false)
                assertEquals(listOf("#gone"), SessionPrefs(context).hiddenElementsChoice?.map { it.selector })
                tapText(context.getString(R.string.action_done))
            }
        }
    }
}
