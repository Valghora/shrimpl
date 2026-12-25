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
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.RebuildChanges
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

    /** R11.11: an app Shrimpl didn't build can't have Shrimpl ask to rebuild one, or open its page. */
    @Test
    fun aCallerThatIsntOneOfShrimplsAppsOpensNoPage() {
        val changes = Bundle().apply { putString(AppOptionsSync.KEY_CHANGES, RebuildChanges(name = "Another").encode()) }
        assertNull(provider.call(AppOptionsSync.METHOD_REBUILD, null, changes))
        assertNull(provider.call(AppOptionsSync.METHOD_EDIT, null, null))
        assertNull(provider.call(AppOptionsSync.METHOD_BACKUP, null, changes))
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

    private fun screenOf(answer: Bundle?): AppScreen? {
        val screen = requireNotNull(answer?.getParcelable(AppOptionsSync.KEY_SCREEN, PendingIntent::class.java)) { "no page" }
        return TestApps.app.container.appScreens.take(requireNotNull(shadowOf(screen).savedIntent.getStringExtra(ShrimplActivity.EXTRA_SCREEN)))
    }

    private fun rebuild(changes: RebuildChanges) =
        provider.call(AppOptionsSync.METHOD_REBUILD, null, Bundle().apply { putString(AppOptionsSync.KEY_CHANGES, changes.encode()) })

    @Test
    fun anAppOpensItsOwnRebuildPageWithChangesThatMakeAValidApp() = asExample {
        val changes = RebuildChanges(name = "Another", allowCamera = true)
        assertEquals(AppScreen.Rebuild(TestApps.example.appId, changes), screenOf(rebuild(changes)))
        assertNull("nothing to change", rebuild(RebuildChanges()))
        assertNull("no name", rebuild(RebuildChanges(name = "")))
        assertNull("no changes", provider.call(AppOptionsSync.METHOD_REBUILD, null, Bundle()))
        assertEquals("asking changed the record", TestApps.example.profile, TestApps.app.container.store.get(TestApps.example.appId)?.profile)
    }

    @Test
    fun anAppOpensItsOwnEditPage() = asExample {
        assertEquals(AppScreen.Edit(TestApps.example.appId, headerColor = false), screenOf(provider.call(AppOptionsSync.METHOD_EDIT, null, null)))
        val color = Bundle().apply { putBoolean(AppOptionsSync.KEY_HEADER_COLOR, true) }
        assertEquals(AppScreen.Edit(TestApps.example.appId, headerColor = true), screenOf(provider.call(AppOptionsSync.METHOD_EDIT, null, color)))
    }

    /** R11.9, R11.10: what the app changed is saved, and its settings then come back with it. */
    @Test
    fun anAppsLiveChangesAreSavedAndAnswered() = asExample {
        val changes = Bundle().apply {
            putString(AppOptionsSync.KEY_HEADER_MODE, HeaderMode.CUSTOM.name)
            putBoolean(AppOptionsSync.KEY_PAUSE_POWER_SAVE, true)
            putBoolean(AppOptionsSync.KEY_PAUSE_SCREEN_OFF, false)
            putBoolean(AppOptionsSync.KEY_DESKTOP_SITE, true)
            putString(AppOptionsSync.KEY_DARK_MODE, "no such mode")
        }
        assertEquals(true, provider.call(AppOptionsSync.METHOD, null, changes)?.getBoolean(AppOptionsSync.KEY_SAVED))
        val saved = requireNotNull(TestApps.app.container.store.get(TestApps.example.appId)).profile
        assertEquals(
            TestApps.example.profile.copy(headerMode = HeaderMode.CUSTOM, pauseOnPowerSave = true, pauseWhenScreenOff = false, userAgentMode = UaMode.DESKTOP),
            saved,
        )
        val answer = requireNotNull(provider.call(AppOptionsSync.METHOD_SETTINGS, null, null))
        assertEquals(HeaderMode.CUSTOM.name, answer.getString(AppOptionsSync.KEY_HEADER_MODE))
        assertEquals(saved.headerColor, answer.getString(AppOptionsSync.KEY_HEADER_COLOR))
        assertEquals("an app from when the menu was a setting would take no answer", true, answer.getBoolean(AppOptionsSync.KEY_LINK_MENU))
    }

    /** R11.9: with full storage the app hears that nothing was saved, and Shrimpl goes on. */
    @Test
    fun aChangeThatCantBeWrittenIsNotSaved() = asExample {
        TestApps.failWrites(TestApps.example)
        val change = Bundle().apply { putString(AppOptionsSync.KEY_DARK_MODE, DarkMode.DARK.name) }
        assertEquals(false, provider.call(AppOptionsSync.METHOD, null, change)?.getBoolean(AppOptionsSync.KEY_SAVED))
        assertEquals(TestApps.example.profile, record().profile)
        val waiting = Bundle().apply { putString(AppOptionsSync.KEY_CHANGES, RebuildChanges(name = "Another").encode()) }
        val answer = provider.call(AppOptionsSync.METHOD_SETTINGS, null, waiting)
        assertEquals("the settings it has", TestApps.example.profile.darkMode.name, answer?.getString(AppOptionsSync.KEY_DARK_MODE))
    }

    /** R11.12: the page to back up or restore several apps on, which holds what waits in the app that opens it. */
    @Test
    fun anAppOpensTheBackupPageAndSaysWhatWaitsInIt() = asExample {
        val changes = RebuildChanges(allowCamera = true)
        val waiting = Bundle().apply { putString(AppOptionsSync.KEY_CHANGES, changes.encode()) }
        assertEquals(AppScreen.Backup(TestApps.example.appId, restore = false), screenOf(provider.call(AppOptionsSync.METHOD_BACKUP, null, waiting)))
        assertEquals(changes, record().waiting)
        val restore = Bundle().apply { putBoolean(AppOptionsSync.KEY_RESTORE, true) }
        assertEquals(AppScreen.Backup(TestApps.example.appId, restore = true), screenOf(provider.call(AppOptionsSync.METHOD_BACKUP, null, restore)))
        val shrimpl = Bundle(restore).apply { putBoolean(AppOptionsSync.KEY_SHRIMPL, true) }
        assertEquals(AppScreen.Backup(TestApps.example.appId, restore = true, shrimpl = true), screenOf(provider.call(AppOptionsSync.METHOD_BACKUP, null, shrimpl)))
        assertEquals("an app that says nothing changed what waits", changes, record().waiting)
    }

    /** R11.12: what a restore in Shrimpl leaves waiting reaches the app, which it replaces until the app has taken it. */
    @Test
    fun aRestoreIsAnsweredUntilTheAppHasTakenIt() = asExample {
        val changes = RebuildChanges(allowCamera = true)
        runBlocking { TestApps.app.container.store.save(record().copy(waiting = changes, restored = 42), emptyMap()) }
        // The app's own word is from before the restore.
        val own = Bundle().apply { putString(AppOptionsSync.KEY_CHANGES, RebuildChanges(name = "Another").encode()) }
        repeat(2) {
            val answer = requireNotNull(provider.call(AppOptionsSync.METHOD_SETTINGS, null, own))
            assertEquals(42L, answer.getLong(AppOptionsSync.KEY_RESTORED))
            assertEquals(changes, RebuildChanges.decode(answer.getString(AppOptionsSync.KEY_CHANGES)))
        }

        val taken = Bundle().apply {
            putString(AppOptionsSync.KEY_CHANGES, changes.encode())
            putLong(AppOptionsSync.KEY_RESTORED, 42)
        }
        val answer = requireNotNull(provider.call(AppOptionsSync.METHOD_SETTINGS, null, taken))
        assertEquals("the restore came again", false, answer.containsKey(AppOptionsSync.KEY_RESTORED))
        assertEquals(changes, record().waiting)
        assertNull(record().restored)
        provider.call(AppOptionsSync.METHOD_SETTINGS, null, own)
        assertEquals(RebuildChanges(name = "Another"), record().waiting)
    }

    /** R11.9: a restored header color is saved, and nothing that isn't a color. */
    @Test
    fun onlyAColorIsSavedAsTheHeaderColor() = asExample {
        fun send(color: String) = provider.call(AppOptionsSync.METHOD, null, Bundle().apply { putString(AppOptionsSync.KEY_HEADER_COLOR, color) })
        send("#123456")
        assertEquals("#123456", record().profile.headerColor)
        send("not a color")
        assertEquals("#123456", record().profile.headerColor)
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
