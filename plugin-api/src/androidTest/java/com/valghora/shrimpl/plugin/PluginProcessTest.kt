package com.valghora.shrimpl.plugin

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/** The plugin of [PluginProcessTest], which does what each site's name says. */
class ProcessPlugin : PluginService() {
    override val siteOpener = object : SiteOpener {
        override suspend fun info() = OpenerInfo(makesApps = false, settings = setOf(SiteSetting.CAMERA))

        override suspend fun work(job: SiteJob) = job.sites.forEach { site ->
            when (site.name) {
                "end" -> Process.killProcess(Process.myPid())
                "slow" -> delay(5.seconds)
            }
            // What arrived, so that the test can compare it.
            job.ended(site, SiteResult.Done(signer = site.icon?.background?.size?.toString(), madeWith = Process.myPid()))
        }
    }
}

/** What only two processes show of the connection to a plugin (docs/SHRIMPL_SPEC.md R17.2, R17.4): a real end, being frozen, and large work. */
@RunWith(AndroidJUnit4::class)
class PluginProcessTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.context
    private val service = ComponentName(context, ProcessPlugin::class.java)
    private val work = UUID.randomUUID().toString()

    private fun site(id: String, name: String, icon: SiteIcon? = null) =
        Site(id, SiteAction.MAKE, name, "https://$id.example/", SiteSettings.of("""{"camera":true}"""), null, icon, emptyMap())

    private suspend fun PluginClient.over(): Map<String, SiteResult?> = withTimeout(30.seconds) {
        while (true) {
            val now = progress(work)
            if (now.over) return@withTimeout now.sites.associate { it.id to it.result }
            delay(100)
        }
        error("never")
    }

    @Test
    fun itsManifestSaysWhatItCanDo() {
        val found = context.packageManager.queryIntentServices(Intent(PluginApi.ACTION).setPackage(context.packageName), PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        val plugin = requireNotNull(PluginManifest.read(context, found.single().serviceInfo))
        assertEquals(listOf(service, "Test plugin", 1, false, true), with(plugin) { listOf(service, name, api, isTooNew, has(Ability.OPEN_SITES)) })
        assertEquals(listOf(Offered("open-sites", 1, true), Offered("something-else", 3, false)), plugin.abilities)
        // The certificate as a plugin's own check has it.
        assertTrue(context.packageManager.hasSigningCertificate(context.packageName, plugin.certificates.single().hexToByteArray(), PackageManager.CERT_INPUT_SHA256))
    }

    /** More than one call could carry goes over, to a process of its own. */
    @Test
    fun largeWorkArrives() = runBlocking {
        val icon = ByteArray(100_000).let { SiteIcon(it, it, it, it) }
        PluginClient.connect(context, service).use { plugin ->
            plugin.start(work, List(50) { site("s$it", "fine", icon) })
            val results = plugin.over().values.map { it as SiteResult.Done }
            assertEquals(List(50) { "100000" }, results.map { it.signer })
            assertTrue(results.none { it.madeWith == Process.myPid() })
            plugin.acknowledge(work)
        }
    }

    @Test
    fun itsProcessEndsHalfway() = runBlocking {
        val lost = CompletableDeferred<Unit>()
        PluginClient.connect(context, service) { lost.complete(Unit) }.use { plugin ->
            plugin.start(work, listOf(site("a", "fine"), site("b", "end"), site("c", "fine")))
            withTimeout(30.seconds) { lost.await() }
        }
        PluginClient.connect(context, service).use { plugin ->
            assertTrue(work in plugin.unfinished())
            val results = plugin.over()
            assertTrue("${results["a"]}", results["a"] is SiteResult.Done)
            assertEquals(listOf(SiteResult.Interrupted, SiteResult.Interrupted), listOf(results["b"], results["c"]))
            plugin.acknowledge(work)
            assertTrue(work !in plugin.unfinished())
        }
    }

    /** Android freezes a plugin once Shrimpl lets go of it, and wakes it for the next connection, where the work goes on. */
    @Test
    fun itIsFrozenHalfway() = runBlocking {
        PluginClient.connect(context, service).use { it.start(work, listOf(site("a", "slow"))) }
        instrumentation.uiAutomation.executeShellCommand("am freeze ${context.packageName}:plugin").close()
        delay(1_000)
        PluginClient.connect(context, service).use { plugin ->
            assertTrue(plugin.over()["a"] is SiteResult.Done)
            plugin.acknowledge(work)
        }
    }

    @Test
    fun aPluginThatIsGoneSaysSo() {
        val gone = assertThrows(PluginException::class.java) { runBlocking { PluginClient.connect(context, ComponentName("com.example.gone", "Gone")) } }
        assertEquals(PluginError.GONE, gone.error)
    }
}
