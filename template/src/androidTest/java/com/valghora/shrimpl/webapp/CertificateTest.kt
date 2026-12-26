package com.valghora.shrimpl.webapp

import android.Manifest
import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A site whose certificate no authority signed (docs/TEMPLATE_SPEC.md T6.25). */
@RunWith(AndroidJUnit4::class)
class CertificateTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var sites: SelfSignedSites

    @Before
    fun setUp() {
        // The app's first question on a launch otherwise (T7.5).
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        SessionPrefs(context).optionsHintSeen = true
        forgetAccepted()
        sites = SelfSignedSites()
    }

    @After
    fun tearDown() {
        if (::sites.isInitialized) sites.close()
        forgetAccepted()
    }

    @Test
    fun aRouterAsksOnceThenAgainWhenItsCertificateChanges() {
        open("https://192.168.7.7/") { page ->
            assertTrue("no question", awaitText(question("192.168.7.7"), 30_000))
            assertTrue("it doesn't say why", shows(R.string.certificate_explain))
            keepPicture("question")
            tapText(context.getString(R.string.action_continue))
            page.awaitJs(SITE_SHOWS, "the site after Continue", 30_000)
        }
        open("https://192.168.7.7/") { page ->
            page.awaitJs(SITE_SHOWS, "the site without a question", 30_000)
            assertFalse("it asked again", shows(R.string.action_continue))
        }
        sites.newCertificate()
        open("https://192.168.7.7/") { page ->
            assertTrue("no question about the new certificate", awaitText(question("192.168.7.7"), 30_000))
            assertTrue("it doesn't say that the certificate changed", shows(R.string.certificate_explain_changed))
            keepPicture("changed")
            tapText(context.getString(R.string.action_continue))
            page.awaitJs(SITE_SHOWS, "the site with its new certificate", 30_000)
        }
    }

    @Test
    fun cancelLeavesTheSiteClosedAndTryAgainAsksAgain() = withDeviceTheme(dark = true) {
        // Long enough to need more than one line, all of which shows.
        val host = "diskstation-in-the-basement.with-a-long-name.home.arpa"
        val declined = context.getString(R.string.certificate_declined, host)
        open("https://$host/") { page ->
            assertTrue("no question", awaitText(question(host), 30_000))
            keepPicture("long-name-dark")
            tapText(context.getString(R.string.action_cancel))
            assertTrue("no message", awaitText(declined))
            keepPicture("declined-dark")
            assertFalse("the site opened", page.jsOrNull(SITE_SHOWS, 3_000) == "true")

            tapText(context.getString(R.string.action_try_again))
            assertTrue("Try again didn't ask", awaitText(question(host), 30_000))
            tapText(context.getString(R.string.action_cancel))
            assertTrue("no message the second time", awaitText(declined))

            // Reloading, as F5 does, opens it too, as there is no page to load again.
            scenario.onActivity { activity ->
                MainActivity::class.java.getDeclaredMethod("reload").apply { isAccessible = true }.invoke(activity)
            }
            assertTrue("reloading didn't ask", awaitText(question(host), 30_000))
            tapText(context.getString(R.string.action_continue))
            page.awaitJs(SITE_SHOWS, "the site after Continue", 30_000)
            assertTrue("the message about it stayed", device.wait(Until.gone(By.text(declined)), 5_000))
        }
    }

    @Test
    fun aSiteOnTheInternetStaysBlockedAndSaysWhy() {
        val invalid = context.getString(R.string.certificate_invalid)
        open("https://example.com/") { page ->
            assertTrue("no message", awaitText(invalid, 30_000))
            assertFalse("it asked", shows(R.string.action_continue))
            assertTrue("no Try again", shows(R.string.action_try_again))
            keepPicture("blocked")
            // Longer than a message with a button that goes by itself.
            Thread.sleep(12_000)
            assertTrue("the error went by itself", shows(R.string.certificate_invalid))
            assertFalse("the site opened", page.jsOrNull(SITE_SHOWS, 3_000) == "true")
            tapText(context.getString(R.string.action_dismiss))
            assertTrue("Dismiss left the message", device.wait(Until.gone(By.text(invalid)), 5_000))
        }
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun open(url: String, body: (PageDriver) -> Unit) = withProfile(WebApp.profile.copy(startUrl = url)) {
        ActivityScenario.launch(MainActivity::class.java).use {
            scenario = it
            runCatching { body(PageDriver(it)) }.onFailure { keepPicture("failed-${System.currentTimeMillis()}") }.getOrThrow()
        }
    }

    private fun question(host: String) = context.getString(R.string.certificate_title, host)

    private fun shows(@StringRes text: Int) = device.hasObject(By.text(context.getString(text)))

    /** Keeps the screen for whoever reads the run, passed or not (scripts/collect_emulator_artifacts.sh). */
    private fun keepPicture(name: String) {
        device.waitForIdle()
        device.executeShellCommand("mkdir -p /data/local/tmp/evidence")
        device.executeShellCommand("screencap -p /data/local/tmp/evidence/certificate-$name.png")
    }

    private fun forgetAccepted() {
        val prefs = context.getSharedPreferences("${WebApp.profile.appId}_session", Context.MODE_PRIVATE)
        prefs.edit { prefs.all.keys.filter { it.startsWith("certificate_") }.forEach(::remove) }
    }

    private companion object {
        const val SITE_SHOWS = "document.getElementById('site') !== null"
    }
}
