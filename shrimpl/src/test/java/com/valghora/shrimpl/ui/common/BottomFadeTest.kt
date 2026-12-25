package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Buttons that float over a page's bottom and the fade under them never hide what has keyboard focus
 * (docs/SHRIMPL_SPEC.md R1.3): an item below them scrolls up to the top of the fade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w420dp-h900dp")
class BottomFadeTest {
    @get:Rule
    val compose = createComposeRule()

    private val focus = FocusRequester()

    /** Twenty items of 100 dp, twice as tall as the window; the thirteenth, out of sight, can take focus. */
    @Composable
    private fun Items() = repeat(20) { index ->
        val item = Modifier.fillMaxWidth().height(100.dp)
        Box(if (index == 12) item.testTag(ITEM).focusRequester(focus).focusable() else item)
    }

    private fun focusItem() {
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        compose.onNodeWithTag(ITEM).assertIsFocused()
    }

    @Test
    fun aFocusedSettingStopsAtTheFade() {
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { FormColumnLayout(bottom = 128.dp, fade = 128.dp) { Items() } } }
        focusItem()
        assertEquals(900f - 128f, compose.onNodeWithTag(ITEM).getUnclippedBoundsInRoot().bottom.value, 1f)
    }

    @Test
    @Config(qualifiers = "w900dp-h900dp")
    fun aFocusedSettingBesideTheListStopsAtTheFadeToo() {
        compose.setContent {
            ShrimplTheme(ThemeSetting.DARK) {
                CompositionLocalProvider(LocalInPane provides true) { FormColumnLayout(bottom = 128.dp, fade = 128.dp) { Items() } }
            }
        }
        focusItem()
        assertEquals(900f - 128f, compose.onNodeWithTag(ITEM).getUnclippedBoundsInRoot().bottom.value, 1f)
    }

    @Test
    fun aFocusedItemInASheetStopsAtTheFade() {
        compose.setContent {
            ShrimplTheme(ThemeSetting.DARK) {
                FloatingButtonsLayout(buttons = { Button(onClick = {}) { Text(BUTTON) } }) { clearance ->
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = clearance)) { Items() }
                }
            }
        }
        focusItem()
        val fade = compose.onNodeWithText(BUTTON).getUnclippedBoundsInRoot().top - BUTTON_FADE
        // The button's touch target is up to 8 dp taller than the button.
        assertEquals(fade.value, compose.onNodeWithTag(ITEM).getUnclippedBoundsInRoot().bottom.value, 8f)
    }

    private companion object {
        const val ITEM = "item"
        const val BUTTON = "Done"
    }
}
