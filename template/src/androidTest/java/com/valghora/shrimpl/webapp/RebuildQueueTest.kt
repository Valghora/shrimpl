package com.valghora.shrimpl.webapp

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.google.android.material.button.MaterialButton
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The changes waiting for a rebuild (docs/TEMPLATE_SPEC.md T5.13): what waits and is marked, what Discard
 * with its Undo and Rebuild do, that closing App options keeps them, the settings' dialogs, and what shows without
 * Shrimpl. The test stands in for the app around App options, as no Shrimpl built this one.
 */
@RunWith(AndroidJUnit4::class)
class RebuildQueueTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private val prefs get() = SessionPrefs(context)
    private val required get() = context.getString(R.string.rebuild_required)
    private val waiting get() = context.getString(R.string.rebuild_waiting)

    private inner class TestApp : AppOptions.App {
        val opened = mutableListOf<Pair<String, Bundle>>()
        var said: AppMessage? = null
        override val options = AppOption.entries.toList()
        override val siteLayout = UaMode.MOBILE
        override val zoom = 100
        override val pullsToRefresh = true
        override var shrimplInstalled = true
        override fun zoomBy(direction: Int) = Unit
        override fun change(changes: LiveChanges) = Unit

        override fun openShrimpl(method: String, extras: Bundle) {
            opened += method to extras
        }

        override fun tell(message: AppMessage) {
            said = message
        }

        /** T5.14 is BackupTest's. */
        override val backups = object : BackupActions {
            override val appName = WebApp.profile.name
            override val shrimplInstalled = true
            override fun saveThisApp() = Unit
            override fun openForThisApp() = Unit
            override fun openInShrimpl(restore: Boolean, itsOwn: Boolean) = Unit
            override fun restore(backup: AppBackup, rebuild: Boolean) = Unit
        }
    }

    private val app = TestApp()

    @Before
    fun forget() {
        context.deleteSharedPreferences("${WebApp.profile.appId}_session")
    }

    @After
    fun restore() {
        device.executeShellCommand("wm size reset")
        device.executeShellCommand("wm density reset")
        forget()
    }

    /** Shows App options in a window [width] by [height] dp, a phone's by default, runs [block], and closes it. */
    private fun withOptions(height: Int = 891, width: Int = 411, block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            device.executeShellCommand("wm density 160")
            device.executeShellCommand("wm size ${width}x$height")
            awaitUntil("the window to be $width by $height dp") {
                var size = 0 to 0
                scenario.onActivity { size = it.window.decorView.width to it.window.decorView.height }
                size == width to height
            }
            lateinit var panel: AppOptionsPanel
            fun show() = scenario.onActivity { panel = AppOptionsPanel(it, AppOptions(it, prefs, app)) {}.also { options -> options.show() } }
            show()
            try {
                block()
            } finally {
                scenario.onActivity { panel.dismiss() }
            }
        }
    }

    private fun row(title: Int): UiObject2 = context.getString(title).let { name ->
        requireNotNull(device.wait(Until.findObject(optionRow(name)), 10_000)) { "$name isn't on screen" }
    }

    private fun awaitMark(title: Int, mark: String) = awaitUntil("${context.getString(title)} to say $mark", 10_000) { row(title).contentDescription.endsWith(", $mark") }

    private fun rebuildButton(count: Int) = By.text(context.getString(R.string.action_rebuild_count, count))

    @Test
    fun changesWaitTogetherUntilDiscardForgetsThem() = withOptions {
        openAppOptionsCategory(R.string.option_section_permissions)
        assertTrue("no legend", awaitText(required))
        assertFalse("something waits already", device.hasObject(By.text(waiting)))
        row(R.string.option_camera).click()
        awaitMark(R.string.option_camera, waiting)
        assertTrue("no Rebuild (1)", device.wait(Until.hasObject(rebuildButton(1)), 10_000))
        assertTrue("the legend has no dot", awaitText(waiting))
        row(R.string.option_location).click()
        assertTrue("no Rebuild (2)", device.wait(Until.hasObject(rebuildButton(2)), 10_000))

        // Set back to what the build has, it waits no more.
        row(R.string.option_camera).click()
        awaitMark(R.string.option_camera, required)
        assertTrue("Rebuild still counts it", device.wait(Until.hasObject(rebuildButton(1)), 10_000))

        device.pressBack()
        awaitMark(R.string.option_section_permissions, waiting)
        assertFalse("Power is marked", row(R.string.option_section_power).contentDescription.endsWith(waiting))
        assertEquals(RebuildChanges(allowLocation = !WebApp.profile.allowLocation), prefs.waiting)

        tapText(context.getString(R.string.action_discard))
        assertTrue("Rebuild stayed", device.wait(Until.gone(rebuildButton(1)), 10_000))
        assertFalse("Discard stayed", device.hasObject(By.text(context.getString(R.string.action_discard))))
        assertEquals(RebuildChanges(), prefs.waiting)
    }

    /** Discard goes with what it discarded, and the keyboard focus goes back to the setting it was on. */
    @Test
    fun discardWithTheKeyboardKeepsTheFocusOnTheSetting() {
        instrumentation.setInTouchMode(false)
        try {
            withOptions {
                openAppOptionsCategory(R.string.option_section_permissions)
                row(R.string.option_location).click()
                assertTrue("no Rebuild (1)", device.wait(Until.hasObject(rebuildButton(1)), 10_000))
                // The taps brought touch mode back.
                instrumentation.setInTouchMode(false)
                awaitUntil("the window to leave touch mode", 10_000) { find { it.isInTouchMode } == null }
                fun focus(what: String, matches: (View) -> Boolean) {
                    val view = requireNotNull(find { it.isShown && matches(it) }) { "no $what" }
                    instrumentation.runOnMainSync { assertTrue("$what takes no focus", view.requestFocus()) }
                }
                val location = context.getString(R.string.option_location)
                focus(location) { it.isClickable && it.contentDescription?.startsWith("$location,") == true }
                focus("Discard") { it is MaterialButton && it.text.toString() == context.getString(R.string.action_discard) }
                device.pressEnter()
                assertTrue("Rebuild stayed", device.wait(Until.gone(rebuildButton(1)), 10_000))
                val focused = find { it.isFocused }
                assertEquals("the focus is on $focused", true, focused?.contentDescription?.startsWith("$location,"))
            }
        } finally {
            instrumentation.resetInTouchMode()
        }
    }

    @Test
    fun undoBringsBackWhatDiscardForgotAndKeepsAChangeMadeSince() = withOptions {
        openAppOptionsCategory(R.string.option_section_permissions)
        row(R.string.option_location).click()
        assertTrue("no Rebuild (1)", device.wait(Until.hasObject(rebuildButton(1)), 10_000))
        val discarded = context.getString(R.string.rebuild_discarded)
        awaitSaid(discarded) { tapText(context.getString(R.string.action_discard)) }
        assertTrue("Rebuild stayed", device.wait(Until.gone(rebuildButton(1)), 10_000))
        row(R.string.option_camera).click()
        assertTrue("the camera doesn't wait", device.wait(Until.hasObject(rebuildButton(1)), 10_000))
        tapText(context.getString(R.string.action_undo))
        assertTrue("no Rebuild (2)", device.wait(Until.hasObject(rebuildButton(2)), 10_000))
        awaitMark(R.string.option_location, waiting)
        assertFalse("the message stayed", device.hasObject(By.text(discarded)))
        assertEquals(RebuildChanges(allowCamera = !WebApp.profile.allowCamera, allowLocation = !WebApp.profile.allowLocation), prefs.waiting)
    }

    @Test
    fun closingAppOptionsKeepsTheChangesAndRebuildHandsThemToShrimpl() {
        val changes = RebuildChanges(name = "Another name", stayConnected = !WebApp.profile.stayConnected)
        withOptions {
            openAppOptionsCategory(R.string.option_section_power)
            row(R.string.option_stay_connected).click()
            device.pressBack()
            openAppOptionsCategory(R.string.option_section_general)
            row(R.string.option_name).click()
            requireNotNull(device.wait(Until.findObject(By.clazz(android.widget.EditText::class.java)), 10_000)) { "no field" }.text = "Another name"
            tapText(context.getString(R.string.action_okay))
            awaitMark(R.string.option_name, waiting)
            assertTrue("the row doesn't show the new name", row(R.string.option_name).contentDescription.contains("Another name"))
        }
        assertEquals("closing App options lost them", changes, prefs.waiting)
        withOptions {
            requireNotNull(device.wait(Until.findObject(rebuildButton(2)), 10_000)) { "no Rebuild (2)" }.click()
            awaitUntil("Shrimpl to be asked", 10_000) { app.opened.isNotEmpty() }
            val (method, extras) = app.opened.single()
            assertEquals(AppOptionsSync.METHOD_REBUILD, method)
            assertEquals(changes, RebuildChanges.decode(extras.getString(AppOptionsSync.KEY_CHANGES)))
        }
    }

    @Test
    fun domainsAreAddedAndRemovedInTheirDialog() = withOptions {
        val before = WebApp.profile.internalDomains
        openAppOptionsCategory(R.string.option_section_general)
        row(R.string.option_domains).click()
        val add = By.desc(context.getString(R.string.action_add))
        fun remove(domain: String) = By.desc(context.getString(R.string.option_remove_domain, domain))
        assertFalse("Add is on with nothing typed", requireNotNull(device.wait(Until.findObject(add), 10_000)) { "no Add" }.isEnabled)
        val field = requireNotNull(device.findObject(By.clazz(android.widget.EditText::class.java))) { "no field" }
        // Material's dialog is drawn 24 dp in from its window, and its contents 24 dp in from that.
        assertEquals("the dialog isn't 24 dp from the window's side", 48, field.visibleBounds.left)
        field.text = "https://Added.example/page"
        assertTrue("Add stayed off", device.wait(Until.hasObject(By.copy(add).enabled(true)), 10_000))
        device.findObject(add).click()
        assertTrue("the domain wasn't added", device.wait(Until.hasObject(remove("added.example")), 10_000))
        requireNotNull(device.findObject(remove(before.first()))) { "no X for ${before.first()}" }.click()
        assertTrue("the domain wasn't removed", device.wait(Until.gone(remove(before.first())), 10_000))
        // One still in the field goes with Okay.
        device.findObject(By.clazz(android.widget.EditText::class.java)).text = "typed.example"
        tapText(context.getString(R.string.action_okay))
        awaitMark(R.string.option_domains, waiting)
        assertEquals(before.drop(1) + listOf("added.example", "typed.example"), prefs.waiting.internalDomains)
    }

    /** T5.8: in the only field, and in the last of two, to which it goes from the first. */
    @Test
    fun enterInADialogsLastFieldIsOkay() = withOptions {
        openAppOptionsCategory(R.string.option_section_general)
        val fields = By.clazz(android.widget.EditText::class.java)
        row(R.string.option_name).click()
        requireNotNull(device.wait(Until.findObject(fields), 10_000)) { "no field" }.apply {
            text = "Renamed"
            click()
        }
        device.pressEnter()
        awaitMark(R.string.option_name, waiting)
        assertEquals("Renamed", prefs.waiting.name)

        device.pressBack()
        openAppOptionsCategory(R.string.option_section_window)
        row(R.string.option_window_default).click()
        assertTrue("no fields", device.wait(Until.hasObject(fields), 10_000))
        val (width, height) = device.findObjects(fields).sortedBy { it.visibleBounds.left }
        width.text = "700"
        width.click()
        device.pressEnter()
        awaitUntil("the second field to have the focus", 5_000) { height.isFocused }
        height.text = "900"
        device.pressEnter()
        awaitMark(R.string.option_window_default, waiting)
        assertEquals(WindowSize(700, 900), prefs.waiting.defaultWindowDp)
    }

    @Test
    fun anErrorShowsInItsRowAndHoldsTheRebuildBack() = withOptions {
        openAppOptionsCategory(R.string.option_section_general)
        row(R.string.option_name).click()
        requireNotNull(device.wait(Until.findObject(By.clazz(android.widget.EditText::class.java)), 10_000)) { "no field" }.text = " "
        tapText(context.getString(R.string.action_okay))
        assertTrue("the row doesn't say what is wrong", awaitText("must not be empty"))
        requireNotNull(device.wait(Until.findObject(rebuildButton(1)), 10_000)) { "no Rebuild (1)" }.click()
        awaitUntil("a message", 10_000) { app.said?.text == context.getString(R.string.rebuild_fix_settings) }
        assertFalse("the message stays, though the row says it too", requireNotNull(app.said).stays)
        assertTrue("Shrimpl was asked all the same", app.opened.isEmpty())
    }

    @Test
    fun withoutShrimplWhatNeedsARebuildIsOffAndSaysWhy() {
        app.shrimplInstalled = false
        prefs.waiting = RebuildChanges(allowCamera = !WebApp.profile.allowCamera)
        withOptions {
            awaitMark(R.string.option_section_permissions, waiting)
            openAppOptionsCategory(R.string.option_section_permissions)
            assertTrue("no notice", awaitText(context.getString(R.string.rebuild_needs_shrimpl)))
            assertFalse("Microphone can be changed", row(R.string.option_microphone).isEnabled)
            assertFalse("Rebuild shows", device.hasObject(rebuildButton(1)))
            device.pressBack()
            openAppOptionsCategory(R.string.option_section_blocking)
            assertTrue("Hide app banners is off too", row(R.string.option_app_banners).isEnabled)
            assertFalse("the notice shows where nothing needs Shrimpl", device.hasObject(By.text(context.getString(R.string.rebuild_needs_shrimpl))))
        }
    }

    @Test
    fun dismissHidesTheNoticeUntilAppOptionsOpensAgain() {
        app.shrimplInstalled = false
        val notice = context.getString(R.string.rebuild_needs_shrimpl)
        withOptions {
            openAppOptionsCategory(R.string.option_section_permissions)
            assertTrue("no notice", awaitText(notice))
            tapText(context.getString(R.string.action_dismiss))
            assertTrue("Dismiss didn't hide the notice", device.wait(Until.gone(By.text(notice)), 10_000))
            assertFalse("Microphone can be changed", row(R.string.option_microphone).isEnabled)
            device.pressBack()
            openAppOptionsCategory(R.string.option_section_window)
            row(R.string.option_window_default)
            assertFalse("the notice is back on another category", device.hasObject(By.text(notice)))
        }
        withOptions {
            openAppOptionsCategory(R.string.option_section_permissions)
            assertTrue("no notice once App options opened again", awaitText(notice))
        }
    }

    @Test
    fun theTitleShrinksAsThePageScrolls() = withOptions(height = 480) {
        openAppOptionsCategory(R.string.option_section_page)
        val name = context.getString(R.string.option_section_page)
        // The categories have a row of the same name; only a page's title is a heading.
        fun find() = find { it is TextView && it.isShown && it.text.toString() == name && ViewCompat.isAccessibilityHeading(it) } as TextView?
        awaitUntil("the page's title", 10_000) { find() != null }
        fun title() = requireNotNull(find()) { "no title" }
        val large = title().textSize
        val center = title().let { it.top + it.height / 2f }
        val scroll = requireNotNull(find { it is NestedScrollView && it.isShown }) as NestedScrollView
        instrumentation.runOnMainSync { scroll.scrollTo(0, 56) }
        instrumentation.waitForIdleSync()
        assertEquals("not Shrimpl's sizes", 32f to 22f, large to title().textSize)
        assertEquals("the title moved", center, title().let { it.top + it.height / 2f }, 1f)
    }

    /**
     * Filling the window, each page fades out at its bottom, buttons or not; its last setting scrolls clear
     * of the fade, and so does a row that gets focus.
     */
    @Test
    fun everyPageEndsClearOfItsFade() = withOptions(height = 480) {
        awaitClearOfTheFade("the categories", FADE)
        val sections = listOf(
            R.string.option_section_general, R.string.option_section_page, R.string.option_section_blocking, R.string.option_section_menu,
            R.string.option_section_permissions, R.string.option_section_power, R.string.option_section_window,
        )
        for (section in sections) {
            val name = context.getString(section)
            awaitClearOfTheFade("the $name category", FADE) { scroll ->
                scroll.scrollTo(0, 0)
                // What a view that gets focus asks of the page it scrolls in.
                scroll.first { it.contentDescription?.toString() == name }?.also { it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height), true) }
            }
            openAppOptionsCategory(section)
            awaitClearOfTheFade("the settings of $name", FADE)
            device.pressBack()
        }
        awaitClearOfTheFade("the categories", FADE)
        openAppOptionsCategory(R.string.option_section_power)
        row(R.string.option_stay_connected).click()
        assertTrue("no Rebuild (1)", device.wait(Until.hasObject(rebuildButton(1)), 10_000))
        awaitClearOfTheFade("Power with a change waiting", FADE + 40)
    }

    /** T5.13: in a popup Rebuild and Discard are at its bottom end too, over a fade that shows only with them. */
    @Test
    fun aPopupHasRebuildAndDiscardAtItsBottom() = withOptions(height = 1000, width = 1280) {
        openAppOptionsCategory(R.string.option_section_power)
        val row = row(R.string.option_stay_connected)
        row.click()
        val rebuild = requireNotNull(device.wait(Until.findObject(rebuildButton(1)), 10_000)) { "no Rebuild (1)" }.visibleBounds
        val discard = requireNotNull(device.findObject(By.text(context.getString(R.string.action_discard)))) { "no Discard" }.visibleBounds
        assertTrue("Discard isn't before Rebuild", discard.right <= rebuild.left)
        // The popup is 720 dp tall in the middle of the window.
        assertTrue("Rebuild isn't at the popup's bottom: $rebuild", rebuild.bottom in 780..860)
        awaitClearOfTheFade("Power with a change waiting", FADE + 40)
        tapText(context.getString(R.string.action_discard))
        assertTrue("Rebuild stayed", device.wait(Until.gone(rebuildButton(1)), 10_000))
    }

    /**
     * Waits until what [show] scrolls to, by default the page's end, is above what floats over the page's
     * bottom, which is at least [least] dp tall.
     */
    private fun awaitClearOfTheFade(what: String, least: Int, show: (NestedScrollView) -> View? = ::scrollToEnd) {
        awaitUntil("$what to be clear of the fade", 10_000) {
            var clear = false
            // Beside the settings, the categories scroll with nothing over them.
            val scroll = find { it is NestedScrollView && it.isShown && floatingOver(it) != null } as NestedScrollView?
            instrumentation.runOnMainSync {
                val floating = scroll?.let(::floatingOver)
                if (scroll != null && floating != null && floating.isShown && floating.height >= least) {
                    clear = show(scroll)?.let { bottomOnScreen(it) <= bottomOnScreen(floating) - floating.height } == true
                }
            }
            clear
        }
    }

    /** What floats over the bottom of the pages [scroll] is in, if they have such a layer. */
    private fun floatingOver(scroll: View): View? =
        generateSequence(scroll.parent) { it.parent }.filterIsInstance<FrameLayout>().firstOrNull { it.childCount == 2 && it.getChildAt(0) is FrameLayout }?.getChildAt(1)

    private fun scrollToEnd(scroll: NestedScrollView): View? {
        val page = scroll.getChildAt(0) as ViewGroup
        scroll.scrollTo(0, page.height)
        return page.getChildAt(0)
    }

    private fun bottomOnScreen(view: View) = IntArray(2).also(view::getLocationOnScreen)[1] + view.height

    /**
     * The view of App options' window, the last one opened, that [matches], if any; found on the main thread, which
     * may be turning a page.
     */
    private fun find(matches: (View) -> Boolean): View? {
        var found: View? = null
        instrumentation.runOnMainSync { found = WindowInspector.getGlobalWindowViews().last().first(matches) }
        return found
    }

    private fun View.first(matches: (View) -> Boolean): View? =
        if (matches(this)) this else (this as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).first(matches) } }

    @Test
    fun theHeaderColorOpensShrimplOnlyWhenItIsCustom() {
        withOptions {
            openAppOptionsCategory(R.string.option_section_page)
            assertFalse("the color can be picked with another header", row(R.string.option_custom_header).isEnabled)
            assertNull(app.said)
        }
        withProfile(WebApp.profile.copy(headerMode = com.valghora.shrimpl.core.profile.HeaderMode.CUSTOM)) {
            withOptions {
                openAppOptionsCategory(R.string.option_section_page)
                row(R.string.option_custom_header).click()
                awaitUntil("Shrimpl to be asked", 10_000) { app.opened.isNotEmpty() }
                assertEquals(AppOptionsSync.METHOD_EDIT, app.opened.single().first)
                assertTrue(app.opened.single().second.getBoolean(AppOptionsSync.KEY_HEADER_COLOR))
            }
        }
    }

    private companion object {
        /** The fade at the bottom of a page with nothing floating there: 56 dp and the page's 16 dp margin. */
        const val FADE = 72
    }
}
