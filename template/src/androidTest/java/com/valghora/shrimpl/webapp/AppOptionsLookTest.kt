package com.valghora.shrimpl.webapp

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.MaterialShapeDrawable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How App options (docs/TEMPLATE_SPEC.md T5.8) shows in windows of several sizes: what fills the window or
 * how large the popup is (docs/WINDOW_SIZES.md), its colors, and that a resize changes the layout and keeps
 * the category on screen. The display takes each size at 160 dpi, so its pixels are dp.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsLookTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    private val categories = listOf(
        OptionCategory("First", R.drawable.ic_section_page, "One", listOf(OptionSwitch(OptionLabel("Switch", "Says what it does"), true) {})),
        OptionCategory("Second", R.drawable.ic_section_blocking, "Two", listOf(OptionSwitch(OptionLabel("Other", "Says something else"), false) {})),
    )

    private val source = object : OptionsSource {
        override fun categories() = categories
        override val waiting = 0
        override fun discard() = Unit
        override fun rebuild() = Unit
    }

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

    /** Shows App options with [categories] over the app and runs [block] with it, then closes it. */
    private fun withOptions(width: Int, height: Int, block: (ActivityScenario<MainActivity>, AppOptionsPanel) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            resize(scenario, width, height)
            lateinit var panel: AppOptionsPanel
            scenario.onActivity { panel = AppOptionsPanel(it, source) {}.also { options -> options.show() } }
            try {
                awaitRow("First, One")
                block(scenario, panel)
            } finally {
                scenario.onActivity { panel.dismiss() }
            }
        }
    }

    /** The views of App options' window, the last one opened, found by what [matches] on the main thread. */
    private fun find(matches: (View) -> Boolean): View? {
        var found: View? = null
        instrumentation.runOnMainSync {
            val windows = android.view.inspector.WindowInspector.getGlobalWindowViews()
            found = windows.last().firstMatch(matches)
        }
        return found
    }

    private fun View.firstMatch(matches: (View) -> Boolean): View? =
        if (matches(this)) this else (this as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).firstMatch(matches) } }

    private fun row(description: String) = find { it.contentDescription?.toString() == description && it.isShown && it.width > 0 }

    private fun awaitRow(description: String): View {
        awaitUntil("\"$description\"", 10_000) { row(description) != null }
        return requireNotNull(row(description))
    }

    private fun click(view: View) = instrumentation.runOnMainSync { view.performClick() }

    /** The popup: the outermost view with a rounded card of its own. */
    private fun card(): View? = find { it.background is MaterialShapeDrawable }

    private fun assertPopup(width: Int, height: Int) {
        val card = requireNotNull(card()) { "no popup" }
        assertEquals("the popup's size", width to height, card.width to card.height)
        assertEquals("the popup's color", color(card, com.google.android.material.R.attr.colorSurfaceContainer), fill(card))
    }

    private fun fill(view: View) = (view.background as MaterialShapeDrawable).fillColor?.defaultColor?.let { "#%08X".format(it) }

    private fun color(view: View, attribute: Int) = "#%08X".format(MaterialColors.getColor(view.context, attribute, 0))

    @Test
    fun aPhonesWindowIsFilledOneLevelAtATime() = withOptions(411, 891) { _, _ ->
        val first = awaitRow("First, One")
        assertEquals("the first card isn't a row", first, card())
        assertEquals("16 dp each side", 411 - 32, first.width)
        val title = requireNotNull(find { it is TextView && it.text.toString() == it.context.getString(R.string.app_options) } as TextView?) { "no title" }
        assertEquals("the title's color", color(title, com.google.android.material.R.attr.colorOnSurface), "#%08X".format(title.currentTextColor))
        assertEquals(color(first, com.google.android.material.R.attr.colorSurfaceContainer), fill(first))
        click(first)
        awaitRow("Switch, Says what it does")
        assertNull("the categories still show", row("First, One"))
        assertNotNull("the switch shows no icon", (find { it is MaterialSwitch } as MaterialSwitch).thumbIconDrawable)
    }

    @Test
    fun aPhoneOnItsSideIsFilledToo() = withOptions(915, 412) { _, _ -> assertEquals("a popup in a short window", row("First, One"), card()) }

    @Test
    fun aSnappedWindowHasAPopupOfOneSizeOnEveryPage() = withOptions(881, 1015) { _, _ ->
        assertPopup(720, 480)
        click(awaitRow("First, One"))
        val switch = awaitRow("Switch, Says what it does")
        assertPopup(720, 480)
        assertEquals("the rows' color", color(switch, com.google.android.material.R.attr.colorSurfaceContainerHigh), fill(switch))
    }

    @Test
    fun aLargeWindowHasTwoPanesWithTheFirstCategorySelected() = withOptions(1280, 1000) { _, _ ->
        assertPopup(1040, 720)
        val first = awaitRow("First, One")
        assertTrue("the first category isn't selected", first.isSelected)
        assertEquals("the selection's color", color(first, com.google.android.material.R.attr.colorPrimaryContainer), fill(first))
        awaitRow("Switch, Says what it does")
        click(awaitRow("Second, Two"))
        awaitRow("Other, Says something else")
        assertTrue("the second category isn't selected", awaitRow("Second, Two").isSelected)
    }

    @Test
    fun resizingKeepsTheCategoryOnScreen() = withOptions(1280, 1000) { scenario, panel ->
        click(awaitRow("Second, Two"))
        awaitRow("Other, Says something else")
        resize(scenario, 881, 1000)
        // The app tells its own App options of a new size; this one is the test's.
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("the categories to make way", 10_000) { row("Second, Two") == null }
        awaitRow("Other, Says something else")
        assertPopup(720, 480)
        resize(scenario, 1280, 1000)
        scenario.onActivity { panel.onConfigurationChanged() }
        assertTrue("the category wasn't kept", awaitRow("Second, Two").isSelected)
        assertPopup(1040, 720)
    }
}
