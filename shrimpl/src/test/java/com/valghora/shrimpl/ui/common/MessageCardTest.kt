package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Short messages (docs/SHRIMPL_SPEC.md R1.7): one at a time, gone by itself or with its Okay or Undo, and one that
 * belongs to no screen shows once with two panes.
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
                    MessageHost(own)
                    if (panes) CompositionLocalProvider(LocalInPane provides true) { MessageHost(MessageState()) }
                }
            }
        }
    }

    private fun count(text: String, count: Int) = compose.onAllNodesWithText(text).assertCountEquals(count)

    @Test
    fun aMessageGoesByItselfAndANewOneTakesItsPlace() {
        show()
        compose.runOnIdle { own.show(AppMessage.error("First")) }
        compose.onNodeWithText("First").assertIsDisplayed()
        compose.runOnIdle { own.show(AppMessage.error("Second")) }
        compose.mainClock.advanceTimeBy(1_000)
        count("First", 0)
        compose.onNodeWithText("Second").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(5_000)
        count("Second", 0)
        assertNull(own.current)
    }

    @Test
    fun oneThatStaysGoesWithOkay() {
        show()
        compose.runOnIdle { own.show(AppMessage(Tone.SUCCESS, stays = true) { "Stays" }) }
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNodeWithText("Stays").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.action_ok)).assertHeightIsAtLeast(40.dp).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        count("Stays", 0)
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

    @Test
    fun withTwoPanesAMessageOfNoScreenShowsOnce() {
        show(panes = true)
        compose.runOnIdle { shared.show(AppMessage(Tone.SUCCESS, stays = true) { "Shared" }) }
        compose.mainClock.advanceTimeBy(1_000)
        count("Shared", 1)
    }
}
