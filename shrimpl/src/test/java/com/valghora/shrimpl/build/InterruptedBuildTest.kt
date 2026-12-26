package com.valghora.shrimpl.build

import android.graphics.Bitmap
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import com.valghora.shrimpl.ui.rebuild.RebuildViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * docs/SHRIMPL_SPEC.md R11.13: Shrimpl's process ends at each step of a build, and the next one knows what became of
 * each app. The process that ends is a build that stops for good at a step and is left as it is, since a process that
 * is killed cleans nothing up; the next one is a second [AppContainer] over the same files.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InterruptedBuildTest {
    private val app get() = TestApps.app
    private val scopes = mutableListOf<CoroutineScope>()
    private val packages get() = shadowOf(app.packageManager)

    /** Shrimpl's backend, which does [steps] and then nothing any more. */
    private class Ending(real: Backend, private val steps: suspend (WorkObserver) -> Unit) : Backend by real {
        val ended = CompletableDeferred<Unit>()

        override suspend fun run(work: BackendWork, observer: WorkObserver) {
            steps(observer)
            ended.complete(Unit)
            awaitCancellation()
        }
    }

    @After
    fun tearDown() = scopes.forEach { it.cancel() }

    private fun controller(container: AppContainer) = BuildController(container, CoroutineScope(Dispatchers.Default + Job()).also(scopes::add))

    /** Shrimpl's process ends once the builds of [orders] have come as far as [steps]. */
    private fun ends(orders: List<BuildOrder>, fix: Boolean = false, steps: suspend (WorkObserver) -> Unit) {
        val backend = Ending(app.container.backends.included, steps)
        val build = controller(app.container)
        if (fix) build.startFix(orders, backend) else build.startAll(orders, backend)
        runBlocking { withTimeout(LIMIT_MS) { backend.ended.await() } }
    }

    /** Shrimpl's next process, as it starts without a screen. */
    private fun started() = AppContainer(app).also { runBlocking { it.work.recover() } }

    private fun settle(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + LIMIT_MS
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            // The main thread's clock stands still by itself, and a build shows each stage for a while.
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    /** What Shrimpl's next process shows of the builds, with the controller that shows it; null once all are known to be done. */
    private fun shown(container: AppContainer = started()): Pair<BuildController, BuildState?> {
        val model = InterruptedViewModel(container) { _, _ -> false }
        settle("the interrupted build to show") { model.build.state.value != null || files().isEmpty() }
        return model.build to model.build.state.value
    }

    /** The builds that are written down. */
    private fun files() = File(app.noBackupFilesDir, "work").list().orEmpty().toList()

    private fun keystore(test: () -> Unit) = FakeKeystore.use {
        TestApps.save()
        TestApps.sign(TestApps.example, TestApps.squoosh)
        test()
    }

    private val picture = ByteArrayOutputStream().also { Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    private val new = BuildRequest(
        TestApps.example.profile.copy(name = "New", appId = "newapp"),
        IconOptions(IconOptions.Option.CUSTOM, website = IconRecord.letter('N'), custom = IconRecord.image(maskable = false, origin = "Custom", file = "icon-image")),
        newImages = mapOf("icon-image" to picture),
        existing = null,
    )
    private val newRecord = WebAppRecord.create(new.profile, new.icons, templateVersion = 1, signerFingerprint = "", now = 0)

    private fun listed(record: WebAppRecord) = requireNotNull(app.container.store.get(record.appId))

    private fun camera(record: WebAppRecord) = BuildOrder.again(listed(record)) { it.request(it.profile.copy(allowCamera = true)) }

    /** Every step up to the install: the app isn't installed, so its build failed, and nothing of it is lost. */
    @Test
    fun aNewAppInterruptedBeforeItsInstallCanBeBuiltAgain() = keystore {
        val steps = listOf<suspend (WorkObserver) -> Unit>({}) + BuildStage.entries.map { stage -> { it: WorkObserver -> it.building(0, stage) } }
        for ((i, step) in steps.withIndex()) {
            ends(listOf(BuildOrder.create(new))) {
                it.next(0)
                step(it)
            }
            val (build, state) = shown()
            assertEquals("step $i", BuildState.Failed(null, name = "New", interrupted = true), state)
            assertNull("step $i", app.container.store.get("newapp"))
            build.dismiss()
            settle("step $i to be forgotten") { build.state.value == null }
        }
    }

    @Test
    fun tryAgainBuildsANewAppAsItWas() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val container = started()
        val work = runBlocking { container.work.interrupted() }.single()
        val images = runBlocking { container.work.imagesOf(work.id, "newapp") }
        assertArrayEquals(picture, images["icon-image"])
        val order = requireNotNull(BuildOrder.resume(work.apps.single(), images, listed = null))
        val request = order.from(null)
        assertEquals(new.profile, request.profile)
        assertEquals(new.icons, request.icons)
        assertNull(request.existing)
    }

    /** Android finished the install without Shrimpl: the app is in the list before any screen opens, and nothing is said. */
    @Test
    fun anAppInstalledWithoutShrimplIsListed() = keystore {
        ends(listOf(BuildOrder.create(new))) {
            it.next(0)
            it.building(0, BuildStage.INSTALLING)
        }
        TestApps.installBuild(newRecord, 1)
        val container = started()
        val record = requireNotNull(container.store.get("newapp"))
        assertEquals(new.profile, record.profile)
        assertEquals(1, record.buildNumber)
        assertEquals(listed(TestApps.example).signerFingerprint, record.signerFingerprint)
        assertArrayEquals(picture, container.store.image("newapp", "icon-image"))
        assertNull(shown(container).second)
        settle("nothing to be left") { files().isEmpty() }
    }

    /** R2.3: an update has the name and the certificate of the installed app, so only its version tells whether it is there. */
    @Test
    fun anUpdateCountsOnlyOnceItsVersionIsInstalled() = keystore {
        TestApps.installBuild(TestApps.example, 1)
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        assertEquals(listed(TestApps.example), container.store.get("example"))
        TestApps.installBuild(TestApps.example, 2)
        val later = started()
        assertEquals(true, later.store.get("example")?.profile?.allowCamera)
        assertEquals(2, later.store.get("example")?.buildNumber)
    }

    /** What the app changed since (R11.9) stays, and the rest is what was being built. */
    @Test
    fun tryAgainKeepsWhatTheAppChangedSince() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        runBlocking { container.store.update("example") { it.copy(profile = it.profile.copy(darkMode = DarkMode.DARK)) } }
        val work = runBlocking { container.work.interrupted() }.single()
        val now = requireNotNull(container.store.get("example"))
        val request = requireNotNull(BuildOrder.resume(work.apps.single(), emptyMap(), now)).from(now)
        assertEquals(now.profile.copy(allowCamera = true), request.profile)
    }

    /** R11.7: whether Fix had uninstalled the app shows on the device, also when Shrimpl ended before it heard so. */
    @Test
    fun aFixSaysWhetherTheAppIsGone() = keystore {
        val order = listOf(BuildOrder.again(listed(TestApps.example)))
        ends(order, fix = true) { it.next(0) }
        shown().let { (build, state) ->
            assertEquals(BuildState.Failed(null, name = "Example", interrupted = true), state)
            build.dismiss()
        }
        ends(order, fix = true) {
            it.next(0)
            packages.removePackage(TestApps.example.packageName)
        }
        shown().let { (build, state) ->
            assertEquals("before it heard", BuildState.Failed(null, uninstalled = true, name = "Example", interrupted = true), state)
            build.dismiss()
        }
        ends(order, fix = true) {
            it.next(0)
            it.removed(0)
            it.building(0, BuildStage.BUILDING)
        }
        assertEquals("after", BuildState.Failed(null, uninstalled = true, name = "Example", interrupted = true), shown().second)
        assertEquals("the record", listed(TestApps.example), started().store.get("example"))
    }

    /** R2.4: a list shows what became of each app, and Try again builds what is left of it. */
    @Test
    fun aListGoesOnWhereItWas() = keystore {
        TestApps.saveMany(1)
        val filler = requireNotNull(app.container.store.get("fillera"))
        val signer = listed(TestApps.example).signerFingerprint
        ends(listOf(TestApps.example, TestApps.squoosh, filler).map { BuildOrder.again(listed(it)) }) {
            it.next(0)
            TestApps.installBuild(TestApps.example, 2)
            it.ended(0, AppResult.Installed(templateVersion = 1, signer))
            it.next(1)
        }
        val container = started()
        val (build, state) = shown(container)
        val results = (state as BuildState.BatchDone).batch.apps.map { it.name to it.result }
        assertEquals(listOf("Example" to BatchApp.Result.Done, "Squoosh" to BatchApp.Result.Failed(null), "Fillera" to BatchApp.Result.Waiting), results)
        build.retry()
        settle("the builds to need the permission") { build.state.value == BuildState.NeedsUnknownSources }
    }

    /** R6.5: a build that was cancelled during its install says nothing more, and is listed if Android installed it after all. */
    @Test
    fun anInstallThatFinishesAfterCancelIsListed() = keystore {
        val build = controller(app.container)
        val installing = CompletableDeferred<Unit>()
        build.start(BuildOrder.create(new), FakeInstaller { installing.complete(Unit); awaitCancellation() })
        runBlocking { withTimeout(LIMIT_MS) { installing.await() } }
        build.cancel()
        settle("the build to end") { build.state.value == null }
        assertNull(app.container.store.get("newapp"))
        TestApps.installBuild(newRecord, 1)
        // The end of the build is written down a moment after it shows.
        settle("the app to be listed") { app.container.store.get("newapp") != null || started().store.get("newapp") != null }
        assertNull(shown().second)
    }

    /** Two builds of an app can have one number, so what an earlier process left is worth nothing once it is built again. */
    @Test
    fun aLaterBuildReplacesWhatWasLeft() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        val build = controller(container)
        build.start(BuildOrder.again(requireNotNull(container.store.get("example"))), backendWith(FakeInstaller { InstallResult.Success }))
        settle("the build to be done") { build.state.value is BuildState.Done }
        TestApps.installBuild(TestApps.example, 2)
        assertEquals("the settings of the build that is installed", false, started().store.get("example")?.profile?.allowCamera)
    }

    /** R11.3: another Shrimpl can have built the app since, and Android refuses a version below the installed one. */
    @Test
    fun theNextBuildIsNewerThanTheInstalledOne() = keystore {
        TestApps.installBuild(TestApps.example, 41)
        var number: Int? = null
        ends(listOf(camera(TestApps.example))) { number = it.next(0)?.buildNumber }
        assertEquals(42, number)
    }

    /** R11.11: the rebuild page is still open after Shrimpl's process ended, and shows its own build's end. */
    @Test
    fun theRebuildPageShowsItsOwnBuild() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        TestApps.installBuild(TestApps.example, 2)
        val container = AppContainer(app)
        val saved = SavedStateHandle(mapOf("rebuild_app" to "example", "rebuild_changes" to RebuildChanges(allowCamera = true).encode()))
        val page = RebuildViewModel(container, saved)
        val others = InterruptedViewModel(container, page::goesOn)
        settle("the page to say that it is done") { page.state.value is BuildState.Done }
        assertNull(others.build.state.value)
        assertEquals(true, container.store.get("example")?.profile?.allowCamera)
    }

    private companion object {
        const val LIMIT_MS = 30_000L
    }
}
