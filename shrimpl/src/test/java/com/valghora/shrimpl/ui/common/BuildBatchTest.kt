package com.valghora.shrimpl.ui.common

import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.build.FakeInstaller
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.ui.TestApps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Several apps built one after another, as Update all (R2.4) and a restore with Rebuild do (R11.12). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BuildBatchTest {
    private val container get() = TestApps.app.container

    private fun request(record: WebAppRecord) =
        BuildRequest(record.profile.copy(allowCamera = true), record.iconOptions, newImages = emptyMap(), existing = record)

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
                build.startAll(records.map(::request), FakeInstaller { apk -> if (apk.startsWith("example")) InstallResult.Failure("no") else InstallResult.Success })
                withTimeout(60_000) { build.state.filterIsInstance<BuildState.BatchDone>().first() }
            }
        }
        scope.cancel()
        assertEquals(listOf("Squoosh"), done.updated)
        assertEquals(listOf("Example" to "no"), done.failed)
        assertEquals("the app that failed", records.first(), container.store.get("example"))
        val built = container.store.get("squoosh")
        assertEquals(true, built?.profile?.allowCamera)
        assertEquals("nothing waits any more", null, built?.waiting)
    }
}
