package com.valghora.shrimpl.store

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.settings.SettingsScreen
import com.valghora.shrimpl.update.SelfUpdates
import com.valghora.shrimpl.update.Updates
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

    @Test
    fun offersEveryInstallMethodAndUpdatesItself() {
        assertEquals(InstallMethod.entries, app.container.installers.methods)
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
            return Store.selfUpdates(app, app.container.installers, app.container.settings)
        }
        for (client in listOf("org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify", "com.machiav3lli.fdroid")) assertNull(client, installedBy(client))
        for (other in listOf(null, "dev.imranr.obtainium", "com.google.android.packageinstaller")) assertNotNull(other, installedBy(other))
    }

    private companion object {
        const val SHEVERY_PERMISSION = "com.hamondev.shevery.permission.PRIVILEGED_API"
    }
}
