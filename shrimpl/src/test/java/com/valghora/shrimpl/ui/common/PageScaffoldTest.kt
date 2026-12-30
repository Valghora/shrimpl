package com.valghora.shrimpl.ui.common

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What floats over a page (docs/SHRIMPL_SPEC.md R1.3, R1.7): its last setting and the one with keyboard focus stay clear of
 * a message, both stay above the on-screen keyboard, and focus stays on the page when a message goes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w420dp-h900dp")
class PageScaffoldTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ComponentActivity>

    private val messages = MessageState()

    @After
    fun tearDown() = scenario.close()

    /** There is nothing left to do with the page's buttons, so they go. */
    private var done by mutableStateOf(false)
    private var presses = 0
    private var filled = false

    /** A page of twenty items of 100 dp, each to select, with two buttons, of which tests use the last, or without, and beside a list if [inPane]. */
    private fun show(button: Boolean, inPane: Boolean = false) {
        // Settings take keyboard focus only out of touch mode, which a window is in from its start.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                ShrimplTheme(ThemeSetting.DARK) {
                    Row {
                        if (inPane) TextButton(onClick = {}, Modifier.width(300.dp)) { Text(LIST) }
                        CompositionLocalProvider(LocalInPane provides inPane) {
                            PageScaffold(messages, topBar = {}, buttons = { ActionButtons(Unit.takeIf { button && !done }) { Buttons() } }) {
                                FormColumnLayout(acts = button) {
                                    repeat(20) { TextButton(onClick = {}, Modifier.fillMaxWidth().height(100.dp).then(if (filled) Modifier.background(ComposeColor.White) else Modifier).testTag("$it")) { Text("Item $it") } }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Buttons() {
        SideActionButton(FIRST_BUTTON, onClick = {})
        ActionButton(BUTTON, Symbols.Check, onClick = { presses++ })
    }

    /** One that goes by itself, after ten seconds. */
    private fun showMessage() = show(AppMessage(Tone.SUCCESS, undo = {}) { MESSAGE })

    private fun show(message: AppMessage) {
        compose.runOnIdle { messages.show(message) }
        settle()
    }

    private fun dismissMessage() {
        compose.runOnIdle { messages.current?.let(messages::dismiss) }
        settle()
    }

    /** How bright the page is [fromEnd] dp from its bottom, away from the buttons. */
    private fun brightness(fromEnd: Int): Int {
        compose.waitForIdle()
        return compose.runOnUiThread {
            val view = WindowInspector.getGlobalWindowViews().last()
            val drawn = createBitmap(view.width, view.height).also { view.draw(Canvas(it)) }
            val density = view.resources.displayMetrics.density
            Color.red(drawn[(24 * density).toInt(), view.height - (fromEnd * density).toInt()])
        }
    }

    /** The items are white here, so the shade under the buttons shows on them as darker. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theButtonsAndTheirShadeFadeTogetherAndTakeNothingWithThem() {
        filled = true
        show(button = true)
        val place = compose.onNodeWithTag("7").getUnclippedBoundsInRoot()
        assertTrue("there is no shade under the buttons", brightness(30) < 100)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { done = true }
        // In steps, as the fade starts with the frame after the change.
        repeat(3) {
            compose.mainClock.advanceTimeBy(80)
            compose.waitForIdle()
        }
        val halfway = brightness(30)
        assertTrue("halfway the shade is as before or gone: $halfway", halfway in 60..240)
        compose.onNodeWithText(BUTTON).assertDoesNotExist()
        compose.onRoot().performTouchInput { click(bottomRight - Offset(60 * density, 36 * density)) }
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals("a button that fades out was selected", 0, presses)
        assertEquals("the shade stayed", 255, brightness(30))
        assertEquals("the page moved as they went", place, compose.onNodeWithTag("7").getUnclippedBoundsInRoot())
        scrollToTheEnd()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("the end has no room for them", 104f, (compose.onRoot().getUnclippedBoundsInRoot().bottom - compose.onNodeWithTag("19").getUnclippedBoundsInRoot().bottom).value, 1f)
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun openKeyboard(open: Boolean = true) {
        val height = if (open) KEYBOARD else 0
        val insets = WindowInsets.Builder().setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height)).setVisible(WindowInsets.Type.ime(), open).build()
        scenario.onActivity { it.window.decorView.dispatchApplyWindowInsets(insets) }
        compose.waitForIdle()
    }

    private fun bounds(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot()

    /** The top of the message's card, whose text is 12 dp under it. */
    private fun cardTop() = bounds(MESSAGE).top - 12.dp

    private fun scrollToTheEnd() {
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()
    }

    private fun assertTheLastItemEndsClear() {
        showMessage()
        scrollToTheEnd()
        val last = compose.onNodeWithTag("19").getUnclippedBoundsInRoot().bottom
        assertTrue("the last item ends at $last, under the message at ${cardTop()}", last <= cardTop())
        val before = last
        dismissMessage()
        assertTrue("the room for the message stays", compose.onNodeWithTag("19").getUnclippedBoundsInRoot().bottom > before)
    }

    @Test
    fun theLastSettingEndsClearOfAMessage() {
        show(button = false)
        assertTheLastItemEndsClear()
    }

    @Test
    fun theLastSettingEndsClearOfAMessageOverAButton() {
        show(button = true)
        showMessage()
        assertTrue("the message is over the button", bounds(MESSAGE).bottom < bounds(BUTTON).top)
        assertTheLastItemEndsClear()
    }

    @Test
    fun whatGetsFocusStopsClearOfAMessage() {
        show(button = false)
        showMessage()
        compose.onNodeWithTag("12").requestFocus().assertIsFocused()
        compose.waitForIdle()
        val item = compose.onNodeWithTag("12").getUnclippedBoundsInRoot()
        assertTrue("what has focus, at $item, is under the message at ${cardTop()}", item.bottom <= cardTop())
    }

    /** Dismiss goes with the message, and the window's first control, in the other pane, would get the focus. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun dismissingAMessageKeepsFocusOnThePage() {
        show(button = false, inPane = true)
        show(AppMessage.error("It failed"))
        val dismiss = compose.onNodeWithText(string(R.string.action_dismiss))
        dismiss.requestFocus().assertIsFocused()
        scenario.onActivity { TestApps.press(it.window, KeyEvent.KEYCODE_ENTER) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        dismiss.assertDoesNotExist()
        val list = bounds(LIST).right.value
        val focused = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals("focus in the list", emptyList<Any>(), focused.filter { it.boundsInRoot.right <= list })
    }

    /** R1.7: one that waits for the user is first on the page, which scrolls there. */
    @Test
    fun aMessageThatStaysIsFirstOnThePage() {
        show(button = true)
        scrollToTheEnd()
        show(AppMessage.error("It failed"))
        val card = compose.onNodeWithText("It failed").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("the message, at $card, is over the first setting", card.bottom + 12.dp <= compose.onNodeWithTag("0").getUnclippedBoundsInRoot().top)
        scrollToTheEnd()
        assertTrue("it covers the end", compose.onNodeWithTag("19").getUnclippedBoundsInRoot().bottom <= bounds(BUTTON).top)
    }

    /** Nothing gets the focus then, so the list has no other reason to move. */
    @Test
    fun whatHasFocusMovesClearOfAMessage() {
        show(button = false)
        val last = compose.onRoot().getUnclippedBoundsInRoot().bottom
        val item = (0..19).last { compose.onNodeWithTag("$it").getUnclippedBoundsInRoot().bottom <= last }.toString()
        compose.onNodeWithTag(item).requestFocus().assertIsFocused()
        showMessage()
        val covered = compose.onNodeWithTag(item).getUnclippedBoundsInRoot()
        assertTrue("what has focus, at $covered, is under the message at ${cardTop()}", covered.bottom <= cardTop())
        dismissMessage()
        scrollToTheEnd()
        val before = compose.onNodeWithTag("19").getUnclippedBoundsInRoot().top
        showMessage()
        val moved = before - compose.onNodeWithTag("19").getUnclippedBoundsInRoot().top
        assertTrue("the page went back to what has focus, out of sight", moved >= 0.dp)
    }

    @Test
    fun whatHasFocusBelowTheWindowStaysThereWhenAMessageComes() {
        show(button = false)
        compose.onNodeWithTag("12").requestFocus().assertIsFocused()
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
        compose.waitForIdle()
        val end = compose.onRoot().getUnclippedBoundsInRoot().bottom
        val before = compose.onNodeWithTag("12").getUnclippedBoundsInRoot().top
        assertTrue("what has focus is in sight", before >= end)
        showMessage()
        assertEquals("the page went on to what has focus", before, compose.onNodeWithTag("12").getUnclippedBoundsInRoot().top)
    }

    /** A phone on its side with the keyboard open: floating, the button and its fade would cover what is typed in. */
    @Test
    @Config(qualifiers = "w915dp-h412dp")
    fun aLowPageHasItsButtonAtItsEnd() {
        show(button = true)
        val floating = bounds(BUTTON)
        compose.onNodeWithTag("2").requestFocus().assertIsFocused()
        openKeyboard()
        val end = compose.onRoot().getUnclippedBoundsInRoot().bottom - KEYBOARD.dp / compose.density.density
        val focused = compose.onNodeWithTag("2").assertIsFocused().getUnclippedBoundsInRoot()
        assertTrue("what has focus, at $focused, isn't between 0 and $end", focused.top >= 0.dp && focused.bottom <= end)
        assertTrue("the button floats", bounds(BUTTON).top >= compose.onNodeWithTag("19").getUnclippedBoundsInRoot().bottom)
        scrollToTheEnd()
        assertTrue("the button ends at ${bounds(BUTTON).bottom}, under the keyboard at $end", bounds(BUTTON).bottom <= end)
        assertEquals("the button's end", floating.right, bounds(BUTTON).right)
    }

    /** The buttons are built again as the page gets low and as it gets high, and the one with the focus keeps it, not the first. */
    @Test
    @Config(qualifiers = "w915dp-h412dp")
    fun aButtonKeepsFocusAsItStopsFloating() {
        show(button = true)
        assertTheButtonKeepsFocus()
    }

    @Test
    @Config(qualifiers = "w1280dp-h412dp")
    fun aButtonBesideAListKeepsFocusAsItStopsFloating() {
        show(button = true, inPane = true)
        assertTheButtonKeepsFocus()
    }

    private fun assertTheButtonKeepsFocus() {
        val floating = bounds(BUTTON)
        compose.onNodeWithText(BUTTON).requestFocus().assertIsFocused()
        repeat(2) {
            openKeyboard()
            compose.onNodeWithText(BUTTON).assertIsFocused()
            compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
            compose.waitForIdle()
            assertTrue("the button floats", bounds(BUTTON).top > floating.bottom)
            openKeyboard(open = false)
            compose.onNodeWithText(BUTTON).assertIsFocused()
            assertEquals("the button doesn't float", floating, bounds(BUTTON))
        }
    }

    /** What has the focus elsewhere on the page isn't left for a button. */
    @Test
    @Config(qualifiers = "w915dp-h412dp")
    fun aButtonThatLostTheFocusDoesntTakeItBack() {
        show(button = true)
        compose.onNodeWithText(BUTTON).requestFocus().assertIsFocused()
        openKeyboard()
        compose.onNodeWithTag("2").requestFocus().assertIsFocused()
        openKeyboard(open = false)
        compose.onNodeWithTag("2").assertIsFocused()
    }

    @Test
    fun buttonsAndMessagesStayAboveTheKeyboard() {
        show(button = true)
        showMessage()
        val button = bounds(BUTTON).bottom
        val message = bounds(MESSAGE).bottom
        openKeyboard()
        val keyboard = KEYBOARD / compose.density.density
        assertEquals(button.value - keyboard, bounds(BUTTON).bottom.value, 1f)
        assertEquals(message.value - keyboard, bounds(MESSAGE).bottom.value, 1f)
        scrollToTheEnd()
        assertTrue("the last setting is under the message", compose.onNodeWithTag("19").getUnclippedBoundsInRoot().bottom <= cardTop())
    }

    private companion object {
        const val LIST = "In the list"
        const val FIRST_BUTTON = "Discard"
        const val BUTTON = "Save"
        const val MESSAGE = "It worked"

        /** In pixels, as Android gives it. */
        const val KEYBOARD = 300
    }
}
