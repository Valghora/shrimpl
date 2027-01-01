package com.valghora.shrimpl.webapp

import android.graphics.Insets
import android.graphics.Point
import android.graphics.drawable.InsetDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.textfield.TextInputLayout
import com.valghora.shrimpl.core.MenuAction.HIDE_ELEMENT
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.WidgetColors
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.runtime.AppOptions
import com.valghora.shrimpl.runtime.AppOptionsPanel
import com.valghora.shrimpl.runtime.FadingScroll
import com.valghora.shrimpl.runtime.R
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
 * (docs/WINDOW_SIZES.md), how the tiles sit, what stays while they scroll, their colors, and where All settings, Hidden and
 * Menu (T5.13) lead. The display takes each size at 160 dpi, so its pixels are dp. The test stands in for the app around them, as no
 * Shrimpl built this one.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsLookTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private val app = object : AppOptions.App {
        /** The context menu as the Menu page has arranged it. */
        var menu = MenuLayout()
        override val profile get() = WebApp.profile.copy(menu = menu)
        var opened = 0
        override val offersSiteLayout = true
        override val siteLayout = UaMode.MOBILE
        override val zoom = 100
        override val pullsToRefresh = true
        override var shrimplInstalled = true
        override fun zoomBy(direction: Int) = Unit
        override fun change(changes: LiveChanges) {
            changes.menu?.let { menu = it }
        }
        override fun openShrimpl() {
            opened++
        }
    }

    /** How often the options that opened last said that they closed. */
    private var closed = 0

    @After
    fun restoreTheDisplay() {
        device.executeShellCommand("wm size reset")
        device.executeShellCommand("wm density reset")
        device.executeShellCommand("settings put system font_scale 1.0")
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
            closed = 0
            lateinit var panel: AppOptionsPanel
            scenario.onActivity { panel = AppOptionsPanel(it, AppOptions(it, app)) { closed++ }.also { options -> options.show() } }
            try {
                awaitText(R.string.site_app_options)
                awaitStill()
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

    /** The title, what scrolls and any Done: all of the sheet or the dialog. */
    private fun content() = scroll().parent as View

    private fun top(view: View) = IntArray(2).also(view::getLocationOnScreen)[1]

    private fun start(view: View) = IntArray(2).also(view::getLocationOnScreen)[0]

    private fun bottom(view: View) = top(view) + view.height

    /** Waits until they are where they stay: a sheet slides up, and a resized display's bars change their size for a while. */
    private fun awaitStill() {
        var place = Int.MIN_VALUE to 0
        var since = SystemClock.uptimeMillis()
        awaitUntil("them to stay in one place", 15_000) {
            val now = content().let { top(it) to it.height }
            if (now != place) {
                place = now
                since = SystemClock.uptimeMillis()
            }
            SystemClock.uptimeMillis() - since > 1_000
        }
    }

    private fun scrollToEnd() {
        val scroll = scroll()
        instrumentation.runOnMainSync { scroll.scrollTo(0, scroll.getChildAt(0).height) }
        instrumentation.waitForIdleSync()
    }

    /** Doubles the device's text size. */
    private fun enlargeText(scenario: ActivityScenario<MainActivity>, panel: AppOptionsPanel) {
        device.executeShellCommand("settings put system font_scale 2.0")
        awaitUntil("the larger text", 10_000) {
            var scale = 1f
            scenario.onActivity { scale = it.resources.configuration.fontScale }
            scale == 2f
        }
        scenario.onActivity { panel.onConfigurationChanged() }
    }

    private fun click(view: View) = instrumentation.runOnMainSync { view.performClick() }

    /** The shape [view] is drawn on, which Material insets in a dialog's window. */
    private fun shape(view: View) = view.background.let { if (it is InsetDrawable) it.drawable else it } as? MaterialShapeDrawable

    private fun fill(view: View) = requireNotNull(shape(view)?.fillColor).defaultColor

    private fun color(view: View, attribute: Int) = MaterialColors.getColor(view.context, attribute, 0)

    /** The sheet's or the dialog's own background, behind its contents. */
    private fun container(): View = generateSequence(content()) { it.parent as? View }.first { shape(it) != null }

    /** Waits until the sheet has come up. */
    private fun awaitAtBottom(height: Int) {
        awaitStill()
        // The sheet itself goes on under the window's end, for when it is dragged taller.
        assertEquals("where the sheet's contents end", height, bottom(content()) + container().paddingBottom)
    }

    /** Drags the sheet by its handle until its top is at [y]. */
    private fun dragTo(y: Int) {
        val x = start(content()) + content().width / 2
        device.swipe(x, top(content()) + HANDLE_MIDDLE, x, y + HANDLE_MIDDLE, 40)
        awaitStill()
    }

    private val siteLayoutTile get() = row(R.string.site_option_site_layout)

    private fun canScroll() = scroll().run { canScrollVertically(1) || canScrollVertically(-1) }

    @Test
    fun aPhoneHasASheetAsTallAsItsTilesWithoutDone() = withOptions(411, 891) { _, _ ->
        awaitAtBottom(891)
        assertEquals("the sheet's width", 411, content().width)
        assertFalse("something is cut off", canScroll())
        assertNull("Done shows", textView(R.string.site_action_done))
        val dark = row(R.string.site_option_dark_mode)
        val pull = row(R.string.site_option_pull_to_refresh)
        assertEquals("half of what 16 dp each side and 8 dp between leave", (411 - 32 - 8) / 2, dark.width)
        assertEquals("Site layout and Pull to refresh aren't beside each other", top(siteLayoutTile), top(pull))
        assertEquals("Dark mode and Ad blocking aren't beside each other", top(dark), top(row(R.string.site_option_ad_blocking)))
        assertTrue("Dark mode isn't under Site layout", top(dark) >= bottom(siteLayoutTile))
        assertEquals("Hidden and Menu aren't beside each other", top(row(R.string.site_hidden_elements)), top(row(R.string.site_menu)))
        assertEquals("the color of one that is off", color(dark, com.google.android.material.R.attr.colorSurfaceContainerHigh), fill(dark))
        assertEquals("the color of one that is on", color(pull, com.google.android.material.R.attr.colorPrimaryContainer), fill(pull))
        assertNotNull("On isn't said in words", (pull as ViewGroup).descendants.firstOrNull { it is TextView && it.text.toString() == string(R.string.site_option_on) })
    }

    /** With larger text a small phone has no room for them all. */
    @Test
    fun aSmallPhoneShowsEveryTileUntilLargerTextMakesThemScrollUnderTheTitle() = withOptions(320, 640) { scenario, panel ->
        awaitAtBottom(640)
        assertFalse("something is cut off", canScroll())
        assertTrue("the last tile is cut off", bottom(row(R.string.site_hidden_elements)) <= 640 - 16)
        enlargeText(scenario, panel)
        awaitUntil("more than fits", 10_000) { canScroll() }
        val title = top(awaitText(R.string.site_app_options))
        scrollToEnd()
        assertTrue("nothing scrolled", scroll().scrollY > 0)
        assertEquals("the title moved", title, top(awaitText(R.string.site_app_options)))
        assertTrue("the last tile is cut off", bottom(row(R.string.site_hidden_elements)) <= 640)
    }

    @Test
    fun textTooLargeForTwoColumnsGetsOne() = withOptions(411, 891) { scenario, panel ->
        enlargeText(scenario, panel)
        awaitUntil("one column", 10_000) { find { it.contentDescription?.toString() == string(R.string.site_option_dark_mode) }?.width == 411 - 32 }
        // The sheet moves for a moment as it takes its new height, between one look at it and the next.
        awaitStill()
        assertTrue("Dark mode isn't under Pull to refresh", top(row(R.string.site_option_dark_mode)) >= bottom(row(R.string.site_option_pull_to_refresh)))
    }

    @Test
    fun aLargeWindowHasAPopupInItsMiddleWithDone() = withOptions(1280, 1000) { scenario, _ ->
        assertEquals("the popup's width", 720, content().width)
        assertFalse("something is cut off", canScroll())
        assertInTheMiddle(scenario, 1280, 1000)
        assertTrue("Done isn't under the tiles", top(awaitText(R.string.site_action_done)) >= bottom(row(R.string.site_hidden_elements)))
        val item = row(R.string.site_option_dark_mode)
        assertEquals("the dialog's color", color(item, com.google.android.material.R.attr.colorSurfaceContainer), fill(container()))
    }

    @Test
    fun aPhoneOnItsSideHasThreeTilesInARowAndTheHiddenElementsAsLarge() = withProfile(manyHidden) {
        withOptions(915, 412) { _, _ ->
            awaitAtBottom(412)
            assertFalse("something is cut off", canScroll())
            assertEquals("Site layout and Dark mode aren't in one row", top(siteLayoutTile), top(row(R.string.site_option_dark_mode)))
            assertEquals("Ad blocking and Menu aren't in one row", top(row(R.string.site_option_ad_blocking)), top(row(R.string.site_menu)))
            val (options, list) = sizes()
            assertEquals("the width", options.first, list.first)
            assertEquals("the list isn't as tall as the window has room for", topInset(), top(content()))
        }
    }

    @Test
    fun aResizeTakesTheOtherFormAndKeepsThePlace() = withOptions(320, 640) { scenario, panel ->
        enlargeText(scenario, panel)
        awaitUntil("more than fits", 10_000) { canScroll() }
        scrollToEnd()
        resize(scenario, 700, 500)
        // The app tells its own App options of a new size; these are the test's.
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("a dialog", 10_000) { content().width == 560 }
        awaitUntil("the place it was scrolled to", 5_000) { scroll().scrollY > 0 }
        resize(scenario, 881, 1000)
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("a popup", 10_000) { content().width == 720 }
        awaitUntil("room for all", 5_000) { !canScroll() }
        resize(scenario, 411, 891)
        scenario.onActivity { panel.onConfigurationChanged() }
        awaitUntil("the sheet again", 10_000) { content().width == 411 }
        assertEquals("a new size closed it", 0, closed)
    }

    private fun bars(scenario: ActivityScenario<MainActivity>): Insets {
        var bars = Insets.NONE
        scenario.onActivity { bars = it.window.decorView.rootWindowInsets.getInsets(WindowInsets.Type.systemBars()) }
        return bars
    }

    /** Between the bars, as Shrimpl's popups are. */
    private fun assertInTheMiddle(scenario: ActivityScenario<MainActivity>, width: Int, height: Int) {
        val content = content()
        val bars = bars(scenario)
        assertEquals("not in the middle", width / 2f, start(content) + content.width / 2f, 1f)
        assertEquals("not in the middle from top to bottom", (bars.top + height - bars.bottom) / 2f, top(content) + content.height / 2f, 1f)
    }

    private val manyHidden get() = WebApp.profile.copy(hiddenElements = List(20) { HiddenElement("#e$it", "Element $it") })

    private fun openHidden() {
        click(row(R.string.site_hidden_elements))
        awaitUntil("the list", 10_000) { textView(R.string.site_app_options) == null }
        awaitText(R.string.site_hidden_elements)
        instrumentation.waitForIdleSync()
        awaitStill()
    }

    /** How far the status bar reaches down. */
    private fun topInset(): Int {
        val content = content()
        var bar = 0
        instrumentation.runOnMainSync { bar = content.rootWindowInsets.getInsets(WindowInsets.Type.systemBars()).top }
        return bar
    }

    /** The size of App options, then of the hidden elements in their place (T5.11). */
    private fun sizes(): List<Pair<Int, Int>> {
        val options = content().width to content().height
        openHidden()
        return listOf(options, content().width to content().height)
    }

    @Test
    fun theHiddenElementsAreAsTallAsTheListUpToTheTop() {
        withProfile(manyHidden) {
            withOptions(411, 891) { _, _ ->
                openHidden()
                assertEquals("where the sheet stops", topInset() + 24, top(content()))
                assertTrue("the list doesn't scroll", canScroll())
                awaitAtBottom(891)
            }
        }
        withProfile(WebApp.profile.copy(hiddenElements = List(1) { HiddenElement("#e$it", "Element $it") })) {
            withOptions(411, 891) { _, _ ->
                val (options, list) = sizes()
                assertEquals("a short one isn't as large as App options", options, list)
            }
        }
    }

    /** T5.8: in a dialog a long list scrolls instead. */
    @Test
    fun aDialogWithALongListIsAsLargeAsAppOptions() = withProfile(manyHidden) {
        withOptions(700, 1000) { _, _ ->
            val (options, list) = sizes()
            assertEquals("the width", 560, options.first)
            assertEquals(options, list)
            assertTrue("the list doesn't scroll", canScroll())
        }
    }

    /** T5.8: a popup grows with a long list as far as Shrimpl's do, 56 dp clear of the window's edges. */
    @Test
    fun aPopupGrowsWithALongList() = withProfile(manyHidden) {
        withOptions(1280, 1000) { scenario, _ ->
            assertEquals(720 to 800, sizes()[1])
            assertInTheMiddle(scenario, 1280, 1000)
            assertTrue("the list doesn't scroll", canScroll())
        }
        withOptions(1280, 800) { scenario, _ ->
            openHidden()
            val bars = bars(scenario)
            assertEquals("the space over it", bars.top + 56, top(content()))
            assertEquals("the space under it", 800 - bars.bottom - 56, bottom(content()))
        }
    }

    @Test
    fun aPopupWithNothingHiddenIsAsLargeAsAppOptions() = withProfile(WebApp.profile.copy(hiddenElements = emptyList())) {
        withOptions(1280, 800) { _, _ ->
            val (options, list) = sizes()
            assertEquals(options, list)
            assertNotNull("it doesn't say how to hide something", textView(R.string.site_hidden_empty))
        }
        app.menu = MenuPress.entries.fold(MenuLayout()) { layout, press -> layout.with(press, layout[press].without(HIDE_ELEMENT)) }
        withOptions(1280, 800) { _, _ ->
            openHidden()
            assertNotNull("it doesn't say how to get Hide element back", textView(R.string.site_hidden_empty_not_in_menu))
        }
    }

    /** T5.8: the sheet and the hidden elements in its place can be dragged taller, and stop 24 dp below the status bar. */
    @Test
    fun theSheetCanBeDraggedTallerAndBack() = withProfile(manyHidden) {
        withOptions(411, 891) { _, _ ->
            val opened = top(content())
            val bar = topInset()
            dragTo(0)
            assertEquals("where it stops", bar + 24, top(content()))
            awaitAtBottom(891)
            click(row(R.string.site_hidden_elements))
            awaitUntil("the list", 10_000) { textView(R.string.site_app_options) == null }
            awaitAtBottom(891)
            assertEquals("the list isn't as tall", bar + 24, top(content()))
            scrollToEnd()
            assertTrue("the last element is cut off", bottom(requireNotNull(find { it is TextView && it.text.toString() == "Element 19" })) <= 891)
        }
        withOptions(411, 891) { _, _ ->
            val opened = top(content())
            dragTo(0)
            dragTo(opened)
            assertEquals("the height it opened with", opened, top(content()))
            awaitAtBottom(891)
            assertEquals("dragging it back closed it", 0, closed)
        }
    }

    /** What the button of the Menu page's item, or its handle, is heard as. */
    private fun named(label: Int, item: Int) = named(label, string(item))

    private fun named(label: Int, item: String) = requireNotNull(find { it.contentDescription?.toString() == context.getString(label, item) }) { "no ${context.getString(label, item)}" }

    /** Opens the Menu page with the menu of a link, which has a line of every kind. */
    private fun openMenuPage() {
        click(row(R.string.site_menu))
        select(R.string.site_menu_press_link)
        awaitStill()
    }

    /** Drags [item] by its handle to the middle of [to]. */
    private fun dragItem(item: Int, to: Int) {
        val handle = named(R.string.site_menu_move_named, item)
        device.swipe(start(handle) + handle.width / 2, top(handle) + handle.height / 2, start(handle) + handle.width / 2, to, 60)
        awaitStill()
    }

    /** The menu for [press], by its entries' ids. */
    private fun ids(press: MenuPress) = app.menu[press].entries.map { it.id }

    /** Selects what shows [text] on the page, once it is there. */
    private fun select(text: Int) {
        val shown = awaitText(text)
        click(generateSequence(shown) { it.parent as? View }.first { it.hasOnClickListeners() })
        instrumentation.waitForIdleSync()
    }

    private fun awaitIds(press: MenuPress, vararg ids: String) {
        awaitUntil("$press to be ${ids.toList()}", 5_000) { ids(press) == ids.toList() }
        awaitStill()
    }

    /** T5.13: every way to arrange a menu, each kind of press with its own, on a sheet that is as tall as they need. */
    @Test
    fun aMenusItemsAreDraggedMovedTakenOutAndAdded() = withOptions(411, 891) { _, _ ->
        val options = content().height
        openMenuPage()
        assertTrue("the sheet didn't grow", content().height > options)
        assertFalse("something is cut off", canScroll())
        val height = content().height
        assertFalse("Reset is on with nothing to reset", awaitText(R.string.site_action_reset).isEnabled)

        dragItem(R.string.site_menu_hide_element, top(textView(R.string.site_menu_copy_link)!!))
        awaitIds(MenuPress.LINK, "hide-element", "copy-link", "open-link", "separator", "settings")
        click(named(R.string.site_menu_remove_named, R.string.site_menu_copy_link))
        awaitIds(MenuPress.LINK, "hide-element", "open-link", "separator", "settings")
        assertNull("Settings can be taken out", find { it.contentDescription?.toString() == context.getString(R.string.site_menu_remove_named, string(R.string.site_menu_settings)) })
        click(named(R.string.site_menu_move_named, R.string.site_menu_settings))
        val up = requireNotNull(device.wait(Until.findObject(By.text(string(R.string.site_menu_move_up))), 5_000)) { "no Move up" }
        assertFalse("Settings can move down", device.hasObject(By.text(string(R.string.site_menu_move_down))))
        up.click()
        awaitIds(MenuPress.LINK, "hide-element", "open-link", "settings", "separator")
        assertEquals("the sheet moved", height, content().height)

        awaitUntil("the page alone", 5_000) { textView(R.string.site_action_reset) != null }
        select(R.string.site_menu_press_empty)
        assertFalse("another press's menu can be reset", awaitText(R.string.site_action_reset).isEnabled)
        select(R.string.site_menu_add)
        select(R.string.site_shortcut_print)
        awaitIds(MenuPress.EMPTY, "navigation", "share-page", "hide-element", "print", "settings")
        device.pressBack()
        awaitText(R.string.site_menu_press_empty)
        select(R.string.site_menu_press_link)
        select(R.string.site_action_reset)
        awaitIds(MenuPress.LINK, "copy-link", "open-link", "separator", "hide-element", "settings")
        assertEquals("Reset undid another menu too", 5, ids(MenuPress.EMPTY).size)
    }

    /** T5.13: left alone, Android makes a dialog a share of its window, which is far too wide in a large one. */
    @Test
    fun aSubmenusNameIsAskedInADialogAsWideAsTheOthers() = withOptions(1280, 1000) { _, _ ->
        openMenuPage()
        select(R.string.site_menu_add)
        select(R.string.site_menu_submenu)
        val field = awaitUntilFound("the field") { it is EditText }
        val box = generateSequence(field.parent) { it.parent }.filterIsInstance<TextInputLayout>().first()
        assertEquals("the dialog less the 24 beside the field", 560 - 2 * 24, box.width)
    }

    /** T5.13: a submenu is made with a name, has a page of its own, and takes what is dropped on it. */
    @Test
    fun aSubmenuTakesItems() = withOptions(411, 891) { _, _ ->
        openMenuPage()
        select(R.string.site_menu_add)
        select(R.string.site_menu_submenu)
        val field = awaitUntilFound("the field") { it is EditText } as EditText
        val box = generateSequence(field.parent) { it.parent }.filterIsInstance<TextInputLayout>().first()
        assertEquals("the field is no pill", listOf(28f, 28f), listOf(box.boxCornerRadiusTopStart, box.boxCornerRadiusBottomEnd))
        assertFalse("a submenu needs no name", awaitText(R.string.site_action_okay).isEnabled)
        instrumentation.runOnMainSync { field.setText("Tools") }
        select(R.string.site_action_okay)
        awaitText(R.string.site_menu_submenu_empty)
        awaitIds(MenuPress.LINK, "copy-link", "open-link", "separator", "hide-element", "submenu", "settings")
        device.pressBack()
        awaitText(R.string.site_menu_press_empty)
        awaitStill()

        // Half a row down it is over the middle of the submenu under it.
        val handle = named(R.string.site_menu_move_named, R.string.site_menu_hide_element)
        dragItem(R.string.site_menu_hide_element, top(handle) + handle.height / 2 + 32)
        awaitIds(MenuPress.LINK, "copy-link", "open-link", "separator", "submenu", "settings")
        assertEquals(listOf(MenuEntry("hide-element")), app.menu[MenuPress.LINK].entries[3].items)
        click(named(R.string.site_menu_remove_named, "Tools"))
        awaitIds(MenuPress.LINK, "copy-link", "open-link", "separator", "hide-element", "settings")
    }

    /** T5.13: what counts for all menus is on a page of its own. */
    @Test
    fun theMenusLooksAreSetOnTheirPage() = withOptions(411, 891) { _, _ ->
        openMenuPage()
        click(awaitUntilFound("the settings button") { it.contentDescription?.toString() == string(R.string.site_menu_page_settings) })
        select(R.string.site_menu_icons)
        awaitUntil("the icons to go", 5_000) { !app.menu.icons }
        select(R.string.site_menu_widget_colors)
        val menu = By.text(string(R.string.site_menu_widget_colors_tonal))
        requireNotNull(device.wait(Until.findObject(menu), 5_000)) { "no colors to pick" }.click()
        awaitUntil("the other colors", 5_000) { app.menu.widgets == WidgetColors.TONAL }
        device.wait(Until.gone(menu), 5_000)
        device.pressBack()
        awaitText(R.string.site_menu_press_empty)
        device.pressBack()
        awaitText(R.string.site_app_options)
        assertEquals("Back closed the sheet", 0, closed)
    }

    private fun awaitUntilFound(what: String, matches: (View) -> Boolean): View {
        awaitUntil(what, 10_000) { find(matches) != null }
        return requireNotNull(find(matches))
    }

    /** T5.13: in a popup, where the page scrolls, a drag to its end scrolls it. */
    @Test
    fun aDragScrollsThePopup() = withOptions(1280, 500) { _, _ ->
        openMenuPage()
        assertTrue("there is room for all", canScroll())
        val handle = named(R.string.site_menu_move_named, R.string.site_menu_copy_link)
        val x = start(handle) + handle.width / 2
        val end = bottom(scroll()) - 4
        // Held at the end for a while, as the page scrolls under it.
        device.swipe(arrayOf(Point(x, top(handle) + handle.height / 2), Point(x, end), Point(x, end - 1), Point(x, end), Point(x, end - 1)), 60)
        awaitStill()
        assertTrue("the page didn't scroll", scroll().scrollY > 0)
        assertEquals("copy-link", ids(MenuPress.LINK).last())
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
    fun hiddenElementsOpenInTheirPlaceAndGoBackToThem() = withProfile(WebApp.profile.copy(hiddenElements = listOf(HiddenElement("#banner", "Banner")))) {
        withOptions(881, 891) { _, _ ->
            click(row(R.string.site_hidden_elements))
            awaitUntil("the hidden element", 10_000) { find { it is TextView && it.text.toString() == "Banner" } != null }
            assertNull("App options still show", textView(R.string.site_app_options))
            awaitText(R.string.site_hidden_elements)
            assertEquals("App options say they closed", 0, closed)
            assertNull("Done beside the back arrow", textView(R.string.site_action_done))
            device.pressBack()
            awaitText(R.string.site_app_options)
            assertEquals("Back closed them", 0, closed)
            click(awaitText(R.string.site_action_done))
            awaitUntil("Done to close them", 10_000) { closed == 1 }
        }
    }

    @Test
    fun allSettingsClosesThemAndOpensShrimpl() = withOptions(411, 891) { _, _ ->
        click(row(R.string.site_option_all_settings))
        awaitUntil("them to close", 10_000) { closed == 1 }
        assertEquals("how often Shrimpl opened", 1, app.opened)
    }

    @Test
    fun withoutShrimplAllSettingsIsOffAndSaysWhy() {
        app.shrimplInstalled = false
        withOptions(411, 891) { scenario, panel ->
            assertNotNull("nothing says why", textView(R.string.site_option_all_settings_needs))
            assertFalse("it can be selected", row(R.string.site_option_all_settings, ", ${string(R.string.site_option_all_settings_needs)}").isEnabled)
            app.shrimplInstalled = true
            scenario.onActivity { panel.refresh() }
            assertTrue("it is still off with Shrimpl back", row(R.string.site_option_all_settings).isEnabled)
            assertNull("it still says why", textView(R.string.site_option_all_settings_needs))
        }
    }

    private companion object {
        /** From the top of a sheet to the middle of its handle, at 160 dpi. */
        const val HANDLE_MIDDLE = 24
    }
}
