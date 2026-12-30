package com.valghora.shrimpl.ui

import android.app.Application
import android.graphics.Insets
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.build.WebAppFactory
import com.valghora.shrimpl.core.update.Changelog
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.Batch
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.ChangelogSheet
import com.valghora.shrimpl.ui.common.LocalSharingScreen
import com.valghora.shrimpl.ui.icons.CustomIconSheet
import com.valghora.shrimpl.ui.settings.AppIconPicker
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import androidx.test.core.app.ApplicationProvider

/**
 * docs/SHRIMPL_SPEC.md R1.1 and R1.3, with the sizes of docs/WINDOW_SIZES.md: the Changelog (R14.7), App
 * icon (R2.7), build progress (R3.4) and Custom icon (R10.1) are centered popups where the window shows
 * two panes and bottom sheets elsewhere; how large each is; that a build can't be dismissed; and that a
 * resize keeps what was picked.
 */
@RunWith(RobolectricTestRunner::class)
class PopupsAndSheetsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private var dismissed = 0
    private var build by mutableStateOf<BuildState>(BuildState.Running(WebAppFactory.Stage.BUILDING, "Example", BuildKind.CREATE))

    @After
    fun tearDown() = scenario.close()

    private val density get() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().layoutInfo.density.density
    private val changelogTitle get() = string(R.string.changelog_title)
    private val releases = listOf(
        Changelog.Release("2.0.0", listOf(Changelog.Section("New", listOf("The newest note")))),
        Changelog.Release("1.0.0", listOf(Changelog.Section("New", listOf("The older note")))),
    )

    /** Shows [content] in a [width] by [height] dp window, [sharing] the screen as a desktop window does. */
    private fun show(width: Int, height: Int, sharing: Boolean = true, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp")
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { it.host(sharing, content) }
        compose.waitForIdle()
    }

    private fun ComponentActivity.host(sharing: Boolean, content: @Composable () -> Unit) =
        setContent { CompositionLocalProvider(LocalSharingScreen provides sharing) { ShrimplTheme(ThemeSetting.DARK, content) } }

    private fun changelog(): @Composable () -> Unit = { ChangelogSheet(releases, "2.0.0") { dismissed++ } }
    private fun building(): @Composable () -> Unit =
        { BuildSheet(build, FakeBuildActions { dismissed++ }, onOpen = {}) }

    private fun pane(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    /** Asserts the popup titled [title] is centered in the window at [width] dp, and [height] dp tall unless null. */
    private fun assertPopup(title: String, width: Int, height: Int?) {
        val node = compose.onNode(pane(title)).fetchSemanticsNode()
        val window = compose.onAllNodes(isRoot()).fetchSemanticsNodes().maxBy { it.size.width }.size
        val bounds = node.boundsInRoot
        assertEquals("width", width.toFloat(), bounds.width / density, 1f)
        if (height != null) assertEquals("height", height.toFloat(), bounds.height / density, 1f)
        assertEquals("centered across", window.width / 2f, bounds.center.x, 1f)
        assertEquals("centered down", window.height / 2f, bounds.center.y, 1f)
        assertTrue("clear of the top (${bounds.top / density} dp)", bounds.top / density >= 55.5f)
        assertTrue("clear of the side (${bounds.left / density} dp)", bounds.left / density >= 55.5f)
    }

    private fun isPopup(title: String) = compose.onAllNodes(pane(title)).fetchSemanticsNodes().isNotEmpty()

    /** How far below the window's top the open bottom sheet starts, in dp. */
    private fun sheetTop(text: String): Float =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle) and hasAnyDescendant(hasText(text)))
            .fetchSemanticsNodes().maxOf { it.boundsInRoot.top } / density

    @Test
    fun theChangelogIsA720DpPopupThatNeverJumps() {
        show(1225, 1015, content = changelog())
        assertPopup(changelogTitle, 720, 800)
        compose.onNodeWithText("Shrimpl 2.0.0").performClick()
        compose.waitForIdle()
        assertPopup(changelogTitle, 720, 800)
    }

    @Test
    fun aShorterWindowsPopupKeepsItsMargins() {
        show(1280, 800, content = changelog())
        assertPopup(changelogTitle, 720, 800 - 2 * 56)
    }

    @Test
    fun aTabletsNarrowestTwoPanesFitThePopup() {
        show(840, 1000, sharing = false, content = changelog())
        assertPopup(changelogTitle, 720, 800)
    }

    @Test
    fun theAppIconPopupIsAsTallAsItsIcons() {
        show(1225, 1015) { AppIconPicker(AppIcon.ORIGINAL, onApply = {}, onDismiss = {}) }
        assertPopup(string(R.string.app_icon), 720, null)
        val height = compose.onNode(pane(string(R.string.app_icon))).fetchSemanticsNode().boundsInRoot.height / density
        assertTrue("the popup is $height dp tall, not as tall as its icons", height < 700f)
        compose.onNodeWithText(string(AppIcon.CLEAR.label)).assertIsDisplayed()
    }

    @Test
    fun buildProgressIsASmallPopupOfOneHeightAtEveryStage() {
        show(1225, 1015, content = building())
        val title = string(R.string.build_title_creating, "Example")
        assertPopup(title, 480, null)
        val height = compose.onNode(pane(title)).fetchSemanticsNode().boundsInRoot.height
        build = BuildState.Running(WebAppFactory.Stage.INSTALLING, "Example", BuildKind.CREATE)
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        assertEquals("a later stage changed the height", height, compose.onNode(pane(title)).fetchSemanticsNode().boundsInRoot.height, 0.5f)
    }

    /** R1.3: whatever a build's end has to say, its buttons are in sight, on a phone, on its side and in a popup. */
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aLongListOfFailuresLeavesDoneInSight() {
        val why = BatchApp.Result.Failed("The website couldn't be reached. Check the connection and try again.")
        build = BuildState.BatchDone(Batch((1..20).map { BatchApp("App $it", "com.example.app$it", why) }))
        for ((width, height) in listOf(411 to 891, 891 to 411, 1280 to 800)) {
            show(width, height, content = building())
            compose.onNodeWithText("App 20").assertIsNotDisplayed()
            compose.onNodeWithText(string(R.string.action_done)).assertIsDisplayed()
            compose.onNodeWithText("App 20").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(string(R.string.action_done)).assertIsDisplayed()
            scenario.close()
        }
        show(411, 891, content = building())
    }

    /** R1.3: three buttons don't fit beside each other on a phone; one that is squeezed is taller than one line. */
    @Test
    @Config(fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun buttonsThatDontFitOnALineGoOnToTheNext() {
        build = BuildState.Failed("It stopped working.", offerSystemInstaller = true, name = "Example")
        show(411, 891, content = building())
        val heights = listOf(R.string.action_close, R.string.action_use_system_installer, R.string.action_try_again).map { label ->
            compose.onNodeWithText(string(label)).assertIsDisplayed().fetchSemanticsNode().size.height
        }
        assertEquals("a button's words are broken over lines", setOf(heights.first()), heights.toSet())
    }

    @Test
    fun theCustomIconPopupIsSmallAndHasCancel() {
        show(1225, 1015) { CustomIconSheet(onPicked = { _, _, _ -> }, onDismiss = { dismissed++ }) }
        assertPopup(string(R.string.icon_choose_from), 480, null)
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun theCustomIconSheetHasCancelToo() {
        show(411, 891) { CustomIconSheet(onPicked = { _, _, _ -> }, onDismiss = { dismissed++ }) }
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    /**
     * R10.1: a source that fails says so in the picker itself, over whose page nothing shows, and still does once the
     * window is resized. Cancel stays in sight, and the next picker starts without it.
     */
    @Test
    fun whatGoesWrongInTheIconPickerIsSaidInIt() {
        val picker: @Composable () -> Unit = { CustomIconSheet(onPicked = { _, _, _ -> }, onDismiss = { dismissed++ }) }
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)
        show(1225, 1015, content = picker)
        compose.onNodeWithText(string(R.string.icon_source_files)).performClick()
        val said = string(R.string.no_file_picker)
        val inPopup = compose.onNodeWithText(said).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val popup = compose.onNode(pane(string(R.string.icon_choose_from))).fetchSemanticsNode().boundsInRoot
        assertTrue("not in the popup ($inPopup, $popup)", popup.contains(inPopup.topLeft) && popup.contains(inPopup.bottomRight))
        resize(411, 891, picker)
        compose.onNodeWithText(said).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.action_cancel)).assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(1, dismissed)
        resize(1225, 1015, picker)
        assertTrue("it is still said", compose.onAllNodes(hasText(said)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aSnappedWindowsSheetStops56DpBelowTheTop() {
        show(881, 1015, content = changelog())
        assertFalse("a popup in one pane", isPopup(changelogTitle))
        assertEquals(56f, sheetTop(changelogTitle), 1f)
    }

    /** R1.1: the split at 1200 dp decides for a window sharing the screen. */
    @Test
    fun justBelowTheSplitTheChangelogIsASheet() {
        show(1199, 1015, content = changelog())
        assertFalse("a popup in one pane", isPopup(changelogTitle))
    }

    /** R1.3: a phone's sheet uses all the height below the status bar, and never runs under it. */
    @Test
    fun aPhonesSheetStopsAtTheStatusBar() {
        show(411, 891, sharing = false, content = changelog())
        // Robolectric has no status bar: the sheet's window, the last opened, is told of one.
        val bar = (48 * density).toInt()
        scenario.onActivity {
            WindowInspector.getGlobalWindowViews().last()
                .dispatchApplyWindowInsets(WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(), Insets.of(0, bar, 0, 0)).build())
        }
        compose.waitForIdle()
        assertEquals(48f, sheetTop(changelogTitle), 1f)
    }

    /** A phone on its side is wide enough for two panes and far too short for a popup. */
    @Test
    fun aPhoneOnItsSideHasAFullHeightSheet() {
        show(915, 412, sharing = false, content = changelog())
        assertFalse("a popup in a short window", isPopup(changelogTitle))
        assertEquals(0f, sheetTop(changelogTitle), 1f)
    }

    private fun tapTopCorner() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().size.let { roots ->
        compose.onAllNodes(isRoot())[roots - 1].performTouchInput { down(Offset(10f, 10f)); up() }
        compose.waitForIdle()
    }

    @Test
    fun aTapOutsideClosesThePopupButNotOneInsideIt() {
        show(1225, 1015, content = changelog())
        compose.onNode(pane(changelogTitle)).performTouchInput { down(Offset(12f, 12f)); up() }
        compose.waitForIdle()
        assertEquals("a tap inside closed it", 0, dismissed)
        tapTopCorner()
        assertEquals(1, dismissed)
    }

    /** R3.4: only Cancel ends a build, in the popup and in the sheet, whose own gestures would hide it. */
    @Test
    fun aTapOutsideLeavesABuildOnScreenInThePopup() {
        show(1225, 1015, content = building())
        tapTopCorner()
        assertEquals(0, dismissed)
        compose.onNodeWithText(string(R.string.stage_building)).assertIsDisplayed()
    }

    @Test
    fun aTapOutsideLeavesABuildOnScreenInTheSheet() {
        show(881, 1015, content = building())
        tapTopCorner()
        assertEquals(0, dismissed)
        compose.onNodeWithText(string(R.string.stage_building)).assertIsDisplayed()
    }

    private fun pressEsc() = sendEsc(KeyEvent.ACTION_DOWN to 0, KeyEvent.ACTION_UP to 0)

    /** Sends the open sheet or popup Escs, each with its action and how often a held key has repeated. */
    private fun sendEsc(vararg events: Pair<Int, Int>) {
        val keys = events.map { (action, repeats) -> KeyEvent(0, 0, action, KeyEvent.KEYCODE_ESCAPE, repeats) }
        compose.runOnUiThread { TestApps.press(requireNotNull(ShadowDialog.getLatestDialog().window), *keys.toTypedArray()) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test
    fun escClosesAPopup() {
        show(1225, 1015, content = changelog())
        pressEsc()
        assertEquals(1, dismissed)
    }

    @Test
    fun escClosesASheet() {
        show(411, 891, content = changelog())
        pressEsc()
        assertEquals(1, dismissed)
    }

    /** R1.1: the page under a sheet gets no part of the key that closes it. */
    @Test
    fun aHeldEscClosesASheetOnceItIsReleased() {
        show(411, 891, content = changelog())
        sendEsc(KeyEvent.ACTION_DOWN to 0, KeyEvent.ACTION_DOWN to 1)
        assertEquals("while it is held", 0, dismissed)
        sendEsc(KeyEvent.ACTION_UP to 0)
        assertEquals("once released", 1, dismissed)
    }

    /** R1.1: the press closed a tooltip, or came while a build ran. */
    @Test
    fun anEscPressedBeforeTheSheetTookItLeavesTheSheetOpen() {
        show(411, 891, content = changelog())
        sendEsc(KeyEvent.ACTION_UP to 0)
        sendEsc(KeyEvent.ACTION_DOWN to 1, KeyEvent.ACTION_UP to 0)
        assertEquals(0, dismissed)
    }

    @Test
    fun escLeavesABuildOnScreenInTheSheet() {
        show(411, 891, content = building())
        pressEsc()
        assertEquals(0, dismissed)
        compose.onNodeWithText(string(R.string.stage_building)).assertIsDisplayed()
    }

    /** Resizes the window, which recreates the activity, as Shrimpl never opts out of it (R1.1). */
    private fun resize(width: Int, height: Int, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp")
        scenario.recreate()
        scenario.onActivity { it.host(true, content) }
        compose.waitForIdle()
    }

    @Test
    fun snappingKeepsTheChangelogsOpenVersion() {
        show(1225, 1015, content = changelog())
        compose.onNodeWithText("Shrimpl 1.0.0").performClick()
        compose.onNodeWithText("The older note").assertIsDisplayed()
        resize(881, 1015, changelog())
        assertFalse("still a popup", isPopup(changelogTitle))
        compose.onNodeWithText("The older note").assertIsDisplayed()
    }

    @Test
    fun wideningKeepsTheChosenIcon() {
        val picker: @Composable () -> Unit = { AppIconPicker(AppIcon.ORIGINAL, onApply = {}, onDismiss = {}) }
        show(881, 1015, content = picker)
        compose.onNodeWithText(string(AppIcon.HONEY.label)).performClick()
        resize(1225, 1015, picker)
        assertTrue("not a popup", isPopup(string(R.string.app_icon)))
        compose.onNodeWithText(string(AppIcon.HONEY.label)).assertIsSelected()
    }
}
