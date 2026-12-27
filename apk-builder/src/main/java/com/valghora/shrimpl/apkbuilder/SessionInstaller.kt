package com.valghora.shrimpl.apkbuilder

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The system installer (docs/SHRIMPL_SPEC.md R6.1): a PackageInstaller session, confirmed by the user.
 * It asks for USER_ACTION_NOT_REQUIRED, yet Android still asks the user to confirm updates as well as first
 * installs (R2.4).
 */
class SessionInstaller(private val context: Context) : Installer {
    override suspend fun availability() = Availability.AVAILABLE

    override fun needsUnknownSources() = !context.packageManager.canRequestPackageInstalls()

    /** Where an install ends whose waiter is gone ([install]). */
    private val leftBehind = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The sessions that [goOn] waits for, by the work it does so for. */
    private val goingOn = ConcurrentHashMap<String, Int>()

    /**
     * Installs [apk] through a session (R6.1). A failure or a cancellation drops the session's waiter and abandons it, so
     * nothing is left behind; failures come back as [InstallResult.Failure] (R6.2). An install the user has agreed to
     * goes on without its waiter, whose screen is gone then: Cancel comes through [cancel] (R11.13).
     */
    override suspend fun install(apk: File, work: String?): InstallResult {
        if (needsUnknownSources()) return InstallResult.NeedsUnknownSources
        val installer = sessions
        var sessionId = NO_SESSION
        try {
            val asked = withContext(Dispatchers.IO) {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    setInstallReason(PackageManager.INSTALL_REASON_USER)
                    // How giveUp() finds a session whose APK Android hasn't read yet.
                    archive(apk)?.let { setAppPackageName(it.packageName) }
                }
                sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val id = sessionRequest(sessionId)
                    InstallStatusReceiver.register(id, work).also { session.commit(InstallStatusReceiver.sender(context, id)) }
                }
            }
            return answer(asked, INSTALL_ANSWER_MS) { isInstalled(apk) }
        } catch (e: CancellationException) {
            InstallStatusReceiver.finish(sessionRequest(sessionId), InstallResult.Cancelled)
            // The user can have selected Install just now, which Android takes a moment to act on.
            if (sessionInfo(sessionId)?.isCommitted == true) leftBehind.launch { ends(sessionId) } else abandon(sessionId)
            throw e
        } catch (e: Exception) {
            // IOException from the copy, SecurityException or IllegalStateException from the session calls.
            abandon(sessionId)
            val failure = InstallResult.Failure(e.message ?: e.javaClass.simpleName)
            InstallStatusReceiver.finish(sessionRequest(sessionId), failure)
            return failure
        }
    }

    /**
     * Gives up the installs of [packageName] that an earlier process or window left waiting (R11.13), so none can finish
     * later unnoticed. True when the user has agreed to one: Android is reading, verifying or installing it, and [goOn]
     * waits for it.
     */
    suspend fun giveUp(packageName: String): Boolean = withContext(Dispatchers.IO) {
        sessions.mySessions.filter { it.appPackageName == packageName }.map { async { !endUnanswered(it.sessionId) } }.awaitAll().any { it }
    }

    /**
     * Waits for the install of [packageName] that Android is working on, now for [work], and returns how it ended; null
     * when nobody heard how. Android can still ask the user something, which [questions] then has.
     */
    suspend fun goOn(packageName: String, work: String): InstallResult? {
        val sessionId = withContext(Dispatchers.IO) {
            sessions.mySessions.lastOrNull { it.appPackageName == packageName && it.isCommitted }?.sessionId
        } ?: return null
        val asked = InstallStatusReceiver.register(sessionRequest(sessionId), work)
        goingOn[work] = sessionId
        try {
            return coroutineScope {
                // Android drops a session at about the time it says how it went.
                val ended = async {
                    withContext(Dispatchers.IO) { ends(sessionId) }
                    withTimeoutOrNull(LAST_WORD_MS) { asked.result.await() }
                }
                select {
                    asked.result.onAwait { it }
                    ended.onAwait { it }
                    asked.cancelled.onAwait { withTimeoutOrNull(INSTALL_ANSWER_MS) { ended.await() } ?: InstallResult.Cancelled }
                }.also { ended.cancel() }
            }
        } finally {
            goingOn -= work
            InstallStatusReceiver.finish(asked.id, InstallResult.Cancelled)
        }
    }

    /** Whether [goOn] waits for an install for [work]. */
    fun isGoingOn(work: String): Boolean = goingOn.containsKey(work)

    /** The user no longer wants the install that [goOn] waits for, for [work]; it ends with what came of it, as in [cancel]. */
    fun cancelGoingOn(work: String) {
        val sessionId = goingOn[work] ?: return
        InstallStatusReceiver.cancel(sessionRequest(sessionId))
        abandon(sessionId)
    }

    /** Returns once the install in [sessionId] has ended, or was given up as nobody answered Android's question. */
    private suspend fun ends(sessionId: Int) {
        while (!endUnanswered(sessionId)) delay(SESSION_CHECK_MS)
    }

    /**
     * Abandons [sessionId], unless Android is working on it; whether it is over then. Android calls a session active while
     * it works on it, and inactive while its question is open. It becomes active again a moment after the user has agreed,
     * which is what brings Shrimpl back, so an inactive one is watched for a while. A question that this process can
     * still show isn't unanswered.
     */
    private suspend fun endUnanswered(sessionId: Int): Boolean {
        var idle = 0L
        while (idle < UNANSWERED_MS) {
            val session = sessionInfo(sessionId) ?: return true
            if (!session.isCommitted) break
            if (session.isActive || questions.value.any { it.sessionId == sessionId }) return false
            delay(SESSION_CHECK_MS)
            idle += SESSION_CHECK_MS
        }
        abandon(sessionId)
        withTimeoutOrNull(INSTALL_ANSWER_MS) { while (sessionInfo(sessionId) != null) delay(SESSION_CHECK_MS) }
        return true
    }

    private val sessions get() = context.packageManager.packageInstaller

    private fun sessionInfo(sessionId: Int) = if (sessionId == NO_SESSION) null else sessions.getSessionInfo(sessionId)

    private fun abandon(sessionId: Int) {
        if (sessionId == NO_SESSION) return
        try {
            sessions.abandonSession(sessionId)
        } catch (_: RuntimeException) {
            // SecurityException or IllegalStateException: already finished or abandoned by the
            // system, so nothing is left to stop.
        }
    }

    /** The installs and uninstalls waiting for the user to confirm them in the system's screen, the latest one last. */
    val questions: StateFlow<List<Question>> get() = InstallStatusReceiver.waiting

    /** Brings [question]'s screen back, for when the user left it unfinished (R6.5). */
    fun show(question: Question) = InstallStatusReceiver.open(context, question)

    /**
     * The user no longer wants to answer [question] (R6.5): abandons its install session. The install or uninstall ends
     * with what came of it ([answer]).
     */
    fun cancel(question: Question) {
        InstallStatusReceiver.cancel(question.id)
        abandon(question.sessionId)
    }

    /**
     * What Android says came of [asked]. After [cancel] its answer still counts, as it can be too late: Android
     * finishes an install that is running, and only then abandons its session. When it says nothing within [limitMs]
     * of the cancel, whether it is [done] all the same decides.
     */
    private suspend fun answer(asked: Asked, limitMs: Long, done: () -> Boolean): InstallResult = select {
        asked.result.onAwait { it }
        asked.cancelled.onAwait {
            withTimeoutOrNull(limitMs) { asked.result.await() }
                ?: (if (withContext(Dispatchers.IO) { done() }) InstallResult.Success else InstallResult.Cancelled)
                    .also { InstallStatusReceiver.finish(asked.id, it) }
        }
    }

    private fun archive(apk: File) = context.packageManager.getPackageArchiveInfo(apk.path, 0)

    /** Whether the app in [apk] is installed now, in that version. */
    private fun isInstalled(apk: File): Boolean {
        val built = archive(apk) ?: return false
        return installedVersion(built.packageName) == built.longVersionCode
    }

    private fun installedVersion(packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).longVersionCode
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Uninstalls [packageName] (R2.2); a package the system refuses comes back as [InstallResult.Failure]. */
    override suspend fun uninstall(packageName: String, work: String?): InstallResult {
        val asked = InstallStatusReceiver.register("uninstall ${UUID.randomUUID()}", work)
        try {
            sessions.uninstall(packageName, InstallStatusReceiver.sender(context, asked.id))
        } catch (e: RuntimeException) {
            // IllegalArgumentException for an unknown package, SecurityException when not allowed.
            val failure = InstallResult.Failure(e.message ?: e.javaClass.simpleName)
            InstallStatusReceiver.finish(asked.id, failure)
            return failure
        }
        try {
            return answer(asked, UNINSTALL_ANSWER_MS) { installedVersion(packageName) == null }
        } catch (e: CancellationException) {
            InstallStatusReceiver.finish(asked.id, InstallResult.Cancelled)
            throw e
        }
    }
}

