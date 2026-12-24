package com.valghora.shrimpl.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.build.WebAppFactory
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * docs/SHRIMPL_SPEC.md R3.4 and R6.5: the build sheet keeps one height through a build's steps, the
 * system's confirmation and the wait for the user, and "Waiting for you" with Show installer appears
 * only once the user has left the confirmation unfinished, not while it opens or after approving.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class BuildSheetHeightTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf<BuildState>(running(WebAppFactory.Stage.BUILDING))

    private fun running(stage: WebAppFactory.Stage, waiting: Boolean = false) =
        BuildState.Running(stage, "Wikipedia", BuildKind.UPDATE, waitingForUser = waiting)

    private val title get() = string(R.string.build_title_updating_one, "Wikipedia")
    private val waitingLabel get() = string(R.string.step_waiting_for_you)
    private val showInstaller get() = string(R.string.action_show_installer)

    private fun show(fromApp: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ShrimplTheme(ThemeSetting.DARK) {
                BuildSheet(state, onCancel = {}, onShowInstaller = {}, onRetry = {}, onFix = {}, onOpen = {}, onDone = {}, fromApp = fromApp)
            }
        }
        settle(1000)
    }

    private fun settle(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun titleTop() = compose.onNodeWithText(title).getUnclippedBoundsInRoot().top

    @Test
    fun theSheetKeepsOneHeightThroughTheWait() {
        show()
        val top = titleTop()
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsEnabled()

        state = running(WebAppFactory.Stage.INSTALLING, waiting = true)
        settle(500)
        assertEquals("the system's screen opening moved the sheet", top, titleTop())
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsNotEnabled()
        compose.onNodeWithText(waitingLabel).assertDoesNotExist()

        settle(3000)
        compose.onNodeWithText(waitingLabel).assertExists()
        compose.onNodeWithText(showInstaller).assertExists()
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsEnabled()
        assertEquals("waiting for the user moved the sheet", top, titleTop())
    }

    @Test
    fun returningAfterTheConfirmationCoveredShrimplWaitsBeforeOffering() {
        state = running(WebAppFactory.Stage.INSTALLING, waiting = true)
        show()
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.STARTED)
        settle(5000)
        compose.onNodeWithText(waitingLabel).assertDoesNotExist()

        scenario.moveToState(Lifecycle.State.RESUMED)
        settle(1000)
        compose.onNodeWithText(waitingLabel).assertDoesNotExist()
        compose.onNodeWithText(showInstaller).assertDoesNotExist()
        settle(1000)
        compose.onNodeWithText(waitingLabel).assertExists()
        compose.onNodeWithText(showInstaller).assertExists()
    }

    /** R11.11: the rebuild page starts by asking, at the height it keeps through the build. */
    @Test
    fun theRebuildPageKeepsItsHeightFromTheQuestionOn() {
        state = BuildState.Confirming("Wikipedia")
        show(fromApp = true)
        val asked = compose.onNodeWithText(string(R.string.rebuild_title, "Wikipedia")).getUnclippedBoundsInRoot().top
        val confirmation = compose.onNodeWithText(string(R.string.stage_confirmation)).getUnclippedBoundsInRoot().top
        compose.onNodeWithText(string(R.string.action_rebuild)).assertIsEnabled()

        state = running(WebAppFactory.Stage.RENDERING_ICON)
        settle(1000)
        assertEquals("the build starting moved the sheet", asked, titleTop())
        assertEquals("the first step moved", confirmation, compose.onNodeWithText(string(R.string.stage_confirmation)).getUnclippedBoundsInRoot().top)
        compose.onNodeWithText(string(R.string.rebuild_page_text, "Wikipedia")).assertExists()
        compose.onNodeWithText(string(R.string.action_rebuild)).assertDoesNotExist()
    }
}
