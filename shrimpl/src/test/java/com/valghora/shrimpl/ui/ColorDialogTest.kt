package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.Spectrum
import com.valghora.shrimpl.core.Swatches
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.form.ColorPicker
import com.valghora.shrimpl.ui.form.SPECTRUM_TAG
import com.valghora.shrimpl.ui.form.SWATCHES_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R3.3: the color dialog's body (the dialog itself, whose field Robolectric can't focus, is
 * docs/TESTING.md's emulator `ColorDialogFlowTest`): its tabs, its Hues, Grid and Slider, the
 * hex field they share, and the reset button that returns to the site's color.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class ColorDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(initial: String = "#123456", reset: String = "#5865F2", emptyLabel: String? = null) {
        compose.setContent {
            var text by remember { mutableStateOf(initial) }
            MaterialTheme { Box(Modifier.testTag(PICKER)) { ColorPicker(initial, text, reset, emptyLabel, onOkay = {}) { text = it } } }
        }
    }

    private fun field() = compose.onNode(hasSetTextAction())

    private fun fieldText(): String =
        field().fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun tab(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    /** Every tab fills the same area, so switching tabs doesn't resize the dialog. */
    @Test
    fun everyTabIsTheSameSize() {
        show()
        val sizes = listOf(R.string.color_tab_hues, R.string.color_tab_grid, R.string.color_tab_slider).map { label ->
            tab(label).performClick()
            compose.waitForIdle()
            compose.onNodeWithTag(PICKER).fetchSemanticsNode().size
        }
        assertEquals("the dialog's body changes size between tabs: $sizes", 1, sizes.toSet().size)
    }

    @Test
    fun opensOnHuesWithTheTabsAsRadioButtons() {
        show()
        tab(R.string.color_tab_hues).assertIsOn()
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        assertEquals(3, compose.onAllNodes(radio).fetchSemanticsNodes().size)
        compose.onNodeWithTag(SPECTRUM_TAG).assertIsDisplayed()
        assertEquals("#123456", fieldText())
    }

    /** Hues, Grid and Slider stand 8 dp apart, as wide as each other, whichever is selected. */
    @Test
    fun theTabsStandApartInOneSize() {
        show()
        val labels = listOf(R.string.color_tab_hues, R.string.color_tab_grid, R.string.color_tab_slider)
        labels.forEach { selected ->
            tab(selected).performClick()
            compose.waitForIdle()
            val tabs = labels.map { tab(it).fetchSemanticsNode().boundsInRoot }
            val density = compose.density.density
            tabs.zipWithNext().forEach { (one, next) -> assertEquals("the gap", 8f, (next.left - one.right) / density, 1f) }
            tabs.forEach { assertEquals("a tab's width", tabs[0].width, it.width, 2f) }
        }
    }

    @Test
    fun theSpectrumPicksTheColorUnderTheFinger() {
        show()
        compose.onNodeWithTag(SPECTRUM_TAG).performTouchInput { click(center) }
        assertEquals(Spectrum.at(0.5f, 0.5f).toHex(), fieldText())
    }

    @Test
    fun aSwatchIsPickedAndNamed() {
        show()
        tab(R.string.color_tab_grid).performClick()
        tab(R.string.color_tab_grid).assertIsOn()
        // The top-left swatch: the first gray, white.
        compose.onNodeWithTag(SWATCHES_TAG).performTouchInput { click(androidx.compose.ui.geometry.Offset(width / (2f * Swatches.COLUMNS), height / (2f * Swatches.ROWS))) }
        assertEquals(Swatches.color(0, 0), fieldText())
        val state = compose.onNodeWithTag(SWATCHES_TAG).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertEquals(string(R.string.color_swatch, string(R.string.color_gray), 1), state)
    }

    @Test
    fun typingAColorMovesTheSliders() {
        show()
        field().performTextReplacement("#3D9ADB")
        tab(R.string.color_tab_slider).performClick()
        compose.onNodeWithText("205°").assertExists()
        compose.onNodeWithText("72%").assertExists()
        compose.onNodeWithText("86%").assertExists()
    }

    @Test
    fun resetReturnsToTheSitesColorThenTurnsOff() {
        show()
        val reset = compose.onNodeWithContentDescription(string(R.string.action_reset_color))
        reset.assertIsEnabled().performClick()
        assertEquals("#5865F2", fieldText())
        reset.assertIsNotEnabled()
    }

    @Test
    fun anAutomaticColorResetsToEmpty() {
        val auto = string(R.string.field_auto_contrast)
        show(initial = "#FFFFFF", reset = "", emptyLabel = auto)
        compose.onNodeWithContentDescription(string(R.string.action_reset_auto)).performClick()
        assertEquals("", fieldText())
        compose.onNodeWithContentDescription(string(R.string.action_reset_auto)).assertIsNotEnabled()
    }

    @Test
    fun theColorAndTabSurviveRecreation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var text by rememberSaveable { mutableStateOf("#123456") }
            MaterialTheme { ColorPicker("#123456", text, "#5865F2", null, onOkay = {}) { text = it } }
        }
        tab(R.string.color_tab_slider).performClick()
        field().performTextReplacement("#CC5500")
        restoration.emulateSavedInstanceStateRestore()
        tab(R.string.color_tab_slider).assertIsOn()
        assertEquals("#CC5500", fieldText())
    }

    /** A short window: the picker scrolls, and every control is reachable. */
    @Config(qualifiers = "w400dp-h400dp")
    @Test
    fun everythingIsReachableInAShortWindow() {
        show()
        compose.onNodeWithContentDescription(string(R.string.action_reset_color)).performScrollTo().assertIsDisplayed()
        field().performScrollTo().assertIsDisplayed()
    }

    private companion object {
        const val PICKER = "picker"
    }
}
