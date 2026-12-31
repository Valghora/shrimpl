package com.valghora.shrimpl.build

import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.installBuild
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** docs/SHRIMPL_SPEC.md R11.13: which window shows an interrupted build and its reminder, and until when. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InterruptedBuildWindowsTest : InterruptedBuilds() {
    /** The user hasn't closed what came of the build, so it shows again however often Shrimpl ends, also when it simply failed. */
    @Test
    fun aBuildsEndShowsUntilItIsClosed() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val interrupted = BuildState.Failed(null, name = "New", interrupted = true)
        repeat(3) { assertEquals("time ${it + 1}", interrupted, shown().second) }
        val (build, _) = shown()
        close(build)
        assertNull(shown().second)

        val failing = controller(app.container)
        failing.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER), FakeInstaller { InstallResult.Failure("No space", methodUnavailable = true) })
        settle("the build to fail") { failing.state.value is BuildState.Failed }
        settle("the failure to be written down") { files().size == 1 && file().isFile && "FAILED" in text() }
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
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        val container = started()
        val window = InterruptedViewModel(container)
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
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val container = started()
        val screen = Job()
        requireNotNull(runBlocking { container.work.interrupted(screen) })
        assertFalse(waiting(container))
        screen.cancel()
        settle("the build to be let go") { waiting(container) }
    }

    /** Both the window and its build let go of the run (R11.13), the second possibly once the next window has it. */
    @Test
    fun aClosedWindowDoesntTakeABuildFromTheNext() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val container = started()
        val screen = Job()
        val id = requireNotNull(runBlocking { container.work.interrupted(screen) }).id
        screen.cancel()
        settle("the build to be let go") { waiting(container) }
        requireNotNull(runBlocking { container.work.interrupted(Job()) })
        container.work.release(id, job = null, screen)
        val followed = CompletableDeferred<Unit>()
        container.work.updateLater(id, job = null) { work -> work.also { followed.complete(Unit) } }
        settle("the next window's build") { followed.isCompleted }
    }

    /** Full storage: what is installed and can't be saved is kept, and yet doesn't come back in this process once it is closed. */
    @Test
    fun aClosedBuildStaysClosedWithFullStorage() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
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

    /** R5.3: the question about a backup comes once, whatever the user answered. */
    @Test
    fun anAnsweredReminderDoesntComeBackWithTheNextApp() = keystore {
        val settings = app.container.settings
        settings.askForBackup()
        assertTrue(settings.backupDue.value)
        settings.setBackupAnswered()
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        TestApps.installBuild(newRecord, 1)
        val container = started()
        assertEquals("a new app is in the list", new.profile, container.store.get("newapp")?.profile)
        val model = InterruptedViewModel(container)
        settle("nothing to be left to show") { model.showing.isCompleted }
        assertFalse(model.backupReminder.showing.value)
    }

    /** R5.3: the first app Shrimpl made may be one whose build it never saw end. */
    @Test
    fun theFirstAppAsksForABackupOfTheKey() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        TestApps.installBuild(newRecord, 1)
        val model = InterruptedViewModel(started())
        settle("the reminder") { model.backupReminder.showing.value }
        assertNull(model.build.state.value)
    }

    /** R11.13: an earlier build waits for the sheet of one that runs in the window, also while the window is made again. */
    @Test
    fun anEarlierBuildWaitsForTheWindowsSheet() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val model = InterruptedViewModel(started())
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
        val model = InterruptedViewModel(container)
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
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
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

    /** R5.3: Try again made the first app. The question stays until it is answered, also when Shrimpl ends before that. */
    @Test
    fun theBackupQuestionStaysUntilItIsAnswered() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val model = InterruptedViewModel(started())
        settle("the build to show") { model.build.state.value is BuildState.Failed }
        assertFalse(model.backupReminder.showing.value)
        // Robolectric fails every install through Android's own installer at once.
        ReflectionHelpers.setField(model.build, "override", backendWith(FakeInstaller { InstallResult.Success }))
        model.build.retry()
        settle("the app to be made") { model.build.state.value is BuildState.Done }
        assertTrue("after Try again", model.backupReminder.showing.value)

        fun asks(): Boolean {
            val next = InterruptedViewModel(started())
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
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        close(shown().first)
        val before = InterruptedViewModel(started())
        settle("the start to be over") { before.showing.isCompleted }
        assertFalse("there is no app yet", before.backupReminder.showing.value)
        TestApps.installBuild(newRecord, 1)
        val model = InterruptedViewModel(started())
        settle("the start to be over") { model.showing.isCompleted }
        assertTrue(model.backupReminder.showing.value)
    }
}
