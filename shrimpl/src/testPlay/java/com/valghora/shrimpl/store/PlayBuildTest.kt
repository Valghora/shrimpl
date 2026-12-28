package com.valghora.shrimpl.store

import android.Manifest
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
import com.valghora.shrimpl.discovery.SearchFailure
import com.valghora.shrimpl.plugins.AllowedPlugin
import com.valghora.shrimpl.plugins.PluginBuilder
import com.valghora.shrimpl.plugins.PluginLink
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.build.BuildState
import com.valghora.shrimpl.ui.home.HomeViewModel
import com.valghora.shrimpl.ui.settings.SettingsScreen
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/**
 * docs/SHRIMPL_SPEC.md R12.8: what the Google Play build must not contain. Play allows no app that installs others or
 * updates itself, so it has no APK builder, no install permission and no updater, and nothing it shows names them.
 * `scripts/check_play_bundle.py` looks for the same in the bundle that is uploaded.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class PlayBuildTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = TestApps.app

    @Test
    fun noBuilderInstallerOrUpdater() {
        assertNull(app.container.backends.builder)
        assertEquals(emptyList<InstallMethod>(), app.container.installMethods.methods)
        assertNull(app.container.updates)
        for (name in listOf(
            "com.valghora.shrimpl.apkbuilder.ApkBuilder",
            "com.valghora.shrimpl.apkbuilder.InstallStatusReceiver",
            "com.valghora.shrimpl.backend.ApkBackend",
            "com.valghora.shrimpl.core.build.SigningKeys",
            "com.android.apksig.ApkSigner",
            "com.valghora.shrimpl.update.Updates",
            "com.valghora.shrimpl.update.UpdateCheckWorker",
            "com.valghora.shrimpl.install.SheveryInstaller",
            "com.valghora.shrimpl.install.RootInstaller",
            "com.valghora.shrimpl.install.ShellService",
            "com.hamondev.shevery.api.SheveryPrivilege",
        )) {
            assertThrows(name, ClassNotFoundException::class.java) { Class.forName(name) }
        }
        assertEquals("the template", emptyList<String>(), app.assets.list("template").orEmpty().toList())
    }

    /** Every permission by name, so that one a library brings is noticed too. */
    @Test
    fun itsPermissionsAreTheseAlone() {
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertEquals(
            setOf(
                Manifest.permission.INTERNET,
                Manifest.permission.ACCESS_NETWORK_STATE,
                // For the sites in its windows, each of which Shrimpl asks about as well (R16.5).
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.MODIFY_AUDIO_SETTINGS,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                // WorkManager's, for the daily download of the filter lists (R15.2).
                Manifest.permission.WAKE_LOCK,
                Manifest.permission.RECEIVE_BOOT_COMPLETED,
                Manifest.permission.FOREGROUND_SERVICE,
                "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            permissions.toSet(),
        )
    }

    /** It asks Android for browsers, icon packs, web apps and plugins, never for every app with a launcher icon. */
    @Test
    fun itSeesOnlyTheAppsItNeeds() {
        val config = Properties().apply { load(requireNotNull(ClassLoader.getSystemResourceAsStream("com/android/tools/test_config.properties"))) }
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(config.getProperty("android_merged_manifest")))
        val queries = manifest.getElementsByTagName("queries")
        val asked = (0 until queries.length).flatMap { i ->
            (queries.item(i) as Element).getElementsByTagName("*").let { all -> (0 until all.length).map { all.item(it) as Element } }
        }.filter { it.tagName != "intent" }.map { it.getAttribute("android:name") }
            // AndroidX Test adds these to the build under test.
            .filterNot { it.startsWith("androidx.test.") || it == "com.google.android.apps.common.testing.services" }
        assertEquals(
            setOf("com.android.chrome", "org.adw.launcher.icons.ACTION_PICK_ICON", "com.valghora.shrimpl.action.WEB_APP", "com.valghora.shrimpl.action.PLUGIN"),
            asked.toSet(),
        )
    }

    /** What the user would read: a text names nothing that installs or updates apps outside Google Play. */
    @Test
    fun noTextNamesAnotherWayToInstall() {
        val strings = R.string::class.java.fields.filter { it.type == Int::class.java }.associate { it.name to app.getString(it.getInt(null)) }
        val plurals = R.plurals::class.java.fields.filter { it.type == Int::class.java }.flatMap { field ->
            listOf(1, 2).map { "${field.name} $it" to app.resources.getQuantityString(field.getInt(null), it) }
        }
        assertTrue("texts were read", strings.size > 100 && plurals.isNotEmpty())
        val notes = app.assets.open("CHANGELOG.md").bufferedReader().readLines().map { "CHANGELOG.md" to it }
        val named = Regex("""\b(apks?|github|f-droid|obtainium|shizuku|shevery|root)\b""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<Pair<String, String>>(), (strings.toList() + plurals + notes).filter { named.containsMatchIn(it.second) })
    }

    /** R4.6: work for a backend this build doesn't have ends with a text, in the build sheet or as the page's message. */
    @Test
    fun anAppItCannotMakeSaysSo() {
        TestApps.save()
        val home = HomeViewModel(app.container)
        home.rebuild(TestApps.example)
        await { home.build.state.value is BuildState.Failed }
        assertEquals(string(R.string.backend_missing), (home.build.state.value as BuildState.Failed).message)
        home.uninstall(TestApps.example, keep = false)
        await { home.messages.current != null }
        assertEquals(string(R.string.backend_missing), home.messages.current?.text(app.resources))
        assertTrue("the app stays in the list", app.container.store.get(TestApps.example.appId) != null)
    }

    /** R11.13: with full storage the build fails with a message, though this build's stand-in has nothing to build it with. */
    @Test
    fun aBuildThatCantBeWrittenDownSaysSo() {
        File(app.noBackupFilesDir, "work").writeText("a file where the folder goes")
        TestApps.save()
        val home = HomeViewModel(app.container)
        home.rebuild(TestApps.example)
        await { home.build.state.value is BuildState.Failed }
    }

    /** R14.7: the Changelog starts at Play's own first release. */
    @Test
    fun theChangelogHasNoReleaseFromBeforePlay() {
        val notes = app.assets.open("CHANGELOG.md").bufferedReader().readText()
        val releases = Regex("(?m)^## (.*)$").findAll(notes).map { it.groupValues[1] }.toList()
        assertTrue("$releases", "1.7.0" !in releases)
        assertTrue("it has no notes", "\n- " in notes)
    }

    /** R9.4: a site on the local network isn't searched, whatever Android would allow. */
    @Test
    fun aSiteOnTheLocalNetworkIsNotSearched() {
        val failure = assertThrows(SearchFailure::class.java) {
            runBlocking { app.container.discovery.discover("192.168.1.10", askForLocalNetwork = { error("asked for the local network") }) { } }
        }
        assertEquals(string(R.string.search_local_network), failure.message)
        assertTrue("the page offers to go on", failure.outOfReach)
    }

    /** R11.12: a backup from a standard build brings no install method or update check, and this build's has neither. */
    @Test
    fun aRestoreOfShrimplLeavesOutWhatThisBuildDoesntHave() {
        val asks = app.container.restoreShrimpl(ShrimplBackup(theme = ThemeSetting.DARK.name, installMethod = InstallMethod.SHEVERY.name, updateFrequency = UpdateFrequency.DAY.name))
        assertFalse("it asks to allow notifications", asks)
        assertEquals(ThemeSetting.DARK, app.container.settings.theme.value)
        assertEquals(InstallMethod.SESSION, app.container.settings.installMethod.value)
        val backup = app.container.shrimplBackup()
        assertNull(backup.installMethod)
        assertNull(backup.updateFrequency)
        assertNull(backup.preReleases)
    }

    @Test
    fun settingsShowTheVersion() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        compose.onNodeWithText(string(R.string.update_current, BuildConfig.VERSION_NAME)).performScrollTo().assertExists()
        compose.onNodeWithText(string(R.string.about_select_for_changelog)).assertExists()
    }

    /** R17.9: this build comes with no plugin, and says where they come from. */
    @Test
    fun thePluginsPageIsEmpty() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        compose.onNodeWithContentDescription(string(R.string.plugins_title)).performClick()
        compose.onNodeWithText(string(R.string.plugins_none_text)).assertExists()
    }

    /** R11.6, R12.8: Find installed apps is offered while a plugin makes apps, and then alone in its section. */
    @Test
    fun installedAppsAreFoundForAPlugin() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        compose.onNodeWithText(string(R.string.settings_install)).assertDoesNotExist()
        val opener = AllowedPlugin.Opener(makesApps = true, settings = emptySet(), localNetwork = false, version = 1, asks = true, signer = null, keyCopied = true)
        val its = AllowedPlugin("org.example", "aa", "Example", askedAt = 0, setOf("open-sites"), opener)
        val link = PluginLink { error("it is called") }
        app.container.backends.plug(listOf(PluginBuilder(app, its.ref, { its }, link, { it }, {}, {}, CoroutineScope(Dispatchers.Default))))
        compose.onNodeWithText(string(R.string.settings_install)).performScrollTo().assertExists()
        compose.onNodeWithText(string(R.string.action_find)).performScrollTo().performClick()
        val none = string(R.string.find_apps_none)
        compose.waitUntil(10_000) { compose.onAllNodesWithText(none).fetchSemanticsNodes().isNotEmpty() }
        app.container.backends.plug(emptyList())
        compose.onNodeWithText(string(R.string.find_apps)).assertDoesNotExist()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }
}
