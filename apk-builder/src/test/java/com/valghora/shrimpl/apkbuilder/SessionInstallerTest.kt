package com.valghora.shrimpl.apkbuilder

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * R6.5: Cancel while the system installer waits ends the install or uninstall with what Android says came of it, or,
 * when it says nothing, with what is installed. Android's own part is played by the statuses the tests send.
 */
@RunWith(RobolectricTestRunner::class)
class SessionInstallerTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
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

    private fun send(id: String, status: Int, extras: Intent.() -> Unit = {}) = InstallStatusReceiver().onReceive(
        app,
        Intent().putExtra(InstallStatusReceiver.EXTRA_ID, id).putExtra(PackageInstaller.EXTRA_STATUS, status).apply(extras),
    )

    private fun askUser(id: String) = send(id, PackageInstaller.STATUS_PENDING_USER_ACTION) { putExtra(Intent.EXTRA_INTENT, Intent("confirm")) }

    /** Asks for [work], lets Android ask the user to confirm it, cancels, and then does what [after] says. */
    private fun cancelled(work: suspend SessionInstaller.() -> InstallResult, after: (id: String) -> Unit): InstallResult = runBlocking {
        val before = InstallStatusReceiver.unanswered
        val result: Deferred<InstallResult> = async(Dispatchers.Default) { session.work() }
        val id = withTimeout(LIMIT_MS) {
            while (InstallStatusReceiver.unanswered == before) delay(20)
            (InstallStatusReceiver.unanswered - before).single()
        }
        withTimeout(LIMIT_MS) {
            while (session.questions.value.isEmpty()) {
                askUser(id)
                delay(20)
            }
        }
        generateSequence { shadowOf(app).nextStartedActivity }.count()
        session.cancel(session.questions.value.single())
        assertEquals(emptyList<Question>(), session.questions.value)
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
            assertEquals(emptyList<Question>(), session.questions.value)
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

    /** R11.13: what an earlier process left waiting can't finish later unnoticed; another app's install goes on. */
    @Test
    fun givingUpEndsTheInstallsOfOneApp() {
        val installer = app.packageManager.packageInstaller
        fun session(name: String) = installer.createSession(
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(name) },
        )
        val left = session(PACKAGE)
        val other = session("$PACKAGE.other")
        runBlocking { session.giveUp(PACKAGE) }
        assertNull(installer.getSessionInfo(left))
        assertEquals(other, installer.getSessionInfo(other)?.sessionId)
    }

    /**
     * R11.13: the user selected Install as Shrimpl started again. Android calls the session active while it works on it,
     * which it does only a moment later, and drops it once the app is installed.
     */
    @Test
    fun givingUpLeavesAnInstallTheUserAgreedTo() {
        val installer = app.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(PACKAGE) })
        fun state(committed: Boolean, active: Boolean) {
            ReflectionHelpers.setField(requireNotNull(installer.getSessionInfo(id)), "isCommitted", committed)
            setActive(id, active)
        }
        state(committed = true, active = false)
        runBlocking {
            val given = async(Dispatchers.Default) { session.giveUp(PACKAGE) }
            delay(500)
            state(committed = true, active = true)
            delay(3_000)
            assertEquals("the install goes on", id, installer.getSessionInfo(id)?.sessionId)
            assertFalse("it is waited for", given.isCompleted)
            state(committed = true, active = false)
            withTimeout(LIMIT_MS) { given.await() }
        }
        assertNull("one nobody answers is given up", installer.getSessionInfo(id))
    }

    /** Robolectric's own setSessionActiveState tells only listeners. */
    private fun setActive(sessionId: Int, active: Boolean) =
        ReflectionHelpers.setField(requireNotNull(app.packageManager.packageInstaller.getSessionInfo(sessionId)), "active", active)

    /** R11.13: the window can be closed while Android installs what the user agreed to; before that, the install is given up. */
    @Test
    fun anInstallTheUserAgreedToOutlivesItsWindow() {
        for (agreed in listOf(false, true)) {
            val before = InstallStatusReceiver.unanswered
            runBlocking {
                val install = async(Dispatchers.Default) { session.install(apk, WORK) }
                val id = withTimeout(LIMIT_MS) {
                    while (InstallStatusReceiver.unanswered == before) delay(20)
                    (InstallStatusReceiver.unanswered - before).single()
                }
                val sessionId = id.substringAfterLast(' ').toInt()
                send(id, PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    putExtra(Intent.EXTRA_INTENT, Intent("confirm")).putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                }
                setActive(sessionId, agreed)
                install.cancelAndJoin()
                assertEquals("agreed $agreed", agreed, app.packageManager.packageInstaller.getSessionInfo(sessionId) != null)
                assertEquals(emptyList<Question>(), session.questions.value)
            }
        }
    }

    /** R6.5: a new question takes the place of one an earlier install left open; Show installer brings the same one back. */
    @Test
    fun aNewQuestionReplacesOneLeftOpen() {
        val asked = InstallStatusReceiver.register("session 3")
        askUser(asked.id)
        assertTrue("the new question", closesOthers())
        session.show(session.questions.value.single())
        assertFalse("the same question again", closesOthers())
        send(asked.id, PackageInstaller.STATUS_FAILURE_ABORTED)
    }

    private fun closesOthers() = shadowOf(app).nextStartedActivity.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0

    /** R6.5: with a build in each of two windows, each shows and cancels only its own question. */
    @Test
    fun eachWorkHasItsOwnQuestion() {
        val builder = ApkBuilder(app, session = session)
        fun asking(work: String) = runBlocking { builder.asking(work).first() }
        val first = InstallStatusReceiver.register("session 4", "first")
        val second = InstallStatusReceiver.register("session 5", "second")
        askUser(first.id)
        assertEquals(listOf(true, false), listOf(asking("first"), asking("second")))
        assertFalse("nothing to cancel yet", builder.cancel("second"))
        askUser(second.id)
        assertEquals("the first still waits", listOf(true, true), listOf(asking("first"), asking("second")))
        generateSequence { shadowOf(app).nextStartedActivity }.count()

        builder.showQuestion("first")
        assertTrue("in the place of the second one's", closesOthers())
        assertTrue(builder.cancel("second"))
        assertEquals(listOf(true, false), listOf(asking("first"), asking("second")))
        assertEquals(listOf(false, true), listOf(first.cancelled.isCompleted, second.cancelled.isCompleted))
        listOf(first, second).forEach { send(it.id, PackageInstaller.STATUS_FAILURE_ABORTED) }
    }

    /** Android's late answer to an earlier process's question names another ID, so it answers none of this one's. */
    @Test
    fun anAnswerToAnotherQuestionAnswersNothing() {
        val asked = InstallStatusReceiver.register("session 2")
        send("session 1", PackageInstaller.STATUS_SUCCESS)
        assertFalse(asked.result.isCompleted)
        send(asked.id, PackageInstaller.STATUS_FAILURE_ABORTED)
        assertEquals(InstallResult.Cancelled, runBlocking { asked.result.await() })
    }

    private companion object {
        const val PACKAGE = "com.valghora.shrimpl.app.example"
        const val WORK = "work"

        /** Longer than the installer waits for Android after a cancel. */
        const val LIMIT_MS = 20_000L
    }
}
