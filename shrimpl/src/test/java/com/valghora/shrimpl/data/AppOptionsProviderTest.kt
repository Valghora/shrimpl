package com.valghora.shrimpl.data

import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.ui.TestApps
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBinder

/**
 * The App options provider saves for, and answers the live settings of, only a web app Shrimpl built
 * (docs/SHRIMPL_SPEC.md R11.9 to R11.12): any other caller is turned down, and other calls get no answer.
 */
@RunWith(RobolectricTestRunner::class)
class AppOptionsProviderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val provider = Robolectric.setupContentProvider(AppOptionsProvider::class.java)

    @Test
    fun aCallerThatIsntOneOfShrimplsAppsIsTurnedDown() {
        // The test calls as Shrimpl itself, which no record names.
        val answer = provider.call(AppOptionsSync.METHOD, null, Bundle().apply { putBoolean(AppOptionsSync.KEY_LINK_MENU, true) })
        assertEquals(false, answer?.getBoolean(AppOptionsSync.KEY_SAVED))
        assertEquals(emptyList<Any>(), context.packageManager.getPackagesForUid(android.os.Process.myUid()).orEmpty().filter { it.startsWith("com.valghora.shrimpl.app.") })
    }

    @Test
    fun aCallerThatIsntOneOfShrimplsAppsGetsNoSettings() {
        assertNull(provider.call(AppOptionsSync.METHOD_SETTINGS, null, null))
    }

    /** R11.11: an app Shrimpl didn't build can't have Shrimpl open a page. */
    @Test
    fun aCallerThatIsntOneOfShrimplsAppsOpensNoPage() {
        assertNull(provider.call(AppOptionsSync.METHOD_EDIT, null, null))
    }

    /** Runs [block] as Example, installed and signed as its record says. */
    private fun asExample(block: () -> Unit) {
        val signer = Signature("ABCD")
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString(":") { "%02X".format(it) }
        val record = TestApps.example.copy(signerFingerprint = fingerprint)
        runBlocking { TestApps.app.container.store.save(record, emptyMap()) }
        val info = PackageInfo().apply {
            packageName = record.packageName
            applicationInfo = ApplicationInfo().apply {
                packageName = record.packageName
                uid = UID
            }
            signingInfo = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(signer)) }
        }
        shadowOf(context.packageManager).installPackage(info)
        shadowOf(context.packageManager).setPackagesForUid(UID, record.packageName)
        ShadowBinder.setCallingUid(UID)
        try {
            block()
        } finally {
            ShadowBinder.reset()
        }
    }

    @Test
    fun anAppOpensItsOwnEditPage() = asExample {
        val answer = requireNotNull(provider.call(AppOptionsSync.METHOD_EDIT, null, null))
        val screen = requireNotNull(answer.getParcelable(AppOptionsSync.KEY_SCREEN, PendingIntent::class.java)) { "no page" }
        val token = requireNotNull(shadowOf(screen).savedIntent.getStringExtra(ShrimplActivity.EXTRA_SCREEN))
        assertEquals(TestApps.example.appId, TestApps.app.container.appScreens.take(token))
    }

    /** R11.9, R11.10: what the app changed is saved, and its settings then come back with it. */
    @Test
    fun anAppsLiveChangesAreSavedAndAnswered() = asExample {
        val menu = MenuLayout(link = listOf(MenuEntry("settings"), MenuEntry("copy-link")))
        val changes = Bundle().apply {
            putBoolean(AppOptionsSync.KEY_DESKTOP_SITE, true)
            // An app built before the setting was Shrimpl's alone.
            putBoolean(AppOptionsSync.KEY_APP_BANNERS, true)
            // Shrimpl's alone.
            putString(AppOptionsSync.KEY_HEADER_MODE, HeaderMode.CUSTOM.name)
            putBoolean(AppOptionsSync.KEY_PAUSE_POWER_SAVE, true)
            putString(AppOptionsSync.KEY_DARK_MODE, "no such mode")
            putString(AppOptionsSync.KEY_MENU, menu.encode())
        }
        assertEquals(true, provider.call(AppOptionsSync.METHOD, null, changes)?.getBoolean(AppOptionsSync.KEY_SAVED))
        val saved = requireNotNull(TestApps.app.container.store.get(TestApps.example.appId)).profile
        assertEquals(TestApps.example.profile.copy(hideAppBanners = true, userAgentMode = UaMode.DESKTOP, menu = menu), saved)
        val answer = requireNotNull(provider.call(AppOptionsSync.METHOD_SETTINGS, null, null))
        assertEquals(saved.headerMode.name, answer.getString(AppOptionsSync.KEY_HEADER_MODE))
        assertEquals(saved.headerColor, answer.getString(AppOptionsSync.KEY_HEADER_COLOR))
        assertEquals(menu.encode(), answer.getString(AppOptionsSync.KEY_MENU))
        assertEquals("an app from when the menu was a setting would take no answer", true, answer.getBoolean(AppOptionsSync.KEY_LINK_MENU))
    }

    /** R11.9: with full storage the app hears that nothing was saved, and Shrimpl goes on. */
    @Test
    fun aChangeThatCantBeWrittenIsNotSaved() = asExample {
        TestApps.failWrites(TestApps.example)
        val change = Bundle().apply { putString(AppOptionsSync.KEY_DARK_MODE, DarkMode.DARK.name) }
        assertEquals(false, provider.call(AppOptionsSync.METHOD, null, change)?.getBoolean(AppOptionsSync.KEY_SAVED))
        assertEquals(TestApps.example.profile, record().profile)
    }

    private fun record() = requireNotNull(TestApps.app.container.store.get(TestApps.example.appId))

    @Test
    fun anyOtherCallGetsNoAnswer() {
        assertNull(provider.call("something_else", null, Bundle()))
        assertNull(provider.call(AppOptionsSync.METHOD, null, null))
    }

    private companion object {
        const val UID = 12345
    }
}
