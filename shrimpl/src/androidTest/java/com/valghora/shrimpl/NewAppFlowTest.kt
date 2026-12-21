package com.valghora.shrimpl

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R3.1 and R1.1: New app opens the configuration page, which slides in and settles on screen with its
 * website field. A page can be composed while it is measured with no room once the slide ends;
 * Robolectric, without the window's keyboard insets and with every animation finished at once, can't tell.
 */
@RunWith(AndroidJUnit4::class)
class NewAppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ShrimplActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun newAppShowsTheConfigurationPage() {
        val newApp = context.getString(R.string.action_new_web_app)
        val intro = context.getString(R.string.create_url_intro)
        compose.waitUntil(20_000) { compose.onAllNodes(hasClickAction() and hasText(newApp)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasClickAction() and hasText(newApp)).performClick()

        compose.waitUntil(10_000) { compose.onAllNodesWithText(intro).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val bounds = compose.onAllNodesWithText(intro).fetchSemanticsNodes().first().boundsInWindow
        val width = context.resources.displayMetrics.widthPixels
        val onScreen = bounds.left >= 0f && bounds.right <= width + 1f && bounds.width > 0f && bounds.height > 0f
        if (!onScreen) Evidence.capture("new-app-blank")
        assertTrue("the configuration page isn't on screen: its intro is at $bounds in $width px", onScreen)
    }
}
