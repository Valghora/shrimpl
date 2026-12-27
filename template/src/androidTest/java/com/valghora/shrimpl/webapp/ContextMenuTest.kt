package com.valghora.shrimpl.webapp

import android.view.WindowInsets
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The context menu (docs/TEMPLATE_SPEC.md T5.5): a long press on a link opens the app's own menu with
 * the link's actions first, Hide element (T5.10) after them and App options last, App options opens the
 * panel (T5.8), and a press on anything else opens it with Hide element and App options, unless Android's text menu, which
 * has App options too, or a menu of the site's own opens.
 */
@RunWith(AndroidJUnit4::class)
class ContextMenuTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private val page = "<a id=\"link\" href=\"https://example.com/report\" style=\"display:block;padding:24px;font-size:24px\">The report</a>" +
        "<p id=\"text\" style=\"font-size:24px;padding:24px\">Plain words to select</p>" +
        "<div id=\"blank\" style=\"height:240px\"></div>"

    @Test
    fun aLongPressOnALinkOpensTheMenuWithAppOptionsLast() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).also { it.loadTestPage(page) }.longPress("#link")
            assertTrue("the menu didn't open", awaitText(context.getString(R.string.menu_copy_link)))
            assertTrue(device.hasObject(By.text(context.getString(R.string.menu_open_link))))
            val options = device.findObject(By.text(context.getString(R.string.app_options)))
            val copy = device.findObject(By.text(context.getString(R.string.menu_copy_link)))
            val hide = device.findObject(By.text(context.getString(R.string.menu_hide_element)))
            assertTrue("Hide element isn't below the link's actions", hide.visibleBounds.top > copy.visibleBounds.top)
            assertTrue("App options isn't last", options.visibleBounds.top > hide.visibleBounds.top)
            val row = (48 * context.resources.displayMetrics.density).toInt()
            assertTrue("no room for a divider above App options", options.visibleBounds.centerY() - hide.visibleBounds.centerY() > row)
            // As wide as its longest item, within Material's 280 dp: not stretched to the screen's edge.
            val maxWidth = (280 * context.resources.displayMetrics.density).toInt()
            assertTrue("the menu is ${options.visibleBounds.width()} px wide", options.visibleBounds.width() <= maxWidth)
            options.click()
            val darkMode = optionRow(context.getString(R.string.option_dark_mode))
            assertTrue("App options didn't open", device.wait(Until.hasObject(darkMode), 10_000))
            closeAppOptions(scenario)
        }
    }

    @Test
    fun aLongPressOnPlainTextOpensAndroidsMenuWithAppOptions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).also { it.loadTestPage(page) }.longPress("#text")
            assertTrue("Android's text menu didn't open", awaitText(context.getString(android.R.string.copy)))
            assertFalse("the app's menu opened over it", awaitText(context.getString(R.string.menu_hide_element), timeoutMs = 2_000))
            // The last item, behind the arrow when the others fill the bar.
            val settings = By.text(context.getString(R.string.app_options))
            if (!device.hasObject(settings)) {
                requireNotNull(device.findObject(By.desc("More options"))) { "no App options and no more items" }.click()
            }
            requireNotNull(device.wait(Until.findObject(settings), 5_000)) { "no App options in the text menu" }.click()
            assertTrue("App options didn't open", device.wait(Until.hasObject(optionRow(context.getString(R.string.option_dark_mode))), 10_000))
            closeAppOptions(scenario)
        }
    }

    /**
     * The app leaves text a finger selected to Android, whose menu can take a slow device longer than the app's own waits.
     * Every answer counts: Android asks for the menu again as it widens a word to the whole address.
     */
    @Test
    fun thePageSaysThatAFingerSelectedText() {
        // Narrow, so that a press on the middle is one on the text.
        val narrow = "style=\"display:block;width:90px;font-size:24px\""
        fun field(id: String, type: String, value: String) = "<input id=\"$id\" type=\"$type\" value=\"$value\" $narrow>"
        // Two are in web components, which stand for them in the page's events. The second is closed: nothing can look into it.
        val body = field("field", "text", "Onelongwordinafield") + field("email", "email", "onelongname@example.com") +
            field("number", "number", "1234567") + "<div id=\"component\" $narrow></div><closed-component id=\"closed\" $narrow></closed-component><p><span id=\"address\">onelongname@example.com</span></p>" + page
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            val driver = PageDriver(scenario).also { it.loadTestPage(body) }
            driver.js("document.getElementById('component').attachShadow({ mode: 'open' }).innerHTML = '${field("inner", "text", "Anotherlongword")}'; 0")
            driver.js("document.getElementById('closed').attachShadow({ mode: 'closed' }).innerHTML = '${field("inside", "text", "Hiddenlongword")}'; 0")
            driver.js("window.AndroidPressMenu = { postMessage: said => { window.__press.push(JSON.parse(said).press); } }; 0")
            val selected = listOf("#text", "#field", "#email", "#number", "#component", "#address")
            val answers = (selected + "#closed" + "#blank").associateWith { selector ->
                // Android's menu for the one before goes with its selection.
                driver.js("window.__press = []; getSelection().removeAllRanges(); (document.activeElement.shadowRoot?.activeElement ?? document.activeElement).blur(); 0")
                driver.longPress(selector)
                driver.awaitJs("window.__press.length > 0", "an answer for $selector", 5_000)
                // Time for Android to widen the selection.
                Thread.sleep(1_000)
                driver.js("[...new Set(window.__press)].join()")
            }
            assertEquals(selected.associateWith { "SELECTION" } + ("#closed" to "TEXT") + ("#blank" to "APP"), answers)
        }
    }

    /**
     * With the focus in a field of a closed web component, the app's menu waits for Android's, also inside another
     * component, where the document says that the outer one has the focus. Empty fields, as their text would answer it.
     */
    @Test
    fun aFieldInAClosedComponentHasAndroidsMenu() {
        val box = "style=\"display:block;width:90%;height:90px;margin:8px\""
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            val driver = PageDriver(scenario).also { it.loadTestPage("<closed-component id=\"direct\" $box></closed-component><open-component id=\"nested\" $box></open-component>") }
            driver.js(
                "{ const close = element => { const root = element.attachShadow({ mode: 'closed' }); root.innerHTML = '<input $box>'; return root.firstChild; };" +
                    "const outer = document.getElementById('nested').attachShadow({ mode: 'open' }); outer.innerHTML = '<closed-component></closed-component>';" +
                    "window.__fields = { direct: close(document.getElementById('direct')), nested: close(outer.firstChild) };" +
                    "window.AndroidPressMenu = { postMessage: said => { window.__press.push(JSON.parse(said).press); } }; } 0",
            )
            for (id in listOf("direct", "nested")) {
                driver.js("window.__press = []; window.__fields.$id.focus(); 0")
                if (id == "nested") {
                    // After a press on the page, a script's focus opens the keyboard, and WebView drops a press during which
                    // that makes the page shorter.
                    awaitUntil("the keyboard", 10_000) {
                        var shown = false
                        scenario.onActivity { shown = it.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
                        shown
                    }
                    Thread.sleep(1_000)
                }
                driver.longPress("#$id")
                driver.awaitJs("window.__press.length > 0", "an answer for $id", 5_000)
                assertEquals(id, "TEXT", driver.js("[...new Set(window.__press)].join()"))
            }
        }
    }

    /**
     * A button, a page that blocks the browser's menu and shows none, a frame and an email link. Their text can't be
     * selected here: a long press on a label that can be opens Android's text menu.
     */
    @Test
    fun aLongPressOnAnythingElseOpensTheMenu() {
        val box = "style=\"display:block;width:90%;height:90px;margin:8px;border:0;user-select:none\""
        val body = "<button id=\"button\" $box>Press</button><div id=\"blocked\" oncontextmenu=\"event.preventDefault()\" $box></div>" +
            "<iframe id=\"frame\" srcdoc=\"<body></body>\" $box></iframe><a id=\"mail\" href=\"mailto:a@example.com\" $box>Mail</a>"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            val driver = PageDriver(scenario).also { it.loadTestPage(body) }
            val settings = By.text(context.getString(R.string.app_options))
            listOf("#button", "#blocked", "#frame", "#mail").forEach { selector ->
                driver.longPress(selector)
                assertTrue("no menu on $selector", device.wait(Until.hasObject(settings), 5_000))
                device.pressBack()
                assertTrue("the menu on $selector stayed", device.wait(Until.gone(settings), 5_000))
                assertFalse("a second menu opened on $selector", device.wait(Until.hasObject(settings), 1_500))
            }
        }
    }

    @Test
    fun aSitesOwnMenuKeepsThePress() {
        val body = "<div id=\"own\" style=\"height:200px\" oncontextmenu=\"event.preventDefault();document.getElementById('menu').style.display='block'\"></div>" +
            "<div id=\"menu\" style=\"display:none;position:fixed;inset:20%;background:gray\">Site menu</div>"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            val driver = PageDriver(scenario).also { it.loadTestPage(body) }
            driver.longPress("#own")
            driver.awaitJs("document.getElementById('menu').style.display === 'block'", "the site's menu", 5_000)
            assertFalse("the app's menu opened over the site's", awaitText(context.getString(R.string.app_options), timeoutMs = 3_000))
        }
    }

    @Test
    fun aLongPressOnEmptySpaceOpensTheMenuWithHideElementAndAppOptions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            PageDriver(scenario).also { it.loadTestPage(page) }.longPress("#blank")
            assertTrue("no menu on empty space", awaitText(context.getString(R.string.app_options)))
            assertTrue("no Hide element on empty space", device.hasObject(By.text(context.getString(R.string.menu_hide_element))))
            assertFalse("link actions on empty space", device.hasObject(By.text(context.getString(R.string.menu_copy_link))))
            val hide = device.findObject(By.text(context.getString(R.string.menu_hide_element))).visibleBounds.centerY()
            val options = device.findObject(By.text(context.getString(R.string.app_options))).visibleBounds.centerY()
            val row = 48 * context.resources.displayMetrics.density
            assertTrue("a divider between the only two items", options - hide <= row + 2)
            device.pressBack()
        }
    }
}
