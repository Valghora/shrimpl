package com.valghora.shrimpl.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.KeyEvent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivity
import org.robolectric.shadows.ShadowLooper

/**
 * Searching a site on the local network (docs/SHRIMPL_SPEC.md R3.2, R9.4): Android's permission is asked for first,
 * for such a site only, and without it the search says what to allow. The clock is paused, since a focused text
 * field never lets Compose go idle.
 */
@RunWith(RobolectricTestRunner::class)
class CreateLocalNetworkTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ShrimplActivity>

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        TestApps.save()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
        compose.mainClock.autoAdvance = false
        compose.onNode(hasClickAction() and hasText(string(R.string.action_new_web_app))).requestFocus()
        settle()
        enter()
        await("the configuration page") { shown(R.string.create_url_intro) }
    }

    @After
    fun tearDown() = scenario.close()

    @Test
    fun aRefusalEndsTheSearchAndSaysWhatToAllow() {
        search("192.168.1.10")
        await("Android to be asked") { request() != null }
        assertEquals(listOf(Manifest.permission.ACCESS_LOCAL_NETWORK), request()?.requestedPermissions?.toList())
        assertTrue("the search waits for the answer", shown(R.string.search_running))
        refuse()
        await("the search to fail") { shown(R.string.search_failed) }
        assertTrue("the message says what to allow", shown(R.string.search_local_network))
    }

    @Test
    fun aRetryAsksAgain() {
        search("192.168.1.10")
        await("Android to be asked") { request() != null }
        val first = request()
        refuse()
        await("the search to fail") { shown(R.string.search_failed) }
        compose.onNode(hasSetTextAction()).requestFocus()
        settle()
        enter()
        await("Android to be asked again") { request() !== first }
    }

    @Test
    fun aSiteElsewhereAsksNothing() {
        // The device itself: nothing listens there, so the search fails at once.
        search("127.0.0.1:1")
        await("the search to fail") { shown(R.string.search_failed) }
        assertNull("Android was asked", request())
    }

    private fun search(address: String) {
        compose.onNode(hasSetTextAction()).performTextReplacement(address)
        settle()
        enter()
    }

    private fun request(): ShadowActivity.PermissionsRequest? {
        var request: ShadowActivity.PermissionsRequest? = null
        scenario.onActivity { request = shadowOf(it).lastRequestedPermission }
        return request
    }

    private fun refuse() {
        val asked = checkNotNull(request())
        scenario.onActivity {
            it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        }
    }

    private fun shown(text: Int) = compose.onAllNodes(hasText(string(text))).fetchSemanticsNodes().isNotEmpty()

    private fun settle() {
        ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(FRAME_MS)
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < end)
            settle()
        }
    }

    private fun enter() {
        scenario.onActivity { activity ->
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        repeat(5) { settle() }
    }

    private companion object {
        const val FRAME_MS = 100L
    }
}
