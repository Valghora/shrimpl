package com.valghora.shrimpl.build

import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.InstallStatusReceiver
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import com.valghora.shrimpl.ui.sign
import com.valghora.shrimpl.ui.withKey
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/**
 * What the tests of docs/SHRIMPL_SPEC.md R11.13 share: Shrimpl's process ends at a step of a build, and the next one knows
 * what became of each app. The process that ends is a build that stops for good at a step and is left as it is, since a
 * process that is killed cleans nothing up; the next one is a second [AppContainer] over the same files.
 */
abstract class InterruptedBuilds {
    protected val app get() = TestApps.app
    protected val scopes = mutableListOf<CoroutineScope>()
    protected val packages get() = shadowOf(app.packageManager)

    /** Shrimpl's backend, which does [steps] and then nothing any more. */
    protected class Ending(real: BuildingBackend, private val cancels: Boolean = false, private val steps: suspend (WorkObserver) -> Unit) : BuildingBackend by real {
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

    protected fun controller(container: AppContainer) = BuildController(container, CoroutineScope(Dispatchers.Default + Job()).also(scopes::add))

    /** Shrimpl's process ends once the builds of [orders] have come as far as [steps]. */
    protected fun ends(orders: List<BuildOrder>, fix: Boolean = false, steps: suspend (WorkObserver) -> Unit) {
        val backend = Ending(app.container.backends.builder!!, steps = steps)
        val build = controller(app.container)
        if (fix) build.startFix(orders, backend) else build.startAll(orders, backend)
        runBlocking { withTimeout(LIMIT_MS) { backend.ended.await() } }
    }

    /** Shrimpl's next process, as it starts without a screen. */
    protected fun started() = AppContainer(app).also { runBlocking { it.work.recover() } }

    protected fun settle(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + LIMIT_MS
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            // The main thread's clock stands still by itself, and a build shows each stage for a while.
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    /** What Shrimpl shows of the builds as a window opens, in its next process unless [container] says else; null when nothing is left to show. */
    protected fun shown(container: AppContainer = started()): Pair<BuildController, BuildState?> {
        val model = InterruptedViewModel(container)
        settle("the interrupted build to show") { model.build.state.value != null || model.showing.isCompleted }
        return model.build to model.build.state.value
    }

    /** The user closes the end that [build] shows. A next process starts only once this one has written that down, as there is one at a time. */
    protected fun close(build: BuildController) {
        build.dismiss()
        settle("the end to be closed") { build.state.value == null && files().all(::isOver) }
    }

    /** Whether the user has closed the end of the run [id], which is also deleted for that, maybe right now. */
    protected fun isOver(id: String) = runCatching { "\"closedAt\"" in text(id) }.getOrDefault(true)

    /** Whether a build waits for a window of [container]'s process to show it. */
    protected fun waiting(container: AppContainer): Boolean {
        val work = container.work
        val followed = ReflectionHelpers.getField<Map<String, *>>(work, "followed")
        val closed = ReflectionHelpers.getField<Set<String>>(work, "closed")
        // Under the log's own lock, so not while a run changes hands.
        return runBlocking { ReflectionHelpers.getField<Mutex>(work, "turns").withLock { files().any { !isOver(it) && it !in followed && it !in closed } } }
    }

    /** The builds that are written down. */
    protected fun files() = File(app.noBackupFilesDir, "work").list().orEmpty().toList()

    protected fun file(id: String = files().single()) = File(app.noBackupFilesDir, "work/$id/work.json")

    protected fun text(id: String = files().single()) = file(id).readText()

    /** Has the one build that is written down say that [field] was [days] days ago. */
    protected fun backdate(field: String, days: Long) {
        val time = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days)
        file().writeText(text().replace(Regex("\"$field\":\\d+"), "\"$field\":$time").also { assertTrue(it, "\"$field\":$time" in it) })
    }

    /** Lets [ms] milliseconds pass, in which nothing of what [stays] says may change. */
    protected fun pass(ms: Long, stays: () -> Unit) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            stays()
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    protected val installer get() = app.packageManager.packageInstaller

    /**
     * An install of [record]'s app that an earlier process handed to Android, which works on it while it is [active] and
     * waits for the user while it isn't.
     */
    protected fun handedToAndroid(record: WebAppRecord, active: Boolean): Int {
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
    protected fun androidSays(session: Int, status: Int) = InstallStatusReceiver().onReceive(
        app,
        Intent().putExtra(InstallStatusReceiver.EXTRA_ID, "session $session").putExtra(PackageInstaller.EXTRA_STATUS, status)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, session).putExtra(Intent.EXTRA_INTENT, Intent("confirm")),
    )

    /** Waits until [container]'s process waits for the install of the build that is written down, and so hears how it ends. */
    protected fun followed(container: AppContainer) = settle("the install to be waited for") {
        (container.backends.builder as ApkBackend).builder.session.isUnderway(files().single())
    }

    protected fun keystore(test: () -> Unit) = TestApps.withKey {
        TestApps.save()
        TestApps.sign(TestApps.example, TestApps.squoosh)
        test()
    }

    protected val picture = ByteArrayOutputStream().also { Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    protected val new = BuildRequest(
        TestApps.example.profile.copy(name = "New", appId = "newapp"),
        IconOptions(IconOptions.Option.CUSTOM, website = IconRecord.letter('N'), custom = IconRecord.image(maskable = false, origin = "Custom", file = "icon-image")),
        newImages = mapOf("icon-image" to picture),
        existing = null,
    )
    protected val newRecord = WebAppRecord.create(new.profile, new.icons, templateVersion = 1, signerFingerprint = "", now = 0, backend = BackendRef.APK_BUILDER)

    protected fun listed(record: WebAppRecord) = requireNotNull(app.container.store.get(record.appId))

    protected fun camera(record: WebAppRecord) = BuildOrder.again(listed(record)) { BuildRequest(it.profile.copy(allowCamera = true), it.iconOptions, emptyMap(), existing = it) }


    protected companion object {
        const val LIMIT_MS = 30_000L
    }
}