/**
 * A system confirmation screen ([screen]) waiting for the user, about the request [id] of [work], the
 * [com.valghora.shrimpl.core.backend.BackendWork] it belongs to, if any. [sessionId] is the install session, if any.
 */
data class Question(val id: String, val sessionId: Int, val screen: Intent, val work: String?)

/**
 * An install or uninstall the system was asked for, for [work] if any: what came of it, and that the user [cancelled] it before that. [id]
 * is one no earlier process used, or Android's late answer to that one would be taken for this one's: an install's
 * names its session, an uninstall's is made up.
 */
class Asked(val id: String, val work: String?) {
    val result = CompletableDeferred<InstallResult>()
    val cancelled = CompletableDeferred<Unit>()
}

/** How long an install that is running may take to end after Cancel; one that isn't ends at once. */
private const val INSTALL_ANSWER_MS = 10_000L

/** The same for an uninstall, shorter: Android says nothing while its question is still open behind Shrimpl. */
private const val UNINSTALL_ANSWER_MS = 2_000L

/** [Question.sessionId] for a question that belongs to no install session. */
internal const val NO_SESSION = -1

/** The [Asked.id] of the install in [sessionId]. */
internal fun sessionRequest(sessionId: Int) = "session $sessionId"

/** How often a session that ends is looked at until Android has dropped it. */
private const val SESSION_CHECK_MS = 100L

