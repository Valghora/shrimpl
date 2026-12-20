package com.valghora.shrimpl.ui

import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.MainActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * R2.3: changes on an app's settings page wait for Save. They survive the window being recreated
 * (rotation, folding, resizing) and are discarded on leaving the page. Save asks before a rebuild.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class EditChangesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        TestApps.save()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.awaitHome()
    }

    @After
    fun tearDown() = scenario.close()

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private val saveShown get() = compose.onAllNodes(hasClickAction() and hasText(string(R.string.action_save))).fetchSemanticsNodes().isNotEmpty()

    private fun openSquoosh() {
        compose.onNodeWithContentDescription(string(R.string.action_app_options, "Squoosh")).performClick()
        compose.onNodeWithText(string(R.string.action_edit)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_name)) }
    }

    @Test
    fun changesSurviveRecreationAndAreDiscardedOnLeaving() {
        openSquoosh()
        camera().assertIsOff()
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }

        scenario.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_name)) }
        camera().assertIsOn()
        assertTrue("Save still offered after recreation", saveShown)

        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.awaitHome()
        openSquoosh()
        camera().assertIsOff()
        assertFalse("nothing left to save", saveShown)
    }

    /**
     * R3.3: Site layout offers Desktop and Mobile only. Squoosh is stored with Auto; on this phone-sized
     * window (420 dp) it shows Mobile, the layout Auto picks here, with nothing to save.
     */
    @Test
    fun siteLayoutShowsThisDevicesLayoutInPlaceOfAuto() {
        openSquoosh()
        compose.onNode(hasText(string(R.string.field_user_agent))).performScrollTo()
        assertTrue(exists(string(R.string.ua_mobile_detail)))
        compose.onNode(hasClickAction() and hasText(string(R.string.ua_mobile))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.ua_desktop)) }
        assertFalse("Auto is offered", exists("Auto"))
        assertFalse("showing the layout made a change", saveShown)
    }

    /** R3.3, T6.19: Ad blocking is a choice in Behavior, Off by default, its summary naming the level. */
    @Test
    fun adBlockingIsAChoiceThatStartsOff() {
        openSquoosh()
        compose.onNode(hasText(string(R.string.field_ad_blocking))).performScrollTo()
        assertTrue(exists(string(R.string.ad_blocking_off_detail)))
        compose.onNode(hasClickAction() and hasText(string(R.string.ad_blocking_off))).performClick()
        compose.onNode(hasText(string(R.string.ad_blocking_strict))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.ad_blocking_strict_detail)) }
        assertTrue("the change waits for Save", saveShown)
    }

    /** R3.3, T6.22: Hide app banners is a switch in Behavior, off by default, and turning it on waits for Save. */
    @Test
    fun hideAppBannersStartsOff() {
        openSquoosh()
        val banners = compose.onNode(hasText(string(R.string.field_app_banners)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))
        banners.performScrollTo().assertIsOff()
        assertTrue(exists(string(R.string.field_app_banners_detail)))
        banners.performClick()
        banners.assertIsOn()
        assertTrue("the change waits for Save", saveShown)
    }

    /**
     * R3.3, T5.12: Pull to refresh is a switch in Behavior. Squoosh has no choice stored, so with touch
     * alone it shows on, with nothing to save; turning it off waits for Save.
     */
    @Test
    fun pullToRefreshIsOnWithTouchAlone() {
        openSquoosh()
        pullToRefresh().performScrollTo().assertIsOn()
        assertTrue(exists(string(R.string.field_pull_to_refresh_detail)))
        assertFalse("showing the device's default made a change", saveShown)
        pullToRefresh().performClick()
        pullToRefresh().assertIsOff()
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
            openSquoosh()
            pullToRefresh().performScrollTo().assertIsOff()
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
        openSquoosh()
        val toggle = { label: Int -> compose.onNode(hasText(string(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)) }
        val stay = toggle(R.string.field_stay_connected)
        val pause = toggle(R.string.field_pause_screen_off)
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

    /** R3.3: the icon options are in Identity, after Domains and before Appearance; there is no Icon section. */
    @Test
    fun theIconIsPartOfIdentity() {
        openSquoosh()
        val website = compose.onAllNodes(hasText(string(R.string.icon_option_website))).onFirst()
        website.performScrollTo()
        val top = { text: String -> compose.onAllNodes(hasText(text)).onFirst().getUnclippedBoundsInRoot().top }
        val tiles = top(string(R.string.icon_option_website))
        assertTrue("not after Domains", tiles > top(string(R.string.field_domains)))
        assertTrue("not before Appearance", tiles < top(string(R.string.section_appearance)))
        assertFalse("an Icon section remains", exists("Icon"))
    }

    /**
     * R3.3: Power follows Behavior and holds Stay connected, Pause when the screen is off and Pause in
     * battery saver, in that order, before Window.
     */
    @Test
    fun powerFollowsBehaviorWithItsThreeSwitches() {
        openSquoosh()
        compose.onNode(hasText(string(R.string.section_power))).performScrollTo()
        val tops = listOf(
            R.string.field_app_banners, R.string.section_power, R.string.field_stay_connected,
            R.string.field_pause_screen_off, R.string.field_pause_power_save, R.string.section_window,
        ).map { label -> string(label) to compose.onNode(hasText(string(label))).getUnclippedBoundsInRoot().top }
        tops.zipWithNext().forEach { (above, below) -> assertTrue("${above.first} not above ${below.first}", above.second < below.second) }
        compose.onNode(hasText(string(R.string.section_power)) and isHeading()).assertExists()
    }

    /** R1.6: Custom header color is greyed out unless Header color is Custom, and says what to set. */
    @Test
    fun customHeaderColorSaysWhatToSetAbove() {
        openSquoosh()
        compose.onNode(hasText(string(R.string.field_custom_header))).performScrollTo()
        assertTrue(exists(string(R.string.field_custom_header_needs)))
    }

    /**
     * R3.3, T6.21: Dark mode, in Appearance between Custom header color and Hidden elements, is off for an
     * app that never set it, and turning it on waits for Save.
     */
    @Test
    fun darkModeStartsOff() {
        openSquoosh()
        darkMode().performScrollTo().assertIsOff()
        val top = { text: String -> compose.onNode(hasText(text)).getUnclippedBoundsInRoot().top }
        val item = top(string(R.string.field_dark_mode))
        assertTrue("not after Custom header color", item > top(string(R.string.field_custom_header)))
        assertTrue("not before Hidden elements", item < top(string(R.string.field_hidden_elements)))
        assertTrue(exists(string(R.string.field_dark_mode_detail)))
        darkMode().performClick()
        darkMode().assertIsOn()
        assertTrue("the change waits for Save", saveShown)
    }

    /**
     * R3.3, T5.10: Hidden elements, last in Appearance, counts what the app hides, lists it, and Show
     * again takes one off, a change that waits for Save.
     */
    @Test
    fun hiddenElementsCanBeShownAgain() {
        val hidden = listOf(HiddenElement("#banner", "Banner"), HiddenElement(".promo", "Promo"))
        runBlocking { TestApps.app.container.store.save(TestApps.squoosh.copy(profile = TestApps.squoosh.profile.copy(hiddenElements = hidden)), emptyMap()) }
        openSquoosh()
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

    /**
     * R3.3: Hidden elements is the last item of Appearance, before Behavior; with nothing hidden, it says
     * None and its dialog says how to hide something in the app.
     */
    @Test
    fun withNothingHiddenTheItemSaysHowToHide() {
        openSquoosh()
        compose.onNode(hasText(string(R.string.field_hidden_elements))).performScrollTo()
        val top = { text: String -> compose.onNode(hasText(text)).getUnclippedBoundsInRoot().top }
        val item = top(string(R.string.field_hidden_elements))
        assertTrue("not after Custom header color", item > top(string(R.string.field_custom_header)))
        assertTrue("not before Behavior", item < top(string(R.string.section_browser)))
        assertTrue(exists(string(R.string.hidden_elements_none)))
        compose.onNode(hasClickAction() and hasText(string(R.string.field_hidden_elements))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.hidden_elements_empty)) }
        assertFalse("Show all again with nothing hidden", exists(string(R.string.hidden_elements_show_all)))
        compose.onNode(hasClickAction() and hasText(string(R.string.action_done))).performClick()
        assertFalse("opening the item made a change", saveShown)
    }

    /** R2.3, R11.10: a change that needs a rebuild asks first; Cancel keeps the change unsaved. */
    @Test
    fun saveAsksBeforeARebuild() {
        openSquoosh()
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

    /** R2.3: Save appears in the top bar, above the form, once something is changed. */
    @Test
    fun saveAppearsInTheTopBar() {
        openSquoosh()
        assertFalse("no Save before a change", saveShown)
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
        val save = compose.onNode(hasClickAction() and hasText(string(R.string.action_save))).fetchSemanticsNode().boundsInRoot
        // The page title: the topmost visible "Squoosh" (the list behind the page lays out at zero size).
        val title = compose.onAllNodes(hasText("Squoosh")).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.height > 0f }.minBy { it.top }
        assertTrue("on the title's line", save.top < title.bottom && save.bottom > title.top)
    }

    /** R2.3: undoing a change by hand takes Save away again: nothing differs from the saved app. */
    @Test
    fun undoingAChangeHidesSave() {
        openSquoosh()
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
        camera().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { !saveShown }
        camera().assertIsOff()
    }

    /** The Dark mode switch item. */
    private fun darkMode() = compose.onNode(hasText(string(R.string.field_dark_mode)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))

    /** The Pull to refresh switch item. */
    private fun pullToRefresh() = compose.onNode(hasText(string(R.string.field_pull_to_refresh)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))

    /** The Camera permission switch item. */
    private fun camera() = compose.onNode(hasText(string(R.string.field_camera)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L

        /** The test mouse's input device id: positive, so Android counts it as a real device. */
        const val MOUSE_ID = 42
    }
}
