package com.valghora.shrimpl.update

import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplApp
import com.valghora.shrimpl.apkbuilder.InstallStatusReceiver
import com.valghora.shrimpl.backend.Installers
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

/**
 * docs/SHRIMPL_SPEC.md R14.1, R14.6: what a check and a download make of GitHub's answers, with a fake GitHub. This build is
 * code 102 (1.0.2) here, so 1.0.3 is newer and 1.0.2 isn't.
 */
@RunWith(RobolectricTestRunner::class)
class UpdatesCheckTest {
    private val app = ApplicationProvider.getApplicationContext<ShrimplApp>()
    private val installers = Installers(app, app.container.settings)

    private fun answer(tag: String) = """
        {"tag_name": "$tag", "html_url": "https://github.com/Valghora/shrimpl/releases/tag/$tag", "assets": [
          {"name": "shrimpl-${tag.removePrefix("v")}.apk", "browser_download_url": "https://example.com/a.apk"},
          {"name": "shrimpl-${tag.removePrefix("v")}.apk.sha256", "browser_download_url": "https://example.com/a.apk.sha256"}]}
    """.trimIndent()

    /** A fake GitHub's answer to one URL. */
    private class Fetched(val status: Int, val body: ByteArray)

    private fun fake(fetch: (String) -> Fetched) = Updates.Fetch { url, read ->
        val answer = fetch(url)
        if (answer.status == 200) read(answer.body.inputStream())
        answer.status
    }

    private fun updates(fetch: (String) -> Fetched) =
        Updates(app, installers, installedCode = 102, debug = false, fetch = fake(fetch))

    /** The user allowed updates (R14.9); [updates] made after it know that. */
    @Before
    fun allow() = updates { error("no fetch") }.allow()

    private fun check(fetch: (String) -> Fetched) = runBlocking { updates(fetch).check() }

    private fun ok(body: String) = Fetched(200, body.toByteArray())

    @Test
    fun aNewerReleaseIsAvailable() {
        val result = check { ok(answer("v1.0.3")) }
        assertTrue(result.toString(), result is UpdateResult.Available && result.release.code == 103)
    }

    @Test
    fun theSameOrAnOlderReleaseIsUpToDate() {
        assertEquals(UpdateResult.UpToDate, check { ok(answer("v1.0.2")) })
        assertEquals(UpdateResult.UpToDate, check { ok(answer("v1.0.1")) })
    }

    /** R14.8: pre-releases count only while the setting is on, and a change of it undoes what was found. */
    @Test
    fun aPreReleaseIsFoundOnlyWhenTheyCount() {
        var counted = false
        val updates = Updates(app, installers, installedCode = 102, debug = false, preReleases = { counted }, fetch = fake { url ->
            ok(if (url == Releases.RECENT) "[${answer("v1.0.3")}, ${answer("v1.0.2")}]" else answer("v1.0.2"))
        })
        assertEquals(UpdateResult.UpToDate, runBlocking { updates.check() })
        counted = true
        assertEquals("1.0.3", (runBlocking { updates.check() } as UpdateResult.Available).release.version)
        updates.forget()
        assertEquals(null, updates.status.value.result)
        assertEquals("it came back after a restart", null, updates { error("no fetch on load") }.status.value.result)
    }

    @Test
    fun aCheckTheSettingChangedUnderLooksAgain() {
        var counted = true
        val updates = Updates(app, installers, installedCode = 102, debug = false, preReleases = { counted }, fetch = fake { url ->
            counted = false
            ok(if (url == Releases.RECENT) "[${answer("v1.0.3")}]" else answer("v1.0.2"))
        })
        assertEquals(UpdateResult.UpToDate, runBlocking { updates.check() })
    }

    @Test
    fun eachFailureSaysWhy() {
        assertEquals(UpdateResult.Failed(app.getString(R.string.update_error_no_release)), check { Fetched(404, ByteArray(0)) })
        assertEquals(UpdateResult.Failed(app.getString(R.string.update_error_http, 500)), check { Fetched(500, ByteArray(0)) })
        assertEquals(UpdateResult.Failed(app.getString(R.string.update_error_unreachable)), check { throw IOException("offline") })
        assertEquals(UpdateResult.Failed(app.getString(R.string.update_error_no_apk)), check { ok("""{"tag_name": "v1.0.3", "assets": []}""") })
    }

    @Test
    fun whatACheckFoundSurvivesARestart() {
        val first = updates { ok(answer("v1.0.3")) }
        runBlocking { first.check() }
        val again = updates { error("no fetch on load") }
        assertEquals(first.status.value.result, again.status.value.result)
        assertEquals(first.status.value.lastChecked, again.status.value.lastChecked)
    }

    @Test
    fun aDismissedReleaseHasNoNoticeUntilANewerOne() {
        val updates = updates { ok(answer("v1.0.3")) }
        runBlocking { updates.check() }
        val found = (updates.status.value.result as UpdateResult.Available).release
        updates.dismiss(found)
        assertEquals(null, updates.status.value.notice)
        val newer = updates { ok(answer("v1.0.4")) }
        runBlocking { newer.check() }
        assertEquals("1.0.4", newer.status.value.notice?.version)
    }

