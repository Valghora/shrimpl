package com.valghora.shrimpl.build

import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.InstallStatusReceiver
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import com.valghora.shrimpl.ui.rebuild.RebuildViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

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
    private class Ending(real: Backend, private val cancels: Boolean = false, private val steps: suspend (WorkObserver) -> Unit) : Backend by real {
        val ended = CompletableDeferred<Unit>()

        override fun cancel(workId: String) = cancels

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
        val backend = Ending(app.container.backends.included, steps = steps)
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

    /** What Shrimpl shows of the builds as a window opens, in its next process unless [container] says else; null when nothing is left to show. */
    private fun shown(container: AppContainer = started()): Pair<BuildController, BuildState?> {
        val model = InterruptedViewModel(container, page = null)
        settle("the interrupted build to show") { model.build.state.value != null || model.showing.isCompleted }
        return model.build to model.build.state.value
    }

    /** The user closes the end that [build] shows. A next process starts only once this one has written that down, as there is one at a time. */
    private fun close(build: BuildController) {
        build.dismiss()
        settle("the end to be closed") { build.state.value == null && files().all(::isOver) }
    }

    /** Whether the user has closed the end of the run [id], which is also deleted for that, maybe right now. */
    private fun isOver(id: String) = runCatching { "\"closedAt\"" in text(id) }.getOrDefault(true)

    /** Whether a build waits for a window of [container]'s process to show it. */
    private fun waiting(container: AppContainer): Boolean {
        var any = false
        runBlocking { container.work.interrupted(Job()) { any = true; false } }
        return any
    }

    /** The builds that are written down. */
    private fun files() = File(app.noBackupFilesDir, "work").list().orEmpty().toList()

    private fun file(id: String = files().single()) = File(app.noBackupFilesDir, "work/$id/work.json")

    private fun text(id: String = files().single()) = file(id).readText()

    /** Has the one build that is written down say that [field] was [days] days ago. */
    private fun backdate(field: String, days: Long) {
        val time = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days)
        file().writeText(text().replace(Regex("\"$field\":\\d+"), "\"$field\":$time").also { assertTrue(it, "\"$field\":$time" in it) })
    }

    /** Lets [ms] milliseconds pass, in which nothing of what [stays] says may change. */
    private fun pass(ms: Long, stays: () -> Unit) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            stays()
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    private val installer get() = app.packageManager.packageInstaller

    /**
     * An install of [record]'s app that an earlier process handed to Android, which works on it while it is [active] and
     * waits for the user while it isn't.
     */
    private fun handedToAndroid(record: WebAppRecord, active: Boolean): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(record.packageName) }
        return installer.createSession(params).also { id ->
            val session = requireNotNull(installer.getSessionInfo(id))
            ReflectionHelpers.setField(session, "isCommitted", true)
            ReflectionHelpers.setField(session, "active", active)
            // Robolectric counts the sessions of each test from the start, and the receiver's memory outlives a test.
            InstallStatusReceiver.register("session $id")
            InstallStatusReceiver.hear(app, "session $id")
            InstallStatusReceiver.finish("session $id", InstallResult.Cancelled)
        }
    }

    /** Android's word on the install in [session], as its broadcast brings it to whichever process of Shrimpl runs by then. */
    private fun androidSays(session: Int, status: Int) = InstallStatusReceiver().onReceive(
        app,
        Intent().putExtra(InstallStatusReceiver.EXTRA_ID, "session $session").putExtra(PackageInstaller.EXTRA_STATUS, status)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, session).putExtra(Intent.EXTRA_INTENT, Intent("confirm")),
    )

    /** Waits until [container]'s process waits for the install of the build that is written down, and so hears how it ends. */
    private fun followed(container: AppContainer) = settle("the install to be waited for") {
        (container.backends.included as ApkBackend).builder.session.isUnderway(files().single())
    }

    /** The page a web app opened for [appId] from its Settings, which outlived Shrimpl's process. */
    private fun page(container: AppContainer, appId: String) =
        RebuildViewModel(container, SavedStateHandle(mapOf("rebuild_app" to appId, "rebuild_changes" to RebuildChanges(allowCamera = true).encode())))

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
            close(build)
        }
    }

    @Test
    fun tryAgainBuildsANewAppAsItWas() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val container = started()
        val work = requireNotNull(runBlocking { container.work.interrupted(Job()) })
        val images = runBlocking { container.work.imagesOf(work) }.getValue("newapp")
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
        val work = requireNotNull(runBlocking { container.work.interrupted(Job()) })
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
            close(build)
        }
        ends(order, fix = true) {
            it.next(0)
            packages.removePackage(TestApps.example.packageName)
        }
        shown().let { (build, state) ->
            assertEquals("before it heard", BuildState.Failed(null, uninstalled = true, name = "Example", interrupted = true), state)
            close(build)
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

    /** R6.5: a process that ends before Android's last word on a cancelled install makes no failure of it. */
    @Test
    fun aBuildThatIsBeingCancelledDoesntComeBack() = keystore {
        val ending = Ending(app.container.backends.included, cancels = true) { it.next(0) }
        val build = controller(app.container)
        build.start(BuildOrder.create(new), ending)
        runBlocking { withTimeout(LIMIT_MS) { ending.ended.await() } }
        build.cancel()
        settle("the cancel to be written down") { "CANCELLED" in text() }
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
        val page = page(container, "example")
        val others = InterruptedViewModel(container, page)
        settle("the page to say that it is done") { page.state.value is BuildState.Done }
        assertNull(others.build.state.value)
        assertEquals(true, container.store.get("example")?.profile?.allowCamera)
    }

    /** R11.11: what became of a rebuild isn't known at once, and the page asks only when there was none. */
    @Test
    fun theRebuildPageDoesntAskBeforeItKnows() = keystore {
        val container = AppContainer(app)
        val page = page(container, "example")
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(page.state.value)
        InterruptedViewModel(container, page)
        settle("the page to ask") { page.state.value is BuildState.Confirming }
    }

    /** R11.11: an app that asks anew is asked about, and its earlier build shows only once the page is closed. */
    @Test
    fun anEarlierBuildWaitsForTheRebuildPage() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        val page = RebuildViewModel(container, SavedStateHandle())
        page.open("example", RebuildChanges(allowMicrophone = true))
        val others = InterruptedViewModel(container, page)
        settle("the page to ask") { page.state.value is BuildState.Confirming }
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        assertNull(others.build.state.value)
        page.actions.cancel()
        settle("the earlier build to show") { others.build.state.value != null }
    }

    /** The user hasn't closed what came of the build, so it shows again however often Shrimpl ends, also when it simply failed. */
    @Test
    fun aBuildsEndShowsUntilItIsClosed() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val interrupted = BuildState.Failed(null, name = "New", interrupted = true)
        repeat(3) { assertEquals("time ${it + 1}", interrupted, shown().second) }
        val (build, _) = shown()
        close(build)
        assertNull(shown().second)

        val failing = controller(app.container)
        failing.start(BuildOrder.create(new), FakeInstaller { InstallResult.Failure("No space", methodUnavailable = true) })
        settle("the build to fail") { failing.state.value is BuildState.Failed }
        settle("the failure to be written down") { files().size == 1 && "FAILED" in text() }
        val (again, state) = shown()
        assertEquals(BuildState.Failed("No space", offerSystemInstaller = true, name = "New"), state)
        again.retry()
        settle("the build to go on") { again.state.value == BuildState.NeedsUnknownSources }
    }

    /** R2.4: a list whose end wasn't closed comes back as it was. */
    @Test
    fun aListsEndShowsUntilItIsClosed() = keystore {
        val build = controller(app.container)
        build.startAll(listOf(TestApps.example, TestApps.squoosh).map { BuildOrder.again(listed(it)) }, FakeInstaller { apk ->
            if (apk.startsWith("example")) InstallResult.Failure("No space") else InstallResult.Success
        })
        settle("the builds to end") { build.state.value is BuildState.BatchDone }
        val ended = build.state.value
        settle("the end to be written down") { "FAILED" in text() && "DONE" in text() }
        assertEquals(ended, shown().second)
    }

    /** The window was closed while Android asked: the next one says so, also in the same process, and whether Fix had uninstalled the app. */
    @Test
    fun aBuildWhoseWindowIsClosedShowsInTheNext() = keystore {
        val order = listOf(BuildOrder.again(listed(TestApps.example)))
        for (fix in listOf(false, true)) {
            TestApps.install(listed(TestApps.example))
            val window = CoroutineScope(Dispatchers.Default + Job())
            val build = BuildController(app.container, window)
            val installing = CompletableDeferred<Unit>()
            val installer = FakeInstaller { installing.complete(Unit); awaitCancellation() }
            if (fix) build.startFix(order, installer) else build.startAll(order, installer)
            runBlocking { withTimeout(LIMIT_MS) { installing.await() } }
            window.cancel()
            settle("the build to be let go") { waiting(app.container) }
            val (next, state) = shown(app.container)
            assertEquals("fix $fix", BuildState.Failed(null, uninstalled = fix, name = "Example", interrupted = true), state)
            close(next)
        }
    }

    /** With several left, a second window shows the next one, and what a window showed as it was closed shows in another. */
    @Test
    fun eachWindowShowsAnotherBuild() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        val window = InterruptedViewModel(container, page = null)
        settle("the first build to show") { window.build.state.value != null }
        assertEquals("New", (window.build.state.value as BuildState.Failed).name)
        assertEquals("Example", (shown(container).second as BuildState.Failed).name)
        assertFalse(waiting(container))
        window.viewModelScope.cancel()
        settle("the first build to be let go") { waiting(container) }
        assertEquals("New", (shown(container).second as BuildState.Failed).name)
    }

    /** A window that is closed while Android still installs, before it could show anything, leaves the build to the next one. */
    @Test
    fun aWindowClosedBeforeItShowsABuildLeavesIt() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val container = started()
        val screen = Job()
        requireNotNull(runBlocking { container.work.interrupted(screen) })
        assertFalse(waiting(container))
        screen.cancel()
        settle("the build to be let go") { waiting(container) }
    }

    /** R11.13: the picture and the settings are there before the app's turn comes. */
    @Test
    fun aBuildIsWrittenDownBeforeItsTurn() = keystore {
        ends(listOf(BuildOrder.create(new))) {}
        val container = started()
        val work = requireNotNull(runBlocking { container.work.interrupted(Job()) })
        assertEquals(new.profile, work.apps.single().build?.profile)
        assertArrayEquals(picture, runBlocking { container.work.imagesOf(work) }.getValue("newapp")["icon-image"])
    }

    /** What no build can be made of is deleted rather than kept for good. */
    @Test
    fun savedBuildsThatCantBeReadAreDeleted() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val folder = File(app.noBackupFilesDir, "work/${files().single()}")
        File(folder, "work.json").writeText(text().take(100))
        File(app.noBackupFilesDir, "work/without").mkdirs()
        started()
        assertEquals(emptyList<String>(), files())
    }

    /** Full storage: Shrimpl still starts, shows what became of the build and builds what is left. */
    @Test
    fun fullStorageEndsNothing() = keystore {
        val thrown = AtomicReference<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> thrown.set(e) }
        try {
            ends(listOf(BuildOrder.create(new))) { it.next(0) }
            val id = files().single()
            // The name Android writes the new file under before it takes the old one's place.
            File(app.noBackupFilesDir, "work/$id/work.json.new/full").mkdirs()
            val container = started()
            val (build, state) = shown(container)
            assertEquals(BuildState.Failed(null, name = "New", interrupted = true), state)
            build.dismiss()
            container.work.release(id, job = null)
            settle("the end to be closed") { build.state.value == null }
            settle("it to be deleted, as it can't be written down that it is closed") { files().isEmpty() }
            assertNull("in the next window", shown(container).second)
            assertNull("in the next process", shown().second)
            assertNull(thrown.get()?.stackTraceToString(), thrown.get())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    /** Full storage: what is installed and can't be saved is kept, and yet doesn't come back in this process once it is closed. */
    @Test
    fun aClosedBuildStaysClosedWithFullStorage() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val id = files().single()
        File(app.noBackupFilesDir, "work/$id/work.json.new/full").mkdirs()
        File(app.filesDir, "webapps/newapp").writeText("")
        TestApps.installBuild(newRecord, 1)
        val container = started()
        val (build, state) = shown(container)
        assertTrue("$state", state is BuildState.Failed)
        build.dismiss()
        settle("the end to be closed") { build.state.value == null }
        pass(500) { assertFalse(waiting(container)) }
        assertEquals("its ID is free", emptySet<String>(), runBlocking { container.work.newIds() })
        assertEquals("the app is installed", listOf(id), files())
    }

    /** An app that is installed and can't be saved to the list, as when storage is full, is saved to it later. */
    @Test
    fun anInstalledAppWaitsForItsRecord() = keystore {
        val build = controller(app.container)
        val installing = CompletableDeferred<Unit>()
        build.start(BuildOrder.create(new), FakeInstaller { installing.complete(Unit); awaitCancellation() })
        runBlocking { withTimeout(LIMIT_MS) { installing.await() } }
        // A file in the place of the app's folder: nothing can be saved there.
        val blocked = File(app.filesDir, "webapps/newapp").apply { writeText("") }
        TestApps.installBuild(newRecord, 1)
        build.cancel()
        settle("the build to end") { build.state.value == null }
        settle("the cancel to be written down") { "\"closedAt\"" in text() }
        repeat(2) {
            assertNull(shown().second)
            assertNull(AppContainer(app).store.get("newapp"))
            // It is installed, so it waits for longer than a day.
            backdate("closedAt", days = 3)
        }
        assertTrue(blocked.delete())
        assertEquals(new.profile, started().store.get("newapp")?.profile)
        assertEquals(emptyList<String>(), files())
    }

    /** R6.1: Shizuku can stop answering while Android goes on, so Android's word that an app is installed counts whenever it comes. */
    @Test
    fun anInstallThatFinishesAfterItsFailureIsListed() = keystore {
        val build = controller(app.container)
        build.start(BuildOrder.create(new), FakeInstaller { InstallResult.Failure("Shevery stopped", methodUnavailable = true) })
        settle("the build to fail") { build.state.value is BuildState.Failed }
        close(build)
        TestApps.installBuild(newRecord, 1)
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.fromParts("package", newRecord.packageName, null)))
        settle("the app to be listed") { app.container.store.get("newapp") != null }
        settle("nothing to be left") { files().isEmpty() }
    }

    /** R4.6: a backend may ask for an app before the one before it has ended, and neither takes the other's build. */
    @Test
    fun appsAskedForTogetherKeepTheirOwnBuilds() = keystore {
        val signer = listed(TestApps.example).signerFingerprint
        val orders = listOf(TestApps.example, TestApps.squoosh).map { BuildOrder.again(listed(it)) }
        ends(orders) {
            it.next(0)
            it.next(1)
            it.ended(0, AppResult.Installed(templateVersion = 1, signer))
        }
        assertEquals(2, listed(TestApps.example).buildNumber)
        assertEquals("not installed", 1, listed(TestApps.squoosh).buildNumber)
    }

    /** R5.3: the question about a backup comes once, whatever the user answered. */
    @Test
    fun anAnsweredReminderDoesntComeBackWithTheNextApp() = keystore {
        val settings = app.container.settings
        settings.askForBackup()
        assertTrue(settings.backupDue.value)
        settings.setBackupAnswered()
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        TestApps.installBuild(newRecord, 1)
        val container = started()
        assertEquals("a new app is in the list", new.profile, container.store.get("newapp")?.profile)
        val model = InterruptedViewModel(container, page = null)
        settle("nothing to be left to show") { model.showing.isCompleted }
        assertFalse(model.backupReminder.showing.value)
    }

    /** R5.3: the first app Shrimpl made may be one whose build it never saw end. */
    @Test
    fun theFirstAppAsksForABackupOfTheKey() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        TestApps.installBuild(newRecord, 1)
        val model = InterruptedViewModel(started(), page = null)
        settle("the reminder") { model.backupReminder.showing.value }
        assertNull(model.build.state.value)
    }

    /** Everything a build was in the middle of installing: Android has it, and [active] says whether the user has agreed. */
    private fun endsInstalling(active: Boolean): Int {
        val session = handedToAndroid(newRecord, active)
        ends(listOf(BuildOrder.create(new))) {
            it.next(0)
            it.building(0, BuildStage.INSTALLING)
            it.installing(0, session)
        }
        return session
    }

    /** R11.13: Android goes on with an install the user agreed to, however long it takes, and Shrimpl shows the build as if nothing had happened. */
    @Test
    fun anInstallThatGoesOnShowsUntilItEnds() = keystore {
        val session = endsInstalling(active = true)
        val container = started()
        val model = InterruptedViewModel(container, page = null)
        settle("the build to show") { model.build.state.value != null }
        val installing = BuildState.Running(BuildStage.INSTALLING, "New", BuildKind.CREATE, agreed = true)
        pass(3_000) { assertEquals(installing, model.build.state.value) }
        TestApps.installBuild(newRecord, 1)
        androidSays(session, PackageInstaller.STATUS_SUCCESS)
        settle("the build to be done") { model.build.state.value is BuildState.Done }
        assertEquals("New", (model.build.state.value as BuildState.Done).record.profile.name)
        assertEquals(new.profile, container.store.get("newapp")?.profile)
        assertArrayEquals(picture, container.store.image("newapp", "icon-image"))
        assertTrue("the first app brings the reminder", model.backupReminder.showing.value)
        close(model.build)
        settle("nothing to be left") { files().isEmpty() }
    }

    /** R11.13: what Android says of an install that went on counts as that of any other build. */
    @Test
    fun anInstallThatGoesOnCanFail() = keystore {
        val session = endsInstalling(active = true)
        val container = started()
        val (build, _) = shown(container)
        followed(container)
        androidSays(session, PackageInstaller.STATUS_FAILURE_STORAGE)
        settle("the build to fail") { build.state.value is BuildState.Failed }
        assertEquals("Installer status 6", (build.state.value as BuildState.Failed).message)
        installer.abandonSession(session)
        close(build)

        val unheard = endsInstalling(active = true)
        val (next, _) = shown()
        installer.abandonSession(unheard)
        settle("the build to end") { next.state.value !is BuildState.Running }
        assertEquals("nobody heard how", BuildState.Failed(null, name = "New", interrupted = true), next.state.value)
    }

    /** R11.13: Cancel stops an install that goes on, and the build is over with it. */
    @Test
    fun anInstallThatGoesOnCanBeCancelled() = keystore {
        val session = endsInstalling(active = true)
        val container = started()
        val (build, _) = shown(container)
        followed(container)
        build.cancel()
        settle("the build to end") { build.state.value == null }
        assertNull(installer.getSessionInfo(session))
        settle("the build to be closed") { files().all(::isOver) }
        assertNull(shown().second)
    }

    /** R11.13: Android can start Shrimpl only to say something of the install, before a window waits for it. */
    @Test
    fun whatAndroidSaysBeforeAWindowOpensCounts() = keystore {
        val asking = endsInstalling(active = true)
        val container = started()
        androidSays(asking, PackageInstaller.STATUS_PENDING_USER_ACTION)
        val model = InterruptedViewModel(container, page = null)
        settle("the question to show") { (model.build.state.value as? BuildState.Running)?.waitingForUser == true }
        androidSays(asking, PackageInstaller.STATUS_FAILURE_STORAGE)
        settle("the build to fail") { model.build.state.value is BuildState.Failed }
        assertEquals("Installer status 6", (model.build.state.value as BuildState.Failed).message)
        installer.abandonSession(asking)
    }

    /** R11.13: Android can have two installs of one app, and the build waits for its own, whichever began last. */
    @Test
    fun aBuildWaitsForItsOwnInstall() = keystore {
        val session = endsInstalling(active = true)
        val other = handedToAndroid(newRecord, active = true)
        val container = started()
        val (build, _) = shown(container)
        followed(container)
        installer.abandonSession(other)
        androidSays(other, PackageInstaller.STATUS_FAILURE_ABORTED)
        pass(3_000) { assertTrue("the other one's end isn't this one's", build.state.value is BuildState.Running) }
        androidSays(session, PackageInstaller.STATUS_FAILURE_STORAGE)
        settle("the build to fail") { build.state.value is BuildState.Failed }
        installer.abandonSession(session)
    }

    /** R11.13: an install of the same app that isn't the build's says nothing about it, though Android goes on with that one. */
    @Test
    fun anotherInstallOfTheAppIsntTheBuilds() = keystore {
        val session = endsInstalling(active = true)
        installer.abandonSession(session)
        val other = handedToAndroid(newRecord, active = true)
        assertEquals(BuildState.Failed(null, name = "New", interrupted = true), shown().second)
        assertEquals("it goes on", other, installer.getSessionInfo(other)?.sessionId)
        installer.abandonSession(other)
    }

    /** R11.13: which install session a build has is written down before Android has it. */
    @Test
    fun aBuildsSessionIsWrittenDown() = keystore {
        packages.setCanRequestPackageInstalls(true)
        try {
            val build = controller(app.container)
            build.start(BuildOrder.create(new))
            settle("the session to be written down") { files().size == 1 && "\"session\":" in text() }
            assertTrue(text(), "\"session\":${installer.mySessions.last().sessionId}" in text())
            // Robolectric answers every install with a failure, which would otherwise reach the next test's session.
            settle("the build to end") { build.state.value is BuildState.Failed }
        } finally {
            packages.setCanRequestPackageInstalls(false)
        }
    }

    /** R11.13: Cancel stops an install that goes on, also before Shrimpl has begun to wait for it, and each one of a list. */
    @Test
    fun aCancelRightAwayStopsEachInstall() = keystore {
        val apps = listOf(TestApps.example, TestApps.squoosh)
        val sessions = apps.map { handedToAndroid(it, active = true) }
        ends(apps.map { BuildOrder.again(listed(it)) }) {
            for (i in apps.indices) {
                it.next(i)
                it.installing(i, sessions[i])
            }
        }
        val container = started()
        val work = requireNotNull(runBlocking { container.work.interrupted(Job()) })
        // Main runs nothing until settle(), so the run hasn't begun to wait by the time of the cancel.
        val build = BuildController(container, CoroutineScope(Dispatchers.Main + Job()).also(scopes::add))
        assertTrue(build.restore(work, emptyMap()))
        build.cancel()
        settle("the list to end") { build.state.value is BuildState.BatchDone }
        assertEquals(listOf(null, null), sessions.map { installer.getSessionInfo(it) })
        assertEquals(List(2) { BatchApp.Result.Cancelled }, (build.state.value as BuildState.BatchDone).batch.apps.map { it.result })
    }

    /** R11.13: Android can go on with several installs of one list, and each ends as Android says, in whichever order. */
    @Test
    fun aListWaitsForEachInstallThatGoesOn() = keystore {
        val apps = listOf(TestApps.example, TestApps.squoosh)
        val sessions = apps.map { handedToAndroid(it, active = true) }
        ends(apps.map { BuildOrder.again(listed(it)) }) {
            for (i in apps.indices) {
                it.next(i)
                it.installing(i, sessions[i])
            }
        }
        val container = started()
        val (build, state) = shown(container)
        fun results(state: BuildState?) = (state as? BuildState.BatchDone)?.batch?.apps?.map { it.result }
        assertEquals(List(2) { BatchApp.Result.Building }, (state as BuildState.Running).batch?.apps?.map { it.result })
        followed(container)
        androidSays(sessions[1], PackageInstaller.STATUS_FAILURE_STORAGE)
        installer.abandonSession(sessions[1])
        pass(500) { assertTrue("the first still goes on", build.state.value is BuildState.Running) }
        TestApps.installBuild(TestApps.example, 2)
        androidSays(sessions[0], PackageInstaller.STATUS_SUCCESS)
        settle("the list to end") { build.state.value is BuildState.BatchDone }
        assertEquals(listOf(BatchApp.Result.Done, BatchApp.Result.Failed("Installer status 6")), results(build.state.value))
    }

    /** R11.13: a list waits for its app that Android still installs, and then shows what became of each. */
    @Test
    fun aListWaitsForTheInstallThatGoesOn() = keystore {
        val session = handedToAndroid(TestApps.example, active = true)
        ends(listOf(TestApps.example, TestApps.squoosh).map { BuildOrder.again(listed(it)) }) {
            it.next(0)
            it.installing(0, session)
        }
        val container = started()
        val (build, state) = shown(container)
        assertEquals(listOf(BatchApp.Result.Building, BatchApp.Result.Waiting), (state as BuildState.Running).batch?.apps?.map { it.result })
        followed(container)
        TestApps.installBuild(TestApps.example, 2)
        androidSays(session, PackageInstaller.STATUS_SUCCESS)
        settle("the list to end") { build.state.value is BuildState.BatchDone }
        assertEquals(listOf(BatchApp.Result.Done, BatchApp.Result.Waiting), (build.state.value as BuildState.BatchDone).batch.apps.map { it.result })
        assertEquals(2, container.store.get("example")?.buildNumber)
    }

    /** R11.13: Android can install an app whose build failed or was cancelled, and a sheet that says so corrects itself. */
    @Test
    fun aFailureOnScreenCorrectsItself() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val container = started()
        val (build, state) = shown(container)
        assertTrue(state is BuildState.Failed)
        TestApps.installBuild(newRecord, 1)
        runBlocking { container.work.recover() }
        settle("the app to be installed") { build.state.value is BuildState.Done }
        assertEquals(new.profile, container.store.get("newapp")?.profile)
        close(build)

        ends(listOf(TestApps.example, TestApps.squoosh).map { BuildOrder.again(listed(it)) }) {
            it.next(0)
            it.ended(0, AppResult.Failed("Shevery stopped"))
            it.next(1)
        }
        val next = started()
        val (list, _) = shown(next)
        TestApps.installBuild(TestApps.example, 2)
        runBlocking { next.work.recover() }
        fun results() = (list.state.value as BuildState.BatchDone).batch.apps.map { it.result }
        settle("the list to say so") { results().first() == BatchApp.Result.Done }
        assertEquals(BatchApp.Result.Failed(null), results().last())
    }

    /**
     * R11.11: an app opened the page anew while Shrimpl found out what became of an earlier build, which can take a
     * moment. The page asks about what it was opened for, and the build shows once it is closed.
     */
    @Test
    fun aPageOpenedAnewAsksWhateverIsFoundMeanwhile() = keystore {
        for (opened in listOf("example", "squoosh")) {
            ends(listOf(camera(TestApps.example))) { it.next(0) }
            handedToAndroid(TestApps.example, active = false)
            val container = started()
            val page = page(container, "example")
            val others = InterruptedViewModel(container, page)
            settle("the build to be found") { !waiting(container) }
            page.open(opened, RebuildChanges(allowMicrophone = true))
            settle("the page to ask") { page.state.value is BuildState.Confirming }
            val name = requireNotNull(container.store.get(opened)).profile.name
            pass(3_000) {
                assertEquals(BuildState.Confirming(name), page.state.value)
                assertNull(others.build.state.value)
            }
            page.actions.cancel()
            settle("the earlier build to show") { others.build.state.value != null }
            assertEquals("Example", (others.build.state.value as BuildState.Failed).name)
            close(others.build)
        }
    }

    /** R11.11: Rebuild was selected already as the earlier build of another app was found, which isn't lost for that. */
    @Test
    fun aPageThatRebuildsKeepsTheEarlierBuildForLater() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        handedToAndroid(TestApps.example, active = false)
        val container = started()
        val page = page(container, "example")
        val others = InterruptedViewModel(container, page)
        settle("the build to be found") { !waiting(container) }
        page.open("squoosh", RebuildChanges(allowMicrophone = true))
        page.confirm()
        settle("the build to need the permission") { page.state.value == BuildState.NeedsUnknownSources }
        pass(3_000) { assertNull(others.build.state.value) }
        page.actions.cancel()
        settle("the earlier build to show") { others.build.state.value != null }
        assertEquals("Example", (others.build.state.value as BuildState.Failed).name)
    }

    /** R11.13: an earlier build waits for the sheet of one that runs in the window, also while the window is made again. */
    @Test
    fun anEarlierBuildWaitsForTheWindowsSheet() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val model = InterruptedViewModel(started(), page = null)
        model.sheets.opened()
        pass(1_000) { assertNull(model.build.state.value) }
        model.sheets.closed()
        pass(100) { assertNull(model.build.state.value) }
        model.sheets.opened()
        pass(1_000) { assertNull(model.build.state.value) }
        model.sheets.closed()
        settle("the earlier build to show") { model.build.state.value is BuildState.Failed }
    }

    /** R11.13: an earlier build of an app that is built again while Shrimpl looks at it has nothing more to say. */
    @Test
    fun anEarlierBuildGoesOnceItsAppIsBuiltAgain() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        val model = InterruptedViewModel(container, page = null)
        model.sheets.opened()
        settle("what became of the earlier build to be written down") { "FAILED" in text() }
        val build = controller(container)
        build.start(BuildOrder.again(requireNotNull(container.store.get("example"))), backendWith(FakeInstaller { InstallResult.Success }))
        settle("the build to be done") { build.state.value is BuildState.Done }
        model.sheets.closed()
        settle("the earlier build to go") { model.showing.isCompleted }
        assertNull(model.build.state.value)
    }

    /** R11.13: an install counts for a day from when its build was closed, however long before that the build began. */
    @Test
    fun aClosedBuildCountsForADay() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        backdate("startedAt", days = 3)
        close(shown().first)
        TestApps.installBuild(newRecord, 1)
        assertEquals("within a day", new.profile, started().store.get("newapp")?.profile)

        ends(listOf(camera(TestApps.example))) { it.next(0) }
        close(shown().first)
        backdate("closedAt", days = 2)
        started()
        assertEquals("after it", emptyList<String>(), files())
    }

    /** R11.13: Shizuku and Root go on with an install after Cancel, so the cancel is written down before they have ended. */
    @Test
    fun aCancelIsWrittenDownWhileTheInstallerGoesOn() = keystore {
        val build = controller(app.container)
        val installing = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        build.start(BuildOrder.create(new), FakeInstaller {
            installing.complete(Unit)
            withContext(NonCancellable) { finish.await() }
            InstallResult.Success
        })
        runBlocking { withTimeout(LIMIT_MS) { installing.await() } }
        build.cancel()
        settle("the cancel to be written down") { "CANCELLED" in text() }
        assertNull("no failure", shown().second)
        finish.complete(Unit)
    }

    /** What is written down late keeps its order, so a window that closes right after a cancel doesn't bring the build back. */
    @Test
    fun aLateChangeComesBeforeTheWindowsEnd() = keystore {
        val container = app.container
        val saved = SavedApp("newapp", "New", newRecord.packageName, listed = false, progress = SavedApp.Progress.BUILDING)
        runBlocking { container.work.begin(SavedWork("run", startedAt = 1, alone = true, fixing = false, apps = listOf(saved)), emptyMap()) }
        val ending = Job()
        container.work.updateLater("run", ending) { it.with(saved.copy(progress = SavedApp.Progress.CANCELLED)) }
        container.work.release("run", job = null)
        pass(300) { assertTrue("BUILDING" in text()) }
        ending.complete()
        settle("the cancel to be written down") { "CANCELLED" in text() }
        settle("the build to be let go") { waiting(container) }
    }

    /** Android says the same of a file that is missing and of one it can't open now, as when too many are open: the build is still there. */
    @Test
    fun aSavedBuildThatCantBeOpenedNowIsKept() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val saved = text()
        // A folder in the place of the file, which can't be opened as one.
        assertTrue(file().delete() && file().mkdir())
        started()
        assertEquals(1, files().size)
        assertTrue(file().delete())
        file().writeText(saved)
        assertEquals(BuildState.Failed(null, name = "New", interrupted = true), shown().second)
    }

    /** R11.13: finding out what became of an earlier build can take seconds, which a new one doesn't wait for. */
    @Test
    fun aNewBuildDoesntWaitForAnEarlierOne() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val session = handedToAndroid(newRecord, active = false)
        val container = started()
        val looking = CoroutineScope(Dispatchers.Default).async { container.work.interrupted(Job()) }
        settle("the build to be found") { !waiting(container) }
        val app = SavedApp("example", "Example", TestApps.example.packageName, listed = true)
        runBlocking { container.work.begin(SavedWork("next", startedAt = 2, alone = true, fixing = false, apps = listOf(app)), emptyMap()) }
        assertEquals("it was still looking", session, installer.getSessionInfo(session)?.sessionId)
        assertEquals("New", runBlocking { withTimeout(LIMIT_MS) { looking.await() } }?.apps?.single()?.name)
    }

    /**
     * R11.7: the entry of a failed build goes once Fix has taken over, also while Fix waits for the permission to install
     * and builds nothing yet, so only one end can show.
     */
    @Test
    fun fixReplacesTheFailedBuild() = keystore {
        TestApps.install(TestApps.example)
        val build = controller(app.container)
        val fake = FakeInstaller { InstallResult.Failure("INSTALL_FAILED_UPDATE_INCOMPATIBLE") }
        build.start(BuildOrder.again(listed(TestApps.example)), fake)
        settle("the build to fail") { (build.state.value as? BuildState.Failed)?.canFix == true }
        settle("the failure to be written down") { "FAILED" in text() }
        val failed = files().single()
        fake.allowed = false
        // The build shows its end a moment before it is over, and until then Fix does nothing.
        settle("Fix to need the permission") {
            if (build.state.value is BuildState.Failed) build.fixFailed()
            build.state.value == BuildState.NeedsUnknownSources
        }
        settle("the failed build to go") { files().none { it == failed && !isOver(it) } }
        assertTrue("\"fixing\":true" in text(files().single { it != failed }))
    }

    /** R11.7: the user approved the uninstall as Shrimpl ended, and Android takes a moment for it. */
    @Test
    fun anUninstallThatWasJustApprovedIsWaitedFor() = keystore {
        ends(listOf(BuildOrder.again(listed(TestApps.example))), fix = true) { it.next(0) }
        val container = started()
        val model = InterruptedViewModel(container, page = null)
        settle("the build to be found") { !waiting(container) }
        pass(500) { assertNull(model.build.state.value) }
        packages.removePackage(TestApps.example.packageName)
        settle("the build to show") { model.build.state.value != null }
        assertEquals(BuildState.Failed(null, uninstalled = true, name = "Example", interrupted = true), model.build.state.value)
    }

    /** R5.3: Try again made the first app. The question stays until it is answered, also when Shrimpl ends before that. */
    @Test
    fun theBackupQuestionStaysUntilItIsAnswered() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        val model = InterruptedViewModel(started(), page = null)
        settle("the build to show") { model.build.state.value is BuildState.Failed }
        assertFalse(model.backupReminder.showing.value)
        // Robolectric fails every install through Android's own installer at once.
        ReflectionHelpers.setField(model.build, "override", backendWith(FakeInstaller { InstallResult.Success }))
        model.build.retry()
        settle("the app to be made") { model.build.state.value is BuildState.Done }
        assertTrue("after Try again", model.backupReminder.showing.value)

        fun asks(): Boolean {
            val next = InterruptedViewModel(started(), page = null)
            settle("the start to be over") { next.showing.isCompleted || next.build.state.value != null }
            next.build.state.value?.let { close(next.build) }
            settle("the start to be over") { next.showing.isCompleted }
            return next.backupReminder.showing.value.also { if (it) next.backupReminder.answered() }
        }
        TestApps.installBuild(newRecord, 1)
        assertTrue("Shrimpl ended before the answer", asks())
        assertFalse("answered", asks())
    }

    /** R5.3: Android installed the first app only after its failed build had been closed. */
    @Test
    fun anAppFoundLaterAsksForABackupOfTheKey() = keystore {
        ends(listOf(BuildOrder.create(new))) { it.next(0) }
        close(shown().first)
        val before = InterruptedViewModel(started(), page = null)
        settle("the start to be over") { before.showing.isCompleted }
        assertFalse("there is no app yet", before.backupReminder.showing.value)
        TestApps.installBuild(newRecord, 1)
        val model = InterruptedViewModel(started(), page = null)
        settle("the start to be over") { model.showing.isCompleted }
        assertTrue(model.backupReminder.showing.value)
    }

    private companion object {
        const val LIMIT_MS = 30_000L
    }
}
