package com.valghora.shrimpl.webapp

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.SiteActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A site on the local network (docs/TEMPLATE_SPEC.md T6.24). The other device is the emulator's host, at 10.0.2.2,
 * whose adb server listens on port 5037 and speaks no TLS: once Android lets the app through, the page's error is a
 * closed connection instead of a missing permission.
 *
 * One test, since a granted permission can't be taken back without ending the test process.
 */
@RunWith(AndroidJUnit4::class)
class LocalNetworkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theAppAsksForTheNetworkExplainsAfterARefusalAndLoadsThePageAgain() =
        withProfile(WebApp.profile.copy(startUrl = "https://10.0.2.2:5037/")) {
            // A fresh launch asks for notifications first (T7.5), unless an earlier test was allowed them.
            val asksForNotifications =
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                if (asksForNotifications) assertTrue("Android didn't ask for notifications", answerPermissionPrompt("^allow$"))
                assertTrue("Android didn't ask for the local network", answerPermissionPrompt("^don.t allow$", 20_000))
                val off = context.getString(R.string.site_permission_off_local_network)
                assertTrue("no message said the local network is off", awaitText(off))
                val page = PageDriver(scenario)
                page.awaitJs("$ERROR.includes('$BLOCKED')", "the page's own error to stay")

                page.reload()
                assertTrue("the app didn't explain first", awaitText(context.getString(R.string.site_permission_title_local_network)))
                tapText(context.getString(R.string.site_action_continue))
                assertTrue("Android didn't ask again after Continue", answerPermissionPrompt("^allow$"))
                page.awaitJs("$ERROR.includes('ERR_') && !$ERROR.includes('$BLOCKED')", "the page to load again and reach the device", 30_000)

                page.reload()
                assertFalse("Android asked again though it is allowed", answerPermissionPrompt("^allow$", 3_000))

                // The same error again, though the network is allowed: the app loaded the page again once, and leaves it now.
                page.js("window.stays = true")
                scenario.onActivity { activity ->
                    SiteActivity::class.java.getDeclaredMethod("askForLocalNetwork", Uri::class.java).apply { isAccessible = true }
                        .invoke(activity, "https://10.0.2.2:5037/".toUri())
                }
                Thread.sleep(3_000)
                assertEquals("the page loaded again", "true", page.js("window.stays === true"))
            }
        }

    private companion object {
        /** The text of WebView's own error page. */
        const val ERROR = "document.body.innerText"
        const val BLOCKED = "ERR_LOCAL_NETWORK_PERMISSION_MISSING"
    }
}
