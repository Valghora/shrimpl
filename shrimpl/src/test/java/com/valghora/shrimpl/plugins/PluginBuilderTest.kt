package com.valghora.shrimpl.plugins

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.build.BuildController
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.build.BuildState
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.backend.AppContents
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedBuild
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.backend.fingerprintOf
import com.valghora.shrimpl.core.icons.IconSet
import com.valghora.shrimpl.core.profile.SiteSettingsJson
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.plugin.AppMaker
import com.valghora.shrimpl.plugin.IShrimplPlugin
import com.valghora.shrimpl.plugin.MakerInfo
import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginService
import com.valghora.shrimpl.plugin.Site
import com.valghora.shrimpl.plugin.SiteAction
import com.valghora.shrimpl.plugin.SiteApp
import com.valghora.shrimpl.plugin.SiteJob
import com.valghora.shrimpl.plugin.SiteResult
import com.valghora.shrimpl.plugin.SiteSetting
import com.valghora.shrimpl.plugin.SiteSettings
import com.valghora.shrimpl.plugin.SiteStep
import com.valghora.shrimpl.ui.TestApps
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Building through a plugin (docs/SHRIMPL_SPEC.md R17.8), with a small one in the test's own process. */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class PluginBuilderTest {
    companion object {
        /** What the plugin does with its work. */
        var work: suspend (SiteJob) -> Unit = {}

        val certificate = byteArrayOf(1, 2, 3)

        /** The certificate it says it signs with. */
        var signer = sha256(certificate)

        fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    }

    class TestPlugin : PluginService() {
        override val maker = object : AppMaker {
            override suspend fun info() = MakerInfo(setOf(SiteSetting.CAMERA), version = 7, signer = null, keyCopied = true, localNetwork = true, asks = true)
            override suspend fun prepare() = MakerInfo(setOf(SiteSetting.CAMERA), version = 7, signer = signer, keyCopied = true, localNetwork = true, asks = true)
            override suspend fun work(job: SiteJob) = Companion.work(job)
        }
    }

    /** [work], which fails rather than wait for ever. */
    private fun <T> soon(work: suspend CoroutineScope.() -> T): T = runBlocking { withTimeout(20.seconds, work) }

    private val app = TestApps.app
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val service = Robolectric.setupService(TestPlugin::class.java)
    private val record = TestApps.example
    private val said = mutableListOf<AllowedPlugin.Maker>()
    private val proved = mutableListOf<String>()

    /** The calls that find the plugin's process gone from now on. */
    private val gone = AtomicInteger()
    private val connections = AtomicInteger()

    private fun connection(): IBinder {
        val real = IShrimplPlugin.Stub.asInterface(service.connection())
        return object : IShrimplPlugin.Stub() {
            override fun call(method: String?, args: Bundle?): Bundle = if (gone.getAndUpdate { maxOf(0, it - 1) } > 0) throw DeadObjectException() else real.call(method, args)
        }
    }

    private fun builder(packageName: String = app.packageName, patience: Duration = 30.seconds, longest: Duration = 10.minutes, signer: String? = null, proven: Boolean = false): PluginBuilder {
        val maker = AllowedPlugin.Maker(setOf("camera"), version = 7, signer = signer, keyCopied = true, keyUnreadable = false, localNetwork = false, asks = true)
        val link = PluginLink { connections.incrementAndGet().let { PluginClient(connection()) } }
        val its = AllowedPlugin(packageName, "cc", "Builder", askedAt = 0, setOf("make-apps"), maker, provenSigner = signer.takeIf { proven })
        return PluginBuilder(app, its.ref, { said.lastOrNull()?.let { its.copy(maker = it) } ?: its }, link, { "site-$it" }, said::add, proved::add, {}, scope, patience, longest)
    }

    private val plugin = builder()

    /** Lets work go that doesn't stop when it is told to. */
    private val release = CompletableDeferred<Unit>()

    @After
    fun tearDown() {
        scope.cancel()
        work = {}
        signer = sha256(certificate)
        release.complete(Unit)
        // The plugin's work belongs to the process, so the next test would follow what is left of this one's under the same name.
        soon {
            val client = PluginClient(service.connection())
            client.unfinished().forEach { id ->
                client.cancel(id)
                while (!client.progress(id).over) delay(10)
                client.acknowledge(id)
            }
        }
    }

    private fun install(number: Int) =
        TestApps.install(record, number, SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(certificate))) })

    private fun question(context: PluginService) = PendingIntent.getActivity(context, 1, Intent("ask").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)

    /** Keeps what a build says, for one app of build [number]. */
    private inner class Heard(private val number: Int = 5) : WorkObserver {
        val stages = mutableListOf<BuildStage>()
        var removed = 0
        var end: AppResult? = null

        override suspend fun next(app: Int): AppContents {
            val layer = byteArrayOf(9)
            return AppContents(record.profile, number, mapOf("assets/shrimpl/icons.json" to byteArrayOf(4))) { IconSet(layer, layer, layer, layer) }
        }

        override fun removed(app: Int) {
            removed++
        }

        override fun building(app: Int, stage: BuildStage) {
            if (stages.lastOrNull() != stage) stages += stage
        }

        override suspend fun installing(app: Int, session: Int) = Unit

        override suspend fun ended(app: Int, result: AppResult) {
            end = result
        }
    }

    private fun run(heard: Heard = Heard(), fix: Boolean = false, by: PluginBuilder = plugin) = heard.also {
        soon { by.run(BackendWork("run", listOf(BackendWork.App(record.packageName, fix))), it) }
    }

    private fun saved(number: Int = 5) = SavedApp(
        "example", "Example", record.packageName, listed = true, build = SavedBuild(plugin.ref, record.profile, record.iconOptions, buildNumber = number, templateVersion = 7),
    )

    /** What a site needs goes over, and the record says who built it, with the certificate that the device names. */
    @Test
    fun aNewAppIsBuiltAndListed() {
        val container = AppContainer(app)
        container.backends.plug(listOf(plugin))
        val got = CompletableDeferred<SiteJob>()
        work = { job ->
            got.complete(job)
            install(job.sites[0].app.version)
            job.ended(job.sites[0], SiteResult.Done(madeWith = 8))
        }
        val controller = BuildController(container, scope)
        val sign = IconRecord.glyph("""<svg viewBox="0 0 24 24"><path d="M2 2h20v20H2z"/></svg>""".toByteArray(), "Test")
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = sign)
        controller.start(BuildOrder.create(BuildRequest(record.profile, icons, emptyMap(), existing = null), plugin.ref))
        val deadline = System.currentTimeMillis() + 20_000
        while (controller.state.value !is BuildState.Done) {
            assertTrue("${controller.state.value}", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        val site = soon { got.await() }.sites[0]
        assertEquals(listOf("site-example", SiteAction.MAKE, "Example", "https://example.example/", record.packageName), listOf(site.id, site.action, site.name, site.address, site.app.packageName))
        assertEquals(record.profile, SiteSettingsJson.decode(site.settings.json(), site.name, "example", site.address))
        assertTrue("${site.files.keys}", "icons.json" in site.files)
        val listed = requireNotNull(container.store.get("example"))
        assertEquals(listOf(plugin.ref, 8, fingerprintOf(signer)), listOf(listed.backend, listed.templateVersion, listed.signerFingerprint))
        assertEquals(listOf(signer), proved)
    }

    /** What the user chose waits in the build sheet, which a plugin that can't be reached is a reason to say. */
    @Test
    fun aBuildWithoutItsPluginSaysWhatIsKept() {
        gone.set(Int.MAX_VALUE)
        val why = app.getString(R.string.plugin_ended, "Builder")
        assertEquals(AppResult.Failed(app.getString(R.string.build_choices_saved, why)), run().end)
    }

    /** Android's question opens once, is the plugin's own activity, and Cancel goes to the plugin. */
    @Test
    fun aQuestionIsOpenedOnceAndCanBeCancelled() {
        val answered = CompletableDeferred<Unit>()
        work = { job ->
            job.step(job.sites[0], SiteStep.INSTALLING)
            job.ask(job.sites[0], question(service))
            answered.await()
        }
        val heard = Heard()
        soon {
            val running = async(Dispatchers.Default) { plugin.run(BackendWork("run", listOf(BackendWork.App(record.packageName, false))), heard) }
            plugin.asking("run").first { it }
            delay(1_200)
            assertEquals("ask", shadowOf(app).nextStartedActivity?.action)
            assertNull("opened again by itself", shadowOf(app).nextStartedActivity)
            plugin.showQuestion("run")
            assertEquals("ask", shadowOf(app).nextStartedActivity?.action)
            assertTrue(plugin.cancel("run"))
            running.await()
        }
        assertEquals(AppResult.Cancelled, heard.end)
        assertFalse("nothing is left to cancel", plugin.cancel("run"))
    }

    @Test
    fun onlyThePluginsOwnActivityIsOpened() {
        val shown = CompletableDeferred<Unit>()
        work = { job ->
            job.ask(job.sites[0], question(service))
            shown.await()
        }
        fun opensNothing(by: PluginBuilder) = soon {
            val running = async(Dispatchers.Default) { by.run(BackendWork("run", listOf(BackendWork.App(record.packageName, false))), Heard()) }
            delay(1_200)
            assertNull(shadowOf(app).nextStartedActivity)
            assertFalse(by.asking("run").first())
            running.cancelAndJoin()
        }
        opensNothing(builder("com.example.other"))
        work = { job ->
            job.ask(job.sites[0], PendingIntent.getBroadcast(service, 1, Intent("ask").setPackage(service.packageName), PendingIntent.FLAG_IMMUTABLE))
            shown.await()
        }
        opensNothing(plugin)
    }

    /** The device has the last word on whether an app is installed, whatever the plugin says or doesn't. */
    @Test
    fun theDeviceSaysWhetherItIsInstalled() {
        work = { job -> job.ended(job.sites[0], SiteResult.Done(madeWith = 7)) }
        assertTrue("${run().end}", run().end is AppResult.Failed)
        work = { job ->
            install(5)
            job.ended(job.sites[0], SiteResult.Cancelled)
        }
        assertTrue(run().end is AppResult.Installed)
        assertEquals("another build is there", AppResult.Cancelled, run(Heard(number = 6)).end)
        work = { job -> job.ended(job.sites[0], SiteResult.Failed("Refused", otherKey = true)) }
        assertEquals(AppResult.Failed("Refused", otherKey = true), run(Heard(number = 7)).end)
        // Shrimpl's own page for this permission would open Android's setting for Shrimpl.
        work = { job -> job.ended(job.sites[0], SiteResult.NeedsPermission) }
        assertEquals(AppResult.Failed(app.getString(R.string.plugin_needs_install, "Builder")), run(Heard(number = 7)).end)
    }

    /** Android ends the plugin between two calls: Shrimpl connects again, and the plugin still has the work. */
    @Test
    fun aPluginThatEndsIsAskedAgain() {
        val asked = CompletableDeferred<Unit>()
        work = { job ->
            asked.await()
            install(5)
            job.ended(job.sites[0], SiteResult.Done(madeWith = 7))
        }
        val heard = Heard()
        soon {
            val running = async(Dispatchers.Default) { plugin.run(BackendWork("run", listOf(BackendWork.App(record.packageName, false))), heard) }
            delay(700)
            gone.set(1)
            asked.complete(Unit)
            running.await()
        }
        assertTrue("${heard.end}", heard.end is AppResult.Installed)
        assertEquals(2, connections.get())
        gone.set(100)
        assertTrue("it is gone for good", run(Heard(number = 6)).end is AppResult.Failed)
    }

    /** R17.3: all apps of a plugin have the key it names; one with another would need Fix at once, and after each Fix again. */
    @Test
    fun anAppWithAnotherKeyThanNamedFails() {
        signer = "ab".repeat(32)
        said += AllowedPlugin.Maker(emptySet(), version = 7, signer = signer, keyCopied = true, keyUnreadable = false, localNetwork = false, asks = true)
        work = { job ->
            install(5)
            job.ended(job.sites[0], SiteResult.Done())
        }
        assertEquals(AppResult.Failed(app.getString(R.string.plugin_wrong_key, "Builder")), run().end)
        assertEquals(emptyList<String>(), proved)
        signer = sha256(certificate)
        said += said.last().copy(signer = signer)
        assertEquals("without a version of its own it has the plugin's", AppResult.Installed(7, fingerprintOf(signer)), run().end)
        assertEquals(listOf(signer), proved)
    }

    /** R17.10: anybody can read a certificate from an app and name it, so apps go over only to a plugin that has shown that it is its own. */
    @Test
    fun namingACertificateIsntHavingIt() {
        val backends = AppContainer(app).backends
        val its = fingerprintOf(signer)
        val claims = builder("org.claims", signer = signer)
        backends.plug(listOf(claims))
        assertEquals("for an app that is new here nothing speaks against it", null to claims, backends.signing(its) to backends.signing(its, settles = true))
        backends.plug(listOf(claims, builder("org.too", signer = signer)))
        assertNull(backends.signing(its, settles = true))
        val proven = builder("org.proven", signer = signer, proven = true)
        backends.plug(listOf(claims, proven))
        assertEquals(proven, backends.signing(its))
    }

    /** R17.4: Android doesn't say what a plugin's question opens, so each step opens one by itself, and the user any other. */
    @Test
    fun onlyTheFirstQuestionOfAStepOpensByItself() {
        work = { job ->
            job.step(job.sites[0], SiteStep.INSTALLING)
            repeat(3) {
                job.ask(job.sites[0], PendingIntent.getActivity(service, it, Intent("ask $it").setPackage(service.packageName), PendingIntent.FLAG_IMMUTABLE))
                delay(700)
            }
            job.ended(job.sites[0], SiteResult.Cancelled)
        }
        run()
        assertEquals("ask 0", shadowOf(app).nextStartedActivity?.action)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    /** R11.7: the old copy goes first, which is said once it is gone, also when the build fails then. */
    @Test
    fun fixRemovesTheOldCopyFirst() {
        install(1)
        work = { job ->
            assertEquals(SiteAction.REPLACE, job.sites[0].action)
            job.step(job.sites[0], SiteStep.REMOVING)
            shadowOf(app.packageManager).removePackage(record.packageName)
            job.step(job.sites[0], SiteStep.BUILDING)
            delay(1_200)
            job.ended(job.sites[0], SiteResult.Failed("No space"))
        }
        val heard = run(fix = true)
        assertEquals(1 to AppResult.Failed("No space"), heard.removed to heard.end)
        assertTrue(BuildStage.BUILDING in heard.stages)
        install(1)
        work = { job -> job.ended(job.sites[0], SiteResult.Cancelled) }
        assertEquals("it was kept", 0, run(fix = true).removed)
    }

    @Test
    fun itUninstallsWhatItMade() {
        install(1)
        work = { job -> job.ended(job.sites[0], SiteResult.Cancelled) }
        assertEquals(RemoveResult.Kept, soon { plugin.remove(record.packageName) })
        work = { job ->
            assertEquals(SiteAction.REMOVE, job.sites[0].action)
            shadowOf(app.packageManager).removePackage(record.packageName)
            job.ended(job.sites[0], SiteResult.Done())
        }
        assertEquals(RemoveResult.Removed, soon { plugin.remove(record.packageName) })
    }

    /** R11.13: what an earlier process of Shrimpl left goes on once the user has agreed to it, and is given up otherwise. */
    @Test
    fun whatAnEarlierProcessLeftIsFoundAgain() {
        fun start(step: SiteStep, asks: Boolean, end: CompletableDeferred<Unit>) {
            work = { job ->
                job.step(job.sites[0], step)
                if (asks) job.ask(job.sites[0], question(service))
                end.await()
                install(5)
                job.ended(job.sites[0], SiteResult.Done(madeWith = 7))
            }
            // As if this process had ended after it: nothing here follows it, and nothing cancelled it.
            soon { PluginClient(service.connection()).start("example-5", listOf(site())) }
            Thread.sleep(300)
        }
        start(SiteStep.BUILDING, asks = false, CompletableDeferred())
        assertFalse(soon { builder().giveUp(saved()) })
        start(SiteStep.INSTALLING, asks = true, CompletableDeferred())
        assertFalse(soon { builder().giveUp(saved()) })
        val end = CompletableDeferred<Unit>()
        start(SiteStep.INSTALLING, asks = false, end)
        val later = builder()
        assertTrue(soon { later.giveUp(saved()) })
        end.complete(Unit)
        assertTrue(soon { later.goOn("run", saved()) } is AppResult.Installed)
        assertFalse("nothing is left", soon { later.giveUp(saved()) })
    }

    /** Cancelled before Android was asked, the build ends in the plugin too, and the next try starts anew. */
    @Test
    fun aBuildThatIsCancelledEndsInThePlugin() {
        val ended = CompletableDeferred<Unit>()
        work = { try { awaitCancellation() } finally { ended.complete(Unit) } }
        soon {
            val running = async(Dispatchers.Default) { plugin.run(BackendWork("run", listOf(BackendWork.App(record.packageName, false))), Heard()) }
            delay(700)
            assertFalse("Android wasn't asked", plugin.cancel("run"))
            running.cancelAndJoin()
            ended.await()
        }
        work = { job ->
            install(5)
            job.ended(job.sites[0], SiteResult.Done(madeWith = 7))
        }
        assertTrue(run().end is AppResult.Installed)
    }

    /** R17.7: a plugin that doesn't stop is left alone once the user takes back what they allowed it, and opens nothing any more. */
    @Test
    fun aPluginThatDoesntStopIsLeftAtOnce() {
        val began = CompletableDeferred<Unit>()
        val asks = CompletableDeferred<Unit>()
        work = { job ->
            withContext(NonCancellable) {
                began.complete(Unit)
                asks.await()
                job.ask(job.sites[0], question(service))
                release.await()
            }
        }
        val heard = Heard()
        soon {
            val running = async(Dispatchers.Default) { plugin.run(BackendWork("run", listOf(BackendWork.App(record.packageName, false))), heard) }
            began.await()
            delay(300)
            val ending = async(Dispatchers.Default) { plugin.end() }
            asks.complete(Unit)
            withTimeout(2.seconds) { running.await() }
            release.complete(Unit)
            ending.await()
        }
        assertEquals(AppResult.Cancelled, heard.end)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    /** Cancel waits for a plugin that doesn't stop for a while only, and longer while Android's question can still be answered, but not for ever. */
    @Test
    fun cancelDoesntWaitForeverForAPlugin() {
        val answered = CompletableDeferred<Unit>()
        work = { job ->
            withContext(NonCancellable) {
                job.step(job.sites[0], SiteStep.INSTALLING)
                job.ask(job.sites[0], question(service))
                answered.await()
                job.ask(job.sites[0], null)
                release.await()
            }
        }
        val impatient = builder(patience = 300.milliseconds)
        val heard = Heard()
        soon {
            val running = async(Dispatchers.Default) { impatient.run(BackendWork("run", listOf(BackendWork.App(record.packageName, false))), heard) }
            impatient.asking("run").first { it }
            assertTrue(impatient.cancel("run"))
            delay(1_200)
            assertTrue("Android still asks", running.isActive)
            answered.complete(Unit)
            withTimeout(3.seconds) { running.await() }
        }
        assertEquals(AppResult.Cancelled, heard.end)

        work = { job ->
            withContext(NonCancellable) {
                job.step(job.sites[0], SiteStep.INSTALLING)
                job.ask(job.sites[0], question(service))
                release.await()
            }
        }
        val waits = builder(longest = 600.milliseconds)
        val left = Heard(number = 6)
        soon {
            val running = async(Dispatchers.Default) { waits.run(BackendWork("again", listOf(BackendWork.App(record.packageName, false))), left) }
            waits.asking("again").first { it }
            assertTrue(waits.cancel("again"))
            withTimeout(5.seconds) { running.await() }
        }
        assertEquals("it never took its question back", AppResult.Cancelled, left.end)
    }

    @Test
    fun thePagesOfferWhatItCanDo() {
        assertEquals(listOf(true, false, true), listOf(AppOption.CAMERA, AppOption.LOCATION, AppOption.NAME).map(plugin::supports))
        assertFalse(plugin.opensLocalNetwork)
    }

    private fun site() = Site(
        "site-example", SiteAction.MAKE, "Example", "https://example.example/", SiteSettings.of("{}"),
        SiteApp(record.packageName, 5), null, emptyMap(),
    )
}
