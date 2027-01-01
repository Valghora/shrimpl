package com.valghora.shrimpl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.ui.TestApps.awaitInstalledState
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.home.HomeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app tiles (docs/SHRIMPL_SPEC.md R2.6), with [TestApps]: Example installed but signed with another key, Squoosh not installed. */
@Config(qualifiers = "w400dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class HomeTilesTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        TestApps.save()
        TestApps.app.container.settings.setHomeLayout(HomeLayout.TILES)
        compose.setContent {
            MaterialTheme { HomeScreen(selected = null, showCreateButton = true, onCreate = {}, onSettings = {}, onPlugin = {}, onEdit = {}) }
        }
        compose.awaitInstalledState()
    }

    private fun bounds(name: String) = compose.onAllNodes(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        .fetchSemanticsNodes().single().boundsInRoot

    private fun menuItems(): List<String> = compose.onAllNodes(hasClickAction() and hasAnyAncestor(isPopup()))
        .fetchSemanticsNodes()
        .mapNotNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } }

    /** R2.6: no status text; accessibility services hear the status as the tile's state. */
    @Test
    fun tilesSayTheirStatusWithoutRowButtons() {
        compose.onNode(hasText("Squoosh") and hasStateDescription(string(R.string.home_not_installed))).assertExists()
        assertTrue(
            "no status text",
            compose.onAllNodes(hasText(string(R.string.status_fix_required)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            "no ⋮ buttons",
            compose.onAllNodes(hasContentDescription(string(R.string.action_app_options, "Example"))).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            "no row buttons",
            compose.onAllNodes(hasContentDescription(string(R.string.action_fix_app, "Example"))).fetchSemanticsNodes().isEmpty(),
        )
        // The uninstalled app follows in the same grid, beside the installed one on a 400 dp phone.
        assertEquals("one line of tiles", bounds("Example").top, bounds("Squoosh").top)
        assertTrue("Squoosh comes after Example", bounds("Squoosh").left > bounds("Example").left)
    }

    /** R3.3: the tiles slide up under a notice that goes, and the space between tiles doesn't go in one step at the end. */
    @Test
    @Category(NeedsBuilder::class)
    fun theTilesSlideUpUnderADismissedNotice() {
        // Each of the notice's paragraphs is a text of its own.
        val notice = string(R.string.other_key_notice).substringBefore("\n\n")
        compose.onNodeWithText(notice).assertExists()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(string(R.string.action_dismiss)).performClick()
        val tops = generateSequence { bounds("Example").top.also { compose.mainClock.advanceTimeByFrame() } }.take(FRAMES).toList()
        val steps = tops.zipWithNext { before, after -> before - after }
        val fastest = steps.indices.maxBy { steps[it] }
        assertTrue("the tiles didn't move: $tops", tops.first() - tops.last() > 50f)
        assertTrue("they jumped: $steps", steps[fastest] < (tops.first() - tops.last()) / 4)
        assertTrue("they moved again at the end: $steps", steps.drop(fastest).zipWithNext().all { (before, after) -> after <= before + 1f })
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText(notice).assertDoesNotExist()
        assertEquals("they ended elsewhere", tops.last(), bounds("Example").top, 0.5f)
    }

    /** R2.2, R11.7: the pending action first, then Edit and Remove. */
    @Test
    @Category(NeedsBuilder::class)
    fun aTileSignedWithAnotherKeyOffersFixEditAndRemove() {
        compose.onNodeWithText("Example").performTouchInput { longClick() }
        assertEquals(listOf(R.string.action_fix, R.string.action_edit, R.string.action_remove).map { string(it) }, menuItems())
    }

    @Test
    fun anUninstalledTileOffersTheListsActions() {
        compose.onNodeWithText("Squoosh").performTouchInput { longClick() }
        assertEquals(listOf(R.string.action_reinstall, R.string.action_edit, R.string.action_remove).map { string(it) }, menuItems())
    }

    @Test
    fun theSwitchGoesBackToTheListAndIsKept() {
        compose.onNodeWithContentDescription(string(R.string.action_show_list)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) {
            compose.onAllNodes(hasContentDescription(string(R.string.action_app_options, "Example"))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(string(R.string.action_show_tiles)).assertExists()
        assertEquals(HomeLayout.LIST, TestApps.app.container.settings.homeLayout.value)
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L

        /** A second of them, which is longer than a notice takes to go. */
        const val FRAMES = 60
    }
}
