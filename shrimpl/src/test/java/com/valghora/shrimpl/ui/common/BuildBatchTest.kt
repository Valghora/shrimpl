package com.valghora.shrimpl.ui.common

import android.content.Intent
import android.content.pm.PackageInstaller
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.FakeInstaller
import com.valghora.shrimpl.build.request
import com.valghora.shrimpl.build.start
import com.valghora.shrimpl.build.startAll
import com.valghora.shrimpl.build.startFix
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.InstallStatusReceiver
import com.valghora.shrimpl.ui.TestApps
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** Several apps built one after another, as Update all (R2.4) and a restore with Rebuild do (R11.12), and a build cancelled late (R6.5). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BuildBatchTest {
    private val container get() = TestApps.app.container

    /** Builds [record]'s app with Camera on. */
    private fun order(record: WebAppRecord) = BuildOrder.again(record) { it.request(it.profile.copy(allowCamera = true)) }

    /** The app that failed keeps its earlier version, and the changes that wait for its rebuild. */
    @Test
    fun anAppThatFailsLeavesTheRestToBeBuilt() {
        val waiting = RebuildChanges(allowCamera = true)
        val records = listOf(TestApps.example, TestApps.squoosh).map { it.copy(waiting = waiting) }
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val done = FakeKeystore.use {
            runBlocking {
                records.forEach { container.store.save(it, emptyMap()) }
                val build = BuildController(container, scope)
                build.startAll(records.map(::order), FakeInstaller { apk -> if (apk.startsWith("example")) InstallResult.Failure("no") else InstallResult.Success })
                withTimeout(60_000) { build.state.filterIsInstance<BuildState.BatchDone>().first() }
            }
        }
        scope.cancel()
        assertEquals(listOf("Example" to BatchApp.Result.Failed("no"), "Squoosh" to BatchApp.Result.Done), done.batch.apps.map { it.name to it.result })
        assertEquals("the app that failed", records.first(), container.store.get("example"))
        val built = container.store.get("squoosh")
        assertEquals(true, built?.profile?.allowCamera)
        assertEquals("nothing waits any more", null, built?.waiting)
    }

    /** Invariant of [BuildController.cancel]: what it shows stays, though the installer fails only afterwards. */
    @Test
    fun aBuildThatFailsAfterCancelLeavesNothingBehind() {
        val failed = mutableListOf<Throwable>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob() + CoroutineExceptionHandler { _, e -> failed += e })
        FakeKeystore.use {
            runBlocking {
                container.store.save(TestApps.example, emptyMap())
                val installing = CompletableDeferred<Unit>()
                val answer = CompletableDeferred<InstallResult>()
                val build = BuildController(container, scope)
                val others = scope.coroutineContext.job.children.toSet()
                build.start(order(TestApps.example), FakeInstaller { installing.complete(Unit); withContext(NonCancellable) { answer.await() } })
                withTimeout(20_000) { installing.await() }
                build.cancel()
                answer.complete(InstallResult.Failure("too late"))
                withTimeout(20_000) { (scope.coroutineContext.job.children.toSet() - others).joinAll() }
                // The state on screen follows the run's own on another thread, so it can still be the one from before.
                withTimeout(20_000) { build.state.first { it !is BuildState.Running } }
                assertEquals(null, build.state.value)
            }
        }
        scope.cancel()
        assertEquals(emptyList<Throwable>(), failed)
    }

    /** Runs [test] with Example and Squoosh saved and installed and a controller, whose builds are real. */
    private fun withApps(test: suspend CoroutineScope.(BuildController) -> Unit) {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        FakeKeystore.use {
            runBlocking {
                apps.forEach {
                    container.store.save(it, emptyMap())
                    TestApps.install(it)
                }
                val build = BuildController(container, scope)
                val others = scope.coroutineContext.job.children.toSet()
                builds = { scope.coroutineContext.job.children.toSet() - others }
                test(build)
            }
        }
        scope.cancel()
    }

    private val apps = listOf(TestApps.example, TestApps.squoosh)

    /** The builds that run in [withApps]. */
    private var builds: () -> Set<Job> = { emptySet() }

    private suspend inline fun <reified T : BuildState> BuildController.await(): T = withTimeout(60_000) { state.filterIsInstance<T>().first() }

    /** The run's end, once its job is over too: until then the controller takes no other. */
    private suspend inline fun <reified T : BuildState> BuildController.end(): T = await<T>().also { builds().joinAll() }

    /** R2.4: the list can stay open while an app is rebuilt from its own Settings, whose choices Try again must not undo. */
    @Test
    fun tryAgainBuildsTheSettingsTheAppHasNow() = withApps { build ->
        var works = false
        val installer = FakeInstaller { if (works || it.startsWith("example")) InstallResult.Success else InstallResult.Failure("no") }
        build.startAll(apps.map { BuildOrder.again(it) }, installer)
        build.end<BuildState.BatchDone>()
        container.store.update("squoosh") { it.copy(profile = it.profile.copy(name = "Renamed", allowCamera = true), buildNumber = 7) }
        works = true
        build.retry()
        build.await<BuildState.Running>()
        val done = build.end<BuildState.BatchDone>()
        assertEquals(listOf("Example" to BatchApp.Result.Done, "Renamed" to BatchApp.Result.Done), done.batch.apps.map { it.name to it.result })
        val built = container.store.get("squoosh")
        assertEquals("Renamed", built?.profile?.name)
        assertEquals(true, built?.profile?.allowCamera)
        assertEquals("a build older than the installed one, which Android refuses", 8, built?.buildNumber)
    }

    @Test
    fun anAppThatLeftTheListIsntBuilt() = withApps { build ->
        val installed = mutableListOf<String>()
        build.startAll(
            apps.map { BuildOrder.again(it) },
            FakeInstaller {
                installed += it
                container.store.delete("squoosh")
                InstallResult.Success
            },
        )
        val done = build.end<BuildState.BatchDone>()
        assertEquals(listOf("Example"), done.batch.apps.map { it.name })
        assertEquals(listOf("example-2.apk"), installed)
    }

    /** R6.3, R11.7: uninstalled first, an app would stay gone when the user doesn't allow the install. */
    @Test
    fun fixUninstallsNothingUntilAndroidLetsItInstall() = withApps { build ->
        val installer = FakeInstaller(allowed = false) { InstallResult.Success }
        build.startFix(apps.map { BuildOrder.again(it) }, installer)
        build.end<BuildState.NeedsUnknownSources>()
        assertEquals(emptyList<String>(), installer.uninstalled)
        installer.allowed = true
        // R6.2: it goes on with the installer the run began with.
        build.retry()
        val done = build.end<BuildState.BatchDone>()
        assertEquals(apps.map { it.packageName }, installer.uninstalled)
        assertEquals(listOf(BatchApp.Result.Done, BatchApp.Result.Done), done.batch.apps.map { it.result })
        assertEquals(listOf(false, false), done.batch.apps.map { it.uninstalled })
    }

    /** R11.7: an app that Fix uninstalled and couldn't build again is gone, which its row says, until it is back. */
    @Test
    fun aFixThatFailsSaysTheAppIsGone() = withApps { build ->
        var works = false
        val installer = FakeInstaller { if (works || it.startsWith("example")) InstallResult.Success else InstallResult.Failure("no") }
        build.startFix(apps.map { BuildOrder.again(it) }, installer)
        assertEquals(listOf(false, true), build.end<BuildState.BatchDone>().batch.apps.map { it.uninstalled })
        works = true
        build.retry()
        build.await<BuildState.Running>()
        assertEquals(listOf(false, false), build.end<BuildState.BatchDone>().batch.apps.map { it.uninstalled })
        build.dismiss()
        works = false
        build.startFix(listOf(BuildOrder.again(TestApps.squoosh)), installer)
        val alone = build.end<BuildState.Failed>()
        assertEquals("one app alone", true to "no", alone.uninstalled to alone.message)
        assertEquals("uninstalled once each", (apps + TestApps.squoosh).map { it.packageName }, installer.uninstalled)
    }

    /** R6.5, R11.7: turning the install down, or Cancel, ends one app's build quietly, but not once Fix has uninstalled it. */
    @Test
    fun aFixCancelledAfterItsUninstallSaysTheAppIsGone() = withApps { build ->
        val installing = Channel<Unit>(Channel.UNLIMITED)
        var answer: InstallResult? = InstallResult.Cancelled
        val installer = FakeInstaller {
            installing.send(Unit)
            answer ?: awaitCancellation()
        }
        fun gone(state: BuildState.Failed) = assertEquals(null to true, state.message to state.uninstalled)

        build.startFix(listOf(BuildOrder.again(TestApps.example)), installer)
        gone(build.end())
        installing.receive()
        answer = null
        build.retry()
        withTimeout(60_000) { installing.receive() }
        build.cancel()
        gone(build.end())
        answer = InstallResult.Success
        build.retry()
        assertEquals(true, build.end<BuildState.Done>().fixed)
        assertEquals(listOf(TestApps.example.packageName), installer.uninstalled)

        build.start(BuildOrder.again(TestApps.squoosh), FakeInstaller { InstallResult.Cancelled })
        build.await<BuildState.Running>()
        withTimeout(60_000) { build.state.first { it == null } }
    }

    /** R11.7: Android can't uninstall an app twice, so Fix goes on without it for one that is gone already. */
    @Test
    fun fixBuildsAnAppThatIsGoneAlready() = withApps { build ->
        shadowOf(TestApps.app.packageManager).removePackage(TestApps.example.packageName)
        val installer = FakeInstaller { InstallResult.Success }
        build.startFix(listOf(BuildOrder.again(TestApps.example)), installer)
        build.end<BuildState.Done>()
        assertEquals(emptyList<String>(), installer.uninstalled)
    }

    /** R6.5: only Android's answer says whether the app was installed, so a second Cancel doesn't end the run without it. */
    @Test
    fun aSecondCancelWaitsForAndroidToo() = withApps { build ->
        val answer = CompletableDeferred<InstallResult>()
        lateinit var installer: FakeInstaller
        installer = FakeInstaller {
            val asked = InstallStatusReceiver.register("test", installer.work)
            val question = Intent().putExtra(InstallStatusReceiver.EXTRA_ID, asked.id).putExtra(Intent.EXTRA_INTENT, Intent("confirm"))
            InstallStatusReceiver().onReceive(TestApps.app, question.putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION))
            answer.await()
        }
        build.start(BuildOrder.again(TestApps.example), installer)
        withTimeout(60_000) { build.state.first { (it as? BuildState.Running)?.waitingForUser == true } }
        repeat(2) { build.cancel() }
        // What shows follows a moment later, straight from the question to Cancelling.
        val after = withTimeout(60_000) { build.state.first { (it as? BuildState.Running)?.waitingForUser != true } }
        assertEquals(true, (after as? BuildState.Running)?.cancelling)
        InstallStatusReceiver.finish("test", InstallResult.Success)
        answer.complete(InstallResult.Success)
        assertEquals("a build the record must know of", 2, build.end<BuildState.Done>().record.buildNumber)
    }

    /** R6.2: a method that stopped working is offered the system installer after a list too, which the run then keeps. */
    @Test
    fun aMethodThatStoppedWorkingOffersTheSystemInstallerForTheRun() = withApps { build ->
        // Were it asked, Root would fail once more, as nothing here has it.
        container.settings.setInstallMethod(InstallMethod.ROOT)
        build.startAll(apps.map { BuildOrder.again(it) }, FakeInstaller { InstallResult.Failure("no", methodUnavailable = true) })
        assertEquals(true, build.end<BuildState.BatchDone>().offerSystemInstaller)
        repeat(2) {
            // The system installer is the one that needs Android's permission.
            build.retry(withSystemInstaller = it == 0)
            build.await<BuildState.Running>()
            build.end<BuildState.NeedsUnknownSources>()
        }
    }

    /** R6.2: the way on is still offered when the user cancels a later app of the list. */
    @Test
    fun cancelKeepsTheOfferOfTheSystemInstaller() = withApps { build ->
        val installing = CompletableDeferred<Unit>()
        build.startAll(
            apps.map { BuildOrder.again(it) },
            FakeInstaller {
                if (it.startsWith("example")) InstallResult.Failure("no", methodUnavailable = true) else {
                    installing.complete(Unit)
                    awaitCancellation()
                }
            },
        )
        withTimeout(60_000) { installing.await() }
        build.cancel()
        assertEquals(true, build.end<BuildState.BatchDone>().offerSystemInstaller)
    }

    /** The run that was cancelled can take a moment to stop, and Try again shows its own progress at once. */
    @Test
    fun tryAgainShowsProgressAtOnce() = withApps { build ->
        val installing = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<InstallResult>()
        build.startAll(
            apps.map { BuildOrder.again(it) },
            FakeInstaller {
                installing.complete(Unit)
                withContext(NonCancellable) { answer.await() }
            },
        )
        withTimeout(20_000) { installing.await() }
        build.cancel()
        build.await<BuildState.BatchDone>()
        build.retry()
        // The old run still waits for its installer.
        withTimeout(5_000) { build.state.filterIsInstance<BuildState.Running>().first() }
        answer.complete(InstallResult.Success)
        val done = build.end<BuildState.BatchDone>()
        assertEquals(listOf(BatchApp.Result.Done, BatchApp.Result.Done), done.batch.apps.map { it.result })
    }
}
