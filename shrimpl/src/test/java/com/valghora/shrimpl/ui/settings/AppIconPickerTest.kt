package com.valghora.shrimpl.ui.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * docs/SHRIMPL_SPEC.md R2.7: the App icon picker in the testing-setup skill's nine window sizes. Every
 * icon, the last included, can be reached and applied; Apply waits for a change; the icons fill even
 * rows: four in a phone's sheet, six in a wide one and eight in the popup beside two panes.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AppIconPickerTest(private val width: Int, private val height: Int) {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private var applied: AppIcon? = null

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp")
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                ShrimplTheme(ThemeSetting.LIGHT) {
                    AppIconPicker(AppIcon.ORIGINAL, onApply = { icon -> applied = icon }, onDismiss = {})
                }
            }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = scenario.close()

    private fun label(icon: AppIcon) = string(icon.label)

    @Test
    fun theLastIconCanBeChosenAndApplied() {
        val apply = compose.onNodeWithText(string(R.string.action_apply))
        apply.assertIsNotEnabled()
        // To the end, as a person scrolls: the space under the last row lifts it clear of the floating buttons.
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, END) }
        compose.onNodeWithText(label(AppIcon.CLEAR)).assertIsDisplayed().performClick()
        compose.onNodeWithText(label(AppIcon.CLEAR)).assertIsSelected()
        apply.assertIsDisplayed().assertIsEnabled().performClick()
        compose.waitUntil(TIMEOUT_MS) { applied != null }
        assertEquals(AppIcon.CLEAR, applied)
    }

    @Test
    fun iconsFillRowsOfFourOrSixInTheSheetAndEightInThePopup() {
        val top = { icon: AppIcon -> compose.onNodeWithText(label(icon)).getUnclippedBoundsInRoot().top }
        val first = top(AppIcon.entries.first())
        val perRow = AppIcon.entries.takeWhile { top(it) == first }.size
        // R1.1: two panes, and so a popup, from 840 dp, but never in a window shorter than 480 dp.
        val expected = when {
            width < MEDIUM_WIDTH -> 4
            width >= EXPANDED_WIDTH && height >= MEDIUM_HEIGHT -> 8
            else -> 6
        }
        assertEquals(expected, perRow)
        assertEquals("the rows come out even", 0, AppIcon.entries.size % perRow)
    }

    /** In the sheet, the icons fade out over the 56 dp above the buttons; scrolled to the end, none is left under it. */
    @Test
    fun theLastIconScrollsClearOfTheFade() {
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, END) }
        compose.waitForIdle()
        if (width >= EXPANDED_WIDTH && height >= MEDIUM_HEIGHT) return // The popup's buttons are under the icons, with no fade.
        val name = compose.onNodeWithText(label(AppIcon.CLEAR)).getUnclippedBoundsInRoot()
        val buttons = compose.onNodeWithText(string(R.string.action_apply)).getUnclippedBoundsInRoot()
        assertTrue("the last name ends ${buttons.top - name.bottom} above the buttons", buttons.top - name.bottom >= 56.dp)
    }

    companion object {
        private const val MEDIUM_WIDTH = 600
        private const val EXPANDED_WIDTH = 840
        private const val MEDIUM_HEIGHT = 480
        private const val TIMEOUT_MS = 5_000L
        private const val END = 100_000f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}x{1}dp")
        fun sizes(): List<Array<Any>> = listOf(400, 610, 900).flatMap { w -> listOf(400, 500, 1000).map { h -> arrayOf(w, h) } }
    }
}
