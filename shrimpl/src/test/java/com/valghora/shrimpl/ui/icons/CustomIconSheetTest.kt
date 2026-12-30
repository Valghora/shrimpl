package com.valghora.shrimpl.ui.icons

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** A message in the sources of a custom icon, which goes with its button, leaves the focus on them (docs/SHRIMPL_SPEC.md R1.7). */
@RunWith(RobolectricTestRunner::class)
class CustomIconSheetTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun assertDismissKeepsFocusOnTheSources() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { ShrimplTheme(ThemeSetting.DARK) { CustomIconSheet(onPicked = { _, _, _ -> }, onDismiss = {}) } } }
            settle()
            scenario.onActivity { ViewModelProvider(it)[CustomIconMessages::class.java].state.show(AppMessage.error(string(R.string.icon_unreadable))) }
            settle()
            val dismiss = compose.onNode(hasClickAction() and hasText(string(R.string.action_dismiss)))
            dismiss.requestFocus().assertIsFocused()
            press(scenario, KeyEvent.KEYCODE_ENTER)
            dismiss.assertDoesNotExist()
            // The sources as a whole have it: no control has, such as the sheet's handle, and Tab goes on to the first of them.
            compose.onNode(isFocused()).assertDoesNotExist()
            press(scenario, KeyEvent.KEYCODE_TAB)
            compose.onNode(hasClickAction() and hasText(string(R.string.icon_source_photos))).assertIsFocused()
        }
    }

    private fun press(scenario: ActivityScenario<ComponentActivity>, key: Int) {
        scenario.onActivity { TestApps.press(requireNotNull(ShadowDialog.getLatestDialog().window), key) }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w420dp-h900dp")
    fun dismissKeepsFocusInTheSheet() = assertDismissKeepsFocusOnTheSources()

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun dismissKeepsFocusInThePopup() = assertDismissKeepsFocusOnTheSources()
}
