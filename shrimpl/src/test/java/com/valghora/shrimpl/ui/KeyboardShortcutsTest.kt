package com.valghora.shrimpl.ui

import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.awaitInstalledState
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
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
import org.robolectric.annotation.Config

/** docs/SHRIMPL_SPEC.md R1.1: Ctrl+F and Ctrl+S on an app's edit page, and the Menu key and Shift+F10 on an app of My Apps. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class KeyboardShortcutsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ShrimplActivity>

    @Before
    fun setUp() {
        TestApps.save()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
    }

    @After
    fun tearDown() = scenario.close()

    private fun key(code: Int, meta: Int = 0, action: Int = KeyEvent.ACTION_DOWN) = KeyEvent(0, 0, action, code, 0, meta)

    /** Whether the window took Ctrl and [code]. */
    private fun ctrl(code: Int): Boolean {
        var taken = false
        scenario.onActivity { taken = it.onKeyShortcut(code, key(code, KeyEvent.META_CTRL_ON)) }
        compose.waitForIdle()
        return taken
    }

    private fun press(code: Int, meta: Int = 0) {
        scenario.onActivity { TestApps.press(it.window, key(code, meta), key(code, meta, KeyEvent.ACTION_UP)) }
        compose.waitForIdle()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun options(name: String) = compose.onNode(hasContentDescription(string(R.string.action_app_options, name)))

    private fun openSquoosh() {
        options("Squoosh").performClick()
        compose.onNode(hasClickAction() and hasText(string(R.string.action_edit))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(hasText(string(R.string.section_general))) }
        compose.waitForIdle()
    }

    private val search get() = compose.onNode(hasSetTextAction())

    @Test
    fun ctrlFGoesToTheSearchOfAnAppsSettings() {
        assertFalse("My Apps has no search", ctrl(KeyEvent.KEYCODE_F))
        openSquoosh()
        assertTrue(ctrl(KeyEvent.KEYCODE_F))
        search.assertIsFocused()
        // From a category's settings too, which have no search of their own.
        compose.openCategory(R.string.section_permissions)
        assertTrue(ctrl(KeyEvent.KEYCODE_F))
        search.assertIsFocused()
        assertTrue(exists(hasClickAction() and hasText(string(R.string.section_general))))
    }

    @Test
    fun theSearchButtonIsAMagnifierUntilThereIsSomethingToClear() {
        openSquoosh()
        compose.onNode(hasContentDescription(string(R.string.action_search))).assertIsNotEnabled()
        search.performTextReplacement("cam")
        compose.onNode(hasContentDescription(string(R.string.action_clear))).assertIsEnabled()
        assertFalse(exists(hasContentDescription(string(R.string.action_search))))
    }

    /** Squoosh isn't installed, so a change of its app asks before it builds, and a live one is saved at once. */
    @Test
    @Category(NeedsBuilder::class)
    fun ctrlSSavesWhatIsChanged() {
        openSquoosh()
        assertFalse("nothing is changed", ctrl(KeyEvent.KEYCODE_S))
        compose.openCategory(R.string.section_permissions)
        compose.onNode(hasClickAction() and hasText(string(R.string.field_camera))).performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(hasClickAction() and hasText(string(R.string.action_save))) }
        assertTrue(ctrl(KeyEvent.KEYCODE_S))
        assertTrue("Ctrl+S doesn't ask as Save does", exists(hasText(string(R.string.rebuild_title, "Squoosh"))))
    }

    private val inMenu = hasClickAction() and hasAnyAncestor(isPopup())

    /** Opens the menu of the app [from] is of, and with it the app's page. Returns how far down the window it was, in dp. */
    private fun assertMenuOpens(code: Int, meta: Int, from: SemanticsNodeInteraction): Float {
        from.requestFocus().assertIsFocused()
        press(code, meta)
        val top = compose.onAllNodes(inMenu).fetchSemanticsNodes().minOf { it.positionOnScreen.y / it.layoutInfo.density.density }
        compose.onNode(inMenu and hasText(string(R.string.action_edit))).performClick()
        compose.waitForIdle()
        return top
    }

    /** At its ⋮ button, whichever part of the row has the focus. */
    @Test
    @Category(NeedsBuilder::class)
    fun theMenuKeyOpensAnAppsMenu() {
        compose.awaitInstalledState()
        val more = options("Example").getUnclippedBoundsInRoot()
        val top = assertMenuOpens(KeyEvent.KEYCODE_MENU, 0, compose.onNode(hasContentDescription(string(R.string.action_fix_app, "Example"))))
        assertTrue("the menu at $top isn't under the button at $more", top >= more.top.value && top < more.bottom.value + 48)
        assertTrue(exists(isHeading() and hasText("Example")))
    }

    @Test
    fun shiftF10OpensAnAppsMenu() {
        options("Squoosh").requestFocus()
        press(KeyEvent.KEYCODE_F10)
        assertFalse("F10 alone does", exists(inMenu))
        assertMenuOpens(KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON, options("Squoosh"))
        assertTrue(exists(isHeading() and hasText("Squoosh")))
    }

    /** Squoosh isn't installed, so a tap on its tile does nothing, but the keyboard still reaches it and its menu. */
    @Test
    fun aTileWithoutATapHasItsMenuByKeyboard() {
        TestApps.app.container.settings.setHomeLayout(HomeLayout.TILES)
        compose.waitForIdle()
        val tile = compose.onNode(hasText("Squoosh") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused))
        assertMenuOpens(KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON, tile)
        assertTrue(exists(isHeading() and hasText("Squoosh")))
    }

    @Test
    fun theShortcutsHelperListsThemAll() {
        val groups = mutableListOf<KeyboardShortcutGroup>()
        scenario.onActivity { it.onProvideKeyboardShortcuts(groups, null, 0) }
        val listed = groups.flatMap { it.items }.map { it.modifiers to it.keycode }
        assertEquals(
            listOf(KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_S).map { KeyEvent.META_CTRL_ON to it } +
                (KeyEvent.META_SHIFT_ON to KeyEvent.KEYCODE_F10),
            listed,
        )
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L
    }
}
