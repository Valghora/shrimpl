package com.valghora.shrimpl.sites

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ShrimplApp
import com.valghora.shrimpl.core.windows.ClosedWindows.Why
import com.valghora.shrimpl.core.windows.OpenWindow
import com.valghora.shrimpl.core.windows.OpenWindows
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager

/** R16.9: what Shrimpl offers after the process of the site windows ended, and what it does with the answer. */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class WindowsWatchTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: ShrimplApp = TestApps.app
    private val figma = TestApps.window(TestApps.example)
    private val notion = TestApps.window(TestApps.squoosh)
    private val other = figma.copy(profile = figma.profile.copy(name = "Other", appId = "other"), windowKey = "key-other")
    private val both = listOf(OpenWindow(figma.appId, "key-example", "https://example.example/page"), OpenWindow(notion.appId, "key-squoosh"))
    private val folder = File(app.noBackupFilesDir, "open-windows")

    @Before
    fun saveApps() = runBlocking {
        app.container.store.save(figma, emptyMap())
        app.container.store.save(notion, emptyMap())
    }

    /**
     * What the process [PID] left as it ended for [reason]. The file comes last, as the application, which starts with the
     * test, may be looking at the same time.
     */
    private fun ended(reason: Int, windows: List<OpenWindow> = both, boot: Int = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)) {
        val exit = ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setPid(PID).setProcessName(app.packageName + SitesProcess.NAME).setReason(reason).setTimestamp(System.currentTimeMillis()).build()
        shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit)
        folder.mkdirs()
        val written = File(folder, "$PID.new").apply { writeText(OpenWindows.encode(OpenWindows(boot, since = 1, windows))) }
        check(written.renameTo(File(folder, "$PID")))
    }

    /** Shrimpl's watch, once it has looked at what was left. */
    private fun look(): WindowsWatch = app.container.windowsWatch.also { runBlocking { it.look(justEnded = false) } }

    /** What is offered now, as Shrimpl's next process reads it: a flow of this one can be a moment behind. */
    private fun offered(): ClosedApps? = AppContainer(app).windowsWatch.offer.value

    @Test
    fun aCrashIsOfferedAndTheUsersOwnEndIsNot() {
        ended(ApplicationExitInfo.REASON_CRASH_NATIVE)
        look()
        val offer = offered()
        assertEquals(Why.UNEXPECTED, offer?.why)
        assertEquals(listOf("Example", "Squoosh"), offer?.apps?.map { it.profile.name })
    }

    @Test
    fun forceStopAndAnEarlierStartOfTheDeviceOfferNothing() {
        ended(ApplicationExitInfo.REASON_USER_REQUESTED)
        look()
        assertNull(offered())
        ended(ApplicationExitInfo.REASON_CRASH, boot = -1)
        look()
        assertNull(offered())
    }

    @Test
    fun anUpdateOfWebViewSaysSo() {
        ended(ApplicationExitInfo.REASON_DEPENDENCY_DIED)
        look()
        assertEquals(Why.UPDATE, offered()?.why)
    }

    /** While Shrimpl isn't on the screen, and only with the permission. */
    @Test
    fun aNotificationTellsOfItMeanwhile() {
        val manager = shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ended(ApplicationExitInfo.REASON_CRASH)
        val watch = look()
        val shown = manager.allNotifications.single()
        assertEquals(string(R.string.closed_title), shadowOf(shown).contentTitle.toString())
        assertEquals("Example and Squoosh", shadowOf(shown).contentText.toString())
        assertEquals(string(R.string.action_reopen), shown.actions.single().title.toString())
        watch.dismiss()
        assertTrue("it stayed", manager.allNotifications.isEmpty())
    }

    /** Each window opens where its page was. When that ends in the same way, they aren't offered together again. */
    @Test
    fun myAppsReopensThemOnce() {
        ended(ApplicationExitInfo.REASON_CRASH)
        look()
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            await(string(R.string.closed_unexpectedly, "Example and Squoosh"))
            compose.onNodeWithText(string(R.string.action_reopen)).performClick()
            compose.waitForIdle()
            val opened = generateSequence { shadowOf(app).nextStartedActivity }.mapNotNull { intent -> SiteAddress.of(intent)?.let { it.appId to intent.getStringExtra(SiteAddress.EXTRA_PAGE) } }
            assertEquals(setOf("example" to "https://example.example/page", "squoosh" to null), opened.toSet())
            compose.waitUntil(TIMEOUT_MS) { !shown(string(R.string.action_reopen)) }
        }
        // Figma was open both times; the other wasn't.
        runBlocking { app.container.store.save(other, emptyMap()) }
        ended(ApplicationExitInfo.REASON_CRASH, listOf(both.first(), OpenWindow(other.appId, "key-other")))
        look()
        assertEquals(listOf("Other") to listOf("Example"), offered()?.let { closed -> closed.apps.map { it.profile.name } to closed.again.map { it.profile.name } })
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            await("${string(R.string.closed_unexpectedly, "Other")}. ${string(R.string.closed_again_one, "Example")}")
            compose.onNodeWithText(string(R.string.action_reopen)).performClick()
            compose.waitForIdle()
            val opened = generateSequence { shadowOf(app).nextStartedActivity }.mapNotNull { SiteAddress.of(it)?.appId }
            assertEquals(setOf("other"), opened.toSet())
        }
    }

    /** The user can open another site before answering, and that can close too. */
    @Test
    fun aSecondCrashAddsToTheOffer() {
        ended(ApplicationExitInfo.REASON_CRASH, both.take(1))
        look()
        ended(ApplicationExitInfo.REASON_CRASH, both.drop(1))
        look()
        assertEquals(listOf("Example", "Squoosh"), offered()?.apps?.map { it.profile.name })
    }

    /** R16.6: an address can say what the user did there. */
    @Test
    fun aRemovedAppsAddressIsForgotten() {
        ended(ApplicationExitInfo.REASON_CRASH)
        look()
        val prefs = app.getSharedPreferences("closed-windows", Context.MODE_PRIVATE)
        fun kept() = prefs.all.values.any { "example.example" in it.toString() }
        assertTrue(kept())
        runBlocking { app.container.store.delete(figma.appId) }
        val end = System.currentTimeMillis() + TIMEOUT_MS
        while (kept() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue("it is still there", !kept())
        assertEquals(listOf("Squoosh"), offered()?.apps?.map { it.profile.name })
    }

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil(TIMEOUT_MS) { shown(text) }

    private companion object {
        const val PID = 4242
        const val TIMEOUT_MS = 10_000L
    }
}
