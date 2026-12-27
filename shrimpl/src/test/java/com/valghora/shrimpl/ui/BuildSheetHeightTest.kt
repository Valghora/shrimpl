package com.valghora.shrimpl.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.BackupReminder
import com.valghora.shrimpl.ui.common.BackupReminderDialog
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.BuildSheets
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.LocalBuildSheets
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private var state by mutableStateOf<BuildState>(running(BuildStage.BUILDING))

    private fun running(stage: BuildStage, waiting: Boolean = false) =
        BuildState.Running(stage, "Wikipedia", BuildKind.UPDATE, waitingForUser = waiting)

    private val title get() = string(R.string.build_title_updating_one, "Wikipedia")
    private val waitingLabel get() = string(R.string.step_waiting_for_you)
    private val showInstaller get() = string(R.string.action_show_installer)

    private fun show(fromApp: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ShrimplTheme(ThemeSetting.DARK) {
                BuildSheet(state, FakeBuildActions(), onOpen = {}, fromApp = fromApp)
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

        state = running(BuildStage.INSTALLING, waiting = true)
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
        state = running(BuildStage.INSTALLING, waiting = true)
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

    /** R11.13: nothing of Android's is open over an install that went on while Shrimpl was closed, so Cancel is Shrimpl's. */
    @Test
    fun anInstallThatWentOnCanBeCancelled() {
        state = running(BuildStage.INSTALLING)
        show()
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsNotEnabled()
        state = BuildState.Running(BuildStage.INSTALLING, "Wikipedia", BuildKind.UPDATE, agreed = true)
        settle(500)
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsEnabled()
        compose.onNodeWithText(showInstaller).assertDoesNotExist()
        state = BuildState.Running(BuildStage.INSTALLING, "Wikipedia", BuildKind.UPDATE, agreed = true, cancelling = true)
        settle(500)
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsNotEnabled()
    }

    /** R11.13: the window knows that it shows a build, for as long as its sheet is there. */
    @Test
    fun theWindowKnowsOfItsSheet() = holdsBack { BuildSheet(state, FakeBuildActions(), onOpen = {}) }

    /** R5.3, R11.13: the reminder follows a build's sheet, and an earlier build waits for it too. */
    @Test
    fun theWindowKnowsOfItsReminder() {
        val settings = TestApps.app.container.settings
        settings.askForBackup()
        holdsBack { BackupReminderDialog(BackupReminder(settings), onBackUp = {}, onNotNow = {}) }
    }

    private fun holdsBack(content: @Composable () -> Unit) {
        val sheets = BuildSheets()
        var shows by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalBuildSheets provides sheets) {
                ShrimplTheme(ThemeSetting.DARK) { if (shows) content() }
            }
        }
        compose.waitForIdle()
        val closed = CoroutineScope(Dispatchers.Default).async { sheets.awaitNone() }
        Thread.sleep(1_000)
        assertFalse("the sheet is open", closed.isCompleted)
        shows = false
        compose.waitForIdle()
        runBlocking { withTimeout(10_000) { closed.await() } }
    }

    /** R11.11: the rebuild page starts by asking, at the height it keeps through the build. */
    @Test
    fun theRebuildPageKeepsItsHeightFromTheQuestionOn() {
        state = BuildState.Confirming("Wikipedia")
        show(fromApp = true)
        val asked = compose.onNodeWithText(string(R.string.rebuild_title, "Wikipedia")).getUnclippedBoundsInRoot().top
        val confirmation = compose.onNodeWithText(string(R.string.stage_confirmation)).getUnclippedBoundsInRoot().top
        compose.onNodeWithText(string(R.string.action_rebuild)).assertIsEnabled()

        state = running(BuildStage.RENDERING_ICON)
        settle(1000)
        assertEquals("the build starting moved the sheet", asked, titleTop())
        assertEquals("the first step moved", confirmation, compose.onNodeWithText(string(R.string.stage_confirmation)).getUnclippedBoundsInRoot().top)
        compose.onNodeWithText(string(R.string.rebuild_page_text, "Wikipedia")).assertExists()
        compose.onNodeWithText(string(R.string.action_rebuild)).assertDoesNotExist()
    }
}
