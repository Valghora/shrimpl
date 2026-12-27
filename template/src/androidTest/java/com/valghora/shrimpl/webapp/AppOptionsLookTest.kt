package com.valghora.shrimpl.webapp

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.records.LiveChanges
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How App options (docs/TEMPLATE_SPEC.md T5.8) show in windows of several sizes: as a sheet or a dialog, how tall
 * (docs/WINDOW_SIZES.md), what stays while the rest scrolls, their colors, and where All settings and Hidden elements
 * lead. The display takes each size at 160 dpi, so its pixels are dp. The test stands in for the app around them, as no
 * Shrimpl built this one.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsLookTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private val app = object : AppOptions.App {
        var opened = 0
        override val offersSiteLayout = true
        override val siteLayout = UaMode.MOBILE
        override val zoom = 100
        override val pullsToRefresh = true
        override var shrimplInstalled = true
        override fun zoomBy(direction: Int) = Unit
        override fun change(changes: LiveChanges) = Unit
        override fun openShrimpl() {
            opened++
        }
    }

    /** How often the options said that they closed. */
    private var closed = 0

    @After
    fun restoreTheDisplay() {
        device.executeShellCommand("wm size reset")
        device.executeShellCommand("wm density reset")
    }

    /** Resizes the display, and with it the app's window, to [width] by [height] dp. */
    private fun resize(scenario: ActivityScenario<MainActivity>, width: Int, height: Int) {
        device.executeShellCommand("wm density 160")
        device.executeShellCommand("wm size ${width}x$height")
        awaitUntil("the window to be $width by $height dp") {
            var size = 0 to 0
            scenario.onActivity { size = it.window.decorView.width to it.window.decorView.height }
            size == width to height
        }
        instrumentation.waitForIdleSync()
    }

    /** Shows App options over the app and runs [block] with them, then closes them. */
    private fun withOptions(width: Int, height: Int, block: (ActivityScenario<MainActivity>, AppOptionsPanel) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            resize(scenario, width, height)
            lateinit var panel: AppOptionsPanel
            scenario.onActivity { panel = AppOptionsPanel(it, AppOptions(it, app)) { closed++ }.also { options -> options.show() } }
            try {
                awaitText(R.string.app_options)
                block(scenario, panel)
            } finally {
                scenario.onActivity { panel.dismiss() }
            }
        }
    }

    /** The first view that [matches] in the window opened last, which isn't the app's own. */
    private fun find(matches: (View) -> Boolean): View? {
        var found: View? = null
        instrumentation.runOnMainSync {
            val top = android.view.inspector.WindowInspector.getGlobalWindowViews().last() as ViewGroup
            found = top.descendants.firstOrNull { it.isShown && it.width > 0 && matches(it) }
        }
        return found
    }

    private fun string(id: Int) = context.getString(id)

    private fun textView(text: Int) = find { it is TextView && it.text.toString() == string(text) }

    private fun awaitText(text: Int): View {
        awaitUntil("\"${string(text)}\"", 10_000) { textView(text) != null }
        return requireNotNull(textView(text))
    }

    private fun row(title: Int, says: String = "") = requireNotNull(find { it.contentDescription?.toString() == string(title) + says }) { "no \"${string(title)}$says\"" }

    private fun scroll() = requireNotNull(find { it is FadingScroll }) { "nothing scrolls" } as FadingScroll

    /** The title, what scrolls and Done: all of the sheet or the dialog. */
    private fun content() = scroll().parent as View

    private fun top(view: View) = IntArray(2).also(view::getLocationOnScreen)[1]

    private fun start(view: View) = IntArray(2).also(view::getLocationOnScreen)[0]

    private fun bottom(view: View) = top(view) + view.height

    private fun scrollToEnd() {
        instrumentation.runOnMainSync { scroll().run { scrollTo(0, getChildAt(0).height) } }
        instrumentation.waitForIdleSync()
    }

    private fun click(view: View) = instrumentation.runOnMainSync { view.performClick() }

    private fun fill(view: View) = requireNotNull((view.background as MaterialShapeDrawable).fillColor).defaultColor

    private fun color(view: View, attribute: Int) = MaterialColors.getColor(view.context, attribute, 0)

    /** The sheet's or the dialog's own background, behind its contents. */
    private fun container(): View = generateSequence(content()) { it.parent as? View }.first { it.background is MaterialShapeDrawable }

    /** Waits until the sheet has come up. */
    private fun awaitAtBottom(height: Int) = awaitUntil("the sheet at the bottom", 10_000) { bottom(container()) == height }

    @Test
    fun aPhoneHasASheetOfTwoThirdsOfItsHeightWhoseTitleAndDoneStay() = withOptions(411, 891) { _, _ ->
        awaitAtBottom(891)
        assertEquals("the sheet's width", 411, content().width)
        assertEquals("two thirds of 891", 594, content().height)
        val site = row(R.string.option_site_layout, ", ${string(R.string.option_site_layout_mobile)}")
        assertEquals("16 dp each side", 411 - 32, site.width)
        val title = awaitText(R.string.app_options)
        val done = awaitText(R.string.action_done) as MaterialButton
        val places = top(title) to top(done)
        scrollToEnd()
        assertEquals("the title and Done moved", places, top(title) to top(done))
        val all = row(R.string.option_all_settings)
        assertTrue("All settings ends at ${bottom(all)}, over Done at ${top(done)}", bottom(all) <= top(done))
        assertTrue("All settings isn't the last", bottom(all) > bottom(row(R.string.hidden_elements)))
    }

    @Test
    fun aWideWindowHasADialogInItsMiddle() = withOptions(1280, 1000) { _, _ ->
        assertEquals("the dialog's size", 560 to 666, content().width to content().height)
        assertEquals("not in the middle", 640f, start(content()) + content().width / 2f, 1f)
        val item = row(R.string.option_dark_mode)
        assertEquals("the rows' color", color(item, com.google.android.material.R.attr.colorSurfaceContainerHigh), fill(item))
        assertEquals("the dialog's color", color(item, com.google.android.material.R.attr.colorSurfaceContainer), fill(container()))
    }

    /** There, two thirds would leave less than two rows. */
    @Test
    fun aPhoneOnItsSideHasASheetThatMayFillIt() = withOptions(915, 412) { _, _ ->
        awaitAtBottom(412)
        assertTrue("the sheet is only ${content().height} dp tall", content().height > 412 * 2 / 3)
        assertNotNull("Done is gone", textView(R.string.action_done))
    }

    @Test
    fun aResizeTakesTheOtherFormAndKeepsThePlace() = withOptions(411, 891) { scenario, panel ->
        scrollToEnd()
        val scrolled = scroll().scrollY
        assertTrue("nothing to scroll", scrolled > 0)
        resize(scenario, 881, 700)
        // The app tells its own App options of a new size; these are the test's.
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("a dialog", 10_000) { content().width == 560 }
        awaitUntil("the place it was scrolled to", 5_000) { scroll().scrollY > 0 }
        resize(scenario, 881, 1000)
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("the dialog to grow with the window", 5_000) { content().height == 666 }
        resize(scenario, 411, 891)
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("the sheet again", 10_000) { content().width == 411 }
        assertEquals("a new size closed it", 0, closed)
    }

    /** T3.1: App options opened before the device turns dark are dark then. */
    @Test
    fun theDevicesThemeAppliesWhileTheyAreOpen() = withDeviceTheme(dark = false) {
        withOptions(881, 1015) { scenario, panel ->
            fun isDark() = ColorUtils.calculateLuminance(fill(container())) < 0.5
            awaitDeviceTheme(scenario, dark = false)
            assertFalse("dark in a light theme", isDark())
            setDeviceTheme(dark = true)
            awaitDeviceTheme(scenario, dark = true)
            scenario.onActivity { panel.onConfigurationChanged() }
            awaitUntil("App options to turn dark", 10_000) { isDark() }
        }
    }

    @Test
    fun hiddenElementsOpenInTheirPlaceAndDoneCloses() = withProfile(WebApp.profile.copy(hiddenElements = listOf(HiddenElement("#banner", "Banner")))) {
        withOptions(411, 891) { _, _ ->
            click(row(R.string.hidden_elements))
            awaitUntil("the hidden element", 10_000) { find { it is TextView && it.text.toString() == "Banner" } != null }
            assertNull("App options still show", textView(R.string.app_options))
            awaitText(R.string.hidden_elements)
            assertEquals("App options say they closed", 0, closed)
            click(awaitText(R.string.action_done))
            awaitUntil("Done to close them", 10_000) { closed == 1 }
        }
    }

    @Test
    fun allSettingsClosesThemAndOpensShrimpl() = withOptions(411, 891) { _, _ ->
        click(row(R.string.option_all_settings))
        awaitUntil("them to close", 10_000) { closed == 1 }
        assertEquals("how often Shrimpl opened", 1, app.opened)
    }

    @Test
    fun withoutShrimplAllSettingsIsOffAndSaysWhy() {
        app.shrimplInstalled = false
        withOptions(411, 891) { scenario, panel ->
            assertFalse("it can be selected", row(R.string.option_all_settings, ", ${string(R.string.option_all_settings_needs)}").isEnabled)
            app.shrimplInstalled = true
            scenario.onActivity { panel.refresh() }
            assertTrue("it is still off with Shrimpl back", row(R.string.option_all_settings).isEnabled)
        }
    }
}
