package com.valghora.shrimpl.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * R1.1: pages slide. With one pane an opened page comes in from the end edge and Back takes it out
 * the same way; beside the list, a new page slides in from the end of the detail pane.
 */
@RunWith(RobolectricTestRunner::class)
class PageMotionTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ShrimplActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun launch(width: Int) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h900dp")
        TestApps.save()
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
    }

    private val rootWidth get() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().boundsInRoot.width

    /** The left edge of the first category, which moves with the settings page around it. */
    private fun nameLeft(): Float? = compose.onAllNodes(hasText(string(R.string.section_general)) and hasClickAction())
        .fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.left

    /**
     * Opens Squoosh's settings with the clock held once its menu is open, and returns the first category's left edge
     * midway and at rest.
     */
    private fun slideIn(): Pair<Float, Float> {
        compose.onNodeWithContentDescription(string(R.string.action_app_options, "Squoosh")).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(string(R.string.action_edit)).performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(MIDWAY_MS)
        val midway = requireNotNull(nameLeft()) { "the settings page isn't composed midway" }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return midway to requireNotNull(nameLeft())
    }

    @Test
    fun onePaneAPageSlidesInFromTheEndAndBackOut() {
        launch(420)
        val (midway, rest) = slideIn()
        assertTrue("not on its way in from the end: $midway, at rest $rest", midway > rest + rootWidth / 10)

        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(MIDWAY_MS)
        val leaving = requireNotNull(nameLeft()) { "the settings page is gone midway" }
        assertTrue("not on its way out to the end: $leaving", leaving > rest + rootWidth / 10)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(null, nameLeft())
    }

    @Test
    fun besideTheListANewPageSlidesInWithinTheDetailPane() {
        launch(1400)
        scenario!!.onActivity { it.onMultiWindowModeChanged(false, it.resources.configuration) }
        compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(hasText(string(R.string.home_pick_app))).fetchSemanticsNodes().isNotEmpty() }
        val (midway, rest) = slideIn()
        assertTrue("not on its way in from the end: $midway, at rest $rest", midway > rest + 20f)
    }

    private companion object {
        /** About a third of the way through the spring. */
        const val MIDWAY_MS = 100L
        const val LOAD_TIMEOUT_MS = 5_000L
    }
}
