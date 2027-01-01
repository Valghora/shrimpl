package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTrackpadInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.LocalSharingScreen
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.NoticeCard
import com.valghora.shrimpl.ui.common.rememberNoticePresence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Notices (docs/SHRIMPL_SPEC.md R3.3): how one is dismissed and read out, and where its buttons go. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class NoticeCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val text = "The site may refuse WebViews"

    private fun show(note: String = text, action: Pair<String, () -> Unit>? = null, width: Dp = 360.dp, sharing: Boolean = false) {
        compose.setContent {
            var shown by remember { mutableStateOf(true) }
            MaterialTheme {
                CompositionLocalProvider(LocalSharingScreen provides sharing) {
                    val presence = rememberNoticePresence(Notice(Notice.Kind.CAUTION, note).takeIf { shown })
                    presence.shown?.let { NoticeCard(it, presence, onDismiss = { shown = false }, modifier = Modifier.width(width).testTag(CARD), action = action) }
                }
            }
        }
    }

    private fun dp(px: Float) = px / compose.onNodeWithText(string(R.string.action_dismiss)).fetchSemanticsNode().layoutInfo.density.density

    private fun bounds(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private var holds by mutableStateOf(true)
    private var dismissals = 0

    /** A notice that [holds], over a text that follows it. */
    private fun showOverText() = compose.setContent {
        MaterialTheme {
            Column {
                val presence = rememberNoticePresence(Notice(Notice.Kind.CAUTION, text).takeIf { holds })
                presence.shown?.let {
                    val dismiss = {
                        dismissals++
                        holds = false
                    }
                    NoticeCard(it, presence, onDismiss = dismiss, modifier = Modifier.width(360.dp))
                }
                Text("Below")
            }
        }
    }

    /** What follows a notice ended by [end] slides up into its place rather than jumping. */
    private fun assertSlidesUp(end: () -> Unit) {
        showOverText()
        val start = bounds("Below").top
        compose.mainClock.autoAdvance = false
        end()
        compose.mainClock.advanceTimeUntil { bounds("Below").top < start }
        compose.mainClock.advanceTimeBy(100)
        val midway = bounds("Below").top
        assertTrue("it jumped or didn't move ($start, then $midway)", midway < start && midway > 0f)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText(text).assertDoesNotExist()
        assertEquals("it ends where the notice was", 0f, bounds("Below").top, 0.5f)
    }

    @Test
    fun whatFollowsSlidesUpIntoTheDismissedNoticesPlace() = assertSlidesUp { compose.onNodeWithText(string(R.string.action_dismiss)).performClick() }

    @Test
    fun whatFollowsSlidesUpIntoTheSwipedNoticesPlace() = assertSlidesUp { compose.onNodeWithText(text).performTouchInput { swipeRight() } }

    /** Compose hands on two fingers on a trackpad as an event of their own, which Material's swipe doesn't follow. */
    @Test
    @OptIn(ExperimentalTestApi::class)
    fun twoFingersOnATrackpadSwipeANoticeAway() {
        showOverText()
        val start = bounds(text).left
        fun pan(by: Offset) = compose.onNodeWithText(text).performTrackpadInput {
            moveTo(center)
            panStart()
            repeat(10) { panMoveBy(by) }
        }
        fun end() = compose.onNodeWithText(text).performTrackpadInput { panEnd() }
        // Up or down is the page's, and a little way isn't a swipe.
        for (by in listOf(Offset(1f, 20f), Offset(4f, 0f))) {
            pan(by)
            end()
            compose.waitForIdle()
            assertEquals(0, dismissals)
            assertEquals("it stays off its place", start, bounds(text).left, 0.5f)
        }
        pan(Offset(-20f, 0f))
        compose.waitForIdle()
        assertTrue("it doesn't follow the fingers", bounds("Below").top > 0f && dismissals == 0)
        end()
        compose.waitForIdle()
        assertEquals(1, dismissals)
        compose.onNodeWithText(text).assertDoesNotExist()
    }

    /** A notice can also end on its own, as when the apps it is about are fixed. */
    @Test
    fun whatFollowsSlidesUpWhenANoticeNoLongerHolds() = assertSlidesUp { holds = false }

    @Test
    fun aSecondSelectWhileANoticeGoesDoesNothing() {
        showOverText()
        val dismiss = compose.onNodeWithText(string(R.string.action_dismiss))
        compose.mainClock.autoAdvance = false
        dismiss.performClick()
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        dismiss.assertExists().performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, dismissals)
    }

    /** One that turns up later pushes what follows down the same way, also where another was swiped away. */
    @Test
    fun aNoticeThatTurnsUpGrowsIntoPlace() {
        showOverText()
        val below = bounds("Below").top
        compose.onNodeWithText(text).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText(text).assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        holds = true
        compose.mainClock.advanceTimeUntil { bounds("Below").top > 0f }
        compose.mainClock.advanceTimeBy(100)
        val midway = bounds("Below").top
        assertTrue("it jumped or didn't move ($midway of $below)", midway > 0f && midway < below)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("it is as tall as before", below, bounds("Below").top, 0.5f)
        assertTrue("it is still swiped off", bounds(text).left >= 0f && bounds(text).right <= dpToPx(360f))
    }

    private fun dpToPx(dp: Float) = dp * compose.onNodeWithText("Below").fetchSemanticsNode().layoutInfo.density.density

    /** R1.7: a notice is read out as it comes, and not again when the window is recreated or it scrolls back. */
    @Test
    fun aNoticeIsAnnouncedOnce() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val notice = Notice(Notice.Kind.CAUTION, text)
            MaterialTheme { NoticeCard(notice, rememberNoticePresence(notice), onDismiss = {}, modifier = Modifier.width(360.dp)) }
        }
        val announced = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText(text).assert(announced)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(text).assert(announced.not())
    }

    /** A button's touch area, which the layout places; Robolectric's text heights don't follow the font. */
    private fun button(label: String) = compose.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().boundsInRoot

    private fun card() = compose.onNodeWithTag(CARD).fetchSemanticsNode().boundsInRoot

    /** The space between [button] and the card's end. With the button's own 12 dp, its label ends 28 dp from it. */
    private fun toEnd(button: Rect) = dp(card().right - button.right)

    /**
     * Where a button row starts below the text for its 20 dp label to sit 12 dp below it: the label is
     * centered in the button (48 dp on a device; Robolectric's taller text makes it a little taller).
     */
    private fun labelSpace(button: Rect) = 12f - (dp(button.height) - 20f) / 2

    /** [note]'s Dismiss is beside it, both centered on a card [height] tall. */
    private fun assertBeside(note: String, height: Float) {
        val dismiss = button(string(R.string.action_dismiss))
        assertTrue("Dismiss is beside the text", dismiss.left >= bounds(note).right)
        assertEquals("the text is centered", card().center.y, bounds(note).center.y, 1f)
        assertEquals("Dismiss is centered", card().center.y, dismiss.center.y, 1f)
        assertEquals("the card's height", height, dp(card().height), 1f)
        assertEquals("Dismiss's end", 16f, toEnd(dismiss), 0.5f)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun oneLineHasDismissBesideIt() {
        show()
        assertBeside(text, 56f)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun twoLinesHaveDismissBesideThem() {
        val note = "Signing key restored. Select Fix for apps signed with the old one."
        show(note = note, width = 379.dp)
        assertBeside(note, 64f)
    }

    /** What takes two lines under the icon alone but three beside Dismiss goes above it, as does anything longer. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aLongerNoteHasDismissUnderIt() {
        val note = "The mobile site opens the Play Store, so the app switches to the desktop site"
        show(note = note, width = 320.dp)
        val dismiss = button(string(R.string.action_dismiss))
        assertEquals(labelSpace(dismiss), dp(dismiss.top - bounds(note).bottom), 1f)
        assertEquals("Dismiss's end", 16f, toEnd(dismiss), 0.5f)
    }

    /** Paragraphs make a text of its own, however short. */
    @Test
    fun paragraphsHaveDismissUnderThem() {
        show(note = "First\n\nSecond")
        val dismiss = button(string(R.string.action_dismiss))
        assertEquals(labelSpace(dismiss), dp(dismiss.top - bounds("Second").bottom), 1f)
    }

    /** Two buttons go under even a short text, Dismiss first, together at the end with [gap] between them. */
    private fun assertTwoUnder(gap: Float) {
        val action = button("Open settings")
        val dismiss = button(string(R.string.action_dismiss))
        assertEquals(labelSpace(action), dp(action.top - bounds(text).bottom), 1f)
        assertEquals("on one row", action.top, dismiss.top, 0.5f)
        assertEquals("the action follows Dismiss", gap, dp(action.left - dismiss.right), 0.5f)
        assertEquals("the action's end", 16f, toEnd(action), 0.5f)
    }

    @Test
    fun twoButtonsSitTogetherUnderTheText() {
        show(action = "Open settings" to {})
        assertTwoUnder(gap = 16f)
    }

    /** What counts is the panes the window shows, not how wide the card is. */
    @Config(qualifiers = "w849dp-h900dp")
    @Test
    fun twoButtonsKeepTheirSpaceInASnappedWindow() {
        show(action = "Open settings" to {}, width = 817.dp, sharing = true)
        assertTwoUnder(gap = 16f)
    }

    @Config(qualifiers = "w1280dp-h800dp")
    @Test
    fun twoButtonsAreFurtherApartWithTwoPanes() {
        show(action = "Open settings" to {}, width = 380.dp, sharing = true)
        assertTwoUnder(gap = 24f)
    }

    /** On a phone at twice the text size the two buttons don't fit on one line, so Dismiss goes under the action. */
    @Config(fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun withLargeTextDismissGoesUnderTheAction() {
        show(action = "Open settings" to {}, width = 328.dp)
        val action = button("Open settings")
        val dismiss = button(string(R.string.action_dismiss))
        assertTrue("they overlap ($action, $dismiss)", dismiss.top >= action.bottom)
        for ((name, button) in listOf("the action" to action, "Dismiss" to dismiss)) {
            assertEquals("$name's end", 16f, toEnd(button), 0.5f)
            assertTrue("$name is cut short", button.left >= card().left)
        }
        assertTrue("Dismiss is outside the card ($dismiss, ${card()})", dismiss.bottom <= card().bottom)
    }

    @Config(fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun withLargeTextTheIconStaysBesideTheFirstLine() {
        show(note = "One line", action = "Open settings" to {}, width = 328.dp)
        val icon = compose.onNodeWithContentDescription(string(R.string.notice_caution)).fetchSemanticsNode().boundsInRoot
        assertEquals(dp(bounds("One line").center.y), dp(icon.center.y), 2f)
    }

    private companion object {
        const val CARD = "card"
    }
}