/** How long a session is inactive before its question counts as unanswered: Android takes a moment to go on after Install. */
private const val UNANSWERED_MS = 2_000L

/** How long after a session is gone Android's word on it can still come. */
private const val LAST_WORD_MS = 2_000L

/**
 * Receives PackageInstaller results (not exported). A confirmation request starts the system dialog;
 * the final status completes the waiting install or uninstall.
 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) {
                    finish(id, InstallResult.Failure("The installer asked for confirmation but gave no screen"))
                } else {
                    val asked = pending[id]?.takeIf { it.cancelled.isActive } ?: return
                    val question = Question(id, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION), Intent(confirm), asked.work)
                    _waiting.update { others -> others.filter { it.id != id } + question }
                    open(context, question)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> finish(id, InstallResult.Success)
            PackageInstaller.STATUS_FAILURE_ABORTED -> finish(id, InstallResult.Cancelled)
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Installer status $status"
                finish(id, InstallResult.Failure(message))
            }
        }
    }

    companion object {
        const val EXTRA_ID = "com.valghora.shrimpl.INSTALL_ID"
        private val pending = ConcurrentHashMap<String, Asked>()
        private val _waiting = MutableStateFlow(emptyList<Question>())
        val waiting: StateFlow<List<Question>> = _waiting.asStateFlow()

        /** The [Question.id] whose screen was opened last. */
        @Volatile
        private var opened: String? = null

        /** The [Asked.id]s of what Android hasn't answered yet. */
        internal val unanswered: Set<String> get() = pending.keys.toSet()

        /**
         * Opens [question]'s screen (R6.5). Android doesn't tell the screens of two questions apart, so another one that is
         * open would come to the front in its place. That one is closed first (CLEAR_TASK), which answers nothing: a
         * question of Shrimpl's own still waits, and can be opened again here.
         */
        fun open(context: Context, question: Question) {
            val same = opened == question.id
            opened = question.id
            context.startActivity(Intent(question.screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if (same) 0 else Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }

        /** Completes the waiting install or uninstall [id] once; later statuses for it are ignored. */
        fun finish(id: String, result: InstallResult) {
            _waiting.update { waiting -> waiting.filter { it.id != id } }
            pending.remove(id)?.result?.complete(result)
        }

        /** The user stopped waiting for [id]: its screen isn't shown again, and a status still ends it. */
        fun cancel(id: String) {
            _waiting.update { waiting -> waiting.filter { it.id != id } }
            pending[id]?.cancelled?.complete(Unit)
        }

        /** Waits for the answer to [id]; asked for before Android is, as the answer can come at once. */
        fun register(id: String, work: String? = null): Asked = Asked(id, work).also { pending[id] = it }

        /**
         * Mutable: the installer adds the status extras to this explicit intent. Its data is what tells it from the
         * one for another [id]; Android compares no extras.
         */
        fun sender(context: Context, id: String): IntentSender {
            val intent = Intent(context, InstallStatusReceiver::class.java).setPackage(context.packageName)
                .setData(Uri.fromParts("install", id, null)).putExtra(EXTRA_ID, id)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender
        }
    }
}
