package com.valghora.shrimpl.sites

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.windows.ClosedWindows
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Web apps in Shrimpl's own windows on a real Android system (docs/SHRIMPL_SPEC.md R16.3 to R16.6): the second process, what goes
 * between it and Shrimpl's own, and that a removed app's data is gone. What sites keep from each other is `TwoSitesTest`'s,
 * in the library. Their pages don't load, as none of this needs them.
 */
@RunWith(AndroidJUnit4::class)
class SitesProcessTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext.applicationContext
    private val device = UiDevice.getInstance(instrumentation)
    private val container = context.container
    private val apps = mutableListOf<WebAppRecord>()

    @After
    fun removeAll() = runBlocking { apps.toList().forEach { remove(it) } }

    private fun webApp(name: String): WebAppRecord {
        val id = "test${name.lowercase()}"
        val profile = Profile(name = name, appId = id, startUrl = "https://$id.invalid/", internalDomains = listOf("$id.invalid"), iconBackground = "#3367D6")
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(name.first()))
        val app = WebAppRecord.create(profile, icons, templateVersion = 0, signerFingerprint = "", now = System.currentTimeMillis(), backend = BackendRef.SITE_WINDOW)
            .copy(windowKey = UUID.randomUUID().toString())
        runBlocking { container.store.save(app, emptyMap()) }
        apps += app
        return app
    }

    private fun open(app: WebAppRecord) = ActivityScenario.launch(ShrimplActivity::class.java).onActivity { assertTrue(container.backends.of(app).open(it, app)) }

    private fun remove(app: WebAppRecord): Boolean {
        apps -= app
        return runBlocking { container.directApps.remove(container.siteWindowBackend, app) }
    }

    private fun hasWindow(app: WebAppRecord) = context.getSystemService(ActivityManager::class.java).appTasks
        .any { SiteAddress.of(it.taskInfo?.baseIntent) == app.siteAddress }

    private fun processRuns() = context.getSystemService(ActivityManager::class.java).runningAppProcesses.any { it.processName == context.packageName + SitesProcess.NAME }

    private fun prefs(app: WebAppRecord) = File(context.dataDir, "shared_prefs").list().orEmpty().filter { app.windowKey.orEmpty() in it }

    /** Shrimpl's question about the site (R16.5) says that its window is there. */
    private fun answer(name: String, button: String) {
        assertNotNull("$name asks nothing", device.wait(Until.findObject(By.textStartsWith("$name can then notify you")), TIMEOUT_MS))
        device.findObject(By.text(button)).click()
    }

    @Test
    fun aWindowRunsApartSavesItsAnswerAndGoesWithItsData() {
        val app = webApp("Post")
        open(app)
        answer("Post", "Don't allow")
        await("the answer to be saved") { container.store.get(app.appId)?.profile?.allowNotifications == false }
        assertTrue("no process of its own", processRuns())
        assertTrue("no window", hasWindow(app))
        // A screen reader tells windows apart by their titles.
        assertTrue("its window has another title", instrumentation.uiAutomation.windows.any { it.title?.toString() == "Post" })

        assertTrue("its data stayed", remove(app))
        assertFalse("its window stayed", hasWindow(app))
        assertEquals(emptyList<String>(), RemovedSites(context).keys())
        assertEquals("its settings stayed", emptyList<String>(), prefs(app))

        // R16.4: a shortcut can still name it.
        context.startActivity(requireNotNull(app.siteAddress).intent(context))
        await("the window of an app that is gone to close") { !hasWindow(app) }
    }

    /** R16.6: WebView lets go of a profile only as its process ends, which another app's window keeps from ending. */
    @Test
    fun whatCantGoAtOnceGoesOnceTheWindowsAreClosed() {
        val left = webApp("Left")
        val other = webApp("Other")
        open(left)
        answer("Left", "Don't allow")
        open(other)
        answer("Other", "Don't allow")
        assertFalse("the profile was deleted while open", remove(left))
        assertFalse(hasWindow(left))
        assertTrue("the other window closed", hasWindow(other))
        assertEquals(listOf(left.windowKey), RemovedSites(context).keys())

        assertTrue(remove(other))
        assertEquals(emptyList<String>(), RemovedSites(context).keys())
    }

    /** R16.9: the main process learns of the end of the other one by itself, and Reopen brings the window back. */
    @Test
    fun aWindowWhoseProcessEndedIsOfferedAndReopened() {
        val app = webApp("Crash")
        open(app)
        answer("Crash", "Don't allow")
        val watch = container.windowsWatch
        watch.dismiss()
        killWindows()
        await("the offer") { watch.offer.value?.apps?.map { it.appId } == listOf(app.appId) }
        assertEquals(ClosedWindows.Why.UNEXPECTED, watch.offer.value?.why)

        ActivityScenario.launch(ShrimplActivity::class.java).onActivity { watch.reopen(it) }
        await("the window to come back") { processRuns() && hasWindow(app) && OpenWindowsLog(context).processes().isNotEmpty() }
        assertEquals(null, watch.offer.value)
        killWindows()
        await("the second offer") { watch.offer.value?.again?.map { it.appId } == listOf(app.appId) }
        watch.dismiss()
    }

    /** As a crash does: Android only sees a signal. */
    private fun killWindows() {
        await("the window to be written down") { OpenWindowsLog(context).processes().isNotEmpty() }
        context.getSystemService(ActivityManager::class.java).runningAppProcesses
            .filter { it.processName == context.packageName + SitesProcess.NAME }.forEach { Process.killProcess(it.pid) }
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + TIMEOUT_MS
        while (!condition()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < end)
            Thread.sleep(100)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}
