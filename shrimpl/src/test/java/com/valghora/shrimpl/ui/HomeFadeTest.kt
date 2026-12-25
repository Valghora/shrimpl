package com.valghora.shrimpl.ui

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** R1.3: with one pane, the last app on My Apps scrolls clear of New app and the 56 dp fade over it. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class HomeFadeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun theLastAppEndsAboveTheFade() {
        TestApps.save()
        TestApps.saveMany(26)
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            compose.awaitHome()
            val list = compose.onNode(hasScrollToIndexAction())
            list.performScrollToNode(hasText("Squoosh"))
            list.performTouchInput { swipeUp() }
            compose.waitForIdle()
            val last = compose.onNode(hasText("Squoosh")).getUnclippedBoundsInRoot()
            val button = compose.onNode(hasClickAction() and hasText(string(R.string.action_new_web_app))).getUnclippedBoundsInRoot()
            assertTrue("the last app at $last is under the fade over New app at $button", button.top - last.bottom >= 56.dp - 1.dp)
        }
    }
}
