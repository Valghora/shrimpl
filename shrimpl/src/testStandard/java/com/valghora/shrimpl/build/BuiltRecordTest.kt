package com.valghora.shrimpl.build

import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.withKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

/**
 * Web apps built and signed for real, with an installer that only says how it went: what the record holds after
 * (R11.3, R11.9).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BuiltRecordTest {
    private val container get() = TestApps.app.container
    private val example get() = container.store.get(TestApps.example.appId)

    /** How the build of [order] with [installer] ends. */
    private fun build(order: BuildOrder, installer: FakeInstaller): BuildState = TestApps.withKey {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default + Job())
            val build = BuildController(container, scope)
            build.start(order, installer)
            val end = withTimeout(60_000) { build.state.first { it != null && it !is BuildState.Running } }
            scope.cancel()
            requireNotNull(end)
        }
    }

    /** Builds Example with camera access, saved with [before]'s settings, while [work] happens. */
    private fun rebuild(before: WebAppRecord = TestApps.example, result: InstallResult = InstallResult.Success, work: suspend () -> Unit): BuildState {
        runBlocking { container.store.save(before, emptyMap()) }
        return build(BuildOrder.again(before) { BuildRequest(it.profile.copy(allowCamera = true), it.iconOptions, emptyMap(), existing = it) }, FakeInstaller { _ -> work(); result })
    }

    /** Dark mode turned on, as the app's own call saves it (R11.9). */
    private suspend fun darkMode() {
        container.store.update(TestApps.example.appId) { it.copy(profile = it.profile.copy(darkMode = DarkMode.DARK)) }
    }

    @Test
    fun aSettingChangedInTheAppWhileItIsRebuiltStays() {
        val outcome = rebuild { darkMode() }
        assertTrue("$outcome", outcome is BuildState.Done)
        assertEquals(example, (outcome as BuildState.Done).record)
        assertEquals("the app's change", DarkMode.DARK, example?.profile?.darkMode)
        assertEquals("the rebuild's", true, example?.profile?.allowCamera)
        assertEquals(TestApps.example.buildNumber + 1, example?.buildNumber)
    }

    @Test
    fun whatWaitsForARebuildStaysUnlessTheBuildHasIt() {
        rebuild { container.store.update(TestApps.example.appId) { it.copy(waiting = RebuildChanges(name = "Later", allowCamera = true)) } }
        assertEquals(RebuildChanges(name = "Later"), example?.waiting)
    }

    /** R11.3: a failed install changes nothing, so what the app changed meanwhile is all that changed. */
    @Test
    fun aFailedInstallKeepsTheRecordAsTheAppLeftIt() {
        val outcome = rebuild(result = InstallResult.Failure("no")) { darkMode() }
        assertTrue("$outcome", outcome is BuildState.Failed)
        assertEquals(TestApps.example.copy(profile = TestApps.example.profile.copy(darkMode = DarkMode.DARK)), example)
    }

    @Test
    fun anAppRemovedFromTheListWhileItIsRebuiltIsListedAgain() {
        rebuild { container.store.delete(TestApps.example.appId) }
        assertEquals(true, example?.profile?.allowCamera)
    }

    /** R5.3: the first build of an app a restore added is as much a reason to back up the key as a new app's. */
    @Test
    fun theFirstBuildOfAnAppAsksForABackupOfTheKey() {
        rebuild { }
        assertFalse("an app built before", container.settings.backupDue.value)
        rebuild(TestApps.example.copy(signerFingerprint = "", buildNumber = 0)) { }
        assertTrue(container.settings.backupDue.value)
    }

    @Test
    fun aNewAppIsSavedOnceInstalled() {
        val profile = TestApps.squoosh.profile
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('S'))
        var early: WebAppRecord? = null
        val installer = FakeInstaller { _ ->
            early = container.store.get(profile.appId)
            InstallResult.Success
        }
        build(BuildOrder.create(BuildRequest(profile, icons, emptyMap(), existing = null), backend = BackendRef.APK_BUILDER), installer)
        assertNull("saved before it was installed", early)
        assertEquals(profile, container.store.get(profile.appId)?.profile)
    }
}
