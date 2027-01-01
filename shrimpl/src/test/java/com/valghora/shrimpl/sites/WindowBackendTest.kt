package com.valghora.shrimpl.sites

import android.Manifest
import android.app.Activity
import android.content.IntentSender
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Looper
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.PageTimers
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.runtime.AdBlocker
import com.valghora.shrimpl.runtime.AddressPermissions
import com.valghora.shrimpl.runtime.AskedPermissions
import com.valghora.shrimpl.runtime.BlockLists
import com.valghora.shrimpl.runtime.SharedBySites
import com.valghora.shrimpl.runtime.SiteSession
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.removeApp
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBinder
import org.robolectric.shadows.ShadowShortcutManager

/** What a web app in a window keeps and leaves behind as it is saved, changed and removed (docs/SHRIMPL_SPEC.md R16.2, R16.5, R16.6, R16.8). */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
@Config(shadows = [WindowBackendTest.Launcher::class])
class WindowBackendTest {
    private val app = TestApps.app
    private val container = app.container
    private val window = TestApps.window(TestApps.example)
    private val launcher = Shadow.extract<Launcher>(app.getSystemService(ShortcutManager::class.java))

    private fun saved(): WebAppRecord? = container.store.get("example")

    private fun pin() {
        launcher.setIsRequestPinShortcutSupported(true)
        runBlocking {
            container.store.save(window, emptyMap())
            SiteShortcuts(app).request(window)
        }
    }

    private val windows get() = container.siteWindowBackend

