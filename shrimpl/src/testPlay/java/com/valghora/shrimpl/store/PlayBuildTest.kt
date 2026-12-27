package com.valghora.shrimpl.store

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.settings.SettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * docs/SHRIMPL_SPEC.md R12.8: what the Google Play build must not contain. Play updates Shrimpl and
 * allows no other updater, so it has no self-updater (R14), and it installs only through the system
 * installer (R6.1), without Shevery's library, permission or provider.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class PlayBuildTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = TestApps.app

    @Test
    fun onlyTheSystemInstallerAndNoUpdater() {
        assertEquals(listOf(InstallMethod.SESSION), app.container.installMethods.methods)
        assertNull(app.container.updates)
    }

    @Test
    fun noUpdaterOrSheveryCode() {
        for (name in listOf(
            "com.valghora.shrimpl.update.Updates",
            "com.valghora.shrimpl.update.UpdateCheckWorker",
            "com.valghora.shrimpl.install.SheveryInstaller",
            "com.valghora.shrimpl.install.RootInstaller",
            "com.valghora.shrimpl.install.ShellService",
            "com.hamondev.shevery.api.SheveryPrivilege",
        )) {
            assertThrows(name, ClassNotFoundException::class.java) { Class.forName(name) }
        }
    }

    @Test
    fun manifestHasNoSheveryOrUpdateNotification() {
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse(permissions.any { it.startsWith("com.hamondev.") })
        assertFalse(Manifest.permission.POST_NOTIFICATIONS in permissions)
        assertNull(app.packageManager.resolveContentProvider("${app.packageName}.shevery", 0))
    }

    /** A method a standard build saved, before this build replaced it, falls back to the system installer. */
    @Test
    fun aSavedPrivilegedMethodFallsBackToTheSystemInstaller() {
        app.container.settings.setInstallMethod(InstallMethod.SHEVERY)
        val installers = Installers(app, app.container.settings)
        assertEquals(InstallMethod.SESSION, app.container.settings.installMethod.value)
        assertSame(installers.session, installers.preferred())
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
    fun settingsShowTheVersionWithoutInstallMethodOrUpdateChecks() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        compose.onNodeWithText(string(R.string.update_current, BuildConfig.VERSION_NAME)).performScrollTo().assertExists()
        compose.onNodeWithText(string(R.string.install_method)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.update_check)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.pre_releases)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.action_check)).assertDoesNotExist()
    }
}
