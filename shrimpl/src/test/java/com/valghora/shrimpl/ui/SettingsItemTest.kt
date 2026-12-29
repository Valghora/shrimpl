package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R3.3: every description in a section wraps at one line, 24 dp before the section's widest trailing
 * element, so none runs up against a value or switch, and the line moves when that element's width does.
 * An item eases to another height as it is greyed out.
 */
@Config(qualifiers = "w1280dp-h800dp")
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class SettingsItemTest {
    @get:Rule
    val compose = createComposeRule()

    // Robolectric's text is narrow (about 1 dp a character), so these are long enough to wrap there.
    private val agent = "Site will request the desktop layout, which some sites only offer to computers. ".repeat(12)
    private val battery = "Pauses the site while battery saver is enabled; notifications wait until the app resumes. ".repeat(12)

    /** R3.3: the section title is a heading, and its icon, being decorative, adds nothing to it. */
    @Test
    fun theTitleIsAHeadingAndItsIconIsNotHeard() {
        compose.setContent {
            MaterialTheme {
                SettingsSection("Power", R.drawable.ic_section_power) { SettingsItem("Stay connected") }
            }
        }
        compose.onNode(hasText("Power") and isHeading()).assertExists()
        assertTrue("the icon is heard", compose.onAllNodes(hasContentDescription("", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun descriptionsWrapBeforeTheSectionsWidestTrailingElement() {
        compose.setContent {
            MaterialTheme {
                SettingsSection("Behavior", R.drawable.ic_section_behavior, Modifier.width(680.dp)) {
                    // A wide value, as a dropdown shows, and a switch narrower than it.
                    SettingsItem("User agent", summary = agent.trim(), trailing = { Spacer(Modifier.size(160.dp, 24.dp).testTag("value")) })
                    SettingsItem("Pause in battery saver", summary = battery.trim(), trailing = { Switch(false, {}) })
                }
            }
        }
        compose.waitForIdle()
        fun dp(px: Float) = px / compose.onNodeWithTag("value").fetchSemanticsNode().layoutInfo.density.density
        fun right(text: String) = dp(compose.onNodeWithText(text.trim()).fetchSemanticsNode().boundsInRoot.right)
        val line = dp(compose.onNodeWithTag("value").fetchSemanticsNode().boundsInRoot.left) - 24f
        assertTrue("the user agent description ends at the line (${right(agent)}, line $line)", right(agent) <= line + 0.5f)
        assertTrue("so does the one beside the narrower switch (${right(battery)}, line $line)", right(battery) <= line + 0.5f)
        // Lines end on whole words, so each ends within a word of the line, not short of it.
        assertTrue("the user agent description uses the room up to the line", right(agent) > line - 40f)
        assertTrue("so does the battery saver one, which has more room beside its own switch", right(battery) > line - 40f)
    }

    /** A button too long to stand beside the text goes under it, and leaves the texts of the section their room. */
    @Test
    fun aLongButtonGoesUnderItsText() {
        compose.setContent {
            MaterialTheme {
                SettingsSection("Data", R.drawable.ic_section_page, Modifier.width(400.dp)) {
                    SettingsItem("Saved data", summary = "12 MB", button = { Spacer(Modifier.size(240.dp, 40.dp).testTag("long")) })
                    SettingsItem("Cache", summary = agent.trim(), button = { Spacer(Modifier.size(80.dp, 40.dp).testTag("short")) })
                }
            }
        }
        val bounds = { tag: String -> compose.onNodeWithTag(tag).getUnclippedBoundsInRoot() }
        val text = { text: String -> compose.onNodeWithText(text).getUnclippedBoundsInRoot() }
        assertEquals("12 under the text, at the end", (text("12 MB").bottom + 12.dp) to 380.dp, bounds("long").let { it.top to it.right })
        assertEquals(380.dp, bounds("short").right)
        assertTrue("it is beside its text", bounds("short").top < text(agent.trim()).bottom)
        assertTrue("the text has the room up to its own button", text(agent.trim()).right > bounds("short").left - 64.dp)
    }

    /** A greyed-out item says what it needs, which can take another height than its value; the ones under it move along. */
    @Test
    fun anItemEasesToItsNewHeightAsItIsGreyedOut() {
        var enabled by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                SettingsSection("Page", R.drawable.ic_section_page, Modifier.width(680.dp)) {
                    // Robolectric's text is as tall however many lines it has, so this one has a line or none.
                    SettingsItem("Custom header color", summary = if (enabled) null else "Needs Header color set to Custom", enabled = enabled, onClick = {})
                    SettingsItem("Dark mode")
                }
            }
        }
        compose.waitForIdle()
        fun top() = compose.onNodeWithText("Dark mode").fetchSemanticsNode().boundsInRoot.top
        /** The places of the item below through a change of [enabled] and the second after it. */
        fun change(): List<Float> {
            val start = top()
            compose.mainClock.autoAdvance = false
            enabled = !enabled
            val tops = List(60) { compose.mainClock.advanceTimeByFrame().let { top() } }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("it moved again at the end", tops.last(), top(), 0.5f)
            return listOf(start) + tops
        }
        fun assertEases(tops: List<Float>) {
            val way = abs(tops.last() - tops.first())
            assertTrue("the height stayed: $tops", way > 20f)
            assertTrue("it jumped: $tops", tops.zipWithNext().all { (one, next) -> abs(next - one) < way / 2 })
        }
        val shrinks = change()
        assertEases(shrinks)
        assertTrue(shrinks.last() < shrinks.first())
        val grows = change()
        assertEases(grows)
        assertEquals("it didn't come back to its height", shrinks.first(), grows.last(), 0.5f)
    }

    @Test
    fun theLineFollowsATrailingElementThatChangesWidth() {
        var wide by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                SettingsSection("Behavior", R.drawable.ic_section_behavior, Modifier.width(680.dp)) {
                    SettingsItem("User agent", summary = agent.trim(), trailing = { Spacer(Modifier.size(if (wide) 160.dp else 60.dp, 24.dp).testTag("value")) })
                    SettingsItem("Pause in battery saver", summary = battery.trim(), trailing = { Switch(false, {}) })
                }
            }
        }
        compose.waitForIdle()
        fun right(text: String) = compose.onNodeWithText(text.trim()).fetchSemanticsNode().boundsInRoot.right
        val before = right(battery)
        wide = true
        compose.waitForIdle()
        val line = compose.onNodeWithTag("value").fetchSemanticsNode().boundsInRoot.left - with(compose.density) { 24.dp.toPx() }
        assertTrue("the other item's text moved in with the wider value (${right(battery)}, was $before)", right(battery) < before)
        assertTrue("and ends at the new line (${right(battery)}, line $line)", right(battery) <= line + 1f)
    }
}
