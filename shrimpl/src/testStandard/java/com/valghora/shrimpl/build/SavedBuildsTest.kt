package com.valghora.shrimpl.build

import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.installBuild
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** docs/SHRIMPL_SPEC.md R11.13: what is written down of a build, and what Shrimpl makes of it once its process has ended. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SavedBuildsTest : InterruptedBuilds() {
    /** Every step up to the install: the app isn't installed, so its build failed, and nothing of it is lost. */
    @Test
    fun aNewAppInterruptedBeforeItsInstallCanBeBuiltAgain() = keystore {
        val steps = listOf<suspend (WorkObserver) -> Unit>({}) + BuildStage.entries.map { stage -> { it: WorkObserver -> it.building(0, stage) } }
        for ((i, step) in steps.withIndex()) {
            ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) {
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
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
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

    /** R6.5: a process that ends before Android's last word on a cancelled install makes no failure of it. */
    @Test
    fun aBuildThatIsBeingCancelledDoesntComeBack() = keystore {
        val ending = Ending(app.container.backends.builder!!, cancels = true) { it.next(0) }
        val build = controller(app.container)
        build.start(BuildOrder.create(new, backend = BackendRef.APK_BUILDER), ending)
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

    /** R11.13: the picture and the settings are there before the app's turn comes. */
    @Test
    fun aBuildIsWrittenDownBeforeItsTurn() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) {}
        val container = started()
        val work = requireNotNull(runBlocking { container.work.interrupted(Job()) })
        assertEquals(new.profile, work.apps.single().build?.profile)
        assertArrayEquals(picture, runBlocking { container.work.imagesOf(work) }.getValue("newapp")["icon-image"])
    }

    /** What no build can be made of is deleted rather than kept for good; what another version wrote is kept for a while. */
    @Test
    fun savedBuildsThatCantBeReadAreDeleted() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val folder = File(app.noBackupFilesDir, "work/${files().single()}")
        File(folder, "work.json").writeText(text().take(100))
        File(app.noBackupFilesDir, "work/without").mkdirs()
        val later = File(app.noBackupFilesDir, "work/later/work.json").apply { parentFile?.mkdirs() }
        later.writeText("""{"kind":"of a later version"}""")
        started()
        assertEquals(listOf("later"), files())
        later.setLastModified(System.currentTimeMillis() - 31L * 24 * 60 * 60_000)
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
            ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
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

    /** Android says the same of a file that is missing and of one it can't open now, as when too many are open: the build is still there. */
    @Test
    fun aSavedBuildThatCantBeOpenedNowIsKept() = keystore {
        ends(listOf(BuildOrder.create(new, backend = BackendRef.APK_BUILDER))) { it.next(0) }
        val saved = text()
        // A folder in the place of the file, which can't be opened as one.
        assertTrue(file().delete() && file().mkdir())
        started()
        assertEquals(1, files().size)
        assertTrue(file().delete())
        file().writeText(saved)
        assertEquals(BuildState.Failed(null, name = "New", interrupted = true), shown().second)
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
}
