package com.valghora.shrimpl.ui

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasNoClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * R1.1 and R3.5: beside the list, an app's settings page puts its name over the form's column, starting
 * where the section labels start, with the bar's buttons at the column's end, no X, and a back arrow only where
 * there is a page to go back to. With one pane a back arrow comes before the title.
 */
@RunWith(RobolectricTestRunner::class)
class FormTitleTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ShrimplActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun open(width: Int, height: Int) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp")
        TestApps.save()
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
        compose.onNodeWithContentDescription(string(R.string.action_app_options, "Squoosh")).performClick()
        compose.onNodeWithText(string(R.string.action_edit)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(string(R.string.section_general))).fetchSemanticsNodes().isNotEmpty() }
    }

    private val density get() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().layoutInfo.density.density

    private fun SemanticsNode.left() = boundsInRoot.left / density

    /** The settings page's title: the topmost "Squoosh" right of [after] dp. */
    /** Where a section label starts: its 24 dp icon, 10 dp before the title's text (R3.3). */
    private fun sectionStart(label: Int) = compose.onNodeWithText(string(label)).fetchSemanticsNode().left() - 34f

    private fun title(after: Float) = compose.onAllNodes(hasText("Squoosh"))
        .fetchSemanticsNodes()
        .filter { it.left() > after }
        .minBy { it.boundsInRoot.top }

    /** The top bar's button called [label], in dp, or null while there is none. */
    private fun button(label: Int) = compose.onAllNodes(hasContentDescription(string(label))).fetchSemanticsNodes().firstOrNull()?.boundsInRoot

    /**
     * The large title starts where the section labels [sections] do, over their icons, with nothing before it and the
     * bar's buttons on its line.
     */
    private fun assertTitleOverColumn(sections: Float, title: String) {
        val backup = requireNotNull(button(R.string.backup_or_restore)) { "no buttons" }
        val heading = compose.onAllNodes(hasText(title)).fetchSemanticsNodes()
            .filter { it.left() > sections - 2f }
            .minBy { it.boundsInRoot.top }
        assertEquals("the title starts where the sections do", sections, heading.left(), 1f)
        assertEquals("the buttons are on its line", heading.boundsInRoot.center.y / density, backup.center.y / density, 4f)
        assertNull("a back arrow with no page to go back to", button(R.string.action_back))
        assertNull("an X", button(R.string.action_close))
    }

    /** The bar's 48 dp buttons, from the start: [labels], each right after the one before. */
    private fun assertInARow(vararg labels: Int) {
        val buttons = labels.map { requireNotNull(button(it)) { string(it) } }
        for ((a, b) in buttons.zipWithNext()) assertEquals("right after each other", 48f, (b.center.x - a.center.x) / density, 1f)
    }

    @Test
    fun besideTheListTheTitleLinesUpWithTheColumn() {
        open(1280, 800)
        // The list pane is Material's 412 dp, its card 16 dp in from the window's edge. Its ⋮ buttons end
        // 8 dp inside the card (the rows' inset).
        val listEnd = compose.onNode(hasContentDescription(string(R.string.action_app_options, "Example"))).fetchSemanticsNode()
            .boundsInRoot.right / density
        assertEquals("the list's ⋮ buttons end 8 dp inside its 412 dp pane", 404f, listEnd, 1f)
        // The first category's row, 4 dp before where a section's label would start (R3.5).
        val sections = compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().left() + 4f
        assertTrue("the column is beside the list", sections > listEnd)
        assertTitleOverColumn(sections, "Squoosh")
        assertInARow(R.string.backup_or_restore, R.string.action_more)
        assertLastIconEndsAtTheColumn(R.string.action_more, halfWidth = 2f, item = R.string.section_general)
    }

    /**
     * What shows of the bar's last icon, [halfWidth] dp to each side of its button's middle, ends 4 dp inside the
     * column, as far as the title starts inside it. The column is as wide as its [item].
     */
    private fun assertLastIconEndsAtTheColumn(button: Int, halfWidth: Float, item: Int) {
        val column = compose.onAllNodes(hasText(string(item))).fetchSemanticsNodes().maxBy { it.boundsInRoot.width }.boundsInRoot.right / density
        val icon = requireNotNull(button(button)).center.x / density + halfWidth
        assertEquals("the last icon ends with the column", column - 4f, icon, 1f)
    }

    /** The back arrow's icon starts where the section labels [sections] do, then comes the [title]. */
    private fun assertArrowStartsTheBar(sections: Float, title: String) {
        val arrow = requireNotNull(button(R.string.action_back)) { "no back arrow" }
        assertEquals("the arrow starts where the sections do", sections, arrow.center.x / density - 12f, 1f)
        // The button is 48 dp wide and the title 8 dp after it, whatever the bounds of the button's semantics.
        val heading = compose.onNode(hasText(title) and isHeading() and hasNoClickAction()).fetchSemanticsNode()
        assertEquals("the title follows the arrow", arrow.center.x / density + 32f, heading.left(), 1f)
        assertEquals("on its line", heading.boundsInRoot.center.y / density, arrow.center.y / density, 4f)
        assertNull("an X", button(R.string.action_close))
    }

    /** R2.3, R3.5: beside the list a category's page starts with a back arrow to the categories. */
    @Test
    fun besideTheListACategoryHasAnArrowBackToTheCategories() {
        open(1280, 800)
        val sections = compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().left() + 4f
        compose.openCategory(R.string.section_page)
        assertArrowStartsTheBar(sections, string(R.string.section_page))
        assertNull("the categories' menu", button(R.string.action_more))
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        await(R.string.section_general)
        assertNull("nothing is left to go back to", button(R.string.action_back))
    }

    /** Settings opened over an app's page with one pane, in a window that then grows to two: the arrow goes to that page. */
    @Test
    fun besideTheListTheArrowShowsOnlyWithAPageToGoBackTo() {
        open(420, 900)
        scenario?.onActivity { it.onKeyShortcut(KeyEvent.KEYCODE_COMMA, KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, KeyEvent.META_CTRL_ON)) }
        await(R.string.settings_appearance)
        assertInARow(R.string.action_back)

        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        scenario?.recreate()
        await(R.string.settings_appearance)
        assertArrowStartsTheBar(sectionStart(R.string.settings_appearance), string(R.string.settings_title))
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        await(R.string.section_general)
        assertNull("nothing is left to go back to", button(R.string.action_back))
    }

    private fun await(text: Int) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(string(text))).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    /**
     * R3.5: Shrimpl's Settings has the same bar as an app's settings page, without its ⋮, and its column is
     * centred in the detail pane.
     */
    @Test
    fun settingsHasTheSameBarWithItsColumnCentred() {
        open(1280, 800)
        compose.onNodeWithContentDescription(string(R.string.settings_title)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(string(R.string.settings_appearance))).fetchSemanticsNodes().isNotEmpty() }
        val sections = sectionStart(R.string.settings_appearance)
        assertTitleOverColumn(sections, string(R.string.settings_title))
        assertLastIconEndsAtTheColumn(R.string.backup_or_restore, halfWidth = 9f, item = R.string.theme_mode)

        // The detail pane runs from the list pane's end plus the 24 dp gap to 16 dp from the window's edge.
        val paneStart = 412f + 24f
        val paneEnd = 1280f - 16f
        val item = compose.onAllNodes(hasText(string(R.string.theme_mode))).fetchSemanticsNodes().maxBy { it.boundsInRoot.width }
        val itemCenter = item.boundsInRoot.center.x / density
        assertEquals("the column is centred in the pane", (paneStart + paneEnd) / 2, itemCenter, 3f)
    }

    /** R3.5: with one pane the large title shrinks to the usual bar size as the page scrolls; the arrow stays put. */
    @Test
    fun onAPhoneTheTitleShrinksAsThePageScrolls() {
        open(420, 400)
        fun titleSize() = mutableListOf<TextLayoutResult>().also { result ->
            compose.onNode(hasText("Squoosh") and isHeading()).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(result) }
        }.single().layoutInput.style.fontSize
        fun arrow() = compose.onNode(hasContentDescription(string(R.string.action_back))).fetchSemanticsNode().boundsInRoot
        assertInARow(R.string.backup_or_restore, R.string.action_more)
        assertEquals("the large title", 32.sp, titleSize())
        val arrowBefore = arrow()
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(string(R.string.section_window)))).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()
        assertEquals("the title once scrolled", 22.sp, titleSize())
        // Found on a device: the bar shrank as it collapsed and moved the arrow up with it.
        assertEquals("the back arrow stays where it was", arrowBefore, arrow())
    }
}
