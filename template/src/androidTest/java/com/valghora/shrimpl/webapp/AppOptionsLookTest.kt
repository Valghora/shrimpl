package com.valghora.shrimpl.webapp

import android.graphics.Insets
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.records.AppBackup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How App options (docs/TEMPLATE_SPEC.md T5.8) shows in windows of several sizes: what fills the window or how large
 * the popup is (docs/WINDOW_SIZES.md), its colors, where a search shows what it finds, and that a resize changes the
 * layout and keeps the category or the search on screen. The display takes each size at 160 dpi, so its pixels are
 * dp.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsLookTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private val categories = listOf(
        OptionCategory("First", R.drawable.ic_section_page, listOf(OptionSwitch(OptionLabel("Switch", "Says what it does"), true) {})),
        OptionCategory("Second", R.drawable.ic_section_blocking, listOf(OptionSwitch(OptionLabel("Other", "Says something else"), false) {})),
    )

    /** How many changes wait for a rebuild. */
    private var changes = 0

    private val source = object : OptionsSource {
        override val appName = "Name of the app"
        override fun categories() = categories
        override val waiting get() = changes
        override fun discard(): () -> Unit = {}
        override fun rebuild() = Unit
        override val backups = object : BackupActions {
            override val appName = "Name of the app"
            override val shrimplInstalled = true
            override fun saveThisApp() = Unit
            override fun openForThisApp() = Unit
            override fun openInShrimpl(restore: Boolean, itsOwn: Boolean) = Unit
            override fun restore(backup: AppBackup, rebuild: Boolean) = Unit
        }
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
                awaitRow("First")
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

    /** The popup's rounded card, which takes the clicks its contents don't; null when App options fills the window. */
    private fun card(): View? = find { it.background is MaterialShapeDrawable && it.isClickable && !it.isFocusable }

    private fun type(text: String) {
        val field = requireNotNull(find { it is EditText && it.isShown } as EditText?) { "no search field" }
        instrumentation.runOnMainSync { field.setText(text) }
    }

    private fun shows(text: String) = find { it is TextView && it.isShown && it.text.toString() == text } != null

    private fun string(id: Int) = context.getString(id)

    private fun assertPopup(width: Int, height: Int) {
        val card = requireNotNull(card()) { "no popup" }
        assertEquals("the popup's size", width to height, card.width to card.height)
        assertEquals("the popup's color", color(card, com.google.android.material.R.attr.colorSurfaceContainer), fill(card))
    }

    private fun fill(view: View) = (view.background as MaterialShapeDrawable).fillColor?.defaultColor?.let { "#%08X".format(it) }

    /** The space between the first two categories, and the first one's corners at its top and bottom, in dp. */
    private fun gapAndCorners(): Triple<Int, Float, Float> {
        val (first, second) = awaitRow("First") to awaitRow("Second")
        lateinit var found: Triple<Int, Float, Float>
        instrumentation.runOnMainSync {
            val shape = first.background as MaterialShapeDrawable
            found = Triple(second.top - first.bottom, shape.topLeftCornerResolvedSize, shape.bottomLeftCornerResolvedSize)
        }
        return found
    }

    /** T5.8: beside their settings the categories are cards of their own; those that open a page are one group. */
    @Test
    fun categoriesBesideTheirSettingsStandApart() = withOptions(1280, 1000) { _, _ -> assertEquals(Triple(8, 20f, 20f), gapAndCorners()) }

    @Test
    fun categoriesThatOpenAPageAreOneGroup() = withOptions(411, 891) { _, _ -> assertEquals(Triple(3, 20f, 4f), gapAndCorners()) }

    private fun color(view: View, attribute: Int) = "#%08X".format(MaterialColors.getColor(view.context, attribute, 0))

    @Test
    fun aPhonesWindowIsFilledOneLevelAtATime() = withOptions(411, 891) { _, _ ->
        val first = awaitRow("First")
        assertNull("a popup on a phone", card())
        assertEquals("16 dp each side", 411 - 32, first.width)
        val title = requireNotNull(find { it is TextView && it.text.toString() == source.appName } as TextView?) { "the title isn't the app's name" }
        assertEquals("the title's color", color(title, com.google.android.material.R.attr.colorOnSurface), "#%08X".format(title.currentTextColor))
        val back = awaitRow(string(R.string.action_back)) as MaterialButton
        assertEquals("the back arrow's icon isn't Shrimpl's 24 dp", 24, back.iconSize)
        assertEquals("the back arrow isn't in the title's color", title.currentTextColor, back.iconTint?.defaultColor)
        assertEquals(color(first, com.google.android.material.R.attr.colorSurfaceContainer), fill(first))
        click(first)
        awaitRow("Switch, Says what it does")
        awaitUntil("the categories to go", 10_000) { row("First") == null }
        assertNotNull("the switch shows no icon", (find { it is MaterialSwitch } as MaterialSwitch).thumbIconDrawable)
    }

    @Test
    fun aPhoneOnItsSideIsFilledToo() = withOptions(915, 412) { _, _ -> assertNull("a popup in a short window", card()) }

    /** The keyboard leaves such a window less than the bar, the buttons and their fade take. */
    @Test
    fun onAPhoneOnItsSideNothingCoversTheSearchWhileItIsTypedIn() {
        changes = 2
        withOptions(915, 412) { _, _ ->
            val field = requireNotNull(find { it is EditText && it.isShown }) { "no search field" }
            fun rebuild() = find { it is MaterialButton && it.isShown && it.text.toString() == context.getString(R.string.action_rebuild_count, 2) }
            fun keyboard(height: Int) = instrumentation.runOnMainSync {
                val shown = WindowInsets.Builder().setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height)).setVisible(WindowInsets.Type.ime(), height > 0).build()
                field.rootView.dispatchApplyWindowInsets(shown)
            }
            assertNotNull("no Rebuild without the keyboard", rebuild())
            keyboard(210)
            awaitUntil("Rebuild to go", 5_000) { rebuild() == null }
            val place = IntArray(2)
            instrumentation.runOnMainSync { field.getLocationInWindow(place) }
            assertTrue("the search ends at ${place[1] + field.height}, under the keyboard", place[1] + field.height <= 412 - 210)
            keyboard(0)
            awaitUntil("Rebuild to come back", 5_000) { rebuild() != null }
        }
    }

    @Test
    fun aSnappedWindowHasAPopupOfOneSizeOnEveryPage() = withOptions(881, 1015) { _, _ ->
        assertPopup(720, 480)
        click(awaitRow("First"))
        val switch = awaitRow("Switch, Says what it does")
        assertPopup(720, 480)
        assertEquals("the rows' color", color(switch, com.google.android.material.R.attr.colorSurfaceContainerHigh), fill(switch))
    }

    @Test
    fun aLargeWindowHasTwoPanesWithTheFirstCategorySelected() = withOptions(1280, 1000) { _, _ ->
        assertPopup(1040, 720)
        val first = awaitRow("First")
        assertTrue("the first category isn't selected", first.isSelected)
        assertEquals("the selection's color", color(first, com.google.android.material.R.attr.colorPrimaryContainer), fill(first))
        awaitRow("Switch, Says what it does")
        click(awaitRow("Second"))
        awaitRow("Other, Says something else")
        assertTrue("the second category isn't selected", awaitRow("Second").isSelected)
    }

    @Test
    fun aSearchShowsTheSettingsItFindsInPlaceOfTheCategories() = withOptions(411, 891) { _, _ ->
        type("something")
        awaitRow("Other, Says something else")
        assertNull("a setting without the word shows", row("Switch, Says what it does"))
        assertNull("the categories still show", row("First"))
        assertTrue("no category title over the setting", shows("Second"))
        type("first")
        awaitRow("Switch, Says what it does")
        type("nothing says this")
        awaitUntil("the line saying there are none") { shows(string(R.string.search_empty)) }
        click(awaitRow(string(R.string.action_clear)))
        awaitRow("First")
        type("something")
        awaitRow("Other, Says something else")
        // The first Back may only hide the keyboard.
        awaitUntil("Back to return to the categories", 10_000) {
            if (row("First") == null) device.pressBack()
            instrumentation.waitForIdleSync()
            row("First") != null
        }
    }

    /** T5.8: Esc clears a search, then closes App options. */
    @Test
    fun escClearsTheSearchFirst() = withOptions(411, 891) { _, _ ->
        type("something")
        awaitRow("Other, Says something else")
        device.pressKeyCode(KeyEvent.KEYCODE_ESCAPE)
        awaitRow("First")
        instrumentation.waitForIdleSync()
        assertNotNull("Esc closed App options too", row("First"))
        device.pressKeyCode(KeyEvent.KEYCODE_ESCAPE)
        awaitUntil("a second Esc to close App options", 10_000) { row("First") == null }
    }

    private fun assertCtrlFGoesToTheSearch(width: Int, height: Int, from: String) = withOptions(width, height) { _, _ ->
        click(awaitRow("First"))
        awaitRow(from)
        device.pressKeyCode(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON)
        awaitUntil("the search to have the focus", 10_000) { find { it is EditText && it.isFocused && it.isShown } != null }
        awaitRow("First")
    }

    /** T5.8: from a category's settings it goes back to the categories, which the search is over. */
    @Test
    fun ctrlFGoesToTheSearchOfAPhone() = assertCtrlFGoesToTheSearch(411, 891, "Switch, Says what it does")

    @Test
    fun ctrlFGoesToTheSearchWithTwoPanes() = assertCtrlFGoesToTheSearch(1280, 1000, "Switch, Says what it does")

    /**
     * T5.8: the search field takes the keyboard focus [from] the setting found, which goes away with the search, or
     * Clear, which is turned off.
     */
    private fun assertFocusStaysInTheSearch(width: Int, height: Int, key: Int, from: String = "Other, Says something else") = withOptions(width, height) { _, _ ->
        instrumentation.setInTouchMode(false)
        try {
            awaitUntil("the window to leave touch mode", 10_000) { find { it.isInTouchMode } == null }
            type("something")
            awaitRow("Other, Says something else")
            val focus = awaitRow(from)
            instrumentation.runOnMainSync { assertTrue("\"$from\" takes no focus", focus.requestFocus()) }
            device.pressKeyCode(key)
            awaitUntil("the search to end", 10_000) { row("Other, Says something else") == null }
            instrumentation.waitForIdleSync()
            val focused = find { it.isFocused }
            assertTrue("the focus went to $focused", focused is EditText)
        } finally {
            instrumentation.resetInTouchMode()
        }
    }

    @Test
    fun escKeepsFocusInTheSearchOfAPhone() = assertFocusStaysInTheSearch(411, 891, KeyEvent.KEYCODE_ESCAPE)

    @Test
    fun backKeepsFocusInTheSearchOfAPhone() = assertFocusStaysInTheSearch(411, 891, KeyEvent.KEYCODE_BACK)

    @Test
    fun escKeepsFocusInTheSearchWithTwoPanes() = assertFocusStaysInTheSearch(1280, 1000, KeyEvent.KEYCODE_ESCAPE)

    @Test
    fun escOnClearKeepsFocusInTheSearchOfAPhone() = assertFocusStaysInTheSearch(411, 891, KeyEvent.KEYCODE_ESCAPE, string(R.string.action_clear))

    @Test
    fun backOnClearKeepsFocusInTheSearchWithTwoPanes() = assertFocusStaysInTheSearch(1280, 1000, KeyEvent.KEYCODE_BACK, string(R.string.action_clear))

    @Test
    fun withTwoPanesASearchShowsBesideTheCategoriesAndStaysThroughAResize() = withOptions(1280, 1000) { scenario, panel ->
        type("something")
        awaitRow("Other, Says something else")
        assertTrue("the categories aren't under the app's name", shows(source.appName))
        assertTrue("the results have no title", shows(string(R.string.search_results)))
        assertTrue("a category is selected", !awaitRow("First").isSelected && !awaitRow("Second").isSelected)
        resize(scenario, 881, 1000)
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("the categories to make way", 10_000) { row("Second") == null }
        awaitRow("Other, Says something else")
        assertPopup(720, 480)
        resize(scenario, 1280, 1000)
        scenario.onActivity { panel.onConfigurationChanged() }
        click(awaitRow("First"))
        awaitRow("Switch, Says what it does")
        assertTrue("the category isn't selected", awaitRow("First").isSelected)
        assertNull("the search stayed", row("Other, Says something else"))
        assertEquals("the field kept its text", "", (find { it is EditText } as EditText).text.toString())
    }

    /** Shows App options as [withOptions] does and runs [block] with animations [scale] times as long as usual. */
    private fun withAnimations(scale: Int, width: Int, height: Int, block: () -> Unit) =
        withOptions(width, height) { _, _ -> withAnimatorScale(scale, block) }

    /** How many pixels the row [description] is from where it rests, to the right; null without such a row. */
    private fun away(description: String): Float? {
        val row = find { it.contentDescription?.toString() == description } ?: return null
        return generateSequence(row) { it.parent as? View }.map { it.translationX }.sum()
    }

    /** T5.8: pages slide as Shrimpl's do, the one opened from the end over the one it leaves, and Back takes it out again. */
    @Test
    fun aCategorySlidesInFromTheEndAndBackOut() = withAnimations(10, 411, 891) {
        val setting = "Switch, Says what it does"
        click(awaitRow("First"))
        awaitUntil("the settings on their way in", 3_000) { away(setting)?.let { it in 20f..390f } == true }
        val under = requireNotNull(away("First")) { "the categories are gone" }
        assertTrue("the categories don't drift toward the start: $under", under < 0f && under > -411 / 4f)
        awaitUntil("the settings to arrive", 10_000) { away(setting) == 0f && row("First") == null }

        click(awaitRow(string(R.string.action_back)))
        awaitUntil("the settings on their way out", 3_000) { away(setting)?.let { it in 20f..390f } == true }
        awaitUntil("the settings to be gone", 10_000) { away(setting) == null }
        assertEquals("the categories aren't at rest", 0f, away("First"))
    }

    /** T5.8: beside the categories, a category's settings slide in within their pane. */
    @Test
    fun withTwoPanesACategorySlidesInWithinItsPane() = withAnimations(10, 1280, 1000) {
        assertEquals("the first category slides in as App options opens", 0f, away("Switch, Says what it does"))
        click(awaitRow("Second"))
        awaitUntil("the settings on their way in", 3_000) { away("Other, Says something else")?.let { it > 20f } == true }
        assertEquals("the categories moved", 0f, away("First"))
        awaitUntil("the settings to arrive", 10_000) { away("Other, Says something else") == 0f }
    }

    /** T5.8: with the system's Remove animations, pages switch at once. */
    @Test
    fun withoutAnimationsPagesSwitchAtOnce() = withAnimations(0, 411, 891) {
        click(awaitRow("First"))
        assertEquals("the settings aren't at rest", 0f, away("Switch, Says what it does"))
        assertNull("the categories still show", row("First"))
    }

    /** T3.1: App options opened before the device turns dark, or after it, are dark then. */
    @Test
    fun theDevicesThemeAppliesWhileTheAppIsOpen() = withDeviceTheme(dark = false) {
        withOptions(881, 1015) { scenario, panel ->
            fun isDark() = ColorUtils.calculateLuminance(requireNotNull((card()?.background as MaterialShapeDrawable).fillColor).defaultColor) < 0.5
            awaitDeviceTheme(scenario, dark = false)
            assertFalse("dark in a light theme", isDark())
            setDeviceTheme(dark = true)
            awaitDeviceTheme(scenario, dark = true)
            // The app tells its own App options of the change; this one is the test's.
            scenario.onActivity { panel.onConfigurationChanged() }
            awaitUntil("App options to turn dark", 10_000) { isDark() }
        }
    }

    /** T3.5: the room a message takes at the end of a popup's page goes little by little, so a page scrolled there slides. */
    @Test
    fun aPagesEndSlidesDownAsItsMessageGoes() = withOptions(881, 1015) { scenario, panel ->
        fun room() = (find { it is NestedScrollView && it.isShown } as NestedScrollView).getChildAt(0).paddingBottom
        assertEquals("the page's end with nothing over it", 24, room())
        withAnimatorScale(10) {
            scenario.onActivity { panel.tell(AppMessage("It failed", MessageTone.ERROR)) }
            // The fade, the card and the space under it.
            awaitUntil("room for the message", 10_000) { room() == 56 + 56 + 16 }
            click(requireNotNull(find { it is MaterialButton && it.isShown && it.text.toString() == string(R.string.action_dismiss) }) { "no Dismiss" })
            awaitUntil("the room to be on its way out", 3_000) { room() in 30..120 }
            awaitUntil("the page's end to be back", 10_000) { room() == 24 }
        }
    }

    @Test
    fun resizingKeepsTheCategoryOnScreen() = withOptions(1280, 1000) { scenario, panel ->
        click(awaitRow("Second"))
        awaitRow("Other, Says something else")
        resize(scenario, 881, 1000)
        // The app tells its own App options of a new size; this one is the test's.
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("the categories to make way", 10_000) { row("Second") == null }
        awaitRow("Other, Says something else")
        assertPopup(720, 480)
        resize(scenario, 1280, 1000)
        scenario.onActivity { panel.onConfigurationChanged() }
        assertTrue("the category wasn't kept", awaitRow("Second").isSelected)
        assertPopup(1040, 720)
    }
}
