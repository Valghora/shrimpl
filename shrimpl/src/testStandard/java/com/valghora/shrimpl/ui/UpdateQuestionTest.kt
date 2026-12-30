package com.valghora.shrimpl.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.container
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** docs/SHRIMPL_SPEC.md R14.9: Shrimpl's own window asks before updates from GitHub, whatever page is open. Without it nobody could ever allow them. */
@RunWith(RobolectricTestRunner::class)
class UpdateQuestionTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun theWindowAsks() {
        TestApps.save()
        val updates = requireNotNull(TestApps.app.container.updates)
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            compose.awaitHome()
            updates.checkNow()
            compose.onNodeWithText(string(R.string.update_allow_title)).assertExists()
            compose.onNode(hasText(string(R.string.action_cancel)) and hasClickAction()).performClick()
            compose.onNodeWithText(string(R.string.update_allow_title)).assertDoesNotExist()
            assertNull(updates.status.value.question)
        }
    }
}
