package com.valghora.shrimpl.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** R1.3: the last app on My Apps scrolls clear of New app and the 56 dp fade over it, with one pane and beside a page. */
@RunWith(RobolectricTestRunner::class)
class HomeFadeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    @Config(qualifiers = "w420dp-h900dp")
    fun theLastAppEndsAboveTheFade() = assertTheLastAppEndsAboveTheFade {}

    /** New app shows over the list only while the other pane holds something. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun besideAPageTheLastAppEndsAboveTheFadeToo() = assertTheLastAppEndsAboveTheFade {
        compose.onNode(hasContentDescription(string(R.string.settings_title))).performClick()
        compose.waitForIdle()
    }

    /** What is under New app and its fade scrolls clear of both as it gets keyboard focus. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun besideAPageWhatGetsFocusStopsAtTheFade() {
        TestApps.save()
        TestApps.saveMany(26)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            compose.awaitHome()
            compose.onNode(hasContentDescription(string(R.string.settings_title))).performClick()
            compose.waitForIdle()
            val button = compose.onNode(hasClickAction() and hasText(string(R.string.action_new_web_app))).getUnclippedBoundsInRoot()
            val controls = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused) and hasAnyAncestor(hasScrollToIndexAction()))
            val under = controls.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.bottom / it.layoutInfo.density.density > button.top.value }
            controls[under].requestFocus()
            compose.waitForIdle()
            val bounds = compose.onNode(isFocused()).getUnclippedBoundsInRoot()
            assertTrue("what has focus, at $bounds, is under the fade over New app at $button", button.top - bounds.bottom >= 56.dp - 1.dp)
        }
    }

    private fun assertTheLastAppEndsAboveTheFade(open: () -> Unit) {
        TestApps.save()
        TestApps.saveMany(26)
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            compose.awaitHome()
            open()
            val list = compose.onNode(hasScrollToIndexAction())
            list.performScrollToNode(hasText("Squoosh"))
            list.performTouchInput { swipeUp() }
            compose.waitForIdle()
            val last = compose.onNode(hasText("Squoosh")).getUnclippedBoundsInRoot()
            val button = compose.onNode(hasClickAction() and hasText(string(R.string.action_new_web_app))).getUnclippedBoundsInRoot()
            // Not further up either: that is where a list without New app ends, which has no fade.
            assertEquals("the last app at $last ends where the fade over New app at $button starts", 56f, (button.top - last.bottom).value, 1f)
        }
    }
}
