package com.valghora.shrimpl.webapp

import android.Manifest
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.runtime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A page asking for the microphone and for location (docs/TEMPLATE_SPEC.md T6.5), with a profile that
 * allows them ([profileAllowingEverything]) and with the neutral one, which allows neither.
 *
 * The microphone goes through all three steps of the template's flow: Android asks directly; after one
 * "Don't allow", the template explains first; after a second, the page is turned down with a message.
 * It is the microphone because the camera was already granted earlier in the run (FileChooserCameraTest),
 * and a granted permission can't be taken back without ending the test process.
 */
@RunWith(AndroidJUnit4::class)
class PagePermissionsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun PageDriver.askForMicrophone() =
        js("window.__mic = undefined; navigator.mediaDevices.getUserMedia({ audio: true })" +
            ".then(s => { s.getTracks().forEach(t => t.stop()); window.__mic = 'granted'; }, e => { window.__mic = 'error:' + e.name; }); 0")

    private fun PageDriver.microphoneAnswer(): String {
        awaitJs("window.__mic !== undefined", "the page's microphone request to be answered", 20_000)
        return js("window.__mic")
    }

    @Test
    fun theMicrophoneIsAskedForThenExplainedThenTurnedDown() = withProfile(profileAllowingEverything()) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000) // The notification prompt of a fresh launch (T7.5), if it shows.
            val page = PageDriver(scenario).also { it.loadTestPage() }

            // 1. The first time, Android asks directly.
            page.askForMicrophone()
            assertTrue("Android didn't ask for the microphone", answerPermissionPrompt("^don.t allow$"))
            assertEquals("error:NotAllowedError", page.microphoneAnswer())

            // 2. After one "Don't allow", the template explains first; Continue brings Android's prompt back.
            page.askForMicrophone()
            assertTrue("the template didn't explain first", awaitText(context.getString(R.string.site_permission_title_microphone)))
            tapText(context.getString(R.string.site_action_continue))
            assertTrue("Android didn't ask again after Continue", answerPermissionPrompt("^don.t allow$"))
            assertEquals("error:NotAllowedError", page.microphoneAnswer())

            // 3. Android no longer asks: the page is turned down, and a message says the microphone is off.
            page.askForMicrophone()
            assertEquals("error:NotAllowedError", page.microphoneAnswer())
            assertTrue(
                "no message said the microphone is off",
                awaitText(context.getString(R.string.site_permission_off_microphone)),
            )
        }
    }

    private fun PageDriver.locate(): String {
        askForLocation()
        return location()
    }

    private fun PageDriver.askForLocation() {
        js("window.__loc = undefined; navigator.geolocation.getCurrentPosition(" +
            "() => { window.__loc = 'position'; }, e => { window.__loc = 'error:' + e.code; }, { timeout: 8000 }); 0")
    }

    private fun PageDriver.location(): String {
        awaitJs("window.__loc !== undefined", "the page's location request to be answered", 20_000)
        return js("window.__loc")
    }

    @Test
    fun locationIsGivenOnlyWhenTheProfileAllowsIt() {
        // PERMISSION_DENIED is error code 1; a position, or a timeout on an emulator without a fix, means it was allowed.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            val page = PageDriver(scenario).also { it.loadTestPage() }
            assertEquals("the neutral profile doesn't allow location", "error:1", page.locate())
        }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        withProfile(profileAllowingEverything()) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val page = PageDriver(scenario).also { it.loadTestPage() }
                assertNotEquals("a profile that allows location was turned down", "error:1", page.locate())
            }
        }
    }

    /** The app compares its address with the one before as its process starts, before any window: [WebApp.onCreate] runs as it does then. */
    @Test
    fun anotherAddressIsNoticedAsTheAppStarts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val location = Manifest.permission.ACCESS_COARSE_LOCATION
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, location)
        try {
            (WebApp.session.host as InstalledApp).startsAt("before.example")
            instrumentation.runOnMainSync { (context.applicationContext as WebApp).onCreate() }
            assertTrue("the new site has the old one's location", WebApp.session.host.asksFirst(location))
        } finally {
            forgetSession()
        }
    }

    /** An update can give the app another site, for which the user is asked again, once: a refusal stays until the next build, or until they allow it from the message of a page that wants it. */
    @Test
    fun anotherAddressIsAskedForAgain() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
            .forEach { automation.grantRuntimePermission(context.packageName, it) }
        try {
            withProfile(profileAllowingEverything()) {
                val app = WebApp.session.host as InstalledApp
                app.startsAt("before.example")
                app.startsAt(WebApp.session.startHost)
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    assertTrue("notifications weren't asked for", awaitText(context.getString(R.string.site_permission_title_notifications)))
                    tapText(context.getString(R.string.site_action_allow))
                    val page = PageDriver(scenario).also { it.loadTestPage() }
                    page.askForLocation()
                    assertTrue("location wasn't asked for", awaitText(context.getString(R.string.site_permission_title_location)))
                    tapText(context.getString(R.string.site_action_dont_allow))
                    assertEquals("error:1", page.location())
                    assertEquals("the next request asked again", "error:1", page.locate())
                    assertTrue("no message said location is off", awaitText(context.getString(R.string.site_permission_off_location)))
                    tapText(context.getString(R.string.site_action_allow))
                    assertNotEquals("allowed from the message, location was turned down", "error:1", page.locate())
                }
            }
        } finally {
            forgetSession()
        }
    }
}
