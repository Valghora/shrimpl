package com.valghora.shrimpl.ui

import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.ui.common.BatchApp
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/**
 * One app's build runs as a batch of one (R3.4, R2.2): it ends like a single build, and Try again
 * after a failure builds that app again. Update all and Fix all (R2.4, R11.7) end with what became of every app, however
 * they end, and Try again builds the ones that aren't done. Builds play back through the test tags (R13.2): an app named
 * "fail …" fails.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BuildRetryTest {
    /** Its clock moves on only in [await], so the pace of the played-back builds takes no time. */
    private val clock = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(clock))

    @After
    fun tearDown() = scope.cancel()

    private fun BuildController.await(timeoutMs: Long = 10_000, done: (BuildState?) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done(state.value) && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            clock.advanceTimeBy(100)
            clock.runCurrent()
            // Files are read and written on other threads, which take real time.
            Thread.sleep(2)
        }
        assertTrue("state ${state.value}", done(state.value))
    }

    @Test
    fun tryAgainBuildsTheFailedAppAgain() {
        val build = BuildController(TestApps.app.container, scope)
        build.start(orders("fail Squoosh").single())
        build.await { it is BuildState.Failed }
        val failed = build.state.value as BuildState.Failed
        assertTrue("a single build's failure, not a batch summary", failed.message.orEmpty().contains("fail"))
        build.retry()
        build.await { it is BuildState.Running }
        build.await { it is BuildState.Failed }
    }

    private fun orders(vararg names: String) = names.map { name ->
        val record = TestApps.squoosh.let { it.copy(profile = it.profile.copy(name = name, appId = name.lowercase().filter(Char::isLetter))) }
        runBlocking { TestApps.app.container.store.save(record, emptyMap()) }
        BuildOrder.again(record)
    }

    private val BuildController.results get() = (state.value as BuildState.BatchDone).batch.apps.map { it.result }

    @Test
    fun tryAgainBuildsOnlyTheAppsThatArentDone() {
        val build = BuildController(TestApps.app.container, scope)
        val built = mutableListOf<String>()
        build.startAll(orders("update One", "fail Two", "update Three"))
        build.await { it is BuildState.BatchDone }
        assertEquals(listOf(true, false, true), build.results.map { it == BatchApp.Result.Done })
        scope.launch { build.state.filterIsInstance<BuildState.Running>().collect { built += it.name } }
        build.retry()
        build.await { it is BuildState.Running }
        val batch = (build.state.value as BuildState.Running).batch
        assertEquals("the list", listOf(BatchApp.Result.Done, BatchApp.Result.Building, BatchApp.Result.Done), batch?.apps?.map { it.result })
        build.await { it is BuildState.BatchDone }
        assertEquals(setOf("fail Two"), built.toSet())
    }

    @Test
    fun anInstallTurnedDownLeavesTheRestListedAsNotStarted() {
        val build = BuildController(TestApps.app.container, scope)
        build.startAll(orders("cancel One", "update Two"))
        build.await { it is BuildState.BatchDone }
        assertEquals(listOf(BatchApp.Result.Cancelled, BatchApp.Result.Waiting), build.results)
    }

    @Test
    fun cancelListsEveryAppAndTryAgainGoesOn() {
        val build = BuildController(TestApps.app.container, scope)
        build.startAll(orders("update One", "wait Two", "update Three"))
        build.await { it is BuildState.Running && it.waitingForUser }
        build.cancel()
        build.await { it is BuildState.BatchDone }
        assertEquals(listOf(BatchApp.Result.Done, BatchApp.Result.Cancelled, BatchApp.Result.Waiting), build.results)
        build.retry()
        build.await { it is BuildState.Running }
        assertEquals("wait Two", (build.state.value as BuildState.Running).name)
        build.cancel()
        build.dismiss()
        build.await { it == null }
    }

    /** R6.3: cancelled where Android's permission is missing, it lists the apps only when something came of one. */
    @Test
    fun cancelAtThePermissionListsWhatIsDone() {
        val build = BuildController(TestApps.app.container, scope)
        build.startAll(orders("update One", "unknown-sources Two"))
        build.await { it == BuildState.NeedsUnknownSources }
        build.cancel()
        assertEquals(listOf(BatchApp.Result.Done, BatchApp.Result.Waiting), build.results)
        build.dismiss()
        build.startAll(orders("unknown-sources One", "update Two"))
        build.await { it == BuildState.NeedsUnknownSources }
        build.cancel()
        assertEquals(null, build.state.value)
    }

    /** R11.7: the uninstall of a Fix is done, so trying again only builds. */
    @Test
    fun tryAgainAfterAFixDoesntUninstallAgain() {
        val build = BuildController(TestApps.app.container, scope)
        build.startFix(orders("fail One", "fail Two"))
        build.await { it is BuildState.Running && it.uninstalling == true }
        build.await { it is BuildState.BatchDone }
        build.retry()
        build.await { it is BuildState.Running }
        val running = build.state.value as BuildState.Running
        assertEquals(null, running.uninstalling)
        assertEquals("it is a Fix all still", true, running.batch?.fixing)
        build.cancel()
    }
}
