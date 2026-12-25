package com.valghora.shrimpl.ui

import android.view.KeyEvent
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Keyboard use of the configuration page beside the list (R1.1): the controls a search turns off or takes
 * away leave the focus on the page. It went to the list's first button, whose tooltip opened (found on a
 * device, 2026-12-23). The clock is paused, since a focused text field never lets Compose go idle.
 */
@RunWith(RobolectricTestRunner::class)
class CreateFocusTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ShrimplActivity>

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        TestApps.save()
        // Keyboard focus shows only out of touch mode.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
        compose.mainClock.autoAdvance = false
        compose.onNode(button(R.string.action_new_web_app)).requestFocus()
        settle()
        press(KeyEvent.KEYCODE_ENTER)
        await("the configuration page") { shown(R.string.create_url_intro) }
    }

    @After
    fun tearDown() = scenario.close()

    private fun button(text: Int) = hasClickAction() and hasText(string(text))

    private fun shown(text: Int) = compose.onAllNodes(hasText(string(text))).fetchSemanticsNodes().isNotEmpty()

    private fun settle() {
        ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(FRAME_MS)
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < end)
            settle()
        }
    }

    private fun press(key: Int) {
        scenario.onActivity { activity ->
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        repeat(5) { settle() }
    }

    /** Nothing in the list has focus, and no tooltip, which would be a second root, is open. */
    private fun assertFocusStayedOnThePage(moment: String) {
        repeat(5) { settle() }
        val inList = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().filter { it.boundsInRoot.right <= pageStart() }
        assertEquals("$moment, nothing in the list has focus", emptyList<SemanticsNode>(), inList)
        assertEquals("$moment, no tooltip is open", 1, compose.onAllNodes(isRoot()).fetchSemanticsNodes().size)
    }

    private fun pageStart() = compose.onNode(hasText(string(R.string.create_title))).fetchSemanticsNode().boundsInRoot.left

    private fun searchForNothing(port: Int = 1) {
        // Nothing listens there, so the search fails at once.
        compose.onNode(hasSetTextAction()).performTextReplacement("127.0.0.1:$port")
        settle()
        await("a new address to take an earlier search's error away") { !shown(R.string.search_failed) }
        press(KeyEvent.KEYCODE_ENTER)
    }

    @Test
    fun openingThePageKeepsTheFocusOnIt() = assertFocusStayedOnThePage("once open")

    @Test
    fun enterSearchesAndKeepsTheFocusOnThePage() {
        searchForNothing()
        assertFocusStayedOnThePage("while searching")
        await("the search to fail") { shown(R.string.search_failed) }
        assertFocusStayedOnThePage("after the search")
        press(KeyEvent.KEYCODE_TAB)
        assertEquals("Tab goes on to a control of the page", 1, compose.onAllNodes(isFocused()).fetchSemanticsNodes().count { it.boundsInRoot.right > pageStart() })
    }

    @Test
    fun cancellingASearchKeepsTheFocusOnThePage() {
        // R13.2: it fails after two of its steps, so there is time to cancel it.
        compose.onNode(hasSetTextAction()).performTextReplacement("403.test")
        settle()
        press(KeyEvent.KEYCODE_ENTER)
        await("the search to start") { shown(R.string.search_running) }
        compose.onNode(button(R.string.action_cancel)).requestFocus()
        press(KeyEvent.KEYCODE_ENTER)
        await("the search to stop") { !shown(R.string.search_running) }
        assertFalse("it failed before Cancel", shown(R.string.search_failed))
        assertFocusStayedOnThePage("after Cancel")
    }

    @Test
    fun aTopBarButtonsTooltipOpensBelowIt() {
        searchForNothing()
        await("the search to fail") { shown(R.string.search_failed) }
        compose.onNode(button(R.string.action_continue)).requestFocus()
        press(KeyEvent.KEYCODE_ENTER)
        await("the settings") { shown(R.string.section_general) }
        press(KeyEvent.KEYCODE_TAB)
        val button = compose.onNode(hasClickAction() and hasContentDescription(string(R.string.action_back))).fetchSemanticsNode()
        assertTrue("Tab reaches the arrow first", button.config[SemanticsProperties.Focused])
        val tooltip = WindowInspector.getGlobalWindowViews().last().layoutParams as WindowManager.LayoutParams
        assertTrue("the tooltip, at ${tooltip.y}, starts below its button, ${button.boundsInRoot}", tooltip.y >= button.boundsInRoot.bottom)
    }

    @Test
    fun aSecondSearchKeepsTheFocusToo() {
        for (port in 1..2) {
            searchForNothing(port)
            await("the search to fail") { shown(R.string.search_failed) }
        }
        assertFocusStayedOnThePage("after the second search")
    }

    @Test
    fun typingAfterAFailedSearchStaysInTheField() {
        searchForNothing()
        await("the search to fail") { shown(R.string.search_failed) }
        compose.onNode(hasSetTextAction()).performTextReplacement("example")
        await("the failure to go") { !shown(R.string.search_failed) }
        assertEquals("the address field has focus", 1, compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().size)
    }

    @Test
    fun continueKeepsTheFocusOnThePage() {
        searchForNothing()
        await("the search to fail") { shown(R.string.search_failed) }
        compose.onNode(button(R.string.action_continue)).requestFocus()
        press(KeyEvent.KEYCODE_ENTER)
        await("the settings") { shown(R.string.field_name) }
        assertFocusStayedOnThePage("in the settings")
    }

    private companion object {
        const val FRAME_MS = 100L
    }
}
