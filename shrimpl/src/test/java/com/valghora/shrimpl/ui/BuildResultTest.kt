package com.valghora.shrimpl.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.Batch
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BatchApp.Result
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.LocalSharingScreen
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * docs/SHRIMPL_SPEC.md R2.4 and R3.4: Update all and Fix all show one list of their apps, as tall at the end as at
 * the start, and one app's build ends with that app. The title says whether all, some or none are done, and Try again
 * shows only when it can help. The clock is paused, since a build's spinner never lets Compose go idle.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BuildResultTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private var state by mutableStateOf<BuildState>(BuildState.NeedsUnknownSources)
    private val actions = FakeBuildActions()

    @After
    fun tearDown() = scenario.close()

    private fun show(first: BuildState, width: Int = 411, height: Int = 891) {
        state = first
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp")
        compose.mainClock.autoAdvance = false
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                CompositionLocalProvider(LocalSharingScreen provides true) {
                    ShrimplTheme(ThemeSetting.DARK) {
                        BuildSheet(state, actions)
                    }
                }
            }
        }
        settle()
    }

    private fun change(to: BuildState) {
        state = to
        settle()
    }

    private fun settle() = repeat(5) {
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    private fun batch(vararg results: Result, fixing: Boolean = false) =
        Batch(results.mapIndexed { i, result -> BatchApp("App ${i + 1}", "com.example.app$i", result) }, fixing)

    private fun running(batch: Batch, stage: BuildStage = BuildStage.BUILDING) =
        BuildState.Running(stage, batch.apps.first { it.result == Result.Building }.name, BuildKind.UPDATE, batch)

    private fun shown(text: String) = compose.onNodeWithText(text).assertIsDisplayed()

    private fun missing(text: Int) = compose.onNodeWithText(string(text)).assertDoesNotExist()

    private fun assertOneHeight(width: Int, height: Int) {
        show(running(batch(Result.Building, Result.Waiting, Result.Waiting)), width, height)
        val updating = string(R.string.batch_updating)
        fun places(title: String, button: Int) = listOf(
            compose.onNodeWithText(title).getUnclippedBoundsInRoot().top,
            compose.onNodeWithText("App 1").getUnclippedBoundsInRoot().top,
            compose.onNodeWithText("App 3").getUnclippedBoundsInRoot().bottom,
            compose.onNodeWithText(string(button)).getUnclippedBoundsInRoot().bottom,
        )
        val start = places(updating, R.string.action_cancel)
        change(running(batch(Result.Done, Result.Done, Result.Building), BuildStage.INSTALLING))
        assertEquals("the last app moved the list", start, places(updating, R.string.action_cancel))
        change(BuildState.BatchDone(batch(Result.Done, Result.Done, Result.Done)))
        assertEquals("the end moved the list", start, places(string(R.string.batch_updated), R.string.action_done))
    }

    /** R11.13: Shrimpl's process ended during the build, which the sheet says in place of a reason. */
    @Test
    fun aBuildThatShrimplsEndInterruptedSaysSo() {
        show(BuildState.Failed(null, name = "Example", interrupted = true))
        compose.onNodeWithText(string(R.string.build_title_failed)).assertExists()
        compose.onNodeWithText(string(R.string.build_interrupted)).assertExists()
        compose.onNodeWithText(string(R.string.action_try_again)).assertExists()
    }

    @Test
    fun aSheetsListKeepsItsPlaceFromTheFirstAppToTheEnd() = assertOneHeight(411, 891)

    @Test
    fun aPopupsListKeepsItsPlaceFromTheFirstAppToTheEnd() = assertOneHeight(1280, 800)

    /** Each app is one item for a screen reader: its name with its state. */
    @Test
    fun everyAppSaysWhereItIs() {
        show(running(batch(Result.Done, Result.Failed("No space left"), Result.Building, Result.Waiting), BuildStage.SIGNING))
        fun assertSays(app: String, state: String) = compose.onNode(hasText(app) and hasText(state)).assertIsDisplayed()
        assertSays("App 1", string(R.string.batch_app_updated))
        assertSays("App 2", string(R.string.batch_app_update_failed))
        compose.onNodeWithText("No space left", substring = true).assertDoesNotExist()
        assertSays("App 3", string(R.string.stage_signing))
        assertSays("App 4", string(R.string.batch_app_waiting))
        change(BuildState.BatchDone(batch(Result.Done, Result.Failed("No space left"), Result.Cancelled, Result.Waiting)))
        assertSays("App 3", string(R.string.batch_app_cancelled))
        assertSays("App 4", string(R.string.step_not_started))
    }

    @Test
    fun theTitleSaysWhatIsDoneAndTryAgainShowsWhenItCanHelp() {
        show(BuildState.BatchDone(batch(Result.Done, Result.Done)))
        shown(string(R.string.batch_updated))
        missing(R.string.action_try_again)

        change(BuildState.BatchDone(batch(Result.Done, Result.Failed("No space left"))))
        shown(string(R.string.batch_updated_some))
        shown(string(R.string.action_try_again)).performClick()
        assertEquals(listOf(FakeBuildActions.RETRY), actions.pressed)

        change(BuildState.BatchDone(batch(Result.Cancelled, Result.Waiting)))
        shown(string(R.string.batch_updated_none))
        shown(string(R.string.action_try_again))

        change(BuildState.BatchDone(batch(Result.Done, Result.Failed("INSTALL_FAILED_UPDATE_INCOMPATIBLE", otherKey = true))))
        shown(string(R.string.batch_updated_some))
        missing(R.string.action_try_again)
        compose.onNode(hasText("App 2") and hasText(string(R.string.status_fix_required))).assertIsDisplayed()

        change(BuildState.BatchDone(batch(Result.Done, Result.Done, fixing = true)))
        shown(string(R.string.batch_fixed))
        compose.onNode(hasText("App 2") and hasText(string(R.string.batch_app_fixed))).assertIsDisplayed()
    }

    /** R6.2: where the chosen method stopped working, the list says so once and offers the way on. */
    @Test
    @Category(NeedsBuilder::class)
    fun aMethodThatStoppedWorkingOffersTheSystemInstaller() {
        val help = requireNotNull(Store.installHelp)
        show(BuildState.BatchDone(batch(Result.Failed("no", methodUnavailable = true), Result.Failed("no"))))
        shown(string(help.methodStoppedForList))
        shown(string(help.systemInstaller)).performClick()
        assertEquals(listOf(FakeBuildActions.RETRY_WITH_SYSTEM), actions.pressed)
        change(BuildState.BatchDone(batch(Result.Failed("no"), Result.Failed("no"))))
        missing(help.systemInstaller)
    }

    /** R2.4: cancelled where Android's permission is missing, the run still ends on its list, which only its cancel shows. */
    @Test
    fun leavingThePermissionCancelsTheRun() {
        show(BuildState.NeedsUnknownSources)
        shown(string(R.string.action_cancel)).performClick()
        scenario.onActivity { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(listOf(FakeBuildActions.CANCEL, FakeBuildActions.CANCEL), actions.pressed)
    }

    /** R11.7: an app that Fix uninstalled says that it is gone, however the run ended. */
    @Test
    fun anAppThatFixLeftUninstalledSaysSo() {
        val apps = listOf(Result.Failed("no"), Result.Cancelled, Result.Waiting).mapIndexed { i, result ->
            BatchApp("App ${i + 1}", "com.example.app$i", result, uninstalled = true)
        }
        show(BuildState.BatchDone(Batch(apps, fixing = true)))
        apps.forEach { compose.onNode(hasText(it.name) and hasText(string(R.string.batch_app_uninstalled))).assertIsDisplayed() }
        change(running(Batch(apps.map { it.copy(result = Result.Building) }, fixing = true)))
        missing(R.string.batch_app_uninstalled)
        change(BuildState.Failed("no", uninstalled = true))
        shown(string(R.string.build_uninstalled))
        shown(string(R.string.build_title_failed))
        change(BuildState.Failed(null, uninstalled = true))
        shown(string(R.string.build_uninstalled))
        shown(string(R.string.build_title_not_fixed))
        shown(string(R.string.action_try_again)).performClick()
        assertEquals(listOf(FakeBuildActions.RETRY), actions.pressed)
    }

    /** R6.5: Android's answer to a cancel can take a while, in which the sheet says that Cancel is at work. */
    @Test
    fun aCancelThatWaitsForAndroidShows() {
        val apps = running(batch(Result.Building, Result.Waiting), BuildStage.INSTALLING).copy(cancelling = true)
        show(apps)
        shown(string(R.string.step_cancelling))
        listOf(null to R.string.stage_installing, true to R.string.stage_uninstalling).forEach { (uninstalling, step) ->
            change(apps.copy(batch = null, uninstalling = uninstalling))
            shown(string(R.string.step_cancelling))
            missing(step)
        }
    }

    /** WCAG 4.1.3: a screen reader hears what became of each app and when it is needed, not every stage of every app. */
    @Test
    fun onlyWhatMattersIsAnnounced() {
        fun announced() = (1..4).filter { i ->
            compose.onNode(hasText("App $i")).fetchSemanticsNode().config.contains(SemanticsProperties.LiveRegion)
        }
        val apps = batch(Result.Done, Result.Failed("no"), Result.Building, Result.Waiting)
        show(running(apps))
        assertEquals(listOf(1, 2), announced())
        change(running(apps, BuildStage.INSTALLING).copy(waitingForUser = true))
        compose.mainClock.advanceTimeBy(5_000)
        settle()
        assertEquals("waiting for the user", listOf(1, 2, 3), announced())
    }

    /** WCAG 2.1.1: the apps can't be selected, so the list itself takes the focus and the keyboard scrolls it. */
    private fun assertTheKeyboardScrolls(width: Int, height: Int) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(BuildState.BatchDone(batch(*Array(30) { Result.Failed("no") })), width, height)
        fun press(key: Int) {
            scenario.onActivity { TestApps.press(requireNotNull(ShadowDialog.getLatestDialog().window), key) }
            settle()
        }
        compose.onNodeWithText("App 30").assertIsNotDisplayed()
        // A popup opens with the focus there. In Material's sheet its handle comes first.
        if (compose.onAllNodes(isFocused() and hasScrollAction()).fetchSemanticsNodes().isEmpty()) press(KeyEvent.KEYCODE_TAB)
        compose.onNode(isFocused()).assert(hasScrollAction())
        val first = compose.onNodeWithText("App 1").getUnclippedBoundsInRoot().top
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        val afterDown = compose.onNodeWithText("App 1").getUnclippedBoundsInRoot().top
        assertEquals("Down", 64f, (first - afterDown).value, 1f)
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        assertTrue("Page Down", afterDown - compose.onNodeWithText("App 1").getUnclippedBoundsInRoot().top > 200.dp)
        press(KeyEvent.KEYCODE_MOVE_END)
        shown("App 30")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(isFocused()).assert(hasClickAction())
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_MOVE_HOME)
        shown("App 1")
    }

    @Test
    fun theKeyboardScrollsASheetsList() = assertTheKeyboardScrolls(411, 891)

    @Test
    fun theKeyboardScrollsAPopupsList() = assertTheKeyboardScrolls(1280, 800)

    /** A key goes on from where the list is, however it got there: a fling or a wheel can still be moving it. */
    @Test
    fun aKeyDuringAnotherScrollGoesOnFromThere() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(BuildState.BatchDone(batch(*Array(30) { Result.Failed("no") })), 1280, 800)
        fun top() = compose.onNodeWithText("App 1").getUnclippedBoundsInRoot().top
        val list = compose.onNode(isFocused()).assert(hasScrollAction())
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 1_000f) }
        compose.mainClock.advanceTimeBy(200)
        val moving = top()
        scenario.onActivity { TestApps.press(requireNotNull(ShadowDialog.getLatestDialog().window), KeyEvent.KEYCODE_DPAD_DOWN) }
        settle()
        assertTrue("the list was at $moving and went to ${top()}", top() < moving)
    }

    /** A list that fits is no stop for Tab. */
    @Test
    fun aListThatFitsTakesNoFocus() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(BuildState.BatchDone(batch(Result.Done)), 1280, 800)
        scenario.onActivity { TestApps.press(requireNotNull(ShadowDialog.getLatestDialog().window), KeyEvent.KEYCODE_TAB) }
        settle()
        compose.onNode(isFocused()).assert(hasText(string(R.string.action_done)))
    }

    /** A long list follows the builds, clear of the fade over the buttons, and ends at the first app that isn't done. */
    @Test
    fun theAppBeingBuiltScrollsIntoSight() {
        fun upTo(done: Int) = batch(*Array(30) { if (it < done) Result.Done else if (it == done) Result.Building else Result.Waiting })
        show(running(upTo(0)))
        compose.onNodeWithText("App 21").assertIsNotDisplayed()
        change(running(upTo(20)))
        shown("App 21")
        val cancel = compose.onNodeWithText(string(R.string.action_cancel)).getUnclippedBoundsInRoot()
        val app = compose.onNodeWithText("App 21").getUnclippedBoundsInRoot()
        assertTrue("App 21 at $app is under the fade over Cancel at $cancel", cancel.top - app.bottom >= 56.dp)
        change(BuildState.BatchDone(batch(*Array(30) { if (it == 1) Result.Failed("No space left") else Result.Done })))
        shown("App 2")
    }

    @Test
    fun oneAppsBuildEndsWithThatApp() {
        show(BuildState.Done(TestApps.squoosh, BuildKind.UPDATE))
        shown(string(R.string.build_title_updated))
        shown("Squoosh")
        shown(string(R.string.action_open))
        change(BuildState.Done(TestApps.squoosh, BuildKind.REINSTALL))
        shown(string(R.string.build_title_installed))
        change(BuildState.Done(TestApps.squoosh, BuildKind.REINSTALL, fixed = true))
        shown(string(R.string.build_title_fixed))
    }

    /** Open starts the app and closes the sheet, which would otherwise wait for the user in Shrimpl; it stays when nothing opened. */
    @Test
    fun openStartsTheAppAndClosesTheSheet() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        show(BuildState.Done(TestApps.squoosh, BuildKind.UPDATE))
        compose.onNodeWithText(string(R.string.action_open)).performClick()
        assertEquals("closed without an app to open", emptyList<String>(), actions.pressed)

        val packageName = TestApps.squoosh.packageName
        val launcher = ComponentName(packageName, "$packageName.Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(launcher)
        shadowOf(app.packageManager).addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        compose.onNodeWithText(string(R.string.action_open)).performClick()
        assertEquals(packageName, shadowOf(app).nextStartedActivity?.component?.packageName)
        assertEquals(listOf(FakeBuildActions.DISMISS), actions.pressed)
    }
}
