package com.valghora.shrimpl.ui

import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/**
 * One app's build runs as a batch of one (R3.4, R2.2): it ends like a single build, and Try again
 * after a failure builds that app again. Builds play back through the test tags (R13.2): an app named
 * "fail …" fails.
 */
@RunWith(RobolectricTestRunner::class)
class BuildRetryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun tearDown() = scope.cancel()

    private fun BuildController.await(timeoutMs: Long = 10_000, done: (BuildState?) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done(state.value) && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue("state ${state.value}", done(state.value))
    }

    @Test
    fun tryAgainBuildsTheFailedAppAgain() {
        val record = TestApps.squoosh.let { it.copy(profile = it.profile.copy(name = "fail Squoosh")) }
        val build = BuildController(TestApps.app.container, scope)
        build.start(BuildRequest(record.profile, record.iconOptions, newImages = emptyMap(), existing = record))
        build.await { it is BuildState.Failed }
        val failed = build.state.value as BuildState.Failed
        assertTrue("a single build's failure, not a batch summary", failed.message.contains("fail"))
        build.retry()
        build.await { it is BuildState.Running }
        build.await { it is BuildState.Failed }
    }
}
