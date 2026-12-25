package com.valghora.shrimpl.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * The configuration page is in the settings column, under its title, with Cancel, then Continue and then Create at
 * the column's end (R3.2, R3.5): on a phone, in a pane too narrow for the column, and beside the list in a new
 * window and on a Googlebook's full screen. The clock is paused, as in [CreateFocusTest].
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class CreateLayoutTest(private val width: Int, private val height: Int) {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun bounds(what: SemanticsMatcher): Rect = compose.onNode(what, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun shown(text: Int) = compose.onAllNodes(hasText(string(text))).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: Int) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        // Past the page's slide too.
        repeat(10) { settle() }
        while (!shown(text)) {
            assertTrue("timed out waiting for ${string(text)}", System.nanoTime() < end)
            settle()
        }
        repeat(10) { settle() }
    }

    private fun settle() {
        ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(FRAME_MS)
    }

    @Test
    fun thePageIsUnderItsTitleWithItsButtonAtItsEnd() {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-mdpi")
        TestApps.save()
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            compose.awaitHome()
            compose.mainClock.autoAdvance = false
            compose.onNode(hasClickAction() and hasText(string(R.string.action_new_web_app))).performClick()
            await(R.string.create_url_intro)
            // R13.2: the search fails after two of its steps, so it takes a moment.
            compose.onNode(hasSetTextAction()).performTextReplacement("403.test")
            compose.onNode(hasSetTextAction()).performImeAction()
            while (!shown(R.string.search_running)) settle()
            val cancel = compose.onNode(hasClickAction() and hasText(string(R.string.action_cancel))).fetchSemanticsNode().boundsInRoot
            await(R.string.search_failed)

            val text = bounds(hasText(string(R.string.create_url_intro))).left
            val bar = if (width < TWO_PANES) hasContentDescription(string(R.string.action_back)) else hasText(string(R.string.create_title))
            assertEquals("the page starts where its top bar does", bounds(bar).left, text, LABEL_INSET)
            assertEquals("the heading starts where the page does", text, bounds(hasText(string(R.string.search_failed))).left, ROUNDING)
            val retry = compose.onNode(hasClickAction() and hasContentDescription(string(R.string.action_retry))).fetchSemanticsNode().boundsInRoot
            val button = compose.onNode(hasClickAction() and hasText(string(R.string.action_continue))).fetchSemanticsNode().boundsInRoot
            assertEquals("Continue ends where the page does", retry.right, button.right, ROUNDING)
            assertTrue("Continue is at the bottom ($button)", button.bottom > height - 48)
            assertEquals("Continue takes Cancel's place", cancel.right, button.right, ROUNDING)
            assertEquals("Continue takes Cancel's place", cancel.bottom, button.bottom, ROUNDING)

            compose.onNode(hasClickAction() and hasText(string(R.string.action_continue))).performClick()
            await(R.string.field_name)
            // Back to the address starts the bar; beside the list its icon, 12 dp into the button, lines up with the page.
            val back = bounds(hasContentDescription(string(R.string.action_back)))
            if (width >= TWO_PANES) assertEquals("the arrow starts where the page does", text, back.center.x - 12f, LABEL_INSET)
            val create = compose.onNode(hasClickAction() and hasText(string(R.string.action_create))).fetchSemanticsNode().boundsInRoot
            assertEquals("Create takes Continue's place", button.right, create.right, ROUNDING)
            assertEquals("Create takes Continue's place", button.bottom, create.bottom, ROUNDING)
            val name = compose.onNode(hasClickAction() and hasText(string(R.string.field_name))).fetchSemanticsNode().boundsInRoot
            assertEquals("Create ends where the settings do", name.right, create.right, ROUNDING)
        }
    }

    companion object {
        /** These fill the screen, so they show two panes from here. */
        private const val TWO_PANES = 840

        /** With one pane the section labels sit this far past the arrow; beside the list they line up. */
        private const val LABEL_INSET = 4.5f
        /** Each edge is rounded to a whole pixel by itself. */
        private const val ROUNDING = 1.5f
        private const val FRAME_MS = 100L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}x{1}dp")
        fun sizes(): List<Array<Any>> = listOf(arrayOf(411, 891), arrayOf(900, 1000), arrayOf(1280, 800), arrayOf(1707, 960))
    }
}
