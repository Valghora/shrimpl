package com.valghora.shrimpl.webapp

import android.app.Notification
import android.app.NotificationManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Stay connected and what a page sees when the app is hidden and shown again (T8.2, T8.4, T8.5). */
@RunWith(AndroidJUnit4::class)
class StayConnectedTest {

    /** T8.5: the service runs in the foreground while the window is open, hidden too, and stops when it closes. */
    @Test
    fun stayConnectedKeepsTheServiceWhileTheWindowIsOpen() {
        withProfile(WebApp.profile.copy(stayConnected = true)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                awaitForeground(true, "the service to start with the window")
                val posted = awaitNotification()
                assertEquals("its notification's text", context.getString(R.string.notification_connected), posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
                assertNull("its notification has a title", posted.extras.getCharSequence(Notification.EXTRA_TITLE))
                assertTrue("its notification has buttons", posted.actions.isNullOrEmpty())
                page.js("window.ticks = 0; setInterval(() => window.ticks++, 50); 0")
                scenario.moveToState(Lifecycle.State.CREATED)
                assertTrue("the service stopped while the window was hidden", ConnectionService.inForeground)
                // T8.2: the page is told it is hidden, so a site can mark the user away.
                page.awaitJs("document.visibilityState == 'hidden'", "the page to know it is hidden", 5_000)
                val hidden = page.js("window.ticks").toDouble()
                page.awaitJs("window.ticks > ${hidden + 2}", "the page's timers to run while hidden", 10_000)
                scenario.moveToState(Lifecycle.State.RESUMED)
            }
            awaitForeground(false, "the service to stop with the last window")
        }
    }

    /** T8.5: without Stay connected the service never starts. */
    @Test
    fun withoutStayConnectedNoServiceStarts() {
        withProfile(WebApp.profile.copy(stayConnected = false)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                PageDriver(scenario).loadTestPage()
                scenario.moveToState(Lifecycle.State.CREATED)
                assertFalse(ConnectionService.inForeground)
            }
        }
    }

    /** T8.4: a page shown again gets the online and focus events, so a site checks its connection at once. */
    @Test
    fun aPageShownAgainGetsTheWakeEvents() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            val page = PageDriver(scenario).also { it.loadTestPage() }
            page.js("window.onlines = 0; addEventListener('online', () => window.onlines++); 0")
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            page.awaitJs("window.onlines == 1", "the online event after the app was shown", 5_000)
            assertEquals("only once", "1", page.js("window.onlines"))
        }
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Stay connected's notification, which Android may post up to 10 s after the start. */
    private fun awaitNotification(): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) {
            manager.activeNotifications.firstOrNull { it.notification.channelId == "connection" }?.let { posted ->
                return posted.notification
            }
            Thread.sleep(200)
        }
        throw AssertionError("Stay connected's notification wasn't posted")
    }

    private fun awaitForeground(expected: Boolean, what: String) {
        val end = System.currentTimeMillis() + 5_000
        while (ConnectionService.inForeground != expected && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals("timed out waiting for $what", expected, ConnectionService.inForeground)
    }
}
