package com.valghora.shrimpl

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A real key press reaches a bottom sheet, which Material doesn't close on Esc (docs/SHRIMPL_SPEC.md R1.1, R1.3). */
@RunWith(AndroidJUnit4::class)
class SheetKeysTest {
    @get:Rule
    val compose = createAndroidComposeRule<ShrimplActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun openFromTheBar(description: String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(description).performClick()
    }

    @Test
    fun escClosesTheSheetAndLeavesThePageUnderIt() {
        val step = context.getString(R.string.backup_title)
        openFromTheBar(context.getString(R.string.settings_title))
        openFromTheBar(context.getString(R.string.backup_or_restore))
        compose.waitUntil(10_000) { shows(step) }
        compose.waitForIdle()
        UiDevice.getInstance(instrumentation).pressKeyCode(KeyEvent.KEYCODE_ESCAPE)
        compose.waitUntil(10_000) { !shows(step) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(context.getString(R.string.backup_or_restore)).assertExists()
    }
}
