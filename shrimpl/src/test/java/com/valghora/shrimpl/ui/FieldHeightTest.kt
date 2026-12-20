package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import com.valghora.shrimpl.ui.common.AppTextField
import com.valghora.shrimpl.ui.common.TooltipIconButton
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A text field keeps its height when it is focused (R3.1), so a dialog around it (Domains, say)
 * doesn't jump. Robolectric's font gives the two label positions different heights, as some device
 * fonts do.
 */
@RunWith(RobolectricTestRunner::class)
class FieldHeightTest {
    @get:Rule
    val compose = createComposeRule()

    private fun height(tag: String): Dp = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { it.bottom - it.top }

    @Test
    fun focusingAFieldKeepsItsHeight() {
        compose.setContent {
            MaterialTheme {
                Column {
                    AppTextField(
                        "", {}, label = "Add a domain", inDialog = true, modifier = Modifier.testTag("domain"),
                        trailingIcon = { TooltipIconButton("Add", {}) { Icon(Icons.Filled.Add, "Add") } },
                    )
                    AppTextField("", {}, label = "Width (dp)", inDialog = true, modifier = Modifier.testTag("width"))
                }
            }
        }
        val resting = listOf(height("domain"), height("width"))
        compose.onAllNodes(hasSetTextAction())[0].requestFocus()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(resting[0], height("domain"))
        compose.onAllNodes(hasSetTextAction())[1].requestFocus()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(resting[1], height("width"))
        assertEquals(resting[0], height("domain"))
    }
}
