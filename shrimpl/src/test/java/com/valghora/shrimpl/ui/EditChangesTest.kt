package com.valghora.shrimpl.ui

import android.graphics.Insets
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.WindowInsets
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.PressMenu
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.runtime.label
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import com.valghora.shrimpl.runtime.R.plurals as MenuPlurals
import com.valghora.shrimpl.runtime.R.string as MenuText

/**
 * R2.3: changes on an app's settings page wait for Save. They survive the window being recreated
 * (rotation, folding, resizing) and are discarded on leaving the page or with Discard, until Undo. Save asks
 * before a rebuild.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class EditChangesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ShrimplActivity>

    @Before
    fun setUp() {
        TestApps.save()
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
    }

    @After
    fun tearDown() = scenario.close()

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private val saveShown get() = compose.onAllNodes(hasClickAction() and hasText(string(R.string.action_save))).fetchSemanticsNodes().isNotEmpty()

    /** Opens Squoosh's edit page, and its category [category] if given. */
    private fun openSquoosh(category: Int? = null) {
        compose.onNodeWithContentDescription(string(R.string.action_app_options, "Squoosh")).performClick()
        compose.onNodeWithText(string(R.string.action_edit)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.section_general)) }
        category?.let { compose.openCategory(it) }
    }

    @Test
    fun changesSurviveRecreationAndAreDiscardedOnLeaving() {
        openSquoosh(R.string.section_permissions)
        camera().assertIsOff()
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }

        scenario.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_camera)) }
        camera().assertIsOn()
        assertTrue("Save still offered after recreation", saveShown)

        // Back goes to the categories first, which keep the change, and only then leaves the page.
        back()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.section_general)) }
        assertTrue("Save is offered over the categories too", saveShown)
        back()
        compose.awaitHome()
        openSquoosh(R.string.section_permissions)
        camera().assertIsOff()
        assertFalse("nothing left to save", saveShown)
    }

    private fun button(label: Int) = hasClickAction() and hasText(string(label))

    private fun shown(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** Opens Squoosh's Permissions and turns Camera on, unsaved. */
    private fun turnCameraOn() {
        openSquoosh(R.string.section_permissions)
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
    }

    /** "Changes discarded" shows and Save doesn't; selects Undo. */
    private fun undo() {
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.edit_discarded)) && !saveShown }
        compose.onNode(button(R.string.action_undo)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown && !exists(string(R.string.edit_discarded)) }
    }

    /** R2.3: Discard, beside Save, brings back the saved settings, and Undo the changes, still unsaved. */
    @Test
    fun discardCanBeUndone() {
        openSquoosh(R.string.section_permissions)
        assertFalse("Discard with nothing changed", shown(button(R.string.action_discard)))
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
        val discard = compose.onNode(button(R.string.action_discard)).getUnclippedBoundsInRoot()
        val save = compose.onNode(button(R.string.action_save)).getUnclippedBoundsInRoot()
        assertTrue("Discard is before Save", discard.right <= save.left)
        assertTrue("Discard is tall enough to select", discard.bottom - discard.top >= 48.dp)

        compose.onNode(button(R.string.action_discard)).performClick()
        compose.waitForIdle()
        camera().assertIsOff()
        assertFalse(shown(button(R.string.action_discard)))
        undo()
        camera().assertIsOn()
        assertFalse("saved by Undo", TestApps.app.container.store.get(TestApps.squoosh.appId)!!.profile.allowCamera)
    }

    /** R2.3: leaving the page with changes says that they are gone, and Undo opens it again with them, also in a new window. */
    @Test
    fun leavingWithChangesCanBeUndone() {
        turnCameraOn()
        back()
        back()
        compose.awaitHome()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.edit_discarded)) }
        scenario.recreate()
        compose.awaitHome()
        undo()
        compose.openCategory(R.string.section_permissions)
        camera().assertIsOn()
    }

    /** R2.3: beside the list, another app takes the page's place, and Undo gives it back. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun openingAnotherAppWithChangesCanBeUndone() {
        turnCameraOn()
        compose.onNodeWithContentDescription(string(R.string.action_app_options, "Example")).performClick()
        compose.onNode(button(R.string.action_edit)).performClick()
        undo()
        compose.onNode(hasText("Squoosh") and isHeading()).assertExists()
        compose.openCategory(R.string.section_permissions)
        camera().assertIsOn()
    }

    /** R2.3: with one pane Settings opens over the page, and Undo there goes back to it. */
    @Test
    fun settingsOverChangesCanBeUndone() {
        turnCameraOn()
        scenario.onActivity { it.onKeyShortcut(KeyEvent.KEYCODE_COMMA, KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, KeyEvent.META_CTRL_ON)) }
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.settings_appearance)) }
        undo()
        camera().assertIsOn()
        back()
        back()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.settings_appearance)) }
        back()
        compose.awaitHome()
        assertFalse("the page was open twice", exists(string(R.string.section_general)))
    }

    @Test
    fun leavingSaysNothingWithoutChangesOrTheApp() {
        openSquoosh()
        back()
        compose.awaitHome()
        assertFalse("nothing was changed", exists(string(R.string.edit_discarded)))

        turnCameraOn()
        runBlocking { TestApps.app.container.store.delete(TestApps.squoosh.appId) }
        compose.awaitHome()
        compose.waitForIdle()
        assertFalse("there is no app to bring them back to", exists(string(R.string.edit_discarded)))
    }

    /** R1.1: with the keyboard, the buttons that go with a change leave the focus on the page, not in the app list. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun discardAndUndoKeepFocusOnThePage() {
        scenario.close()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
        turnCameraOn()
        val page = compose.onNode(hasText(string(R.string.section_permissions)) and isHeading()).fetchSemanticsNode().boundsInRoot.left
        fun assertNoFocusInTheList(moment: String) {
            compose.waitForIdle()
            val focused = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue("$moment, the list has the focus", focused.none { it.boundsInRoot.right <= page })
        }
        for ((label, gone) in listOf(R.string.action_discard to R.string.action_save, R.string.action_undo to R.string.action_undo)) {
            compose.onNode(button(label)).requestFocus().assertIsFocused()
            press(KeyEvent.KEYCODE_ENTER)
            compose.waitUntil(LOAD_TIMEOUT_MS) { !shown(button(gone)) }
            assertNoFocusInTheList(string(label))
        }
        camera().assertIsOn()
    }

    /** R1.1, R2.3: Discard had the focus as the page got higher. That is over once it is selected: a second Enter must not discard again. */
    @Test
    @Config(qualifiers = "w915dp-h412dp")
    fun undoDoesntPutTheFocusOnDiscard() {
        scenario.close()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
        turnCameraOn()
        compose.onNode(button(R.string.action_discard)).requestFocus().assertIsFocused()
        for (height in listOf(600, 0)) {
            val insets = WindowInsets.Builder().setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height)).setVisible(WindowInsets.Type.ime(), height > 0).build()
            scenario.onActivity { it.window.decorView.dispatchApplyWindowInsets(insets) }
            compose.waitForIdle()
            compose.onNode(button(R.string.action_discard)).assertIsFocused()
        }
        press(KeyEvent.KEYCODE_ENTER)
        compose.waitUntil(LOAD_TIMEOUT_MS) { !shown(button(R.string.action_save)) }
        compose.onNode(button(R.string.action_undo)).requestFocus().assertIsFocused()
        press(KeyEvent.KEYCODE_ENTER)
        compose.waitUntil(LOAD_TIMEOUT_MS) { shown(button(R.string.action_discard)) && !shown(button(R.string.action_undo)) }
        compose.onNode(button(R.string.action_discard)).assertIsNotFocused()
        press(KeyEvent.KEYCODE_ENTER)
        compose.waitForIdle()
        camera().assertIsOn()
    }

    /** R1.1: both buttons fit a small phone's window with the largest text. */
    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun discardAndSaveFitWithLargeText() {
        turnCameraOn()
        for (label in listOf(R.string.action_discard, R.string.action_save)) {
            val bounds = compose.onNode(button(label)).getUnclippedBoundsInRoot()
            assertTrue("${string(label)} is cut off: $bounds", bounds.left >= 0.dp && bounds.right <= 320.dp)
            val lines = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText(string(label)), useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(lines) }
            assertEquals("${string(label)} wraps", 1, lines.single().lineCount)
        }
    }

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** R2.3, T5.8: the app's own seven categories, in order, each opening its settings alone. */
    @Test
    fun theCategoriesAreTheAppsOwn() {
        openSquoosh()
        val categories = listOf(
            R.string.section_general to R.string.field_name, R.string.section_page to R.string.field_user_agent,
            R.string.section_blocking to R.string.field_ad_blocking, R.string.section_menu to MenuText.site_menu_press_empty,
            R.string.section_permissions to R.string.field_camera, R.string.section_power to R.string.field_stay_connected,
            R.string.section_window to R.string.field_multi_window,
        )
        val tops = categories.map { (title, _) -> compose.onNode(hasText(string(title)) and hasClickAction()).getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        for ((title, content) in categories) {
            compose.openCategory(title)
            compose.onNode(hasText(string(title)) and isHeading()).assertExists()
            categories.forEach { (_, other) -> assertEquals(string(other), other == content, exists(string(other))) }
            compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
            compose.waitUntil(LOAD_TIMEOUT_MS) { !exists(string(content)) }
        }
        assertTrue("the arrow went past the categories", exists(string(R.string.section_general)))
    }

    /** R2.3: the search shows what it finds as working settings in place of the categories, and Back ends it first. */
    @Test
    fun theSearchFindsSettingsInEveryCategory() {
        openSquoosh()
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("lets site CAMERA")
        camera().performClick()
        camera().assertIsOn()
        compose.onNode(hasText(string(R.string.section_permissions)) and isHeading()).assertExists()
        assertFalse("not found, but shown", exists(string(R.string.field_location)))
        assertFalse("the categories show beside the results", exists(string(R.string.section_power)))
        assertTrue("the change waits for Save", saveShown)
        scenario.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_camera)) }

        compose.onNode(hasSetTextAction()).performTextReplacement("icon")
        compose.onNode(hasText(string(R.string.section_icon)) and isHeading()).assertExists()
        assertFalse(exists(string(R.string.field_name)))
        compose.onNode(hasSetTextAction()).performTextReplacement("zzz")
        assertTrue(exists(string(R.string.settings_search_empty)))
        back()
        assertTrue("Back left the page", exists(string(R.string.section_power)))
        assertFalse(exists(string(R.string.settings_search_empty)))
    }

    /** R1.1: Esc clears the search and leaves the page as it is; with nothing to clear it does nothing. */
    @Test
    fun escClearsTheSearchFirst() {
        openSquoosh()
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        field.performTextReplacement("zzz")
        assertTrue(exists(string(R.string.settings_search_empty)))
        field.performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertFalse(exists(string(R.string.settings_search_empty)))
        assertTrue("Esc left the page", exists(string(R.string.section_power)))
        field.assertIsFocused()
        field.performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertTrue("a second Esc left the page", exists(string(R.string.section_power)))
    }

    /** Ends a search with [end] while [from] has keyboard focus. */
    private fun endSearch(from: SemanticsMatcher, end: () -> Unit) {
        // Settings take keyboard focus only out of touch mode, which a window is in from its start.
        scenario.close()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
        openSquoosh()
        search.requestFocus()
        search.performTextReplacement(string(R.string.field_camera).lowercase())
        compose.onNode(from).requestFocus().assertIsFocused()
        end()
        compose.waitForIdle()
        assertTrue("the search goes on", exists(string(R.string.section_power)))
    }

    private val search get() = compose.onNode(hasSetTextAction())

    /** R2.3: what has keyboard focus goes away with the search, and the search field takes the focus, not the app list. */
    private fun assertTheSearchKeepsFocus(from: SemanticsMatcher, end: () -> Unit) {
        endSearch(from, end)
        search.assertIsFocused()
    }

    private fun press(key: Int) {
        scenario.onActivity { TestApps.press(it.window, key) }
    }

    private val settingFound get() = hasClickAction() and hasText(string(R.string.field_camera))

    @Test
    fun escOnASettingFoundKeepsFocusInTheSearch() = assertTheSearchKeepsFocus(settingFound) { press(KeyEvent.KEYCODE_ESCAPE) }

    /** The app list, which the focus could go to instead, is beside the search here. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun besideTheListWhatEndsTheSearchKeepsItsFocus() {
        assertTheSearchKeepsFocus(settingFound) { press(KeyEvent.KEYCODE_ESCAPE) }
        assertTheSearchKeepsFocus(settingFound, ::back)
        assertTheSearchKeepsFocus(hasContentDescription(string(R.string.action_clear))) { press(KeyEvent.KEYCODE_ENTER) }
    }

    /** R2.3: keyboard focus never changes panes, so Back leaves it in the app list. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun backLeavesFocusInTheAppList() {
        val inTheList = hasContentDescription(string(R.string.settings_title))
        endSearch(inTheList, ::back)
        compose.onNode(inTheList).assertIsFocused()
    }

    /** R2.3: by touch, a search that ends leaves its field alone, whose focus would open the on-screen keyboard. */
    @Test
    fun clearByTouchLeavesTheSearchWithoutFocus() {
        openSquoosh()
        search.performTextReplacement(string(R.string.field_camera).lowercase())
        scenario.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_camera)) }
        compose.onNodeWithContentDescription(string(R.string.action_clear)).performClick()
        compose.waitForIdle()
        assertTrue("the search goes on", exists(string(R.string.section_power)))
        search.assertIsNotFocused()
    }

    /** Types into the search as by touch: a tap puts the focus in the field, which nothing else can have then. */
    private fun searchByTouch() {
        openSquoosh()
        search.performClick()
        search.performTextReplacement(string(R.string.field_camera).lowercase())
        search.assertIsFocused()
    }

    /** R2.3: Clear goes on with the search, so typing does too. */
    @Test
    fun clearWhileTypingKeepsTheFieldsFocus() {
        searchByTouch()
        compose.onNodeWithContentDescription(string(R.string.action_clear)).performClick()
        compose.waitForIdle()
        search.assertIsFocused()
    }

    /** R2.3: Back ends the search, and with the field's focus the on-screen keyboard goes too. */
    @Test
    fun backWhileTypingLeavesTheSearch() {
        searchByTouch()
        back()
        assertTrue("the search goes on", exists(string(R.string.section_power)))
        search.assertIsNotFocused()
    }

    /** R2.3: saving with something to fix in another category opens that category, where the setting says what is wrong. */
    @Test
    fun saveOpensTheCategoryToFix() {
        val broken = TestApps.squoosh.copy(profile = TestApps.squoosh.profile.copy(minWindowDp = WindowSize(5000, 5000)))
        runBlocking { TestApps.app.container.store.save(broken, emptyMap()) }
        openSquoosh(R.string.section_permissions)
        camera().performScrollTo().performClick()
        compose.onNode(hasClickAction() and hasText(string(R.string.action_save))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_window_min)) }
        assertTrue(exists(string(R.string.fix_settings_first)))
        back()
        assertTrue("Back doesn't go to the categories", exists(string(R.string.section_general)))
    }

    /**
     * R3.3: Site layout offers Desktop and Mobile only. Squoosh is stored with Auto; on this phone-sized
     * window (420 dp) it shows Mobile, the layout Auto picks here, with nothing to save.
     */
    @Test
    fun siteLayoutShowsThisDevicesLayoutInPlaceOfAuto() {
        openSquoosh(R.string.section_page)
        compose.onNode(hasText(string(R.string.field_user_agent))).performScrollTo()
        assertTrue(exists(string(R.string.ua_mobile_detail)))
        compose.onNode(hasClickAction() and hasText(string(R.string.ua_mobile))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.ua_desktop)) }
        assertFalse("Auto is offered", exists("Auto"))
        assertFalse("showing the layout made a change", saveShown)
    }

    /** R3.3, T6.19: Ad blocking is a choice in Blocking, Off by default, its summary naming the level. */
    @Test
    fun adBlockingIsAChoiceThatStartsOff() {
        openSquoosh(R.string.section_blocking)
        compose.onNode(hasText(string(R.string.field_ad_blocking))).performScrollTo()
        assertTrue(exists(string(R.string.ad_blocking_off_detail)))
        compose.onNode(hasClickAction() and hasText(string(R.string.ad_blocking_off))).performClick()
        compose.onNode(hasText(string(R.string.ad_blocking_strict))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.ad_blocking_strict_detail)) }
        assertTrue("the change waits for Save", saveShown)
    }

    /**
     * R3.3, T5.12: with a mouse connected an app with no choice stored shows Pull to refresh off, with
     * nothing to save. The mouse goes in through Android's own hidden builder, as Robolectric's input
     * shadow has no way to give a device its sources.
     */
    @Test
    fun pullToRefreshIsOffWithAMouse() {
        val builder = Class.forName("android.view.InputDevice\$Builder")
        val device = builder.getConstructor().newInstance().let {
            builder.getMethod("setId", Int::class.java).invoke(it, MOUSE_ID)
            builder.getMethod("setName", String::class.java).invoke(it, "Test mouse")
            builder.getMethod("setSources", Int::class.java).invoke(it, InputDevice.SOURCE_MOUSE)
            builder.getMethod("setEnabled", Boolean::class.java).invoke(it, true)
            builder.getMethod("setExternal", Boolean::class.java).invoke(it, true)
            builder.getMethod("build").invoke(it) as InputDevice
        }
        val input = RuntimeEnvironment.getApplication().getSystemService(InputManager::class.java)
        shadowOf(input).addInputDevice(device)
        try {
            openSquoosh(R.string.section_page)
            switch(R.string.field_pull_to_refresh).performScrollTo().assertIsOff()
            assertFalse("showing the default made a change", saveShown)
        } finally {
            shadowOf(input).removeInputDevice(MOUSE_ID)
        }
    }

    /**
     * R1.6, R3.3, T8.5: Stay connected is a switch in Power, off by default; Pause when the screen is
     * off, on, is greyed out until it is on, and says so.
     */
    @Test
    fun pauseWhenTheScreenIsOffWaitsForStayConnected() {
        openSquoosh(R.string.section_power)
        val stay = switch(R.string.field_stay_connected)
        val pause = switch(R.string.field_pause_screen_off)
        val tops = listOf(R.string.field_stay_connected, R.string.field_pause_screen_off, R.string.field_pause_power_save)
            .map { label -> compose.onNode(hasText(string(label))).getUnclippedBoundsInRoot().top }
        assertEquals("the order of Power's switches", tops.sorted(), tops)
        stay.performScrollTo().assertIsOff()
        assertTrue(exists(string(R.string.field_stay_connected_detail)))
        pause.performScrollTo().assertIsOn().assertIsNotEnabled()
        assertTrue(exists(string(R.string.field_pause_screen_off_needs)))
        stay.performClick()
        stay.assertIsOn()
        pause.assertIsEnabled()
        assertTrue(exists(string(R.string.field_pause_screen_off_detail)))
        assertFalse(exists(string(R.string.field_pause_screen_off_needs)))
        assertTrue("the change waits for Save", saveShown)
    }

    /** R1.6: Custom header color is greyed out unless Header color is Custom, and says what to set. */
    @Test
    fun customHeaderColorSaysWhatToSetAbove() {
        openSquoosh(R.string.section_page)
        compose.onNode(hasText(string(R.string.field_custom_header))).performScrollTo()
        assertTrue(exists(string(R.string.field_custom_header_needs)))
        val tops = listOf(R.string.field_custom_header, R.string.field_dark_mode).map { compose.onNode(hasText(string(it))).getUnclippedBoundsInRoot().top }
        assertTrue("Dark mode isn't after it", tops[1] > tops[0])
    }

    /**
     * R2.3, R3.3: the switches of an app that never set them, in the order of their page. Each shows its default with
     * nothing to save, a change waits for Save, and undoing it by hand takes Save away again: nothing differs from the
     * saved app. Pull to refresh is on with touch alone (T5.12).
     */
    @Test
    fun eachSwitchShowsItsDefaultAndAChangeWaitsForSave() {
        openSquoosh()
        fun check(category: Int, vararg switches: Triple<Int, Int, Boolean>) {
            compose.openCategory(category)
            for ((label, detail, on) in switches) {
                val item = switch(label)
                fun assertOn(on: Boolean) = if (on) item.assertIsOn() else item.assertIsOff()
                item.performScrollTo()
                assertOn(on)
                assertTrue(string(detail), exists(string(detail)))
                assertFalse("showing ${string(label)} made a change", saveShown)
                item.performClick()
                assertOn(!on)
                assertTrue("${string(label)} doesn't wait for Save", saveShown)
                item.performClick()
                assertOn(on)
                // Pull to refresh was the device's default before, and is a choice of its own now.
                if (label == R.string.field_pull_to_refresh) compose.onNode(button(R.string.action_discard)).performClick()
                compose.waitUntil(LOAD_TIMEOUT_MS) { !saveShown }
            }
            val tops = switches.map { (label) -> switch(label).getUnclippedBoundsInRoot().top }
            assertEquals("their order", tops.sorted(), tops)
            back()
        }
        check(
            R.string.section_page,
            Triple(R.string.field_dark_mode, R.string.field_dark_mode_detail, false),
            Triple(R.string.field_pull_to_refresh, R.string.field_pull_to_refresh_detail, true),
        )
        check(R.string.section_blocking, Triple(R.string.field_app_banners, R.string.field_app_banners_detail, false))
        check(R.string.section_permissions, Triple(R.string.field_camera, R.string.field_camera_detail, false))
    }

    /**
     * R3.3, T5.10: Hidden elements, last in Blocking, counts what the app hides, lists it, and Show
     * again takes one off, a change that waits for Save.
     */
    @Test
    fun hiddenElementsCanBeShownAgain() {
        val hidden = listOf(HiddenElement("#banner", "Banner"), HiddenElement(".promo", "Promo"))
        runBlocking { TestApps.app.container.store.save(TestApps.squoosh.copy(profile = TestApps.squoosh.profile.copy(hiddenElements = hidden)), emptyMap()) }
        openSquoosh(R.string.section_blocking)
        compose.onNode(hasText(string(R.string.field_hidden_elements))).performScrollTo()
        assertTrue(exists(TestApps.app.resources.getQuantityString(R.plurals.hidden_elements_count, 2, 2)))
        compose.onNode(hasClickAction() and hasText(string(R.string.field_hidden_elements))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists("Banner") }
        assertTrue(exists("Promo"))

        compose.onNodeWithContentDescription(string(R.string.hidden_elements_show_again_named, "Banner")).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { !exists("Banner") }
        assertTrue(exists("Promo"))
        compose.onNode(hasClickAction() and hasText(string(R.string.action_done))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(TestApps.app.resources.getQuantityString(R.plurals.hidden_elements_count, 1, 1)) }
        assertTrue("the change waits for Save", saveShown)
    }

    /** The arrangement that Save would store, by what each item's handle or button is heard as. */
    private fun menuItem(label: Int, item: MenuAction) = compose.onNode(hasClickAction() and hasContentDescription(TestApps.app.getString(label, string(item.label))))

    /** The lines of the menu from the top, by what their handles are heard as. */
    private fun menuOrder(): List<String> {
        val move = string(MenuText.site_menu_move_named, "")
        return compose.onAllNodes(hasClickAction() and hasContentDescription(move, substring = true)).fetchSemanticsNodes().sortedBy { it.positionInRoot.y }
            .map { it.config[SemanticsProperties.ContentDescription].first().removePrefix(move) }
    }

    private fun dragLine(name: String, by: Dp) {
        compose.onNode(hasClickAction() and hasContentDescription(string(MenuText.site_menu_move_named, name))).performScrollTo().performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(0f, by.toPx() / 20)) }
            up()
        }
        compose.waitForIdle()
    }

    private fun select(label: Int) = compose.onNode(button(label)).performClick()

    /** R3.3, T5.13: a menu for each kind of press, whose lines are dragged, moved and taken out; Reset undoes that for the one in view, and all wait for Save. */
    @Test
    fun theAppsMenusCanBeArranged() {
        openSquoosh(R.string.section_menu)
        val names = { actions: List<Any> -> actions.map { if (it is MenuAction) string(it.label) else it as String } }
        val line = string(MenuText.site_menu_separator)
        val ofALink = names(listOf(MenuAction.COPY_LINK, MenuAction.OPEN_LINK, line, MenuAction.HIDE_ELEMENT, MenuAction.APP_OPTIONS))
        val ofNothing = names(listOf(MenuAction.NAVIGATION, MenuAction.SHARE_PAGE, MenuAction.HIDE_ELEMENT, MenuAction.APP_OPTIONS))
        assertEquals("the menu it opens with", ofNothing, menuOrder())
        select(MenuText.site_menu_press_link)
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == ofALink }
        dragLine(string(MenuAction.HIDE_ELEMENT.label), (-200).dp)
        assertEquals(listOf(ofALink[3]) + ofALink.take(3) + ofALink[4], menuOrder())
        assertTrue("the change waits for Save", saveShown)
        assertTrue("Settings can leave", shown(hasContentDescription(string(MenuText.site_menu_always))))
        menuItem(MenuText.site_menu_remove_named, MenuAction.OPEN_LINK).performClick()
        menuItem(MenuText.site_menu_move_named, MenuAction.COPY_LINK).performClick()
        select(MenuText.site_menu_move_up)
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == names(listOf(MenuAction.COPY_LINK, MenuAction.HIDE_ELEMENT, line, MenuAction.APP_OPTIONS)) }

        select(MenuText.site_menu_press_empty)
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == ofNothing }
        val reset = compose.onNode(hasClickAction() and hasContentDescription(string(MenuText.site_action_reset)))
        reset.assertIsNotEnabled()
        select(MenuText.site_menu_press_link)
        reset.performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == ofALink }
        assertFalse("something is left to save", saveShown)
    }

    /** T5.13: a new submenu opens, takes what is added or dropped on it, and gives it back when it goes. */
    @Test
    fun aMenuCanHaveSubmenus() {
        openSquoosh(R.string.section_menu)
        select(MenuText.site_menu_add)
        select(MenuText.site_menu_submenu)
        compose.onNode(button(R.string.action_ok)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Tools")
        select(R.string.action_ok)
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_submenu_empty)) }
        select(MenuText.site_menu_add)
        compose.onNode(button(MenuText.site_menu_submenu)).assertDoesNotExist()
        compose.onNode(button(MenuAction.PRINT.label)).performScrollTo().performClick()
        // Back to the submenu, then to the page.
        back()
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == listOf(string(MenuAction.PRINT.label)) }
        assertTrue("no Discard, Add and Save", listOf(R.string.action_discard, MenuText.site_menu_add, R.string.action_save).all { shown(button(it)) })
        back()
        val count = { n: Int -> TestApps.app.resources.getQuantityString(MenuPlurals.site_menu_submenu_items, n, n) }
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(count(1)) }

        // Hide element is right above the submenu: half a row down, after what it takes to start a drag, it is over its middle.
        dragLine(string(MenuAction.HIDE_ELEMENT.label), 50.dp)
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(count(2)) }
        assertFalse(string(MenuAction.HIDE_ELEMENT.label) in menuOrder())
        compose.onNodeWithContentDescription(string(MenuText.site_menu_remove_named, "Tools")).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder().drop(2) == listOf(MenuAction.PRINT, MenuAction.HIDE_ELEMENT, MenuAction.APP_OPTIONS).map { string(it.label) } }
    }

    /** What the app sends, with Squoosh's page open or not. */
    private fun arrangeLink(vararg lines: MenuEntry) {
        val menu = MenuLayout().with(MenuPress.LINK, PressMenu(lines.toList() + MenuEntry(MenuAction.APP_OPTIONS)))
        runBlocking { TestApps.app.container.store.update(TestApps.squoosh.appId) { it.copy(profile = it.profile.copy(menu = menu)) } }
        compose.waitForIdle()
    }

    /** T5.13: an item only another version or a missing plugin has is told, and can be moved and taken out. */
    @Test
    fun anUnavailableItemHasALine() {
        arrangeLink(MenuEntry(MenuAction.COPY_LINK), MenuEntry("qr/show"))
        openSquoosh(R.string.section_menu)
        select(MenuText.site_menu_press_link)
        val name = string(MenuText.site_menu_unavailable)
        compose.onNodeWithContentDescription(string(MenuText.site_menu_move_named, name)).performClick()
        select(MenuText.site_menu_move_up)
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder().first() == name }
        compose.onNodeWithContentDescription(string(MenuText.site_menu_remove_named, name)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == listOf(MenuAction.COPY_LINK, MenuAction.APP_OPTIONS).map { string(it.label) } }
    }

    /** R11.9: the page of a submenu closes when the app puts another one in its place, as it isn't the one the user is arranging. */
    @Test
    fun aSubmenuTheAppReplacedCloses() {
        arrangeLink(MenuEntry.submenu("Tools", listOf(MenuEntry(MenuAction.PRINT))))
        openSquoosh(R.string.section_menu)
        select(MenuText.site_menu_press_link)
        compose.onNode(hasClickAction() and hasText("Tools")).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == listOf(string(MenuAction.PRINT.label)) }
        arrangeLink(MenuEntry.submenu("Other", listOf(MenuEntry(MenuAction.RELOAD))))
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists("Other") && exists(string(MenuText.site_menu_press_empty)) }
    }

    /** T5.13: a double click on what goes to another page counts once, though the page is there until the other is in its place. */
    @Test
    fun aDoubleClickAddsOneSeparatorAndOpensOnePage() {
        arrangeLink(MenuEntry.submenu("Tools", listOf(MenuEntry(MenuAction.PRINT))))
        openSquoosh(R.string.section_menu)
        select(MenuText.site_menu_press_link)
        fun twice(node: SemanticsNodeInteraction) {
            node.performTouchInput {
                click()
                click()
            }
            compose.waitForIdle()
        }
        twice(compose.onNode(hasClickAction() and hasText("Tools")))
        select(MenuText.site_menu_add)
        twice(compose.onNode(button(MenuText.site_menu_separator)))
        val line = string(MenuText.site_menu_separator)
        compose.waitUntil(LOAD_TIMEOUT_MS) { menuOrder() == listOf(string(MenuAction.PRINT.label), line) }
        back()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_press_empty)) && menuOrder().last() == string(MenuAction.APP_OPTIONS.label) }
    }

    /** T5.13: a line held still near the end of what is in sight keeps scrolling the page. */
    @Test
    fun aLineHeldAtTheEndKeepsScrolling() {
        arrangeLink(MenuEntry(MenuAction.COPY_LINK), *Array(40) { MenuEntry.separator })
        openSquoosh(R.string.section_menu)
        select(MenuText.site_menu_press_link)
        val handle = compose.onNode(hasClickAction() and hasContentDescription(string(MenuText.site_menu_move_named, string(MenuAction.COPY_LINK.label))))
        val start = handle.fetchSemanticsNode().boundsInRoot
        val end = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom - 1
        // Compose isn't idle as long as it scrolls.
        compose.mainClock.autoAdvance = false
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, 30f))
            moveBy(Offset(0f, end - start.center.y - 30f))
        }
        val place = { menuOrder().indexOf(string(MenuAction.COPY_LINK.label)) }
        val before = place()
        compose.mainClock.advanceTimeBy(3_000)
        val now = place()
        assertTrue("from $before to $now", now > before + 10)
        handle.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        // It scrolls until the finger is up, which can pass one more line.
        compose.waitUntil(LOAD_TIMEOUT_MS) { place() in now..now + 1 }
    }

    /** T5.13: what counts for all menus is behind the button of the page's title. */
    @Test
    fun theMenusLooksAreOnTheirOwnPage() {
        openSquoosh(R.string.section_menu)
        compose.onNodeWithContentDescription(string(MenuText.site_menu_page_settings)).performClick()
        compose.onNode(button(MenuText.site_menu_icons)).assertIsOn().performClick().assertIsOff()
        select(MenuText.site_menu_widget_colors)
        compose.onNode(button(MenuText.site_menu_widget_colors_tonal) and hasAnyAncestor(isPopup())).performClick()
        assertTrue("the change waits for Save", saveShown)
        assertFalse("Add has nothing to do here", shown(button(MenuText.site_menu_add)))
        back()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_press_empty)) }
    }

    /** R2.3, T5.13: a new submenu that is discarded takes its page with it, and a search leads to the menus' page. */
    @Test
    fun aDiscardedSubmenusPageClosesAndSearchLeadsToMenu() {
        openSquoosh()
        compose.onNode(hasSetTextAction()).performTextInput(string(R.string.section_menu))
        compose.waitUntil(LOAD_TIMEOUT_MS) { !exists(string(R.string.section_general)) }
        assertFalse("the menus are among what was found", exists(string(MenuText.site_menu_press_empty)))
        compose.onNode(button(R.string.section_menu) and !hasSetTextAction()).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_press_empty)) }
        select(MenuText.site_menu_add)
        select(MenuText.site_menu_submenu)
        compose.onNode(hasSetTextAction()).performTextInput("Tools")
        select(R.string.action_ok)
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_submenu_empty)) }
        scenario.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_submenu_empty)) }
        select(R.string.action_discard)
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(MenuText.site_menu_press_empty)) && !exists("Tools") }
    }

    /**
     * R3.3: Show all again, in sight however many there are, asks nothing; the page says what it did, and Undo hides them
     * all again.
     */
    @Test
    fun showAllAgainCanBeUndone() {
        val hidden = listOf(HiddenElement("#banner", "Banner")) + (1..30).map { HiddenElement("#e$it", "Element $it") }
        runBlocking { TestApps.app.container.store.save(TestApps.squoosh.copy(profile = TestApps.squoosh.profile.copy(hiddenElements = hidden)), emptyMap()) }
        openSquoosh(R.string.section_blocking)
        compose.onNode(hasText(string(R.string.field_hidden_elements))).performScrollTo()
        compose.onNode(button(R.string.field_hidden_elements)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists("Banner") }
        compose.onNode(hasText("Element 30")).assertIsNotDisplayed()
        compose.onNode(button(R.string.hidden_elements_show_all)).assertIsDisplayed().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.hidden_elements_shown)) }
        assertTrue("the dialog covers what is said", !exists("Banner") && !exists(string(R.string.hidden_elements_empty)))
        assertTrue(exists(string(R.string.hidden_elements_none)))
        assertTrue("the change waits for Save", saveShown)
        compose.onNode(button(R.string.action_undo)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(TestApps.app.resources.getQuantityString(R.plurals.hidden_elements_count, hidden.size, hidden.size)) }
        assertFalse("something is left to save", saveShown)
    }

    /**
     * R3.3: Hidden elements is the last item of Blocking; with nothing hidden, it says
     * None and its dialog says how to hide something in the app, or how to get Hide element back in its menu (T5.13).
     */
    @Test
    fun withNothingHiddenTheItemSaysHowToHide() {
        openSquoosh(R.string.section_blocking)
        compose.onNode(hasText(string(R.string.field_hidden_elements))).performScrollTo()
        val top = { text: String -> compose.onNode(hasText(text)).getUnclippedBoundsInRoot().top }
        val item = top(string(R.string.field_hidden_elements))
        assertTrue("not after Hide app banners", item > top(string(R.string.field_app_banners)))
        assertTrue(exists(string(R.string.hidden_elements_none)))
        compose.onNode(hasClickAction() and hasText(string(R.string.field_hidden_elements))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.hidden_elements_empty)) }
        assertFalse("Show all again with nothing hidden", exists(string(R.string.hidden_elements_show_all)))
        compose.onNode(hasClickAction() and hasText(string(R.string.action_done))).performClick()
        assertFalse("opening the item made a change", saveShown)

        back()
        compose.openCategory(R.string.section_menu)
        listOf(MenuText.site_menu_press_link, MenuText.site_menu_press_image, MenuText.site_menu_press_empty).forEach {
            select(it)
            menuItem(MenuText.site_menu_remove_named, MenuAction.HIDE_ELEMENT).performClick()
        }
        back()
        compose.openCategory(R.string.section_blocking)
        compose.onNode(button(R.string.field_hidden_elements)).performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.hidden_elements_empty_not_in_menu)) }
    }

    /** R2.3, R11.10: a change that needs a rebuild asks first; Cancel keeps the change unsaved. */
    @Test
    @Category(NeedsBuilder::class)
    fun saveAsksBeforeARebuild() {
        openSquoosh(R.string.section_permissions)
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
        compose.onNode(hasClickAction() and hasText(string(R.string.action_save))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.rebuild_title, "Squoosh")) }
        assertTrue(exists(string(R.string.rebuild_text, "Squoosh")))

        compose.onNode(hasClickAction() and hasText(string(R.string.action_cancel))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { !exists(string(R.string.rebuild_title, "Squoosh")) }
        camera().assertIsOn()
        assertTrue("the change is still unsaved", saveShown)
    }

    /**
     * R1.3, R2.3: Save floats at the bottom once something is changed, with one pane and beside the list, and the
     * form ends above the 40 dp fade over it.
     */
    @Test
    fun saveFloatsAtTheBottomAndTheFormScrollsClearOfItsFade() = assertSaveFloats()

    @Test
    @Config(qualifiers = "w1280dp-h900dp")
    fun besideTheListSaveFloatsAtTheBottomToo() = assertSaveFloats()

    private fun assertSaveFloats() {
        openSquoosh(R.string.section_permissions)
        assertFalse("no Save before a change", saveShown)
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
        val save = compose.onNode(hasClickAction() and hasText(string(R.string.action_save))).getUnclippedBoundsInRoot()
        assertTrue("Save at $save isn't at the bottom", save.bottom.value in 900f - 40f..900f - 16f)
        // The form is the page with the Camera switch; the list behind it scrolls too.
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(string(R.string.field_camera)))).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()
        val last = compose.onNode(hasText(string(R.string.field_location)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)).getUnclippedBoundsInRoot()
        assertTrue("the last setting at $last is under the fade over Save at $save", save.top - last.bottom >= 40.dp)
    }

    /** The switch item [label]. */
    private fun switch(label: Int) = compose.onNode(hasText(string(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))

    private fun camera() = switch(R.string.field_camera)

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L

        /** The test mouse's input device id: positive, so Android counts it as a real device. */
        const val MOUSE_ID = 42
    }
}
