package com.valghora.shrimpl.plugins

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.core.backend.AppContents
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.backend.fingerprintOf
import com.valghora.shrimpl.core.icons.IconSet
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.plugin.AppMaker
import com.valghora.shrimpl.plugin.MakerInfo
import com.valghora.shrimpl.plugin.Offered
import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.PluginManifest
import com.valghora.shrimpl.plugin.PluginService
import com.valghora.shrimpl.plugin.PluginSetting
import com.valghora.shrimpl.plugin.PluginSettings
import com.valghora.shrimpl.plugin.SettingResult
import com.valghora.shrimpl.plugin.SiteJob
import com.valghora.shrimpl.ui.TestApps
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Which plugins Shrimpl uses, and when that ends (docs/SHRIMPL_SPEC.md R17.7). */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class PluginsTest {
    companion object {
        var signer: String? = key("aa")

        var unreadable = false

        /** A certificate's SHA-256 that is one pair of digits over and over. */
        fun key(pair: String) = pair.repeat(32)

        /** What the plugin does with its work. */
        var work: suspend (SiteJob) -> Unit = {}
    }

    class TestPlugin : PluginService() {
        override val maker = object : AppMaker {
            override suspend fun info() = MakerInfo(emptySet(), version = 1, signer = signer.takeIf { !unreadable }, keyCopied = true, localNetwork = true, asks = true, keyUnreadable = unreadable)
            override suspend fun work(job: SiteJob) = Companion.work(job)
        }

        /** Its page can give it another key. */
        override val settings = object : PluginSettings {
            override suspend fun list() = emptyList<PluginSetting>()
            override suspend fun press(key: String) = SettingResult.Done().also { signer = key }
        }
    }

    private val service = Robolectric.setupService(TestPlugin::class.java)
    private val container = AppContainer(TestApps.app)
    private val backends = container.backends
    private val sites = Offered("make-apps", 1, needed = true)
    private val more = Offered("menu-item", 1, needed = false)
    private val first = PluginManifest(ComponentName("org.example", "Service"), "Example", "1", setOf("aa".repeat(32)), api = 1, abilities = listOf(sites), uid = 1)
    private var device = listOf(first)
    private var calls = 0
    private var answers = true
    private var whileConnecting = {}
    private var newKeys = 0
    private var begun = 0
    private var inUse = setOf("org.example")
    private val plugins = plugins()

    private fun plugins() = Plugins(
        TestApps.app, backends, CoroutineScope(Dispatchers.Default), { newKeys++ }, { inUse }, { _, _ ->
            calls++
            whileConnecting()
            if (answers) PluginClient(service.connection()) else throw PluginException(PluginError.NO_ANSWER)
        }, { device }, { _, plugin, certificate -> certificate in plugin.certificates },
    )

    @After
    fun tearDown() {
        signer = key("aa")
        unreadable = false
        work = {}
    }

    private fun refresh() = runBlocking { plugins.refresh() }

    private fun state() = plugins.installed.value.map { it.state } to backends.plugins.map { it.ref.packageName }

    @Test
    fun nothingIsCalledBeforeItIsAllowed() {
        refresh()
        assertEquals(listOf(PluginState.NEW) to emptyList<String>(), state())
        assertEquals(0, calls)
        runBlocking { plugins.allow(first) }
        assertEquals(listOf(PluginState.ALLOWED) to listOf("org.example"), state())
        // Another process of Shrimpl knows it still, without asking the plugin.
        calls = 0
        backends.plug(emptyList())
        val next = plugins()
        runBlocking { next.refresh() }
        assertEquals(listOf(PluginState.ALLOWED), next.installed.value.map { it.state })
        assertEquals(1 to 0, backends.plugins.size to calls)
    }

    /** Shrimpl's process can end before the plugin has answered: the next one asks it, or it would be allowed and do nothing. */
    @Test
    fun oneThatHadNoTimeToAnswerIsAskedAgain() {
        var next = -1
        whileConnecting = {
            whileConnecting = {}
            runBlocking { plugins().refresh() }
            next = backends.plugins.size
        }
        runBlocking { plugins.allow(first) }
        assertEquals(1, next)
    }

    /** One that didn't answer, and was stopped for that, has answered once it is allowed again. */
    @Test
    fun allowingItAgainForgetsThatItWasSilent() {
        runBlocking { plugins.allow(first) }
        answers = false
        runBlocking { plugins.check() }
        assertEquals(listOf(true), plugins.installed.value.map { it.silent })
        runBlocking { plugins.disallow("org.example") }
        answers = true
        runBlocking { plugins.allow(first) }
        assertEquals(listOf(false), plugins.installed.value.map { it.silent })
    }

    /** One that doesn't answer, or was replaced while the question was open, isn't allowed. */
    @Test
    fun allowingItCanFail() {
        answers = false
        assertThrows(PluginException::class.java) { runBlocking { plugins.allow(first) } }
        assertEquals(listOf(PluginState.NEW) to emptyList<String>(), state())
        answers = true
        device = listOf(first.copy(certificates = setOf("bb".repeat(32))))
        assertThrows(IOException::class.java) { runBlocking { plugins.allow(first) } }
        refresh()
        assertEquals(listOf(PluginState.NEW) to emptyList<String>(), state())
    }

    /** R17.10: a plugin the user stopped stays known, so that its apps still say what they miss. */
    @Test
    fun aStoppedOneThatDoesntAnswerStaysStopped() {
        runBlocking { plugins.allow(first) }
        runBlocking { plugins.disallow("org.example") }
        answers = false
        assertThrows(PluginException::class.java) { runBlocking { plugins.allow(first) } }
        assertEquals(mapOf("org.example" to Away.Why.STOPPED), backends.away.mapValues { it.value.why })
    }

    /** With full storage, what a plugin says counts until Shrimpl's process ends, and only what the user does fails. */
    @Test
    fun fullStorageStopsNothingByItself() {
        runBlocking { plugins.allow(first) }
        // Nothing can be written over a folder that holds something.
        val inTheWay = File(TestApps.app.noBackupFilesDir, "plugins.json.new").apply { resolve("x").mkdirs() }
        signer = key("bb")
        device = listOf(first.copy(updatedAt = 1), first.copy(service = ComponentName("org.other", "Service")))
        refresh()
        assertEquals(listOf(PluginState.ALLOWED, PluginState.NEW) to listOf("org.example"), state())
        assertEquals(fingerprintOf(key("bb")), backends.plugins.single().key?.fingerprint())
        assertThrows(IOException::class.java) { runBlocking { plugins.allow(device.last()) } }
        assertThrows(IOException::class.java) { runBlocking { plugins.disallow("org.example") } }
        assertEquals(listOf(PluginState.ALLOWED, PluginState.NEW) to listOf("org.example"), state())
        inTheWay.deleteRecursively()
        calls = 0
        runBlocking { plugins().refresh() }
        assertEquals("the next process asks once more", 1, calls)
    }

    @Test
    fun whatChangesOnTheDeviceCounts() {
        runBlocking { plugins.allow(first) }
        device = listOf(first.copy(abilities = listOf(sites.copy(version = 2)), versionName = "2"))
        refresh()
        assertEquals("a newer one that needs a newer Shrimpl", listOf(PluginState.TOO_NEW) to emptyList<String>(), state())
        calls = 0
        device = listOf(first.copy(certificates = setOf("bb".repeat(32)), versionName = "2"))
        refresh()
        assertEquals(listOf(PluginState.OTHER_KEY) to emptyList<String>(), state())
        assertEquals("another app of its name isn't called", 0, calls)
        device = emptyList()
        refresh()
        assertEquals(emptyList<PluginState>() to emptyList<String>(), state())
        device = listOf(first)
        refresh()
        assertEquals("it is back", listOf(PluginState.ALLOWED) to listOf("org.example"), state())
    }

    /** Another app takes the plugin's name between the look at the device and the connection. */
    @Test
    fun oneThatIsReplacedWhileConnectingIsntAsked() {
        whileConnecting = { device = listOf(first.copy(certificates = setOf("bb".repeat(32)))) }
        assertThrows(PluginException::class.java) { runBlocking { plugins.allow(first) } }
        assertEquals(listOf(PluginState.NEW) to emptyList<String>(), state())
    }

    /** The same when Shrimpl hasn't looked again since: a connection would start the other app. */
    @Test
    fun oneThatWasReplacedIsntConnectedTo() {
        runBlocking { plugins.allow(first) }
        calls = 0
        device = listOf(first.copy(certificates = setOf("bb".repeat(32))))
        assertThrows(PluginException::class.java) { runBlocking { plugins.settings("org.example").list() } }
        assertEquals(0, calls)
    }

    /** R17.7: an app can call itself what it likes, so one that didn't come with the device has its package behind its name. */
    @Test
    fun whoInstalledItIsSaid() {
        val packages = shadowOf(TestApps.app.packageManager)
        fun from(store: String, name: String, system: Boolean): String? {
            packages.installPackage(PackageInfo().apply {
                packageName = store
                applicationInfo = ApplicationInfo().apply {
                    packageName = store
                    nonLocalizedLabel = name
                    flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
                }
            })
            packages.installPackage(PackageInfo().apply { packageName = "org.example" })
            packages.setInstallSourceInfo("org.example", store, store)
            refresh()
            return plugins.installed.value.single().installedFrom
        }
        assertEquals("Store", from("com.example.store", "Store", system = true))
        assertEquals("Store (org.evil)", from("org.evil", "Store", system = false))
        assertEquals("org.evil", from("org.evil", "\u200B", system = false))
    }

    /** R11.12: the name that a backup gave a plugin is kept for as long as an app in the list needs it. */
    @Test
    fun whatNoAppNeedsIsForgotten() {
        device = emptyList()
        val ref = BackendRef("plugin", "org.example", "org.example", "aa")
        fun kept() = AllowedPlugins(TestApps.app).known().map { it.name }
        runBlocking { plugins.needed(ref, "Builder") }
        assertEquals("Builder", backends.away["org.example"]?.name)
        runBlocking { plugins().ready() }
        assertEquals("the next start", listOf("Builder"), kept())
        inUse = emptySet()
        runBlocking { plugins().ready() }
        assertEquals(emptyList<String>(), kept())
    }

    /** R17.10: why its apps have no builder, which nobody asks about a plugin that was never allowed. */
    @Test
    fun whatIsMissingIsKnown() {
        fun away() = backends.away.mapValues { it.value.why to it.value.name }
        refresh()
        assertEquals(emptyMap<String, Any>(), away())
        runBlocking { plugins.allow(first) }
        assertEquals(emptyMap<String, Any>(), away())
        device = listOf(first.copy(certificates = setOf("bb".repeat(32))))
        refresh()
        assertEquals(mapOf("org.example" to (Away.Why.NOT_ALLOWED to "Example")), away())
        device = listOf(first.copy(api = 99))
        refresh()
        assertEquals(mapOf("org.example" to (Away.Why.TOO_NEW to "Example")), away())
        device = listOf(first)
        refresh()
        runBlocking { plugins.disallow("org.example") }
        assertEquals(mapOf("org.example" to (Away.Why.STOPPED to "Example")), away())
        device = emptyList()
        refresh()
        assertEquals("its name stays", mapOf("org.example" to (Away.Why.GONE to "Example")), away())
        assertEquals("and that its key was copied", true, backends.away.getValue("org.example").keyCopied)
        device = listOf(first)
        refresh()
        assertEquals("it can ask again", mapOf("org.example" to (Away.Why.NOT_ALLOWED to "Example")), away())
    }

    /** After an update it is asked what it can do now, and a new key makes Shrimpl look at the apps again. */
    @Test
    fun anUpdateIsAskedAgain() {
        runBlocking { plugins.allow(first) }
        calls = 0
        refresh()
        assertEquals(0 to 0, calls to newKeys)
        signer = key("cc")
        device = listOf(first.copy(versionName = "2", updatedAt = 1, abilities = listOf(sites, more)))
        refresh()
        assertEquals(1, newKeys)
        runBlocking { plugins.settings("org.example").press(key("dd")) }
        assertEquals("a key that its page gave it", 2, newKeys)
        assertEquals(fingerprintOf(key("dd")), backends.plugins.single().key?.fingerprint())
    }

    /** R5.4: a key that can't be read isn't a missing one, so no app needs Fix for it. */
    @Test
    fun aDamagedKeyIsNoMissingKey() {
        runBlocking { plugins.allow(first) }
        fun key() = backends.plugins.single().key?.check()
        assertEquals(SigningKeyCheck.Read(fingerprintOf(key("aa"))), key())
        unreadable = true
        runBlocking { plugins.settings("org.example").press(key("aa")) }
        assertEquals(SigningKeyCheck.Unknown to 1, key() to newKeys)
        unreadable = false
        runBlocking { plugins.settings("org.example").press(key("aa")) }
        assertEquals("the copy was imported", SigningKeyCheck.Read(fingerprintOf(key("aa"))) to 2, key() to newKeys)
    }

    /** The same version again is another app: what it knew, its key above all, is gone. So it is once the user clears its storage. */
    @Test
    fun oneThatIsInstalledAgainIsAskedAgain() {
        runBlocking { plugins.allow(first) }
        device = emptyList()
        refresh()
        signer = null
        device = listOf(first.copy(updatedAt = 1))
        refresh()
        assertEquals("the key it had still counts", null, backends.plugins.single().key?.fingerprint())
        assertEquals(1, newKeys)
        calls = 0
        refresh()
        assertEquals("it is asked each time", 0, calls)

        plugins.start(TestApps.app)
        signer = key("bb")
        TestApps.app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_DATA_CLEARED, Uri.parse("package:org.example")))
        shadowOf(Looper.getMainLooper()).idle()
        runBlocking { withTimeout(10.seconds) { while (newKeys < 2) delay(10) } }
    }

    /** The user's answer about something new is about all of it, so until then nothing of it is used. */
    @Test
    fun askingForMoreWaitsForTheUser() {
        val allowed = AllowedPlugin("org.example", "aa".repeat(32), "Example", askedAt = 0, emptySet())
        assertEquals(PluginState.ASKS_FOR_MORE, PluginState.of(first, allowed) { true })
        assertEquals("what Shrimpl doesn't know isn't asked for", PluginState.ALLOWED, PluginState.of(first.copy(abilities = listOf(sites, more)), allowed.copy(abilities = setOf("make-apps"))) { true })
        assertEquals("the key comes first", PluginState.OTHER_KEY, PluginState.of(first.copy(api = 2), allowed) { false })
        assertEquals(listOf(PluginState.ALLOWED), PluginState.entries.filter { it.isUsed })
    }

    /** What the user has answered doesn't ask for attention again: a plugin they stopped stays quiet until it was uninstalled. */
    @Test
    fun aStoppedPluginStaysQuiet() {
        refresh()
        fun its() = plugins.installed.value.single().let { it.state to it.stopped }
        assertEquals(PluginState.NEW to false, its())
        runBlocking { plugins.allow(first) }
        runBlocking { plugins.disallow("org.example") }
        assertEquals(PluginState.NEW to true, its())
        device = emptyList()
        refresh()
        device = listOf(first)
        refresh()
        assertEquals(PluginState.NEW to false, its())
    }

    /** One that doesn't answer is said to, until it does; what it could do still counts. */
    @Test
    fun aSilentPluginIsKnown() {
        runBlocking { plugins.allow(first) }
        fun check() = runBlocking { plugins.check() }.let { plugins.installed.value.single().silent to backends.plugins.size }
        answers = false
        assertEquals(true to 1, check())
        answers = true
        assertEquals(false to 1, check())
    }

    /** A site has the same name each time until the user takes the plugin's permission back, and another for each plugin. */
    @Test
    fun siteNamesEndWithThePermission() {
        val store = AllowedPlugins(TestApps.app)
        fun allow(name: String) = store.save(AllowedPlugin(name, "aa", name, askedAt = 0, setOf("make-apps")))
        allow("a")
        allow("b")
        val name = store.siteName("a", "mail")
        assertEquals(name, AllowedPlugins(TestApps.app).siteName("a", "mail"))
        assertNotEquals(name, store.siteName("b", "mail"))
        store.stop("a")
        allow("a")
        assertNotEquals(name, store.siteName("a", "mail"))
    }

    /** Taking it back ends its work, which Android could otherwise still ask about, and starts none of the apps that wait. */
    @Test
    fun takingItBackEndsIt() {
        assertEquals(listOf<AppResult>(AppResult.Cancelled), resultsWhen { plugins.disallow("org.example") })
        assertEquals(listOf(PluginState.NEW) to emptyList<String>(), state())
    }

    /** An update that Shrimpl can't use ends the work too, and each app says why. */
    @Test
    fun oneThatCantBeUsedAnyMoreGetsNoMoreApps() {
        val results = resultsWhen {
            device = listOf(first.copy(api = 2, updatedAt = 1))
            plugins.refresh()
        }
        val why = TestApps.string(R.string.build_choices_saved, TestApps.string(R.string.plugin_needs_newer, "Example"))
        assertEquals(List(2) { AppResult.Failed(why) }, results)
        assertEquals("it got the first alone", 1, begun)
        assertEquals(listOf(PluginState.TOO_NEW) to emptyList<String>(), state())
    }

    /** How the two apps of some work end when [happens] while the plugin has the first. */
    private fun resultsWhen(happens: suspend () -> Unit): List<AppResult> {
        val began = CompletableDeferred<Unit>()
        val ended = CompletableDeferred<Unit>()
        work = {
            begun++
            began.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                ended.complete(Unit)
            }
        }
        plugins.start(TestApps.app)
        Robolectric.buildActivity(ComponentActivity::class.java).setup()
        runBlocking { plugins.allow(first) }
        val builder = backends.plugins.single() as PluginBuilder
        val results = mutableListOf<AppResult>()
        val observer = object : WorkObserver {
            override suspend fun next(app: Int) = byteArrayOf(9).let { AppContents(TestApps.example.profile, 5, emptyMap()) { IconSet(it, it, it, it) } }

            override fun removed(app: Int) = Unit

            override fun building(app: Int, stage: BuildStage) = Unit

            override suspend fun installing(app: Int, session: Int) = Unit

            override suspend fun ended(app: Int, result: AppResult) {
                results += result
            }
        }
        runBlocking {
            withTimeout(20.seconds) {
                val apps = List(2) { BackendWork.App("${TestApps.example.packageName}$it", removeFirst = false) }
                val running = async(Dispatchers.Default) { builder.run(BackendWork("run", apps), observer) }
                began.await()
                happens()
                ended.await()
                running.await()
            }
        }
        return results
    }

    /** What was found on the device is the plugin's whose key it has, and unverified with another key (R11.6). */
    @Test
    fun aFoundAppIsThePluginsThatSignedIt() {
        TestApps.save()
        TestApps.installApk(TestApps.example.profile, number = 3, signer = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(byteArrayOf(1, 2, 3)))) })
        fun found() = requireNotNull(container.recovery.recover("example")).record
        assertTrue(found().unverified)
        signer = found().signerFingerprint.replace(":", "").lowercase()
        runBlocking { plugins.allow(first) }
        assertEquals(backends.plugins.single().ref to false, found().let { it.backend to it.unverified })
    }
}
