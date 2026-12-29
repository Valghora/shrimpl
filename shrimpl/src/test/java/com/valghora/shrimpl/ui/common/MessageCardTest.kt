package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Short messages (docs/SHRIMPL_SPEC.md R1.7): one at a time, gone by itself, with a swipe or with its Dismiss or
 * Undo, and one that belongs to no screen shows once with two panes.
 */
@RunWith(RobolectricTestRunner::class)
class MessageCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val own = MessageState()
    private val shared = MessageState()

    private fun show(panes: Boolean = false) = compose.setContent {
        ShrimplTheme(ThemeSetting.DARK) {
            CompositionLocalProvider(LocalMessages provides shared) {
                Column {
                    Places(own)
                    if (panes) CompositionLocalProvider(LocalInPane provides true) { Places(remember { MessageState() }) }
                }
            }
        }
    }

    /** Both places a page has for a message. */
    @Composable
    private fun Places(own: MessageState) {
        val messages = rememberPageMessages(own, remember { PageFocus() })
        CompositionLocalProvider(LocalPageMessages provides messages) { StayingMessage { it == null } }
        MessageHost(messages)
    }

    private fun count(text: String, count: Int) = compose.onAllNodesWithText(text).assertCountEquals(count)

    @Test
    fun aMessageGoesByItselfAndANewOneTakesItsPlace() {
        show()
        compose.runOnIdle { own.show(AppMessage(Tone.INFO) { "First" }) }
        compose.onNodeWithText("First").assertIsDisplayed()
        compose.runOnIdle { own.show(AppMessage(Tone.SUCCESS) { "Second" }) }
        compose.mainClock.advanceTimeBy(1_000)
        count("First", 0)
        compose.onNodeWithText("Second").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(5_000)
        count("Second", 0)
        assertNull(own.current)
    }

    @Test
    fun oneThatStaysGoesWithDismiss() {
        show()
        compose.runOnIdle { own.show(AppMessage(Tone.SUCCESS, stays = true) { "Stays" }) }
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNodeWithText("Stays").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.action_dismiss)).assertHeightIsAtLeast(40.dp).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        count("Stays", 0)
    }

    /** A message is laid out as a notice is (docs/SHRIMPL_SPEC.md R3.3): its button goes under a text too long to have it beside. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aLongMessageHasItsButtonUnderIt() {
        show()
        val long = "It failed for a reason that takes a lot of words to tell. ".repeat(3).trim()
        compose.runOnIdle { own.show(AppMessage.error("Short")) }
        fun edges() = compose.onNodeWithText(string(R.string.action_dismiss)).getUnclippedBoundsInRoot()
        val beside = edges()
        assertTrue("beside a short text", beside.left >= compose.onNodeWithText("Short").getUnclippedBoundsInRoot().right)
        compose.runOnIdle { own.show(AppMessage.error(long)) }
        compose.mainClock.advanceTimeBy(1_000)
        // The label is 12 dp under the text; the touch area around it may reach into that space.
        val text = compose.onNodeWithText(long).getUnclippedBoundsInRoot()
        assertTrue("under a long one ($text, ${edges()})", edges().bottom - 14.dp >= text.bottom + 12.dp)
        assertEquals("its end moved", beside.right.value, edges().right.value, 0.5f)
    }

    /** Only its icon marks an error on screen, so screen readers hear the word. */
    @Test
    fun anErrorStaysAndSaysItIsOneUntilTriedAgain() {
        show()
        compose.runOnIdle { own.show(AppMessage.error("It failed")) }
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNodeWithText("It failed").assertContentDescriptionEquals(string(R.string.message_error_spoken, "It failed"))
        compose.onNodeWithText(string(R.string.action_dismiss)).assertIsDisplayed()
        compose.runOnIdle { own.clearError() }
        compose.mainClock.advanceTimeBy(1_000)
        count("It failed", 0)

        compose.runOnIdle { own.show(AppMessage(Tone.SUCCESS, stays = true) { "It worked" }) }
        compose.runOnIdle { own.clearError() }
        compose.mainClock.advanceTimeBy(1_000)
        count("It worked", 1)
    }

    /** The settings to fix are highlighted, so the message that says so needn't stay. */
    @Test
    fun anErrorThePageShowsTooGoesByItself() {
        show()
        compose.runOnIdle { own.show(AppMessage.fixFirst()) }
        compose.onNodeWithText(string(R.string.fix_settings_first)).assertIsDisplayed()
        count(string(R.string.action_dismiss), 0)
        compose.mainClock.advanceTimeBy(5_000)
        count(string(R.string.fix_settings_first), 0)
    }

    /** Whether the page's own or one of no screen, the later message shows and the earlier doesn't come back. */
    @Test
    fun theNewerOfTwoShows() {
        show()
        fun stays(text: String) = AppMessage(Tone.SUCCESS, stays = true) { text }
        compose.runOnIdle { own.show(stays("Own")) }
        compose.runOnIdle { shared.show(stays("Shared")) }
        compose.mainClock.advanceTimeBy(1_000)
        count("Own", 0)
        count("Shared", 1)
        compose.runOnIdle { own.show(stays("Own again")) }
        compose.mainClock.advanceTimeBy(1_000)
        count("Shared", 0)
        compose.onNodeWithText(string(R.string.action_dismiss)).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        count("Own again", 0)
        assertNull("the earlier one waits to come back", shared.current)
    }

    /** Undo gives more time than words alone, runs once and takes its message with it. */
    @Test
    fun oneWithUndoWaitsLongerAndRunsItOnce() {
        show()
        var undone = 0
        fun message() = AppMessage(Tone.SUCCESS, undo = { undone++ }) { "Gone" }
        compose.runOnIdle { own.show(message()) }
        compose.mainClock.advanceTimeBy(8_000)
        val undo = compose.onNodeWithText(string(R.string.action_undo)).assertHeightIsAtLeast(40.dp)
        compose.mainClock.autoAdvance = false
        undo.performClick()
        undo.performClick()
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(1_000)
        count("Gone", 0)
        assertEquals(1, undone)

        compose.runOnIdle { own.show(message()) }
        compose.onNodeWithText("Gone").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(12_000)
        count("Gone", 0)
        assertEquals("went by itself", 1, undone)
    }

    /** Any message goes when swiped either way, which selects none of its buttons. */
    @Test
    fun aSwipeTakesAMessageAwayWithoutItsButton() {
        show()
        var undone = 0
        // From the text, which is much narrower than its card here.
        val swipes = listOf<TouchInjectionScope.() -> Unit>({ swipeLeft(centerX, centerX - SWIPE_PX) }, { swipeRight(centerX, centerX + SWIPE_PX) })
        for (swipe in swipes) for (message in listOf(AppMessage.error("Any"), AppMessage(Tone.SUCCESS, undo = { undone++ }) { "Any" })) {
            compose.runOnIdle { own.show(message) }
            compose.onNodeWithText("Any").performTouchInput(swipe)
            compose.mainClock.advanceTimeBy(1_000)
            count("Any", 0)
            assertNull(own.current)
        }
        assertEquals("the swipe selected Undo", 0, undone)
    }

    /** One let go of near its place goes back to it. */
    @Test
    fun aShortDragLeavesAMessageInPlace() {
        show()
        compose.runOnIdle { own.show(AppMessage.error("Any")) }
        val place = compose.onNodeWithText("Any").getUnclippedBoundsInRoot().left
        compose.onNodeWithText("Any").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(4f, 0f), delayMillis = 100) }
            up()
        }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(place.value, compose.onNodeWithText("Any").assertIsDisplayed().getUnclippedBoundsInRoot().left.value, 0.5f)
    }

    /** One without Dismiss goes by itself, but screen readers and Switch Access can dismiss it sooner. */
    @Test
    fun accessibilityServicesCanDismissAnyMessage() {
        show()
        compose.runOnIdle { own.show(AppMessage(Tone.INFO) { "Any" }) }
        compose.onNodeWithText("Any").performSemanticsAction(SemanticsActions.Dismiss)
        compose.mainClock.advanceTimeBy(1_000)
        count("Any", 0)
    }

    @Test
    fun withTwoPanesAMessageOfNoScreenShowsOnce() {
        show(panes = true)
        compose.runOnIdle { shared.show(AppMessage(Tone.SUCCESS, stays = true) { "Shared" }) }
        compose.mainClock.advanceTimeBy(1_000)
        count("Shared", 1)
    }

    private companion object {
        const val SWIPE_PX = 200f
    }
}
