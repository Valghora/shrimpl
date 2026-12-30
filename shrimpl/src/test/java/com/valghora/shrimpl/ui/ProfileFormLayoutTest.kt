package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.ui.common.LocalInPane
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.form.ProfileFormFields
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * docs/SHRIMPL_SPEC.md R3.5: beside the list the app settings form is one centred column of at most
 * 720 dp; with one pane it fills the window, to 924 dp at most.
 */
// A screen wider than every pane tried, so each pane gets its full width (Robolectric's default is 320 dp).
@Config(qualifiers = "w1600dp-h1200dp")
@RunWith(RobolectricTestRunner::class)
class ProfileFormLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val draft = WebAppDraft.create(
        ProfileForm.from(
            Profile(
                name = "Example",
                appId = "example",
                startUrl = "https://example.com/",
                internalDomains = listOf("example.com"),
                iconBackground = "#3367D6",
            ),
        ),
        brand = null,
        website = null,
    )

    /** The Name item's left and right edges in a pane [pane] wide, in dp; beside the list if [inPane]. */
    private fun nameItemEdges(pane: Dp, inPane: Boolean = true): Pair<Float, Float> {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalInPane provides inPane) {
                    Box(Modifier.width(pane).height(1600.dp)) {
                        ProfileFormFields(draft, onChange = {}, hints = emptyMap(), notes = emptyList(), messages = MessageState())
                    }
                }
            }
        }
        val bounds = compose.onNodeWithText("Name").fetchSemanticsNode().boundsInRoot
        val density = compose.density.density
        return bounds.left / density to bounds.right / density
    }

    private fun assertBeside(pane: Dp, expectedWidth: Float) {
        val (left, right) = nameItemEdges(pane)
        assertEquals("column width in a $pane pane", expectedWidth, right - left, 1f)
        assertEquals("the column is centred in a $pane pane", (pane.value - expectedWidth) / 2, left, 1f)
    }

    @Test
    fun aWideDesktopPaneCentresTheWidestColumn() = assertBeside(1400.dp, 720f)

    @Test
    fun aNewWindowsPaneDoesToo() = assertBeside(828.dp, 720f)

    @Test
    fun aNarrowerPaneShrinksTheColumn() = assertBeside(700.dp, 700f - 2 * SIDE_MARGIN)

    @Test
    fun phoneWidthUsesTheFullWidth() {
        val (left, right) = nameItemEdges(400.dp, inPane = false)
        assertEquals(16f, left, 1f)
        assertEquals(400f - 32f, right - left, 1f)
    }

    @Test
    fun onePaneFillsASnappedWindow() {
        // R3.5: one pane shows under 840 dp filling the screen, and under 1200 dp sharing it.
        val (left, right) = nameItemEdges(881.dp, inPane = false)
        assertEquals(881f - 32f, right - left, 1f)
        assertEquals(16f, left, 1f)
    }

    @Test
    fun onePaneOnAWiderWindowStopsAt924DpCentred() {
        val (left, right) = nameItemEdges(1100.dp, inPane = false)
        assertEquals(924f, right - left, 1f)
        assertEquals((1100f - 924f) / 2, left, 1f)
    }

    private companion object {
        const val SIDE_MARGIN = 24f
    }
}
