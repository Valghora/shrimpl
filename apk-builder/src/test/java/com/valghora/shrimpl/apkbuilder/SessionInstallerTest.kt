package com.valghora.shrimpl.apkbuilder

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.core.backend.AppResult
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

    /** R17.4: a plugin has no window to explain or ask anything in, so Android's question says it all, and opens from elsewhere. */
    @Test
    fun aPluginOpensNoQuestionItself() {
        val session = SessionInstaller(app, opensQuestions = false)
        packages.setCanRequestPackageInstalls(false)
        assertTrue("it is known before an uninstall (R11.7)", session.needsUnknownSources())
        val asked = InstallStatusReceiver.register("$PACKAGE asks", WORK, opens = false)
        askUser(asked.id)
        assertEquals(WORK, session.questions.value.single().work)
        assertNull(shadowOf(app).nextStartedActivity)
        InstallStatusReceiver.finish(asked.id, InstallResult.Cancelled)
    }

    /** R11.13: what an earlier process left waiting can't finish later unnoticed; another app's install goes on. */
    @Test
    fun givingUpEndsTheInstallsOfOneApp() {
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
     * What Android says of the session [id]: it is active while Android works on it, not while Android's question is open.
     * Robolectric's own setSessionActiveState tells only listeners.
     */
    private fun state(id: Int, active: Boolean) {
        val session = requireNotNull(installer.getSessionInfo(id))
        ReflectionHelpers.setField(session, "isCommitted", true)
        ReflectionHelpers.setField(session, "active", active)
    }

    private val installer get() = app.packageManager.packageInstaller

    /** An install that an earlier process handed to Android. */
    private fun left(active: Boolean): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(PACKAGE) }
        return installer.createSession(params).also {
            state(it, active)
            // Robolectric counts the sessions of each test from the start, and the receiver's memory outlives a test.
            InstallStatusReceiver.register(sessionRequest(it))
            InstallStatusReceiver.hear(app, sessionRequest(it))
            InstallStatusReceiver.finish(sessionRequest(it), InstallResult.Cancelled)
        }
    }

    /**
     * R11.13: the user selected Install as Shrimpl started again. Android calls the session active while it works on it,
     * which it does only a moment later.
     */
    @Test
    fun givingUpLeavesAnInstallTheUserAgreedTo() {
        val id = left(active = false)
        runBlocking {
            val goesOn = async(Dispatchers.Default) { session.giveUp(PACKAGE) }
            delay(500)
            state(id, active = true)
            assertEquals("it goes on", setOf(id), withTimeout(LIMIT_MS) { goesOn.await() })
            assertEquals(id, installer.getSessionInfo(id)?.sessionId)
            state(id, active = false)
            assertEquals("nobody answers it", emptySet<Int>(), withTimeout(LIMIT_MS) { session.giveUp(PACKAGE) })
        }
        assertNull(installer.getSessionInfo(id))
    }

    /** R11.13: an install that goes on is waited for however long Android takes, and ends as Android says. */
    @Test
    fun anInstallThatGoesOnIsWaitedFor() {
        fun ended(end: (id: Int) -> Unit): InstallResult? = runBlocking {
            val id = left(active = true)
            val result = async(Dispatchers.Default) { session.goOn(id, WORK) }
            delay(3_000)
            assertFalse("it still goes on", result.isCompleted)
            end(id)
            withTimeout(LIMIT_MS) { result.await() }.also { if (installer.getSessionInfo(id) != null) installer.abandonSession(id) }
        }
        assertEquals(InstallResult.Success, ended { send(sessionRequest(it), PackageInstaller.STATUS_SUCCESS) })
        assertEquals("it ended before anyone listened", null, ended { installer.abandonSession(it) })
        assertEquals(emptySet<String>(), InstallStatusReceiver.unanswered)
        assertEquals("nothing is left to wait for", null, runBlocking { session.goOn(GONE, WORK) })
    }

    /** Android asks the user about the install in the session [id]. */
    private fun asks(id: Int) = send(sessionRequest(id), PackageInstaller.STATUS_PENDING_USER_ACTION) {
        putExtra(Intent.EXTRA_INTENT, Intent("confirm")).putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
    }

    /** R11.13: Android can start Shrimpl's process only to say something, before any window is there to wait for it. */
    @Test
    fun whatAndroidSaidBeforeAnybodyWaitedCounts() = runBlocking {
        fun goOn(id: Int) = async(Dispatchers.Default) { session.goOn(id, WORK) }
        val failed = left(active = true)
        send(sessionRequest(failed), PackageInstaller.STATUS_FAILURE_STORAGE)
        installer.abandonSession(failed)
        assertEquals(InstallResult.Failure("Installer status 6"), withTimeout(LIMIT_MS) { goOn(failed).await() })

        val asking = left(active = false)
        asks(asking)
        assertNull("nothing opens where nobody waits", shadowOf(app).nextStartedActivity)
        val result = goOn(asking)
        withTimeout(LIMIT_MS) { session.questions.first { it.isNotEmpty() } }
        delay(3_000)
        assertEquals("the question is still open", asking, installer.getSessionInfo(asking)?.sessionId)
        send(sessionRequest(asking), PackageInstaller.STATUS_SUCCESS)
        assertEquals(InstallResult.Success, withTimeout(LIMIT_MS) { result.await() })
    }

    /** R11.13: Android's word can come a moment after it has dropped the session. */
    @Test
    fun androidsLastWordIsWaitedFor() = runBlocking {
        val id = left(active = true)
        val result = async(Dispatchers.Default) { session.goOn(id, WORK) }
        withTimeout(LIMIT_MS) { while (!session.isUnderway(WORK)) delay(20) }
        installer.abandonSession(id)
        delay(1_000)
        assertFalse("Android can still say how it went", result.isCompleted)
        send(sessionRequest(id), PackageInstaller.STATUS_SUCCESS)
        assertEquals(InstallResult.Success, withTimeout(LIMIT_MS) { result.await() })
    }

    /** R11.13: Android calls an install that Shrimpl gave up aborted, as one the user turned down; the user did nothing. */
    @Test
    fun anInstallShrimplGivesUpIsntTheUsersCancel() = runBlocking {
        val id = left(active = true)
        val result = async(Dispatchers.Default) { session.goOn(id, WORK) }
        withTimeout(LIMIT_MS) { while (!session.isUnderway(WORK)) delay(20) }
        state(id, active = false)
        withTimeout(LIMIT_MS) { while (installer.getSessionInfo(id) != null) delay(5) }
        send(sessionRequest(id), PackageInstaller.STATUS_FAILURE_ABORTED)
        assertNull(withTimeout(LIMIT_MS) { result.await() })
    }

    /**
     * R6.5: once the user has agreed, Android has nothing more to ask, and closing its screen would stop the install: the
     * question goes, and Cancel is Shrimpl's. One that Android asks while it works stays until it is answered.
     */
    @Test
    fun aQuestionGoesOnceTheUserHasAgreed() = runBlocking {
        val before = InstallStatusReceiver.unanswered
        val builder = ApkBuilder(app, session = session)
        val install = async(Dispatchers.Default) { session.install(apk, WORK) }
        val id = withTimeout(LIMIT_MS) {
            while (InstallStatusReceiver.unanswered == before) delay(20)
            (InstallStatusReceiver.unanswered - before).single().substringAfterLast(' ').toInt()
        }
        state(id, active = false)
        asks(id)
        delay(500)
        assertEquals("not answered yet", listOf(true, false), listOf(builder.asking(WORK).first(), builder.agreed(WORK).first()))
        state(id, active = true)
        withTimeout(LIMIT_MS) { builder.agreed(WORK).first { it } }
        withTimeout(LIMIT_MS) { builder.asking(WORK).first { !it } }

        asks(id)
        withTimeout(LIMIT_MS) { builder.agreed(WORK).first { !it } }
        delay(500)
        assertTrue("asked while it works", builder.asking(WORK).first())
        state(id, active = false)
        delay(500)
        state(id, active = true)
        withTimeout(LIMIT_MS) { builder.agreed(WORK).first { it } }

        assertTrue(builder.cancel(WORK))
        assertNull("it is given up", installer.getSessionInfo(id))
        send(sessionRequest(id), PackageInstaller.STATUS_FAILURE_ABORTED)
        assertEquals(InstallResult.Cancelled, withTimeout(LIMIT_MS) { install.await() })
        assertFalse(builder.agreed(WORK).first())
    }

    /** R11.13, R6.5: Android can ask once more, and that question is the new work's, for as long as the user takes. */
    @Test
    fun anInstallThatGoesOnCanAskAgain() = runBlocking {
        val builder = ApkBuilder(app, session = session)
        val id = left(active = true)
        val result = async(Dispatchers.Default) { session.goOn(id, WORK) }
        withTimeout(LIMIT_MS) { while (!session.isUnderway(WORK)) delay(20) }
        state(id, active = false)
        send(sessionRequest(id), PackageInstaller.STATUS_PENDING_USER_ACTION) {
            putExtra(Intent.EXTRA_INTENT, Intent("confirm")).putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
        }
        assertTrue(builder.asking(WORK).first())
        delay(3_000)
        assertEquals("the question is still open", id, installer.getSessionInfo(id)?.sessionId)
        assertTrue(builder.cancel(WORK))
        assertNull("it is given up", installer.getSessionInfo(id))
        assertEquals(InstallResult.Cancelled, withTimeout(LIMIT_MS) { result.await() })
    }

    /** R11.13: Cancel stops an install that goes on, though Android asks nothing. */
    @Test
    fun anInstallThatGoesOnCanBeCancelled() = runBlocking {
        val builder = ApkBuilder(app, session = session)
        val installed = AppResult.Installed(templateVersion = 1, signerFingerprint = "key")
        assertFalse("nothing to cancel", builder.cancel(WORK))
        val id = left(active = true)
        val result = async(Dispatchers.Default) { builder.goOn(WORK, id, installed) }
        withTimeout(LIMIT_MS) { while (!session.isUnderway(WORK)) delay(20) }
        assertTrue(builder.cancel(WORK))
        assertNull(installer.getSessionInfo(id))
        assertEquals(AppResult.Cancelled, withTimeout(LIMIT_MS) { result.await() })

        val next = left(active = true)
        val second = async(Dispatchers.Default) { builder.goOn(WORK, next, installed) }
        withTimeout(LIMIT_MS) { while (!session.isUnderway(WORK)) delay(20) }
        send(sessionRequest(next), PackageInstaller.STATUS_SUCCESS)
        assertEquals("as it was built", installed, withTimeout(LIMIT_MS) { second.await() })
    }

    /**
     * R11.13: the window can be closed while Android installs what the user agreed to, also in the moment that Android
     * takes to begin; an install nobody agreed to is given up.
     */
    @Test
    fun anInstallTheUserAgreedToOutlivesItsWindow() {
        for ((atOnce, later) in listOf(true to true, false to true, false to false)) {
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
                state(sessionId, atOnce)
                install.cancelAndJoin()
                assertEquals(emptyList<Question>(), session.questions.value)
                delay(500)
                state(sessionId, later)
                delay(3_000)
                assertEquals("agreed $atOnce $later", later, installer.getSessionInfo(sessionId) != null)
                if (later) installer.abandonSession(sessionId)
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

        /** A session that Android doesn't have. */
        const val GONE = 987_654

        /** Longer than the installer waits for Android after a cancel. */
        const val LIMIT_MS = 20_000L
    }
}
