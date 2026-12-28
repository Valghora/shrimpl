package com.valghora.shrimpl.webapp

import android.Manifest
import android.content.Context
import android.graphics.Color
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.SiteActivity
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.assertEquals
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
            assertTrue("it doesn't say why", shows(R.string.site_certificate_explain))
            keepPicture("question")
            tapText(context.getString(R.string.site_action_continue))
            page.awaitJs(SITE_SHOWS, "the site after Continue", 30_000)
        }
        open("https://192.168.7.7/") { page ->
            page.awaitJs(SITE_SHOWS, "the site without a question", 30_000)
            assertFalse("it asked again", shows(R.string.site_action_continue))
        }
        sites.newCertificate()
        open("https://192.168.7.7/") { page ->
            assertTrue("no question about the new certificate", awaitText(question("192.168.7.7"), 30_000))
            assertTrue("it doesn't say that the certificate changed", shows(R.string.site_certificate_explain_changed))
            keepPicture("changed")
            tapText(context.getString(R.string.site_action_continue))
            page.awaitJs(SITE_SHOWS, "the site with its new certificate", 30_000)
        }
    }

    @Test
    fun cancelLeavesTheSiteClosedAndTryAgainAsksAgain() = withDeviceTheme(dark = true) {
        // Long enough to need more than one line, all of which shows.
        val host = "diskstation-in-the-basement.with-a-long-name.home.arpa"
        val declined = context.getString(R.string.site_certificate_declined, host)
        open("https://$host/") { page ->
            assertTrue("no question", awaitText(question(host), 30_000))
            keepPicture("long-name-dark")
            tapText(context.getString(R.string.site_action_cancel))
            assertTrue("no message", awaitText(declined))
            keepPicture("declined-dark")
            assertTrue("the empty page is light under a dark theme", luminanceBehindThePage() < 0.2f)
            assertFalse("the site opened", page.jsOrNull(SITE_SHOWS, 3_000) == "true")

            tapText(context.getString(R.string.site_action_try_again))
            assertTrue("Try again didn't ask", awaitText(question(host), 30_000))
            tapText(context.getString(R.string.site_action_cancel))
            assertTrue("no message the second time", awaitText(declined))

            // Reloading, as F5 does, opens it too, as there is no page to load again.
            scenario.onActivity { activity ->
                SiteActivity::class.java.getDeclaredMethod("reload").apply { isAccessible = true }.invoke(activity)
            }
            assertTrue("reloading didn't ask", awaitText(question(host), 30_000))
            tapText(context.getString(R.string.site_action_continue))
            page.awaitJs(SITE_SHOWS, "the site after Continue", 30_000)
            assertTrue("the message about it stayed", device.wait(Until.gone(By.text(declined)), 5_000))
        }
    }

    @Test
    fun aSiteOnTheInternetStaysBlockedAndSaysWhy() {
        val invalid = context.getString(R.string.site_certificate_invalid)
        // A name no other test opens: a page the app has in its cache shows without asking the site.
        open("https://certificate.example.com/") { page ->
            assertTrue("no message", awaitText(invalid, 30_000))
            assertFalse("it asked", shows(R.string.site_action_continue))
            assertTrue("no Try again", shows(R.string.site_action_try_again))
            keepPicture("blocked")
            // Longer than a message with a button that goes by itself.
            Thread.sleep(12_000)
            assertTrue("the error went by itself", shows(R.string.site_certificate_invalid))
            assertFalse("the site opened", page.jsOrNull(SITE_SHOWS, 3_000) == "true")
            tapText(context.getString(R.string.site_action_dismiss))
            assertTrue("Dismiss left the message", device.wait(Until.gone(By.text(invalid)), 5_000))
        }
    }

    @Test
    fun whatAPageLoadsNeverAsks() = open("https://192.168.7.7/") { page ->
        continueTo(page)
        val certificate = sites.ownCertificate("10.9.8.7:443")
        assertEquals("a picture from another host", "failed", page.picture("https://10.9.8.7/a.svg"))
        assertNothingSaid()

        // An answer without content never shows a page, as a download doesn't, and its host is still this page's.
        sites.ownCertificate("192.168.7.7:8443")
        page.js("location.href = '${SelfSignedSites.NOTHING}'; 0")
        awaitUntil("the answer without content") { SelfSignedSites.NOTHING in sites.asked }
        assertEquals("a picture from another port", "failed", page.picture("https://192.168.7.7:8443/a.svg"))
        assertNothingSaid()

        SessionPrefs(context).acceptCertificate("10.9.8.7:443", MessageDigest.getInstance("SHA-256").digest(certificate.encoded).toHexString())
        assertEquals("a picture from a host the user continued to", "shown", page.picture("https://10.9.8.7/b.svg"))
    }

    @Test
    fun aPopupNeverAsks() = open("https://192.168.7.7/") { page ->
        continueTo(page)
        sites.ownCertificate("192.168.7.7:8443")
        page.js("window.__popup = window.open('https://192.168.7.7:8443/'); 0")
        awaitUntil("the popup to connect") { "192.168.7.7:8443" in sites.asked }
        assertNothingSaid()
        page.js("window.__popup.close(); 0")
    }

    @Test
    fun theQuestionGoesWhenThePageUnderItOpensAnother() = open("https://192.168.7.7/") { page ->
        continueTo(page)
        sites.ownCertificate("192.168.7.7:8443")
        page.js("location.href = 'https://192.168.7.7:8443/'; 0")
        assertTrue("no question", awaitText(question("192.168.7.7"), 30_000))
        page.js("location.href = '/second'; 0")
        page.awaitJs("location.pathname === '/second' && $SITE_SHOWS", "the page that opened instead", 30_000)
        assertNothingSaid()
    }

    private fun continueTo(page: PageDriver) {
        assertTrue("no question", awaitText(question("192.168.7.7"), 30_000))
        tapText(context.getString(R.string.site_action_continue))
        page.awaitJs(SITE_SHOWS, "the site after Continue", 30_000)
    }

    /** Whether the page gets to show the picture at [url]. */
    private fun PageDriver.picture(url: String): String {
        js("window.__picture = ''; { const i = new Image(); i.onload = () => __picture = 'shown'; i.onerror = () => __picture = 'failed'; i.src = '$url'; } 0")
        awaitJs("__picture !== ''", "an answer about $url", 30_000)
        return js("__picture").trim('"')
    }

    /** Neither a question nor a message shows, also not after a moment. */
    private fun assertNothingSaid() {
        Thread.sleep(3_000)
        for (text in listOf(R.string.site_action_continue, R.string.site_action_try_again)) assertFalse(context.getString(text), shows(text))
    }

    /** How light the window is at its middle, from 0 to 1. */
    private fun luminanceBehindThePage(): Float {
        val screen = instrumentation.uiAutomation.takeScreenshot()
        return Color.luminance(screen.getPixel(screen.width / 2, screen.height / 2))
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun open(url: String, body: (PageDriver) -> Unit) = withProfile(WebApp.profile.copy(startUrl = url, internalDomains = listOf(url.toUri().host!!))) {
        ActivityScenario.launch(MainActivity::class.java).use {
            scenario = it
            runCatching { body(PageDriver(it)) }.onFailure { keepPicture("failed-${System.currentTimeMillis()}") }.getOrThrow()
        }
    }

    private fun question(host: String) = context.getString(R.string.site_certificate_title, host)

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
