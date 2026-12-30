package com.valghora.shrimpl.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.CenteredEmptyState
import com.valghora.shrimpl.ui.common.LocalPageRoom
import com.valghora.shrimpl.ui.common.PageRoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** docs/SHRIMPL_SPEC.md R2.1: My Apps without apps, whose text is in the middle where it fits and scrolls where it doesn't. */
@RunWith(RobolectricTestRunner::class)
class EmptyPagesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val title get() = compose.onNodeWithText(string(R.string.home_empty_title))
    private val pitch get() = compose.onNode(hasText(string(R.string.home_start_tagline), substring = true))
    private val newApp get() = compose.onNode(hasClickAction() and hasText(string(R.string.action_new_web_app)))
    private val bounds get() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().let { it.size.height / it.layoutInfo.density.density }

    /** How far each empty page can scroll. */
    private fun rooms() = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() }

    private fun open(check: () -> Unit) = ActivityScenario.launch(ShrimplActivity::class.java).use {
        compose.waitForIdle()
        check()
    }

    private fun middle(rect: DpRect) = (rect.top + rect.bottom).value / 2

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun whatFitsStaysInTheMiddle() = open {
        assertEquals("nothing is to scroll", listOf(0f), rooms())
        val bar = compose.onNodeWithText(string(R.string.home_title)).getUnclippedBoundsInRoot().bottom
        val text = title.getUnclippedBoundsInRoot().top to pitch.getUnclippedBoundsInRoot().bottom
        val under = newApp.getUnclippedBoundsInRoot().top - text.second
        assertTrue("the text at $text is in New app or the title", text.first > bar && under > 0.dp)
        assertEquals("24 dp from the title to the text", 24f, (pitch.getUnclippedBoundsInRoot().top - title.getUnclippedBoundsInRoot().bottom).value, 1f)
    }

    /** Beside each other the title and the text are both exactly in the middle of the window, New app 24 dp under the text. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun besideEachOtherTheTextsLineUp() = open {
        assertEquals("nothing is to scroll", listOf(0f, 0f), rooms())
        assertEquals(middle(title.getUnclippedBoundsInRoot()), middle(pitch.getUnclippedBoundsInRoot()), 1f)
        val pane = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().first()
        assertEquals("the middle of the page", pane.boundsInRoot.center.y / pane.layoutInfo.density.density, middle(pitch.getUnclippedBoundsInRoot()), 1f)
        assertEquals(24f, (newApp.getUnclippedBoundsInRoot().top - pitch.getUnclippedBoundsInRoot().bottom).value, 1f)
    }

    @Test
    @Config(qualifiers = "w320dp-h320dp", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aTextThatDoesntFitScrollsClearOfNewApp() = open {
        assertTrue("the text is cut off, from ${title.getUnclippedBoundsInRoot()} to ${pitch.getUnclippedBoundsInRoot()} over ${newApp.getUnclippedBoundsInRoot()}", rooms().single() > 0f)
        compose.onNode(hasScrollAction()).performTouchInput { repeat(3) { swipeUp() } }
        compose.waitForIdle()
        val gap = newApp.getUnclippedBoundsInRoot().top - pitch.getUnclippedBoundsInRoot().bottom
        assertTrue("the text ends $gap over New app, in its fade", gap >= 55.dp)
    }

    /** Beside the list what hangs under the text counts too. */
    @Test
    @Config(qualifiers = "w411dp-h400dp")
    fun aButtonThatDoesntFitScrollsIntoSight() = ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
        scenario.onActivity {
            it.setContent {
                CenteredEmptyState(below = { Box(Modifier.fillMaxWidth().height(56.dp).testTag("button")) }) { Box(Modifier.height(300.dp)) { Text("Text") } }
            }
        }
        compose.waitForIdle()
        val button = compose.onNodeWithTag("button")
        assertTrue("the button is in sight already", button.getUnclippedBoundsInRoot().bottom.value > bounds)
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals("24 dp under the button", 24f, bounds - button.getUnclippedBoundsInRoot().bottom.value, 1f)
    }

    /** R1.7: a message covers more of the page's end than the buttons do. */
    @Test
    @Config(qualifiers = "w411dp-h400dp")
    fun aMessageLeavesTheEndOfTheTextToRead() = ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
        scenario.onActivity {
            it.setContent {
                CompositionLocalProvider(LocalPageRoom provides PageRoom { MESSAGE }) {
                    CenteredEmptyState { Box(Modifier.fillMaxWidth().height(300.dp).testTag("text")) }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        val density = compose.density.density
        assertEquals("the text ends at the message", bounds - MESSAGE / density, compose.onNodeWithTag("text").getUnclippedBoundsInRoot().bottom.value, 1f)
    }

    private companion object {
        /** The height of a message, in pixels. */
        const val MESSAGE = 200
    }
}