    @Test
    fun aDebugBuildDoesNotInstallARelease() {
        val updates = Updates(app, installers, installedCode = 102, debug = true, fetch = fake { ok(answer("v1.0.3")) })
        runBlocking { updates.check() }
        updates.install((updates.status.value.result as UpdateResult.Available).release)
        ShadowLooper.idleMainLooper()
        assertEquals(app.getString(R.string.update_error_debug), updates.status.value.installError)
    }

    @Test
    fun aDownloadThatDoesNotMatchItsChecksumIsNotInstalled() {
        val sums = "0".repeat(64) + "  shrimpl-1.0.3.apk"
        val updates = updates { url ->
            when {
                url.endsWith(".sha256") -> ok(sums)
                url.endsWith(".apk") -> ok("not the right bytes")
                else -> ok(answer("v1.0.3"))
            }
        }
        runBlocking { updates.check() }
        updates.install((updates.status.value.result as UpdateResult.Available).release)
        val deadline = System.currentTimeMillis() + 5_000
        while (updates.status.value.installError == null && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(app.getString(R.string.update_error_checksum), updates.status.value.installError)
    }

    /** R14.6: Android's question about the update is the update's own, and Update brings it back rather than download again. */
    @Test
    fun updateBringsAndroidsQuestionBack() {
        val apk = "an APK".toByteArray()
        val sum = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        val downloads = AtomicInteger()
        val updates = updates { url ->
            when {
                url.endsWith(".sha256") -> ok("$sum  shrimpl-1.0.3.apk")
                url.endsWith(".apk") -> Fetched(200, apk).also { downloads.incrementAndGet() }
                else -> ok(answer("v1.0.3"))
            }
        }
        runBlocking { updates.check() }
        val release = (updates.status.value.result as UpdateResult.Available).release
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        try {
            updates.install(release)
            await("the install") { ShadowLooper.idleMainLooper(); updates.status.value.work == UpdateWork.INSTALLING }
            // The main thread rests from here on: Robolectric's installer has a failure for it.
            await("Android to ask") {
                app.packageManager.packageInstaller.mySessions.forEach { asks("session ${it.sessionId}") }
                installers.session.questions.value.isNotEmpty()
            }
            assertEquals(Updates.INSTALL, installers.session.questions.value.single().work)
            while (shadowOf(app).nextStartedActivity != null) Unit
            updates.install(release)
            assertEquals("confirm", shadowOf(app).nextStartedActivity?.action)
            assertEquals(1, downloads.get())
            await("the end") { ShadowLooper.idleMainLooper(); updates.status.value.work == null }
        } finally {
            shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        }
    }

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            Thread.sleep(20)
        }
    }

    /** Android asks the user about the install [id]. */
    private fun asks(id: String) = InstallStatusReceiver().onReceive(
        app,
        Intent().putExtra(InstallStatusReceiver.EXTRA_ID, id)
            .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("confirm")),
    )

    @Test
    fun aCheckWhileAnotherRunsDoesNotLookUpAgain() {
        val lookups = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val updates = updates {
            lookups.incrementAndGet()
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            ok(answer("v1.0.3"))
        }
        val first = thread { runBlocking { updates.check() } }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        runBlocking { updates.check() }
        release.countDown()
        first.join(5_000)
        assertEquals(1, lookups.get())
    }

    /** R14.2: Android stops a background check once the connection is lost, or its schedule is cancelled. The next check still runs. */
    @Test
    fun aCheckThatIsStoppedLeavesRoomForTheNext() {
        val lookups = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val updates = updates {
            if (lookups.incrementAndGet() == 1) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            ok(answer("v1.0.3"))
        }
        runBlocking {
            val stopped = launch(Dispatchers.Default) { updates.check() }
            assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
            stopped.cancel()
            release.countDown()
            stopped.join()
        }
        assertEquals(null to null, updates.status.value.work to updates.status.value.result)
        assertTrue(runBlocking { updates.check() } is UpdateResult.Available)
        assertEquals(2, lookups.get())
    }

    @Test
    fun anOversizedDownloadIsNotKept() {
        val sums = "0".repeat(64) + "  shrimpl-1.0.3.apk"
        val endless = object : InputStream() {
            override fun read(): Int = 0

            override fun read(b: ByteArray, off: Int, len: Int): Int = len
        }
        val updates = Updates(app, installers, installedCode = 102, debug = false, fetch = { url, read ->
            when {
                url.endsWith(".sha256") -> read(sums.byteInputStream())
                url.endsWith(".apk") -> read(endless)
                else -> read(answer("v1.0.3").byteInputStream())
            }
            200
        })
        runBlocking { updates.check() }
        updates.install((updates.status.value.result as UpdateResult.Available).release)
        val deadline = System.currentTimeMillis() + 20_000
        while (updates.status.value.installError == null && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(app.getString(R.string.update_error_download), updates.status.value.installError)
        assertEquals(emptyList<String>(), File(app.cacheDir, "update").list().orEmpty().toList())
    }
}
