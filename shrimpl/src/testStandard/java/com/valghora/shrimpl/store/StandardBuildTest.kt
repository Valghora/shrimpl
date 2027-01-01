package com.valghora.shrimpl.store

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.plugin.Offered
import com.valghora.shrimpl.plugin.PluginManifest
import com.valghora.shrimpl.plugins.Plugins
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.plugins.PluginPageViewModel
import com.valghora.shrimpl.ui.plugins.PluginsPage
import com.valghora.shrimpl.ui.plugins.PluginsViewModel
import com.valghora.shrimpl.ui.settings.SettingsScreen
import com.valghora.shrimpl.update.SelfUpdates
import com.valghora.shrimpl.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * docs/SHRIMPL_SPEC.md R12.8: the standard build (GitHub, Obtainium, F-Droid) has all three install
 * methods (R6.1), its own updates (R14), and the manifest entries they need.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class StandardBuildTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = TestApps.app

    /** Waits for [text]: a plugin's page shows nothing before it has read its settings, on another thread. */
    private fun await(text: Int) = compose.waitUntil(10_000) { compose.onAllNodesWithText(string(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun offersEveryInstallMethodAndUpdatesItself() {
        assertEquals(InstallMethod.entries, app.container.installMethods.methods)
        assertTrue(app.container.updates is Updates)
    }

    @Test
    fun manifestHasSheveryAndTheUpdateNotification() {
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertTrue(SHEVERY_PERMISSION in permissions)
        assertTrue(Manifest.permission.POST_NOTIFICATIONS in permissions)
        assertNotNull(app.packageManager.resolveContentProvider("${app.packageName}.shevery", 0))
    }

    @Test
    fun settingsOfferTheInstallMethodAndUpdateChecks() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        compose.onNodeWithText(string(R.string.install_method)).performScrollTo().assertExists()
        compose.onNodeWithText(string(R.string.update_check)).performScrollTo().assertExists()
    }

    /** R14.10: F-Droid updates what it installed; any other installer leaves that to Shrimpl. */
    @Test
    fun anFDroidInstallHasNoUpdater() {
        fun installedBy(installer: String?): SelfUpdates? {
            shadowOf(app.packageManager).setInstallSourceInfo(app.packageName, installer, installer)
            return Store.selfUpdates(app, Installers(app, app.container.settings), app.container.settings)
        }
        for (client in listOf("org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify", "com.machiav3lli.fdroid")) assertNull(client, installedBy(client))
        for (other in listOf(null, "dev.imranr.obtainium", "com.google.android.packageinstaller")) assertNotNull(other, installedBy(other))
    }

    /**
     * R17.9: the APK Builder can't be removed, and its key is on its page. What asks for the page opens it over the Plugins page, so
     * Back goes the way the user would have come.
     */
    @Test
    fun theBuilderIsAPluginWithItsKey() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}, plugin = "apk-builder", request = "1") } }
        val export = string(com.valghora.shrimpl.apkbuilder.R.string.action_export_key)
        compose.waitUntil(10_000) { compose.onAllNodesWithText(export).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(string(R.string.plugin_included_about)).assertExists()
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.onNodeWithText(string(R.string.plugin_included)).assertExists()
        compose.onNodeWithText(string(R.string.plugins_text_included)).assertExists()
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.onNodeWithText(string(R.string.install_method)).assertExists()
        compose.onNodeWithText(export).assertDoesNotExist()
    }

    /** R17.9, R1.7: what comes of work that began before the window was recreated is still said, and the page is still open. */
    @Test
    fun aPagesMessagesSurviveRecreation() {
        val restoration = StateRestorationTester(compose)
        var owner: ViewModelStoreOwner? = null
        restoration.setContent {
            owner = LocalViewModelStoreOwner.current
            MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}, plugin = "apk-builder", request = "1") }
        }
        await(R.string.plugin_included_about)
        restoration.emulateSavedInstanceStateRestore()
        await(R.string.plugin_included_about)
        ViewModelProvider(owner!!)["plugin-apk-builder", PluginPageViewModel::class.java].noPicker("import")
        await(R.string.no_file_picker)
    }

    /** R17.11: the APK Builder that is an app of its own is never called here, and an app of its is the included one's. */
    @Test
    fun theBuilderAppIsNotNeeded() {
        val service = ComponentName("com.valghora.shrimpl.plugin.apk", "Service")
        val its = PluginManifest(service, "APK Builder", "1.0.0", setOf("aa"), api = 1, abilities = listOf(Offered("make-apps", 1, needed = true)), uid = 1)
        val backends = app.container.backends
        val plugins = Plugins(app, backends, CoroutineScope(Dispatchers.Default), {}, { emptySet() }, { _, _ -> error("it is called") }, { listOf(its) }, { _, _, _ -> true })
        runBlocking {
            app.container.store.save(TestApps.example.copy(backend = BackendRef("plugin", service.packageName, service.packageName, "aa")), emptyMap())
            plugins.refresh()
            app.container.recovery.adopt()
        }
        assertEquals(emptyList<Backend>(), backends.plugins)
        assertEquals(BackendRef.APK_BUILDER, app.container.store.get(TestApps.example.appId)?.backend)

        compose.setContent { MaterialTheme { PluginsPage(PluginsViewModel(app.container.includedPlugins, plugins), onOpen = {}, onBack = {}, onClose = {}) } }
        compose.onNodeWithText(string(R.string.plugin_not_needed)).assertExists()
        compose.onNodeWithText(string(R.string.action_allow)).assertDoesNotExist()
    }

    private companion object {
        const val SHEVERY_PERMISSION = "com.hamondev.shevery.permission.PRIVILEGED_API"
    }
}
