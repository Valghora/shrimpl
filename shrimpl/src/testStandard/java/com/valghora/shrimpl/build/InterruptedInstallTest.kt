package com.valghora.shrimpl.build

import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.installBuild
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import com.valghora.shrimpl.ui.signedWithKey
import java.io.File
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** docs/SHRIMPL_SPEC.md R11.13: an install that Android goes on with, or has finished, after the process or the build that asked for it has ended. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InterruptedInstallTest : InterruptedBuilds() {
    /** Android finished the install without Shrimpl: the app is in the list before any screen opens, and nothing is said. */
    @Test
    fun anAppInstalledWithoutShrimplIsListed() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) {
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

    /** R11.14: with one key, a build of another Shrimpl's can have the same number. It isn't this one's, whose settings it doesn't have. */
    @Test
    fun anotherShrimplsBuildIsntThisOnes() = keystore {
        ends(listOf(camera(TestApps.example))) { it.next(0) }
        TestApps.installApk(TestApps.example.profile, number = 2, builder = "com.valghora.shrimpl.play", signer = TestApps.signedWithKey())
        assertEquals(listed(TestApps.example), started().store.get("example"))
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

    /** R6.5: a build that was cancelled during its install says nothing more, and is listed if Android installed it after all. */
    @Test
    fun anInstallThatFinishesAfterCancelIsListed() = keystore {
        val build = controller(app.container)
        val installing = CompletableDeferred<Unit>()
        build.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER), FakeInstaller { installing.complete(Unit); awaitCancellation() })
        runBlocking { withTimeout(LIMIT_MS) { installing.await() } }
        build.cancel()
        settle("the build to end") { build.state.value == null }
        assertNull(app.container.store.get("newapp"))
        TestApps.installBuild(newRecord, 1)
        // The end of the build is written down a moment after it shows.
        settle("the app to be listed") { app.container.store.get("newapp") != null || started().store.get("newapp") != null }
        assertNull(shown().second)
    }

    /** An app that is installed and can't be saved to the list, as when storage is full, is saved to it later. */
    @Test
    fun anInstalledAppWaitsForItsRecord() = keystore {
        val build = controller(app.container)
        val installing = CompletableDeferred<Unit>()
        build.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER), FakeInstaller { installing.complete(Unit); awaitCancellation() })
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
        build.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER), FakeInstaller { InstallResult.Failure("Shevery stopped", methodUnavailable = true) })
        settle("the build to fail") { build.state.value is BuildState.Failed }
        close(build)
        TestApps.installBuild(newRecord, 1)
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.fromParts("package", newRecord.packageName, null)))
        settle("the app to be listed") { app.container.store.get("newapp") != null }
        settle("nothing to be left") { files().isEmpty() }
    }

    /** Everything a build was in the middle of installing: Android has it, and [active] says whether the user has agreed. */
    private fun endsInstalling(active: Boolean): Int {
        val session = handedToAndroid(newRecord, active)
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) {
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
        val model = InterruptedViewModel(container)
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
        val model = InterruptedViewModel(container)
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
            build.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))
            settle("the session to be written down") { files().size == 1 && file().isFile && "\"session\":" in text() }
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
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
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

    /** R11.13: Shizuku and Root go on with an install after Cancel, so the cancel is written down before they have ended. */
    @Test
    fun aCancelIsWrittenDownWhileTheInstallerGoesOn() = keystore {
        val build = controller(app.container)
        val installing = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        build.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER), FakeInstaller {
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

    /** R11.13: finding out what became of an earlier build can take seconds, which a new one doesn't wait for. */
    @Test
    fun aNewBuildDoesntWaitForAnEarlierOne() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val session = handedToAndroid(newRecord, active = false)
        val container = started()
        val looking = CoroutineScope(Dispatchers.Default).async { container.work.interrupted(Job()) }
        settle("the build to be found") { !waiting(container) }
        val app = SavedApp("example", "Example", TestApps.example.packageName, listed = true)
        runBlocking { container.work.begin(SavedWork("next", startedAt = 2, alone = true, fixing = false, apps = listOf(app)), emptyMap()) }
        assertEquals("it was still looking", session, installer.getSessionInfo(session)?.sessionId)
        assertEquals("New", runBlocking { withTimeout(LIMIT_MS) { looking.await() } }?.apps?.single()?.name)
    }

    /** R11.7: the user approved the uninstall as Shrimpl ended, and Android takes a moment for it. */
    @Test
    fun anUninstallThatWasJustApprovedIsWaitedFor() = keystore {
        ends(listOf(BuildOrder.again(listed(TestApps.example))), fix = true) { it.next(0) }
        val container = started()
        val model = InterruptedViewModel(container)
        settle("the build to be found") { !waiting(container) }
        pass(500) { assertNull(model.build.state.value) }
        packages.removePackage(TestApps.example.packageName)
        settle("the build to show") { model.build.state.value != null }
        assertEquals(BuildState.Failed(null, uninstalled = true, name = "Example", interrupted = true), model.build.state.value)
    }
}
