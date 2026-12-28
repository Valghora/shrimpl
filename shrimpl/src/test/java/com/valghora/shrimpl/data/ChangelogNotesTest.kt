package com.valghora.shrimpl.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.update.Changelog
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.ChangelogSheet
import com.valghora.shrimpl.ui.settings.SettingsScreen
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Changelog (docs/SHRIMPL_SPEC.md R14.7): an update shows it by itself until Done, a first install
 * doesn't, and the sheet lists the three newest releases in cards with the newest open and one open at a time.
 * The sheet opens at full height with a drag handle (R1.3).
 */
@RunWith(RobolectricTestRunner::class)
class ChangelogNotesTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = TestApps.app

    /**
     * Uses this build's own version against the bundled change log, whose newest release is either
     * Unreleased or this version, so the test holds before and after a release renames it.
     */
    @Test
    fun anUpdateShowsTheNotesUntilDone() {
        val settings = AppSettings(app)
        settings.setNotesSeen(109)
        val notes = ChangelogNotes(app, settings, versionCode = BuildConfig.VERSION_CODE)
        assertTrue("an update showed nothing", notes.pending.value)
        notes.dismiss()
        assertEquals(BuildConfig.VERSION_CODE, settings.notesSeen)
        assertFalse(notes.pending.value)
        assertFalse("seen notes came back", ChangelogNotes(app, settings, versionCode = BuildConfig.VERSION_CODE).pending.value)
    }

    @Test
    fun aFirstInstallShowsNothingAndStartsFromItsVersion() {
        // The application's own Changelog check ran at start and recorded its version; start from none.
        app.getSharedPreferences("shrimpl_settings", android.content.Context.MODE_PRIVATE).edit().remove("notes_seen").commit()
        val settings = AppSettings(app)
        // Robolectric installs the app once, so its first install and last update times are equal.
        assertFalse(ChangelogNotes(app, settings, versionCode = 116).pending.value)
        assertEquals(116, settings.notesSeen)
    }

    /** Not in the Google Play build, whose Changelog starts at its own first release. */
    @Test
    @Category(NeedsBuilder::class)
    fun theChangelogListsTheThreeNewestReleases() {
        assertEquals(3, ChangelogNotes.releases(app).size)
    }

    @Test
    fun theSheetOpensTheNewestAndOneAtATime() {
        val releases = listOf(
            Changelog.Release(null, listOf(Changelog.Section("New", listOf("**Ad blocking.** Choose Standard or Strict.")))),
            Changelog.Release("1.1.5", listOf(Changelog.Section("Fixed", listOf("Icons load faster.")))),
        )
        var done = false
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { ChangelogSheet(releases, "1.1.6") { done = true } } }
        compose.onNodeWithText(string(R.string.changelog_title)).assertExists()
        val newest = string(R.string.changelog_version, "1.1.6")
        val older = string(R.string.changelog_version, "1.1.5")
        compose.onNodeWithText(newest).assertExists()
        compose.onNodeWithText("Ad blocking. Choose Standard or Strict.").assertExists()
        compose.onNodeWithText("Icons load faster.").assertDoesNotExist()
        compose.onNode(hasClickAction() and hasStateDescription(string(R.string.state_expanded))).assertExists()

        compose.onNodeWithText(older).performClick()
        compose.onNodeWithText("Icons load faster.").assertExists()
        compose.onNodeWithText("Ad blocking. Choose Standard or Strict.").assertDoesNotExist()

        compose.onNodeWithText(older).performClick()
        compose.onNodeWithText("Icons load faster.").assertDoesNotExist()

        compose.onNodeWithText(string(R.string.action_done)).performClick()
        compose.waitForIdle()
        assertTrue("Done didn't close it", done)
    }

    /**
     * The sheet opens at full height under a drag handle (docs/SHRIMPL_SPEC.md R1.3), so with notes taller
     * than half a phone Done shows without dragging; it still closes the sheet after the open card closes
     * and the content shrinks, which once could leave the sheet stuck on a half-open stop.
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theSheetOpensFullyWithAHandleAndClosesAfterItShrinks() {
        val notes = (1..12).map { "Change number $it, described at some length so it takes a full line or two." }
        val releases = listOf(
            Changelog.Release(null, listOf(Changelog.Section("New", notes))),
            Changelog.Release("1.1.5", listOf(Changelog.Section("Fixed", listOf("Icons load faster.")))),
        )
        var done = false
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { ChangelogSheet(releases, "1.1.6") { done = true } } }
        compose.onNodeWithContentDescription("drag handle", substring = true, ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.action_done)).assertIsDisplayed()

        compose.onNodeWithText(string(R.string.changelog_version, "1.1.6")).performClick()
        compose.onNodeWithText(notes.first()).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.action_done)).assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertTrue("Done didn't close it", done)
    }

    /**
     * Done floats at the sheet's bottom end (docs/SHRIMPL_SPEC.md R1.3, R14.7) and stays there while the
     * notes scroll under it, until the last one is above the 56 dp over Done where they fade.
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun doneFloatsAtTheBottomAndTheLastNoteScrollsClearOfItsFade() {
        val notes = (1..30).map { "Change number $it, described at some length so it takes a full line or two." }
        val releases = listOf(Changelog.Release(null, listOf(Changelog.Section("New", notes))))
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { ChangelogSheet(releases, "1.1.6") {} } }
        fun done() = compose.onNodeWithText(string(R.string.action_done)).assertIsDisplayed().getUnclippedBoundsInRoot()
        val start = done()
        assertTrue("Done at $start isn't at the bottom", start.bottom.value in 891f - 32f..891f - 16f)
        assertEquals("16 dp from the end", 411f - 16f, start.right.value, 1f)

        repeat(10) { compose.onNode(hasScrollAction()).performTouchInput { swipeUp() } }
        compose.waitForIdle()
        val last = compose.onNodeWithText(notes.last()).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("the last note at $last is under the fade over Done at $start", start.top - last.bottom >= 56.dp)
        assertEquals("scrolling moved Done", start, done())
    }

    /**
     * Opening a version below a long open one closes that one, which would leave the list in the middle
     * of the new version's notes; it scrolls to the new version's header instead (docs/SHRIMPL_SPEC.md R14.7).
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun openingAVersionScrollsToItsStart() {
        fun notes(version: String) = (1..30).map { "Change $it of $version, described at some length so it takes a full line or two." }
        val releases = listOf(
            Changelog.Release(null, listOf(Changelog.Section("New", notes("1.1.6")))),
            Changelog.Release("1.1.5", listOf(Changelog.Section("Fixed", notes("1.1.5")))),
            Changelog.Release("1.1.4", listOf(Changelog.Section("Fixed", listOf("Icons load faster.")))),
        )
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { ChangelogSheet(releases, "1.1.6") {} } }
        val older = string(R.string.changelog_version, "1.1.5")
        compose.onNodeWithText(older).performScrollTo().performClick()
        compose.waitForIdle()
        val list = compose.onNode(hasScrollAction()).getUnclippedBoundsInRoot()
        val header = compose.onNodeWithText(older).assertIsDisplayed().getUnclippedBoundsInRoot()
        val offset = header.top - list.top
        assertTrue("the opened version's header is $offset from the top of the list", offset >= 0.dp && offset < 56.dp)
    }

    /**
     * A note that requires an app update shows the ring in place of its closing sentence, read as
     * "Requires app update", and a legend explains it; with no such note there is no legend
     * (docs/SHRIMPL_SPEC.md R14.7).
     */
    @Test
    fun appUpdateNotesAreMarkedAndExplained() {
        val legend = string(R.string.changelog_requires_app_update)
        var releases by mutableStateOf(
            listOf(Changelog.Release(null, listOf(Changelog.Section("New", listOf("Pull to refresh. Update your apps to get this.", "Pages slide."))))),
        )
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { ChangelogSheet(releases, "1.1.6") {} } }
        compose.onNodeWithText(legend).assertExists()
        compose.onNodeWithText("Pull to refresh.").assertExists()
        compose.onNodeWithText("Update your apps", substring = true).assertDoesNotExist()
        compose.onNode(hasText("Pull to refresh.") and hasContentDescription(legend)).assertExists()
        compose.onNode(hasText("Pages slide.") and hasContentDescription(legend)).assertDoesNotExist()

        releases = listOf(Changelog.Release(null, listOf(Changelog.Section("New", listOf("Pages slide.")))))
        compose.waitForIdle()
        compose.onNodeWithText(legend).assertDoesNotExist()
    }

    /**
     * The sheet fills its full height whatever its cards hold (docs/SHRIMPL_SPEC.md R14.7, R1.3): a sheet
     * sized to them moved where it rests each time a card opened or closed, and could then fight a drag.
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun openingAndClosingCardsNeverMovesTheSheet() {
        val releases = listOf(
            Changelog.Release(null, listOf(Changelog.Section("New", listOf("Pages slide.")))),
            Changelog.Release("1.1.5", listOf(Changelog.Section("Fixed", listOf("Icons load faster.")))),
        )
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { ChangelogSheet(releases, "1.1.6") {} } }
        val title = string(R.string.changelog_title)
        fun top() = compose.onNodeWithText(title).getUnclippedBoundsInRoot().top
        val start = top()
        compose.onNodeWithText(string(R.string.changelog_version, "1.1.6")).performClick()
        compose.waitForIdle()
        assertEquals("closing the open card moved the sheet", start, top())
        compose.onNodeWithText(string(R.string.changelog_version, "1.1.5")).performClick()
        compose.waitForIdle()
        assertEquals("opening a card moved the sheet", start, top())
    }

    @Test
    fun theVersionRowOpensTheChangelogAndClosingChangesNothing() {
        val settings = AppSettings(app)
        val seen = settings.notesSeen
        compose.setContent { ShrimplTheme(ThemeSetting.DARK) { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        compose.onNodeWithText(string(R.string.about_select_for_changelog), useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasText(string(R.string.changelog_title)) and isHeading()).assertExists()
        compose.onNode(hasClickAction() and hasStateDescription(string(R.string.state_expanded))).assertExists()
        compose.onNodeWithText(string(R.string.action_done)).performClick()
        compose.onNodeWithText(string(R.string.action_done)).assertDoesNotExist()
        assertEquals("closing it counted as seeing an update", seen, settings.notesSeen)
    }
}
