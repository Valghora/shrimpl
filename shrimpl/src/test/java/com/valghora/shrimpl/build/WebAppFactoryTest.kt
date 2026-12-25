package com.valghora.shrimpl.build

import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.ui.TestApps
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class WebAppFactoryTest {
    private val container get() = TestApps.app.container
    private val example get() = container.store.get(TestApps.example.appId)

    /** Builds Example with camera access, saved with [before]'s settings, while [work] happens. */
    private fun rebuild(before: WebAppRecord = TestApps.example, result: InstallResult = InstallResult.Success, work: suspend () -> Unit): BuildOutcome =
        FakeKeystore.use {
            runBlocking {
                container.store.save(before, emptyMap())
                val profile = before.profile.copy(allowCamera = true)
                container.factory.build(BuildRequest(profile, before.iconOptions, emptyMap(), existing = before), FakeInstaller { _ -> work(); result }) {}
            }
        }

    /** Dark mode turned on, as the app's own call saves it (R11.9). */
    private suspend fun darkMode() {
        container.store.update(TestApps.example.appId) { it.copy(profile = it.profile.copy(darkMode = DarkMode.DARK)) }
    }

    @Test
    fun aSettingChangedInTheAppWhileItIsRebuiltStays() {
        val outcome = rebuild { darkMode() }
        assertTrue("$outcome", outcome is BuildOutcome.Installed)
        assertEquals(example, (outcome as BuildOutcome.Installed).record)
        assertEquals("the app's change", DarkMode.DARK, example?.profile?.darkMode)
        assertEquals("the rebuild's", true, example?.profile?.allowCamera)
        assertEquals(TestApps.example.nextBuildNumber, example?.buildNumber)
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
        assertTrue("$outcome", outcome is BuildOutcome.Failed)
        assertEquals(TestApps.example.copy(profile = TestApps.example.profile.copy(darkMode = DarkMode.DARK)), example)
    }

    @Test
    fun anAppRemovedFromTheListWhileItIsRebuiltIsListedAgain() {
        rebuild { container.store.delete(TestApps.example.appId) }
        assertEquals(true, example?.profile?.allowCamera)
    }

    @Test
    fun aNewAppIsSavedOnceInstalled() {
        val profile = TestApps.squoosh.profile
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('S'))
        FakeKeystore.use {
            runBlocking {
                container.factory.build(BuildRequest(profile, icons, emptyMap(), existing = null), FakeInstaller { _ ->
                    assertNull("saved before it was installed", container.store.get(profile.appId))
                    InstallResult.Success
                }) {}
            }
        }
        assertEquals(profile, container.store.get(profile.appId)?.profile)
    }
}