    /** What [work] gives while the main thread, which the data goes on, has its turn. */
    private fun <T> withMain(work: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { work() }
        val end = System.currentTimeMillis() + 10_000
        while (!result.isCompleted) {
            check(System.currentTimeMillis() < end) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return runBlocking { result.await() }
    }

    /** A new key would sign the user out of the site. */
    @Test
    fun theDataKeepsItsKeyOverEachSave() = runBlocking {
        fun rename(name: String) = runBlocking { container.directApps.save(windows, "example", emptyMap()) { it.profile.copy(name = name) to it.iconOptions } }
        container.store.save(TestApps.example, emptyMap())
        val key = rename("One")?.windowKey
        assertNotNull(key)
        assertEquals(key, rename("Two")?.windowKey)
    }

    @Test
    fun theShortcutOfARemovedAppSaysSo() {
        pin()
        withMain { container.directApps.remove(windows, window) }
        assertNull(saved())
        assertEquals(mapOf("key-example" to string(R.string.shortcut_removed, "Example")), launcher.disabled)
    }

    /** With full storage the app stays as it was, and the page says why. */
    @Test
    fun anAppThatCantBeRemovedStaysWhole() {
        pin()
        TestApps.failRemovals()
        val messages = MessageState()
        assertFalse(withMain { container.removeApp(window, messages) {} })
        assertEquals(string(R.string.web_app_not_removed, "Example"), messages.current?.text?.invoke(app.resources))
        assertEquals(window, saved())
        assertEquals("its shortcut is off", emptyMap<String, String>(), launcher.disabled)
    }

    /** Android refuses to ask once Shrimpl isn't on the screen any more. The app is there all the same (R3.4). */
    @Test
    fun anAppIsMadeWithoutAShortcutWhenAndroidRefusesOne() {
        launcher.setIsRequestPinShortcutSupported(true)
        launcher.refuses = true
        val made = runBlocking { container.directApps.create(windows, window.profile, window.iconOptions, emptyMap(), SiteColors()) }
        assertEquals(made, saved())
    }

    /** Whatever was allowed was allowed to the site, not to the app: a backup or the edit page can give the app another one. */
    @Test
    fun anotherSiteIsAskedForAgain() {
        val shared = SharedBySites(BlockLists(File(app.cacheDir, "lists")), PageTimers({}, {}), AskedPermissions(app.getSharedPreferences("asked", 0)))
        val host = WindowHost(app, requireNotNull(window.siteAddress), window, shared)
        val permission = Manifest.permission.POST_NOTIFICATIONS
        assertTrue(host.asksFirst(permission))
        host.allow(listOf(permission))
        assertFalse(host.asksFirst(permission))
        fun at(address: String) = window.copy(profile = window.profile.copy(startUrl = address))
        host.take(at("https://example.example/other"))
        assertFalse("the same site", host.asksFirst(permission))
        host.take(at("https://elsewhere.example/"))
        assertTrue("another site has it", host.asksFirst(permission))
    }

    /** T1.4: the second site gets the first one's rules without reading a list, which takes a slow device seconds, and a newer list is read. */
    @Test
    fun sitesWithTheSameListsReadThemOnce() {
        val list = File(app.cacheDir, "lists/easylist.txt").apply { parentFile?.mkdirs() }
        fun write(rules: String, changed: Long) {
            list.writeText(rules)
            assertTrue(list.setLastModified(changed))
        }
        val shared = SharedBySites(BlockLists(list.parentFile!!), PageTimers({}, {}), AskedPermissions(app.getSharedPreferences("asked", 0)))
        fun hides(key: String): String {
            val record = window.copy(windowKey = key, profile = window.profile.copy(adBlocking = AdBlocking.ADS))
            val host = WindowHost(app, requireNotNull(record.siteAddress), record, shared)
            val blocker = SiteSession(app, host.profile, host).adBlocker.also { open += it }
            val built = CountDownLatch(1)
            blocker.start()
            shared.lists.run(built::countDown)
            assertTrue(built.await(10, TimeUnit.SECONDS))
            return requireNotNull(blocker.hidingScript)
        }
        write("/banner.js\n##.first\n", changed = 1_000)
        assertTrue(".first" in hides("mail"))
        // What only the garbage collector keeps is gone now.
        System.gc()
        // It looks like the same file, so only a site that reads it again sees the difference.
        write("/banner.js\n##.other\n", changed = 1_000)
        assertTrue("chat read the list again", ".first" in hides("chat"))
        write("/banner.js\n##.newer\n", changed = 2_000)
        assertTrue("a newer copy isn't read", ".newer" in hides("notes"))
    }

    /** The filters of sites that are open, as their windows keep them. */
    private val open = mutableListOf<AdBlocker>()

    /**
     * T6.5: an installed app whose update has another address asks for what it was allowed. One from before this was kept, or that stays where it is, doesn't.
     * A refusal holds until the next build.
     */
    @Test
    fun anInstalledAppAsksAgainAtAnotherAddress() {
        val camera = Manifest.permission.CAMERA
        val location = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val prefs = app.getSharedPreferences("example_session", 0)
        var build = 1L
        fun started(host: String) = AddressPermissions(prefs) { build }.also { its -> its.startsAt(host) { it == camera || it == location.last() } }
        assertFalse("the first start", started("example.example").asks(camera))
        assertFalse("the same address", started("example.example").asks(camera))
        val moved = started("elsewhere.example")
        assertEquals("both kinds of location, and nothing Android asks for itself", listOf(camera) + location, (listOf(camera) + location + Manifest.permission.RECORD_AUDIO).filter(moved::asks))
        moved.allow(location)
        moved.refuse(listOf(camera))
        val later = started("elsewhere.example")
        assertEquals(listOf(true, false), listOf(camera, location.first()).map(later::isRefused))
        assertFalse(later.asks(location.first()))
        build = 2
        assertEquals("the next build asks", true to false, later.asks(camera) to later.isRefused(camera))
    }

    /** R16.9: what the user closed isn't offered after a crash. */
    @Test
    fun aWindowThatWasClosedLeavesTheLog() {
        val log = OpenWindowsLog(app)
        fun await(what: String, windows: Int) {
            val end = System.currentTimeMillis() + 10_000
            while (log.processes().size != windows) {
                assertTrue(what, System.currentTimeMillis() < end)
                Thread.sleep(10)
            }
        }
        app.sites.start()
        val shown = Robolectric.buildActivity(Activity::class.java, requireNotNull(window.siteAddress).intent(app)).setup()
        await("the window isn't written down", windows = 1)
        shown.pause().stop().destroy()
        await("it still is", windows = 0)
    }

    /** Nobody but Shrimpl can have the data of a site deleted. */
    @Test
    fun anotherAppCantRemoveData() {
        val provider = Robolectric.setupContentProvider(SiteDataProvider::class.java)
        ShadowBinder.setCallingUid(12345)
        try {
            assertThrows(SecurityException::class.java) { withMain { provider.call(SiteDataProvider.METHOD_REMOVE, "key-example", null) } }
        } finally {
            ShadowBinder.reset()
        }
    }

    @Test
    fun onlyWhatNoAppHasIsDeletedAtTheStart() {
        val removed = listOf("gone", "kept")
        val profiles = listOf("gone", "kept", "nobodys", "open")
        assertEquals(setOf("gone", "nobodys"), SitesProcess.toGo(removed, profiles, kept = setOf("kept", "open")))
        assertEquals("a record can't be read", removed.toSet(), SitesProcess.toGo(removed, profiles, kept = null))
    }

    /** A launcher that [refuses] shortcuts, as Android does once Shrimpl has left the screen, and knows what was [disabled], each with its text. */
    @Implements(ShortcutManager::class)
    class Launcher : ShadowShortcutManager() {
        var refuses = false
        val disabled = mutableMapOf<String, String>()

        @Implementation
        protected override fun requestPinShortcut(shortcut: ShortcutInfo, resultIntent: IntentSender?): Boolean {
            check(!refuses) { "Calling application must have a foreground activity or a foreground service" }
            return super.requestPinShortcut(shortcut, resultIntent)
        }

        @Implementation
        protected override fun disableShortcuts(shortcutIds: List<String>, message: CharSequence) = shortcutIds.forEach { disabled[it] = message.toString() }
    }
}
