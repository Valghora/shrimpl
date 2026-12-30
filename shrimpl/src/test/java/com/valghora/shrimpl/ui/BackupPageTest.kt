package com.valghora.shrimpl.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.backup.LIST_POPUP_HEIGHT
import com.valghora.shrimpl.ui.backup.STEP_POPUP_HEIGHT
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * docs/SHRIMPL_SPEC.md R11.12: backing up and restoring several apps at once, one, or Shrimpl itself. Only installed
 * apps are listed, a backup holds what waits for a rebuild, a restore reaches the records, a rebuild asks first, a
 * file of another kind changes nothing, each step keeps the height docs/WINDOW_SIZES.md gives it, and steps slide.
 */
@Config(qualifiers = "w411dp-h891dp")
// The heights depend on where text wraps, which only real fonts show.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class BackupPageTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ShrimplActivity>? = null
    private val app get() = TestApps.app
    private val example get() = requireNotNull(app.container.store.get(TestApps.example.appId))
    private val file = Uri.parse("content://documents/backup")

    @Before
    fun setUp() = TestApps.save()

    @After
    fun tearDown() {
        scenario?.close()
    }

    // ----- Helpers -----

    /** Goes on from Settings to back up or restore several apps. */
    private fun open(restore: Boolean) {
        openFromBar(edit = false)
        click(string(if (restore) R.string.backup_restore_title else R.string.backup_title))
        await(string(R.string.backup_apps))
        click(string(R.string.backup_apps))
        compose.waitForIdle()
    }

    /** Saves and installs [count] more apps. */
    private fun install(count: Int) {
        TestApps.saveMany(count)
        app.container.store.records.value.filter { it.profile.name.startsWith("Filler") }.forEach(TestApps::install)
    }

    /** Answers the file picker Shrimpl opened, which asked for [action], with [file], or with nothing when it is null. */
    private fun pick(action: String, file: Uri?): Intent {
        lateinit var asked: Intent
        // A sheet slides away before the picker opens.
        compose.waitForIdle()
        requireNotNull(scenario).onActivity { activity ->
            asked = shadowOf(activity).nextStartedActivityForResult.intent
            assertEquals(action, asked.action)
            val result = if (file == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
            shadowOf(activity).receiveResult(asked, result, Intent().setData(file))
        }
        compose.waitForIdle()
        return asked
    }

    private fun restoreFrom(text: String) {
        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(text.toByteArray()))
        open(restore = true)
        pick(Intent.ACTION_OPEN_DOCUMENT, file)
    }

    /** A backup in which Example is dark and may use the camera. */
    private fun backup() = SettingsBackup.write(listOf(AppBackup(TestApps.example.appId, LiveChanges(darkMode = DarkMode.DARK), RebuildChanges(allowCamera = true))))

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil(TIMEOUT_MS) { exists(text) }

    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun plural(id: Int, count: Int) = app.resources.getQuantityString(id, count, count)

    private fun update(change: (WebAppRecord) -> WebAppRecord) = runBlocking { app.container.store.save(change(example), emptyMap()) }

    /** The height of the sheet or popup that shows [text], in dp. */
    private fun height(text: String): Float {
        val window = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle) and hasAnyDescendant(hasText(text)))
            .fetchSemanticsNodes().maxBy { it.boundsInRoot.top }
        return window.boundsInRoot.height / window.layoutInfo.density.density
    }

    // ----- Backup -----

    @Test
    fun aBackupHoldsTheSelectedAppsAndWhatWaitsInThem() {
        update { it.copy(waiting = RebuildChanges(allowCamera = true)) }
        open(restore = false)
        await(string(R.string.backup_select_all))
        assertTrue("an app that isn't installed is listed", compose.onAllNodes(hasText("Squoosh") and isToggleable()).fetchSemanticsNodes().isEmpty())

        click(string(R.string.backup_select_all))
        compose.onNodeWithText(string(R.string.backup_save_count, 0)).assertIsNotEnabled()
        compose.onNode(hasText("Example") and isToggleable()).performClick()
        compose.onNodeWithText(string(R.string.backup_save_count, 1)).assertIsEnabled()

        scenario?.recreate()
        await(string(R.string.backup_save_count, 1))
        click(string(R.string.backup_save_count, 1))
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        val asked = pick(Intent.ACTION_CREATE_DOCUMENT, file)
        assertTrue(asked.getStringExtra(Intent.EXTRA_TITLE).orEmpty().startsWith("App settings "))

        await(plural(R.plurals.backup_saved, 1))
        val apps = (SettingsBackup.read(written.toString()) as SettingsBackup.Result.Read).apps
        assertEquals(listOf(TestApps.example.appId), apps.map { it.appId })
        assertEquals(true, apps.single().rebuild.allowCamera)
        assertEquals("what made it, for a Shrimpl that doesn't have it", if (builds) "APK Builder" else null, apps.single().pluginName)

        // It worked and nothing is left to do, so the message goes by itself.
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitUntil(TIMEOUT_MS) { !exists(plural(R.plurals.backup_saved, 1)) }
    }

    @Test
    fun withoutAnInstalledAppThereIsNothingToBackUp() {
        shadowOf(app.packageManager).removePackage(TestApps.example.packageName)
        open(restore = false)
        await(string(R.string.backup_none_installed))
        click(string(R.string.action_close))
        compose.waitUntil(TIMEOUT_MS) { !exists(string(R.string.backup_none_installed)) }
    }

    // ----- From a top bar (R11.12) -----

    /** Selects Backup or restore on Settings, or on Example's edit page. */
    private fun openFromBar(edit: Boolean) {
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        if (edit) {
            compose.awaitHome()
            compose.onNode(hasContentDescription(string(R.string.action_app_options, "Example"))).performClick()
            click(string(R.string.action_edit))
            await(string(R.string.section_general))
        } else {
            compose.onNode(hasContentDescription(string(R.string.settings_title))).performClick()
            await(string(R.string.settings_appearance))
        }
        compose.onNode(hasContentDescription(string(R.string.backup_or_restore))).performClick()
        await(string(R.string.backup_or_restore))
    }

    private fun back() {
        compose.onNode(hasContentDescription(string(R.string.action_back)) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))).performClick()
        compose.waitForIdle()
    }

    @Test
    fun settingsAsksWhichThenListsTheAppsAndGoesBack() {
        openFromBar(edit = false)
        click(string(R.string.backup_title))
        await(string(R.string.backup_apps))
        assertFalse("This app shows with no app to mean", exists(string(R.string.backup_this_app)))
        click(string(R.string.backup_apps))
        await(string(R.string.backup_save_count, 1))
        back()
        await(string(R.string.backup_apps))
        back()
        await(string(R.string.backup_or_restore))

        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(backup().toByteArray()))
        click(string(R.string.backup_restore_title))
        await(string(R.string.backup_apps))
        click(string(R.string.backup_apps))
        // No file picked: it asks again.
        pick(Intent.ACTION_OPEN_DOCUMENT, null)
        await(string(R.string.backup_apps))
        click(string(R.string.backup_apps))
        pick(Intent.ACTION_OPEN_DOCUMENT, file)
        await(fromList(1))
    }

    @Test
    fun anAppsPageBacksUpThatAppAlone() {
        install(2)
        openFromBar(edit = true)
        click(string(R.string.backup_title))
        await(string(R.string.backup_this_app))
        scenario?.recreate()
        await(string(R.string.backup_this_app))
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        click(string(R.string.backup_this_app))
        val asked = pick(Intent.ACTION_CREATE_DOCUMENT, file)
        assertTrue(asked.getStringExtra(Intent.EXTRA_TITLE).orEmpty().startsWith("Example settings "))
        await(plural(R.plurals.backup_saved, 1))
        assertEquals(listOf(TestApps.example.appId), (SettingsBackup.read(written.toString()) as SettingsBackup.Result.Read).apps.map { it.appId })
    }

    @Test
    fun anAppsPageBacksUpSeveralToo() {
        install(2)
        openFromBar(edit = true)
        click(string(R.string.backup_title))
        await(string(R.string.backup_multiple_apps))
        click(string(R.string.backup_multiple_apps))
        await(string(R.string.backup_save_count, 3))
        back()
        await(string(R.string.backup_this_app))
        back()
        await(string(R.string.backup_or_restore))
    }

    @Test
    fun anAppsPageRestoresThatAppAlone() {
        val moved = AppBackup(TestApps.example.appId, LiveChanges(darkMode = DarkMode.DARK), RebuildChanges(startUrl = "https://moved.example/", internalDomains = listOf("moved.example")))
        openFromBar(edit = true)
        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(SettingsBackup.write(listOf(moved)).toByteArray()))
        click(string(R.string.backup_restore_title))
        await(string(R.string.backup_this_app))
        click(string(R.string.backup_this_app))
        pick(Intent.ACTION_OPEN_DOCUMENT, file)
        if (builds) {
            await(string(R.string.backup_restore_named, "Example"))
            await(string(R.string.backup_import_detail_one))
            click(string(R.string.backup_import))
        }
        await(plural(R.plurals.backup_restored, 1))
        assertEquals(DarkMode.DARK, example.profile.darkMode)
    }

    @Test
    fun aBackupWithoutTheAppSaysSoOnItsPage() {
        openFromBar(edit = true)
        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(SettingsBackup.write(listOf(TestApps.squoosh.backup { null })).toByteArray()))
        click(string(R.string.backup_restore_title))
        await(string(R.string.backup_this_app))
        click(string(R.string.backup_this_app))
        pick(Intent.ACTION_OPEN_DOCUMENT, file)
        await(string(R.string.backup_other_app))
        assertEquals(TestApps.example, example)
    }

    // ----- Shrimpl's own settings (R11.12) -----

    /**
     * Selects Shrimpl after Backup, or with [restore] Restore, in the page that asks. Settings has a badge theme of
     * that name.
     */
    private fun chooseShrimpl(restore: Boolean) {
        click(string(if (restore) R.string.backup_restore_title else R.string.backup_title))
        await(string(R.string.backup_apps))
        compose.onNode(hasText(string(R.string.backup_shrimpl)) and hasClickAction() and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))).performClick()
    }

    /** Every setting a backup of Shrimpl holds, changed. */
    private val changed = ShrimplBackup(
        theme = ThemeSetting.DARK.name, badgeTheme = BadgeTheme.MONO.name, appIcon = AppIcon.LIME.name, clickAction = ClickAction.OPEN.name,
        resolveOnTap = true, hapticFeedback = false, homeLayout = HomeLayout.TILES.name,
    )

    @Test
    fun shrimplsSettingsAreSavedAndRestoredAtOnce() {
        openFromBar(edit = false)
        val before = app.container.shrimplBackup()
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        chooseShrimpl(restore = false)
        // No place picked: it asks again.
        pick(Intent.ACTION_CREATE_DOCUMENT, null)
        await(string(R.string.backup_apps))
        back()
        chooseShrimpl(restore = false)
        val asked = pick(Intent.ACTION_CREATE_DOCUMENT, file)
        assertTrue(asked.getStringExtra(Intent.EXTRA_TITLE).orEmpty().startsWith("Shrimpl settings "))
        await(string(R.string.backup_shrimpl_saved))
        assertEquals(SettingsBackup.Result.Read(emptyList(), before), SettingsBackup.read(written.toString()))

        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(SettingsBackup.write(changed).toByteArray()))
        compose.onNode(hasContentDescription(string(R.string.backup_or_restore))).performClick()
        await(string(R.string.backup_or_restore))
        chooseShrimpl(restore = true)
        pick(Intent.ACTION_OPEN_DOCUMENT, file)
        await(string(R.string.backup_shrimpl_restored))
        val after = app.container.shrimplBackup()
        assertEquals(changed.copy(installMethod = before.installMethod, updateFrequency = before.updateFrequency, preReleases = before.preReleases), after)
    }

    @Test
    fun aSettingShrimplDoesntKnowStaysAsItIs() {
        val before = app.container.shrimplBackup()
        app.container.restoreShrimpl(ShrimplBackup(theme = "PLAID", appIcon = "UNKNOWN", installMethod = "PIGEON", updateFrequency = "YEARLY"))
        assertEquals(before, app.container.shrimplBackup())
    }

    @Test
    fun eachKindOfFileIsTurnedDownForTheOther() {
        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(backup().toByteArray()))
        openFromBar(edit = false)
        chooseShrimpl(restore = true)
        val before = app.container.shrimplBackup()
        pick(Intent.ACTION_OPEN_DOCUMENT, file)
        await(string(R.string.backup_no_shrimpl))
        assertEquals(before, app.container.shrimplBackup())
        scenario?.close()

        restoreFrom(SettingsBackup.write(changed))
        await(string(R.string.backup_no_apps))
        assertEquals(before, app.container.shrimplBackup())
    }

    // ----- Restore -----

    @Test
    @Category(NeedsBuilder::class)
    fun anImportReachesTheRecordAndTheAppsRebuildWaits() {
        restoreFrom(backup())
        await(string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))
        await(plural(R.plurals.backup_restore_count, 1))

        // The arrow goes back to the list, which keeps what is selected.
        back()
        await(string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))

        await(string(R.string.backup_import))
        click(string(R.string.backup_import))
        await(plural(R.plurals.backup_restored, 1))
        assertEquals(DarkMode.DARK, example.profile.darkMode)
        assertFalse("it needs a rebuild", example.profile.allowCamera)
        assertEquals(RebuildChanges(allowCamera = true), example.waiting)
    }

    @Test
    @Category(NeedsBuilder::class)
    fun aRebuildAsksFirstAndCancelChangesNothing() {
        TestApps.sign(TestApps.example)
        val before = example
        restoreFrom(backup())
        await(string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))
        await(string(R.string.action_rebuild))
        click(string(R.string.action_rebuild))
        await(plural(R.plurals.backup_rebuild_count, 1))
        back()
        await(string(R.string.backup_import))
        click(string(R.string.action_rebuild))
        await(plural(R.plurals.backup_rebuild_count, 1))
        click(string(R.string.action_cancel))
        compose.waitUntil(TIMEOUT_MS) { !exists(plural(R.plurals.backup_rebuild_count, 1)) }
        assertEquals(before, example)
    }

    @Test
    @Category(NeedsBuilder::class)
    fun aRebuildRestoresTheSettingsThenBuildsTheApps() {
        TestApps.sign(TestApps.example)
        // The tag plays the build back (R13).
        update { it.copy(profile = it.profile.copy(name = "update Example")) }
        restoreFrom(backup())
        await(string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))
        await(string(R.string.action_rebuild))
        click(string(R.string.action_rebuild))
        await(plural(R.plurals.backup_rebuild_count, 1))
        click(string(R.string.action_rebuild))
        await(string(R.string.build_title_updating_one, "update Example"))
        assertEquals(DarkMode.DARK, example.profile.darkMode)
        await(string(R.string.build_title_updated))
        click(string(R.string.action_done))
        compose.waitUntil(TIMEOUT_MS) { !exists(string(R.string.build_title_updated)) }
    }

    @Test
    @Category(NeedsBuilder::class)
    fun aBackupWithNothingToRebuildRestoresWithoutAsking() {
        restoreFrom(SettingsBackup.write(listOf(AppBackup(TestApps.example.appId, LiveChanges(darkMode = DarkMode.DARK)))))
        await(string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))
        await(string(R.string.action_rebuild))
        click(string(R.string.action_rebuild))
        await(plural(R.plurals.backup_restored, 1))
        assertEquals(DarkMode.DARK, example.profile.darkMode)
        assertNull(example.waiting)
    }

    /** Whether this Shrimpl builds apps: the Google Play one restores right from the list. */
    private val builds get() = app.container.backends.builder != null

    /** The button under the list of a restore, with [count] apps selected. */
    private fun fromList(count: Int) = string(if (builds) R.string.backup_next else R.string.backup_restore_selected, count)

    private val waits = AppBackup(
        "waits", rebuild = RebuildChanges(name = "Waits", startUrl = "https://waits.example/", internalDomains = listOf("waits.example")),
        backend = BackendRef("plugin", "org.example", "org.example", "aa"), pluginName = "Builder",
    )

    /** The row of the category [title] of a restore's list, which holds [count] apps, and its checkbox. */
    private fun category(title: Int, count: Int) = hasText(string(title, count)) and hasClickAction()

    private fun categoryBox(title: Int, count: Int) = hasContentDescription(string(R.string.backup_select_category, string(title, count)))

    /** The list says what becomes of the apps, each category folded and with a checkbox of its own; unchecking an app leaves it out. */
    @Test
    fun aRestoresListIsFoldedByWhatItDoes() {
        app.container.siteWindowBackend.keepsSitesApart = { true }
        val store = app.container.store
        if (!builds) runBlocking { listOf(TestApps.example, TestApps.squoosh).forEach { store.save(TestApps.window(it), emptyMap()) } } else TestApps.install(TestApps.squoosh)
        val before = store.get(TestApps.squoosh.appId)
        val changed = listOf(TestApps.example, TestApps.squoosh).map { AppBackup(it.appId, LiveChanges(darkMode = DarkMode.DARK)) }
        val new = AppBackup("notes", rebuild = RebuildChanges(name = "Notes", startUrl = "https://notes.example/", internalDomains = listOf("notes.example")), backend = BackendRef.SITE_WINDOW)
        restoreFrom(SettingsBackup.write(changed + new + waits))
        await(fromList(3))
        val titles = listOf(R.string.backup_here to 2, R.string.backup_new to 1, R.string.backup_needs to 1)
        val tops = titles.map { (title, count) -> compose.onNode(category(title, count)).assert(hasStateDescription(string(R.string.state_collapsed))).fetchSemanticsNode().positionInRoot.y }
        assertEquals(tops.sorted(), tops)
        listOf(string(R.string.backup_here_detail), string(R.string.backup_new_added), string(R.string.backup_needs_install, "Builder")).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNode(hasText("Waits")).assertDoesNotExist()
        compose.onNode(categoryBox(R.string.backup_needs, 1)).assertDoesNotExist()

        // Opening one leaves the others as they are, and its apps stay as they were checked.
        compose.onNode(category(R.string.backup_here, 2)).performClick()
        compose.onNode(category(R.string.backup_needs, 1)).performClick()
        compose.onNode(category(R.string.backup_here, 2)).assert(hasStateDescription(string(R.string.state_expanded)))
        compose.onNode(hasText("Waits") and isToggleable()).assertDoesNotExist()
        val row = compose.onNode(hasText("Squoosh") and isToggleable())
        assertEquals(56f, row.fetchSemanticsNode().let { it.size.height / it.layoutInfo.density.density })
        val name = { text: String -> compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x }
        assertEquals("the title and the names start apart", name("Squoosh"), name(string(R.string.backup_here, 2)), 0.5f)
        row.performClick()
        compose.onNode(categoryBox(R.string.backup_here, 2)).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate)).performClick()
        await(fromList(3))
        compose.onNode(categoryBox(R.string.backup_new, 1)).performClick()
        row.performClick()
        click(fromList(1))
        if (builds) {
            await(string(R.string.backup_import))
            // The list is as it was left.
            back()
            await(fromList(1))
            assertTrue("it folded", exists("Squoosh"))
            click(fromList(1))
            await(string(R.string.backup_import))
            click(string(R.string.backup_import))
        }
        await("${plural(R.plurals.backup_restored, 1)}. ${app.resources.getQuantityString(R.plurals.backup_restored_plugin, 1, 1, "Builder")}")
        assertEquals(DarkMode.DARK, example.profile.darkMode)
        assertEquals("unchecked", before to null, store.get(TestApps.squoosh.appId) to store.get("notes"))
    }

    /** A category that is alone is open, and with nothing to restore the list has only Close. */
    @Test
    fun withOnlyAppsThatNeedAPluginThereIsNothingToRestore() {
        restoreFrom(SettingsBackup.write(listOf(waits)))
        await("Waits")
        listOf(string(R.string.action_cancel), fromList(0)).forEach { compose.onNode(hasText(it) and hasClickAction()).assertDoesNotExist() }
        click(string(R.string.action_close))
        compose.waitUntil(TIMEOUT_MS) { !exists("Waits") }
    }

    /** Two plugins can have the same name, as the debug and the released APK Builder do: each unfolds by itself. */
    @Test
    fun pluginsOfOneNameUnfoldApart() {
        app.container.backends.plug(emptyList(), mapOf("org.other" to Away("org.other", "Builder", Away.Why.NOT_ALLOWED)))
        val held = AppBackup(
            "held", rebuild = RebuildChanges(name = "Held", startUrl = "https://held.example/", internalDomains = listOf("held.example")),
            backend = BackendRef("plugin", "org.other", "org.other", "bb"), pluginName = "Builder",
        )
        restoreFrom(SettingsBackup.write(listOf(waits, held)))
        await(string(R.string.backup_needs_allow, "Builder"))
        compose.onNode(category(R.string.backup_needs, 1) and hasText(string(R.string.backup_needs_install, "Builder"))).performClick()
        await("Waits")
        assertFalse("the other one opened as well", exists("Held"))
    }

    @Test
    fun aFileThatCantBeRestoredChangesNothingAndSaysWhy() {
        val files = mapOf(
            "{}" to R.string.backup_not_a_backup,
            backup().replaceFirst(Regex("\"version\": \\d+"), "\"version\": 999") to R.string.backup_too_new,
            SettingsBackup.write(listOf(AppBackup("nowhere"))) to R.string.backup_none_in_file,
        )
        for ((text, why) in files) {
            restoreFrom(text)
            await(string(why))
            assertEquals(TestApps.example, example)
            scenario?.close()
        }
    }

    @Test
    fun pickingNoFileAsksAgain() {
        open(restore = true)
        pick(Intent.ACTION_OPEN_DOCUMENT, null)
        await(string(R.string.backup_apps))
        scenario?.recreate()
        await(string(R.string.backup_apps))
        requireNotNull(scenario).onActivity { assertNull("another picker opened", shadowOf(it).nextStartedActivityForResult) }
    }

    // ----- Turning steps (R1.1, R11.12) -----

    private fun left(text: String) = compose.onNode(hasText(text) and hasClickAction()).fetchSemanticsNode().positionInRoot.x

    private fun cancel() = compose.onNode(hasText(string(R.string.action_cancel)) and hasClickAction()).fetchSemanticsNode().boundsInRoot

    /** Runs [act], then [check] with the turn it starts held midway, and lets that end. */
    private fun midway(act: () -> Unit, check: () -> Unit) {
        compose.mainClock.autoAdvance = false
        act()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(MIDWAY_MS)
        check()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun aStepSlidesWhileCancelStays() {
        openFromBar(edit = false)
        val cancel = cancel()
        val rest = left(string(R.string.backup_title))
        midway({ click(string(R.string.backup_title)) }) {
            assertTrue("not on its way in from the end", left(string(R.string.backup_apps)) > rest + 20f)
            assertTrue("the last step doesn't drift toward the start", left(string(R.string.backup_restore_title)) < rest)
            assertEquals("Cancel moved", cancel, cancel())
        }
        assertEquals(rest, left(string(R.string.backup_apps)), 0.5f)
        assertFalse("the last step stayed", exists(string(R.string.backup_or_restore)))
        midway({ compose.onNode(hasContentDescription(string(R.string.action_back)) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))).performClick() }) {
            assertTrue("not on its way out to the end", left(string(R.string.backup_apps)) > rest + 20f)
        }
        assertFalse("the step stayed", exists(string(R.string.backup_apps)))
    }

    @Test
    fun theHeightEasesFromTheListsWhileCancelStaysAtTheBottom() {
        install(20)
        openFromBar(edit = false)
        val gap = height(string(R.string.backup_or_restore)) - cancel().bottom
        click(string(R.string.backup_title))
        await(string(R.string.backup_apps))
        val before = height(string(R.string.backup_apps))
        assertEquals(stepSheetHeight, before, 1f)
        click(string(R.string.backup_apps))
        await(string(R.string.backup_save_count, 21))
        assertEquals(FULL_SHEET, height(string(R.string.backup_select_all)), 0.5f)
        val atList = cancel().bottom
        midway({ compose.onNode(hasContentDescription(string(R.string.action_back)) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))).performClick() }) {
            val between = height(string(R.string.backup_select_all))
            assertTrue("the height jumps to $between", between > before + 10 && between < FULL_SHEET - 10)
            assertEquals("Cancel left the bottom", atList, cancel().bottom, 1f)
        }
        assertEquals(before, height(string(R.string.backup_apps)), 0.5f)
        assertEquals(gap, height(string(R.string.backup_apps)) - cancel().bottom, 1f)
    }

    @Test
    fun theBackGestureMovesTheStep() {
        openFromBar(edit = false)
        val rest = left(string(R.string.backup_title))
        click(string(R.string.backup_title))
        await(string(R.string.backup_apps))
        val dispatcher = (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher
        fun event(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
        fun drag() {
            compose.runOnUiThread { dispatcher.dispatchOnBackStarted(event(0f)) }
            compose.waitForIdle()
            compose.runOnUiThread { dispatcher.dispatchOnBackProgressed(event(0.3f)) }
            compose.waitForIdle()
        }
        drag()
        assertTrue("the step doesn't follow the finger", left(string(R.string.backup_apps)) > rest + 20f)
        assertTrue("the step before isn't under it", exists(string(R.string.backup_or_restore)))
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(rest, left(string(R.string.backup_apps)), 0.5f)
        drag()
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(rest, left(string(R.string.backup_title)), 0.5f)
        assertFalse("the step stayed", exists(string(R.string.backup_apps)))
    }

    // ----- Closing (R1.3) -----

    /** Opens the question whose settings, the page's second step, in a popup. */
    private fun openSecondStep() {
        openFromBar(edit = false)
        click(string(R.string.backup_title))
        await(string(R.string.backup_apps))
    }

    private fun assertClosed() = compose.waitUntil(TIMEOUT_MS) { !exists(string(R.string.backup_apps)) && !exists(string(R.string.backup_or_restore)) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun backGoesOneStepBackInAPopupAndClosesTheFirst() {
        openSecondStep()
        fun systemBack() = compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        systemBack()
        await(string(R.string.backup_or_restore))
        systemBack()
        assertClosed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun escClosesAPopupFromAnyStep() = assertEscCloses()

    @Test
    fun escClosesASheetFromAnyStep() = assertEscCloses()

    private fun assertEscCloses() {
        openSecondStep()
        compose.runOnUiThread { TestApps.press(requireNotNull(ShadowDialog.getLatestDialog().window), KeyEvent.KEYCODE_ESCAPE) }
        assertClosed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun selectingOutsideAPopupClosesItFromAnyStep() {
        openSecondStep()
        compose.onNode(isRoot() and hasAnyDescendant(hasText(string(R.string.backup_apps)))).performTouchInput { click(Offset(8f, 200f)) }
        assertClosed()
    }

    // ----- File pickers -----

    @Test
    fun aDoubleTapOnBackupOpensOnePicker() {
        open(restore = false)
        await(string(R.string.backup_save_count, 1))
        val button = compose.onNode(hasText(string(R.string.backup_save_count, 1)) and hasClickAction())
        button.performClick()
        button.performClick()
        pick(Intent.ACTION_CREATE_DOCUMENT, null)
        requireNotNull(scenario).onActivity { assertNull("a second picker opened", shadowOf(it).nextStartedActivityForResult) }
        // With no place picked the list stays, and its button works again.
        button.performClick()
        pick(Intent.ACTION_CREATE_DOCUMENT, null)
    }

    @Test
    fun aDeviceWithoutAPickerSaysSo() {
        shadowOf(app).checkActivities(true)
        open(restore = false)
        await(string(R.string.backup_save_count, 1))
        click(string(R.string.backup_save_count, 1))
        await(string(R.string.no_file_picker))
        assertFalse("the page stayed", exists(string(R.string.backup_select_all)))
    }

    // ----- Sizes (docs/WINDOW_SIZES.md) -----

    /** Walks a restore of Example and asserts every step but the list has the height of the first. */
    private fun assertStepsHaveOneHeight(): Float {
        TestApps.sign(TestApps.example)
        restoreFrom(backup())
        await(string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))
        await(string(R.string.backup_import))
        val height = height(string(R.string.backup_import))
        click(string(R.string.action_rebuild))
        await(plural(R.plurals.backup_rebuild_count, 1))
        assertEquals("the question's height", height, height(plural(R.plurals.backup_rebuild_count, 1)), 0.5f)
        return height
    }

    @Test
    @Category(NeedsBuilder::class)
    fun everyStepOfASheetButTheListHasOneHeight() {
        val height = assertStepsHaveOneHeight()
        assertEquals(stepSheetHeight, height, 1f)
    }

    /** The two questions, one with two rows and one with three, are [height] tall with Cancel in one place. */
    private fun assertQuestionsHaveOneHeight(height: Float) {
        openFromBar(edit = true)
        fun cancel() = compose.onNode(hasText(string(R.string.action_cancel)) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val cancel = cancel()
        assertEquals("two rows", height, height(string(R.string.backup_restore_title)), 1f)
        // Its last paragraph, as each is a text of its own.
        val note = Store.beforeMoving?.let { string(it).substringAfterLast("\n\n") }
        assertFalse("the note is there before it is a backup", note != null && exists(note))
        click(string(R.string.backup_title))
        await(string(R.string.backup_this_app))
        assertEquals("three rows", height, height(string(R.string.backup_this_app)), 1f)
        assertTrue("there is no note", note == null || exists(note))
        assertEquals("Cancel moved", cancel, cancel())
        val choices = listOf(R.string.backup_this_app, R.string.backup_multiple_apps, R.string.backup_shrimpl).map {
            compose.onNode(hasText(string(it)) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        }
        choices.zipWithNext().forEach { (one, next) -> assertEquals("the choices don't stand apart", 8f, (next.top - one.bottom) / compose.density.density, 1f) }
        click(string(R.string.action_cancel))
        compose.waitUntil(TIMEOUT_MS) { !exists(string(R.string.backup_this_app)) }
    }

    @Test
    fun theQuestionsSheetHasOneHeight() = assertQuestionsHaveOneHeight(appSheetHeight)

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun theQuestionsPopupHasOneHeight() = assertQuestionsHaveOneHeight(appPopupHeight)

    /** Every step on a small phone at twice the text size: what it offers can be scrolled to and Cancel stays in the window. */
    @Test
    @Category(NeedsBuilder::class)
    @Config(qualifiers = "w360dp-h640dp", fontScale = 2f)
    fun everyStepWorksAtTwiceTheTextSize() {
        fun assertReachable(vararg labels: String) {
            labels.forEach { label ->
                val row = hasText(label) and hasClickAction() and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
                if (compose.onAllNodes(row and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) compose.onNode(row).performScrollTo()
                compose.onNode(row).assertIsDisplayed()
            }
            val cancel = cancel()
            assertTrue("Cancel is outside the window ($cancel)", cancel.top >= 0f && cancel.bottom <= 640f && cancel.right <= 360f)
        }
        // At this size Home's notice about the signing key takes the whole window, and the apps under it aren't laid out.
        app.container.settings.dismissKeyNotice(setOf(TestApps.example.appId))
        openFromBar(edit = true)
        assertReachable(string(R.string.backup_title), string(R.string.backup_restore_title))
        click(string(R.string.backup_title))
        await(string(R.string.backup_this_app))
        assertReachable(string(R.string.backup_this_app), string(R.string.backup_multiple_apps), string(R.string.backup_shrimpl))
        scenario?.close()

        TestApps.sign(TestApps.example)
        restoreFrom(backup())
        await(string(R.string.backup_next, 1))
        assertReachable("Example", string(R.string.backup_next, 1))
        click(string(R.string.backup_next, 1))
        await(string(R.string.backup_import))
        assertReachable(string(R.string.backup_import), string(R.string.action_rebuild))
        click(string(R.string.action_rebuild))
        await(plural(R.plurals.backup_rebuild_count, 1))
        assertReachable(string(R.string.action_rebuild))
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun aShortWindowsSheetFitsIt() {
        openFromBar(edit = false)
        assertTrue("the sheet is taller than the window has room for", height(string(R.string.backup_restore_title)) <= 411f)
        compose.onNode(hasText(string(R.string.backup_restore_title)) and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun aListsSheetIsAsTallAsTheOtherStepsAndGrowsToTheTop() {
        open(restore = false)
        await(string(R.string.backup_select_all))
        assertEquals("one app", shortListHeight, height(string(R.string.backup_select_all)), 1f)
        scenario?.close()
        install(20)
        open(restore = false)
        await(string(R.string.backup_save_count, 21))
        assertEquals(FULL_SHEET, height(string(R.string.backup_select_all)), 0.5f)
    }

    @Test
    @Category(NeedsBuilder::class)
    @Config(qualifiers = "w840dp-h900dp")
    fun withTwoPanesItIsAPopupOfTwoHeights() {
        open(restore = false)
        await(string(R.string.backup_select_all))
        assertEquals(LIST_POPUP_HEIGHT.value, height(string(R.string.backup_select_all)), 0.5f)
        scenario?.close()
        val height = assertStepsHaveOneHeight()
        assertEquals(stepPopupHeight, height, 0.5f)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L

        /** A sheet that fills the window of these tests, which has no bar at the top, but for the 24 dp over it. */
        const val FULL_SHEET = 867f

        /** About a third of the way through the spring. */
        const val MIDWAY_MS = 100L

        /** Every step but the list from Settings, in a sheet and in a popup (docs/WINDOW_SIZES.md), which the note makes taller. */
        val stepSheetHeight = if (Store.beforeMoving == null) 340f else 530f

        /** The list with one app: as tall as those, or where nothing is said of moving what it takes itself. */
        val shortListHeight = if (Store.beforeMoving == null) 348f else stepSheetHeight
        val stepPopupHeight = if (Store.beforeMoving == null) STEP_POPUP_HEIGHT.value else 486f

        /** The same from an app's page, whose question has a third row. */
        val appSheetHeight = if (Store.beforeMoving == null) 417f else 610f
        val appPopupHeight = if (Store.beforeMoving == null) STEP_POPUP_HEIGHT.value else 566f
    }
}
