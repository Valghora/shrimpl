package com.valghora.shrimpl.ui.common

import android.graphics.Canvas
import android.graphics.Color
import android.view.inspector.WindowInspector
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.settings.AppIconPicker
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Buttons that float over a page's bottom and the fade under them never hide what has keyboard focus
 * (docs/SHRIMPL_SPEC.md R1.3): an item below them scrolls up to the top of the fade. What is as tall as its contents
 * fades out only for as long as there is more to scroll to.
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
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { CompositionLocalProvider(LocalPageRoom provides PageRoom(buttonHeight = 56.dp)) { FormColumnLayout { Items() } } } }
        focusItem()
        assertEquals(900f - 128f, compose.onNodeWithTag(ITEM).getUnclippedBoundsInRoot().bottom.value, 1f)
    }

    @Test
    @Config(qualifiers = "w900dp-h900dp")
    fun aFocusedSettingBesideTheListStopsAtTheFadeToo() {
        compose.setContent {
            ShrimplTheme(ThemeSetting.DARK) {
                CompositionLocalProvider(LocalInPane provides true) { CompositionLocalProvider(LocalPageRoom provides PageRoom(buttonHeight = 56.dp)) { FormColumnLayout { Items() } } }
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

    /** R2.7: the icons go on under the buttons, where nothing of them shows. */
    @Test
    @Config(qualifiers = "w420dp-h500dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theAppIconsAreHiddenBehindTheirButtons() {
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { AppIconPicker(AppIcon.entries.first(), {}, {}) } }
        compose.waitForIdle()
        val cancel = compose.onNodeWithText(string(R.string.action_cancel)).getUnclippedBoundsInRoot()
        val beside = compose.runOnUiThread {
            val view = WindowInspector.getGlobalWindowViews().last()
            val drawn = createBitmap(view.width, view.height).also { view.draw(Canvas(it)) }
            // The fade is solid from 16 dp under the buttons' upper edge.
            (20 until cancel.left.value.toInt() step 2).flatMap { x -> (16..40 step 4).map { drawn[x, cancel.top.value.toInt() + it] } }
        }
        assertEquals("something shows beside the buttons", 1, beside.distinct().size)
    }

    /** How bright the middle of the window is [fromEnd] dp from its bottom: 1 for the white items, 0 for the black behind them. */
    private fun brightness(fromEnd: Int): Float {
        compose.waitForIdle()
        return compose.runOnUiThread {
            val view = WindowInspector.getGlobalWindowViews().last()
            val drawn = createBitmap(view.width, view.height).also { view.draw(Canvas(it)) }
            Color.red(drawn[view.width / 2, view.height - (fromEnd * view.resources.displayMetrics.density).toInt()]) / 255f
        }
    }

    private fun showFadingColumn(items: Int): ScrollState {
        val scroll = ScrollState(0)
        compose.setContent {
            FadingColumn(ComposeColor.Black, Modifier.fillMaxWidth().height(900.dp), scroll) {
                repeat(items) { Box(Modifier.fillMaxWidth().height(100.dp).background(ComposeColor.White)) }
            }
        }
        return scroll
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun whatScrollsFadesOutUntilItsEnd() {
        val scroll = showFadingColumn(20)
        assertEquals("over the fade", 1f, brightness(BUTTON_FADE.value.toInt() + 4), 0.01f)
        assertTrue("halfway into the fade", brightness(28) in 0.2f..0.8f)
        assertEquals("at the buttons", 0f, brightness(2), 0.1f)
        compose.runOnUiThread { scroll.dispatchRawDelta(scroll.maxValue.toFloat()) }
        assertEquals("at the end", 1f, brightness(2), 0.01f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun whatFitsDoesNotFade() {
        showFadingColumn(9)
        assertEquals(1f, brightness(2), 0.01f)
    }

    @Test
    fun aFocusedItemInADialogStopsAtTheFade() {
        compose.setContent { FadingColumn(ComposeColor.Black) { Items() } }
        focusItem()
        assertEquals(900f - BUTTON_FADE.value, compose.onNodeWithTag(ITEM).getUnclippedBoundsInRoot().bottom.value, 1f)
    }

    private companion object {
        const val ITEM = "item"
        const val BUTTON = "Done"
    }
}
