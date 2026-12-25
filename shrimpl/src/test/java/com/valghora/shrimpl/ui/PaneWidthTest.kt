package com.valghora.shrimpl.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.ui.TestApps.awaitInstalledState
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * R1.1: a window sharing the screen (any Googlebook window snapped to half the screen included) is one
 * pane below 1200 dp, an app filling it below Material's 840 dp; tiles six across a snapped XPS and
 * three on a small phone; with two panes Material's 412 dp list pane, three tiles
 * across (about 119 dp each), and an app's settings at least a phone's width. Resizing the window
 * keeps what's open.
 */
@RunWith(RobolectricTestRunner::class)
class PaneWidthTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ShrimplActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private val density get() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().first().layoutInfo.density.density

    /**
     * Launches Shrimpl in a [width] dp window, [sharing] the screen by default (snapped, split screen
     * or a desktop window, as on a Googlebook); false fills it, as on a tablet or unfolded foldable.
     */
    private fun launch(width: Int, sharing: Boolean = true) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h900dp")
        TestApps.save()
        // Eight apps, enough to fill a line of six or seven tiles.
        TestApps.saveMany(6)
        TestApps.app.container.settings.setHomeLayout(HomeLayout.TILES)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        if (sharing) scenario!!.onActivity { it.onMultiWindowModeChanged(true, it.resources.configuration) }
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists("Fillerf") }
        // The last tile can exist before the window's final layout has composed its panes, and before
        // the installed state moves the tiles; every check after launching reads the settled layout.
        compose.awaitInstalledState()
    }

    /** How many tiles share the first line. */
    private fun tilesAcross(): Int {
        val names = listOf("Example", "Squoosh") + ('a'..'f').map { "Filler$it" }
        val tops = names.mapNotNull { name ->
            compose.onAllNodes(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).fetchSemanticsNodes()
                .map { it.boundsInRoot }.firstOrNull { it.height > 0f }?.top
        }
        return tops.count { kotlin.math.abs(it - tops.min()) < 1f }
    }

    /** Opens Squoosh's settings and returns the width of a category's item, the settings column's width, in dp. */
    private fun settingsColumn(): Float {
        // Tiles have no ⋮ button; a long press opens the same menu.
        compose.onNodeWithText("Squoosh").performTouchInput { longClick() }
        compose.onNodeWithText(string(R.string.action_edit)).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.section_general)) }
        return compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().boundsInRoot.width / density
    }

    private val twoPanes get() = exists(string(R.string.home_pick_app))

    @Test
    fun belowExpandedThereIsOnePane() {
        launch(839)
        assertFalse("no detail pane beside the list", twoPanes)
    }

    /** A window snapped to half a laptop screen: one pane, its tiles six across at about 130 dp. */
    @Test
    fun aSnappedWindowShowsOnePaneWithSixTiles() {
        launch(849)
        assertFalse("one pane", twoPanes)
        assertEquals(6, tilesAcross())
        // R3.5: the settings fill a snapped window, less their 16 dp margins.
        assertEquals(817f, settingsColumn(), 1f)
    }

    /** R3.5: the widest one-pane window keeps its settings to 924 dp, centred. */
    @Test
    fun justBelowTheSwitchThereIsStillOnePaneWithItsSettingsCapped() {
        launch(1199)
        assertFalse("one pane", twoPanes)
        assertEquals(924f, settingsColumn(), 1f)
        val left = compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().boundsInRoot.left / density
        assertEquals("centred", (1199f - 924f) / 2, left, 1f)
    }

    /** A 14" Googlebook snapped to half its 2880 px screen at the Dell's 1.5 scale (docs/GOOGLEBOOKS.md): still one pane. */
    @Test
    fun aWiderSnappedGooglebookWindowIsStillOnePane() {
        launch(956)
        assertFalse("one pane", twoPanes)
        assertEquals("the settings fill it", 924f, settingsColumn(), 1f)
    }

    /** An unfolded foldable fills its screen, so it splits at Material's 840 dp: two panes at 849 dp. */
    @Test
    fun anAppFillingTheScreenSplitsAtMaterialsWidth() {
        launch(849, sharing = false)
        assertTrue("two panes", twoPanes)
        assertEquals(3, tilesAcross())
    }

    @Test
    fun anAppFillingTheScreenBelowMaterialsWidthIsOnePane() {
        launch(839, sharing = false)
        assertFalse("one pane", twoPanes)
    }

    /** A small phone keeps three tiles across. */
    @Test
    fun aSmallPhoneShowsThreeTiles() {
        launch(360)
        assertEquals(3, tilesAcross())
    }

    /** The width of [name]'s tile: the node offering its long-press menu. */
    private fun tileWidth(name: String) = compose.onAllNodes(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        .fetchSemanticsNodes().first().boundsInRoot.width / density

    /** Three tiles (four from 1600 dp) at about their phone width at [width] dp, and room for an app's settings. */
    private fun threeTilesAndRoomForSettings(width: Int, sharing: Boolean = true) {
        launch(width, sharing)
        assertTrue("two panes", twoPanes)
        assertEquals(if (width >= 1600) 4 else 3, tilesAcross())
        assertTrue("tiles near their phone width (${tileWidth("Example")} dp)", tileWidth("Example") >= 118f)
        assertTrue("the settings column is at least a phone's width", settingsColumn() >= 360f)
    }

    /** R1.1: two panes start where the settings beside the list are close to their 720 dp column. */
    @Test
    fun theNarrowestTwoPaneWindow() {
        threeTilesAndRoomForSettings(1200)
        val column = compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().boundsInRoot.width / density
        assertTrue("the settings are $column dp wide", column >= 680f)
    }

    @Test
    fun theLargestExpandedWindowFillingTheScreen() = threeTilesAndRoomForSettings(1199, sharing = false)

    /** The owner's HP Googlebook in the window that showed where two panes have room (docs/WINDOW_SIZES.md). */
    @Test
    fun aLargeWindow() = threeTilesAndRoomForSettings(1225)

    @Test
    fun justBelowExtraLargeThereAreThreeTiles() = threeTilesAndRoomForSettings(1599)

    @Test
    fun anExtraLargeWindowHasFourTiles() = threeTilesAndRoomForSettings(1600)

    /** The owner's Dell XPS Googlebook at full screen (docs/GOOGLEBOOKS.md). */
    @Test
    fun theXpsFullScreenHasFourTiles() = threeTilesAndRoomForSettings(1707, sharing = false)

    @Test
    fun anExtraLargeWindowWithTheSettingsAtTheirMaximum() {
        threeTilesAndRoomForSettings(1920)
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.section_general)) }
        assertEquals(720f, compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().boundsInRoot.width / density, 2f)
    }

    /** Narrowing the window to one pane and widening it again keeps the open settings and their edits. */
    @Test
    fun resizingKeepsTheOpenSettingsAndTheirChanges() {
        launch(1280)
        settingsColumn()
        compose.openCategory(R.string.section_permissions)
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }

        // Narrow: the open category fills the window, with the change kept.
        RuntimeEnvironment.setQualifiers("w600dp-h900dp")
        scenario!!.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.field_camera)) }
        assertFalse("one pane", twoPanes)
        camera().assertIsOn()

        // Wide again: the list returns beside the same settings, still changed.
        RuntimeEnvironment.setQualifiers("w1280dp-h900dp")
        scenario!!.recreate()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists("Fillerc") && exists(string(R.string.field_camera)) }
        camera().assertIsOn()
        assertTrue("Save still offered", saveShown)
    }

    /** R2.3: beside the list Save is at the bottom end of the settings, over a category's and the categories, in one place. */
    @Test
    fun besideTheListSaveIsAtTheEndOfTheSettings() {
        launch(1280)
        settingsColumn()
        compose.openCategory(R.string.section_permissions)
        camera().performScrollTo().performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { saveShown }
        fun save() = compose.onNode(hasClickAction() and hasText(string(R.string.action_save))).fetchSemanticsNode().boundsInRoot
        val save = save()
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        val category = compose.onNode(hasText(string(R.string.section_general)) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertEquals("Save isn't at the end of the settings", category.right, save.right, 1f)
        assertEquals("Save moved", save, save())
    }

    private fun camera() = compose.onNode(hasText(string(R.string.field_camera)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))

    private val saveShown get() = compose.onAllNodes(hasClickAction() and hasText(string(R.string.action_save))).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L
    }
}
