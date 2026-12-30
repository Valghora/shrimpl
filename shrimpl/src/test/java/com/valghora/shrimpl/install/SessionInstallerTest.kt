package com.valghora.shrimpl.install

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import com.valghora.shrimpl.ui.TestApps
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * R6.5: Cancel while the system installer waits ends the install or uninstall with what Android says came of it, or,
 * when it says nothing, with what is installed. Android's own part is played by the statuses the tests send.
 */
@RunWith(RobolectricTestRunner::class)
class SessionInstallerTest {
    private val app get() = TestApps.app
    private val packages get() = shadowOf(app.packageManager)
    private val session by lazy { SessionInstaller(app) }
    private val apk by lazy { File(app.cacheDir, "example-2.apk").apply { writeText("an APK") } }

    @Before
    fun setUp() {
        packages.setCanRequestPackageInstalls(true)
        packages.setPackageArchiveInfo(apk.path, packageInfo(version = 2))
    }

    private fun packageInfo(version: Long) = PackageInfo().apply {
        packageName = PACKAGE
        longVersionCode = version
    }

    private fun send(id: Int, status: Int, extras: Intent.() -> Unit = {}) = InstallStatusReceiver().onReceive(
        app,
        Intent().putExtra(InstallStatusReceiver.EXTRA_ID, id).putExtra(PackageInstaller.EXTRA_STATUS, status).apply(extras),
    )

    private fun askUser(id: Int) = send(id, PackageInstaller.STATUS_PENDING_USER_ACTION) { putExtra(Intent.EXTRA_INTENT, Intent("confirm")) }

    /** Asks for [work], lets Android ask the user to confirm it, cancels, and then does what [after] says. */
    private fun cancelled(work: suspend SessionInstaller.() -> InstallResult, after: (id: Int) -> Unit): InstallResult = runBlocking {
        val (last, _) = InstallStatusReceiver.register()
        val id = last + 1
        val result: Deferred<InstallResult> = async(Dispatchers.Default) { session.work() }
        withTimeout(LIMIT_MS) {
            while (session.confirmation.value == null) {
                askUser(id)
                delay(20)
            }
        }
        generateSequence { shadowOf(app).nextStartedActivity }.count()
        session.cancelConfirmation()
        assertNull(session.confirmation.value)
        after(id)
        withTimeout(LIMIT_MS) { result.await() }
    }

    private val install: suspend SessionInstaller.() -> InstallResult = { install(apk) }
    private val uninstall: suspend SessionInstaller.() -> InstallResult = { uninstall(PACKAGE) }

    @Test
    fun anInstallThatFinishesAfterCancelCounts() =
        assertEquals(InstallResult.Success, cancelled(install) { send(it, PackageInstaller.STATUS_SUCCESS) })

    @Test
    fun anInstallThatAndroidStopsIsCancelled() =
        assertEquals(InstallResult.Cancelled, cancelled(install) { send(it, PackageInstaller.STATUS_FAILURE_ABORTED) })

    @Test
    fun whatIsInstalledDecidesWhenAndroidSaysNothing() {
        packages.installPackage(packageInfo(version = 1))
        assertEquals("the earlier version", InstallResult.Cancelled, cancelled(install) {})
        assertEquals("the new version", InstallResult.Success, cancelled(install) { packages.installPackage(packageInfo(version = 2)) })
    }

    @Test
    fun anUninstallCountsOnceTheAppIsGone() {
        packages.installPackage(packageInfo(version = 1))
        assertEquals("still installed", InstallResult.Cancelled, cancelled(uninstall) {})
        assertEquals("gone", InstallResult.Success, cancelled(uninstall) { packages.deletePackage(PACKAGE) })
    }

    /** Android can still ask once Cancel is on its way, and its window would then open over the list of what was built. */
    @Test
    fun androidsQuestionDoesntOpenAfterCancel() {
        cancelled(install) {
            askUser(it)
            assertNull(session.confirmation.value)
            assertNull(shadowOf(app).nextStartedActivity)
            send(it, PackageInstaller.STATUS_FAILURE_ABORTED)
        }
    }

    @Test
    fun aMissingPermissionIsKnownBeforeAnythingIsAsked() {
        assertFalse(session.needsUnknownSources())
        packages.setCanRequestPackageInstalls(false)
        assertEquals(InstallResult.NeedsUnknownSources, runBlocking { session.install(apk) })
    }

    private companion object {
        const val PACKAGE = "com.valghora.shrimpl.app.example"

        /** Longer than the installer waits for Android after a cancel. */
        const val LIMIT_MS = 20_000L
    }
}
