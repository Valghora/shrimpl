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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
class SessionInstaller(
    private val context: Context,
    /**
     * Whether this app shows Android's questions itself. A plugin has no window, and Android lets none but the app in front open one, so
     * whoever has it work opens what is in [questions] (R17.4).
     */
    private val opensQuestions: Boolean = true,
) : Installer {
    override suspend fun availability() = Availability.AVAILABLE

    /** Never without a window to explain it in: Android's own question then says what is missing, and leads to its setting. */
    override fun needsUnknownSources() = !context.packageManager.canRequestPackageInstalls()

    /** Where an install ends whose waiter is gone ([install]). */
    private val leftBehind = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The sessions Android has and somebody waits for, by the work they belong to. */
    private val underway = ConcurrentHashMap<String, Int>()

    /** The sessions that were given up because nobody answered Android's question. */
    private val givenUp: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    private val _agreed = MutableStateFlow(emptySet<String>())

    /** The works whose install the user has agreed to and Android is working on. */
    val agreed: StateFlow<Set<String>> = _agreed.asStateFlow()

    /**
     * Installs [apk] through a session (R6.1). A failure or a cancellation drops the session's waiter and abandons it, so
     * nothing is left behind; failures come back as [InstallResult.Failure] (R6.2). An install the user has agreed to
     * goes on without its waiter, whose screen is gone then: Cancel comes through [cancel] (R11.13).
     */
    override suspend fun install(apk: File, work: String?, onSession: suspend (Int) -> Unit): InstallResult {
        // Without its own explanation, Android's question asks for the permission too.
        if (opensQuestions && needsUnknownSources()) return InstallResult.NeedsUnknownSources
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
                    // Before Android has it: this process can end right after.
                    onSession(sessionId)
                    val id = sessionRequest(sessionId)
                    InstallStatusReceiver.register(id, work, opensQuestions).also { session.commit(InstallStatusReceiver.sender(context, id)) }
                }
            }
            return underway(sessionId, asked, work) { answer(asked, INSTALL_ANSWER_MS) { isInstalled(apk) } }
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
     * later unnoticed. Returns the sessions the user has agreed to: Android is reading, verifying or installing them,
     * and [goOn] waits for one.
     */
    suspend fun giveUp(packageName: String): Set<Int> = withContext(Dispatchers.IO) {
        sessions.mySessions.filter { it.appPackageName == packageName }.map { it.sessionId }
            .map { async { it.takeUnless { id -> endUnanswered(id) } } }.awaitAll().filterNotNullTo(mutableSetOf())
    }

    /**
     * Waits for the install in [sessionId] that Android is working on, now for [work], and returns how it ended; null
     * when nobody heard how, or it was given up. Android can still ask the user something, which [questions] then has.
     * Invariant: it can be cancelled ([cancelUnderway]) from the moment this is called, so nothing suspends before that.
     */
    suspend fun goOn(sessionId: Int, work: String): InstallResult? {
        val asked = InstallStatusReceiver.register(sessionRequest(sessionId), work, opensQuestions)
        try {
            _agreed.update { it + work }
            val result = underway(sessionId, asked, work) {
                coroutineScope {
                    // Android drops a session at about the time it says how it went.
                    val ended = async {
                        withContext(Dispatchers.IO) { ends(sessionId) }
                        withTimeoutOrNull(LAST_WORD_MS) { asked.result.await() }
                    }
                    InstallStatusReceiver.hear(context, asked.id)
                    select {
                        asked.result.onAwait { it }
                        ended.onAwait { it }
                        asked.cancelled.onAwait { withTimeoutOrNull(INSTALL_ANSWER_MS) { ended.await() } ?: InstallResult.Cancelled }
                    }.also { ended.cancel() }
                }
            }
            // Android says the same of a session Shrimpl gave up as of one the user turned down.
            return result.takeUnless { it == InstallResult.Cancelled && sessionId in givenUp && !asked.cancelled.isCompleted }
        } finally {
            InstallStatusReceiver.finish(asked.id, InstallResult.Cancelled)
        }
    }

    /** Has [wait] wait for [asked], the install in [sessionId]: meanwhile [work] can be cancelled, and an answered question goes. */
    private suspend fun <T> underway(sessionId: Int, asked: Asked, work: String?, wait: suspend () -> T): T {
        if (work != null) underway[work] = sessionId
        try {
            return coroutineScope {
                val answers = launch(Dispatchers.IO) { dropAnswered(sessionId, asked.id, work) }
                wait().also { answers.cancel() }
            }
        } finally {
            if (work != null) {
                underway -= work
                _agreed.update { it - work }
            }
        }
    }

    /**
     * Drops Android's question about [sessionId] once the user has agreed: it has nothing more to ask, and closing its
     * screen then would stop the install. Android says so by calling the session active again. A question it asks while the
     * session is active, as Android 17 can about an app's developer, stays until the install ends.
     */
    private suspend fun dropAnswered(sessionId: Int, id: String, work: String?) =
        questions.map { all -> all.find { it.id == id } }.distinctUntilChanged().collectLatest { question ->
            if (question == null) return@collectLatest
            if (work != null) _agreed.update { it - work }
            while (sessionInfo(sessionId)?.isActive != false) delay(SESSION_CHECK_MS)
            while (sessionInfo(sessionId)?.isActive == false) delay(SESSION_CHECK_MS)
            if (sessionInfo(sessionId) == null) return@collectLatest
            if (work != null) _agreed.update { it + work }
            InstallStatusReceiver.answered(question)
        }

    /** Whether Android has an install for [work] that somebody waits for. */
    fun isUnderway(work: String): Boolean = underway.containsKey(work)

    /** The user no longer wants the install for [work], about which Android asks nothing; it ends with what came of it, as in [cancel]. */
    fun cancelUnderway(work: String) {
        val sessionId = underway[work] ?: return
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
        givenUp += sessionId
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
        val asked = InstallStatusReceiver.register("uninstall ${UUID.randomUUID()}", work, opensQuestions)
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
 * names its session, an uninstall's is made up. [opens]: Android's question about it opens by itself.
 */
class Asked(val id: String, val work: String?, val opens: Boolean = true) {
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
internal fun sessionRequest(sessionId: Int) = "$SESSION$sessionId"

private const val SESSION = "session "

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
        if (!isAwaited(id, intent)) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) {
                    finish(id, InstallResult.Failure("The installer asked for confirmation but gave no screen"))
                } else {
                    val asked = pending[id]?.takeIf { it.cancelled.isActive } ?: return
                    val question = Question(id, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION), Intent(confirm), asked.work)
                    _waiting.update { others -> others.filter { it.id != id } + question }
                    if (asked.opens) open(context, question)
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

        /** The [Asked.id]s of what Android hasn't answered yet, for the tests, which answer in its place. */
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

        /**
         * The last that Android said of each install nobody waited for, by its [Asked.id]: it can start Shrimpl only to say
         * it, before any screen is there to wait (R11.13).
         */
        private val unheard = mutableMapOf<String, Intent>()

        /** Whether somebody waits for [id]; if not, [said] is kept for [hear]. */
        private fun isAwaited(id: String, said: Intent): Boolean = synchronized(unheard) {
            pending.containsKey(id).also { if (!it && id.startsWith(SESSION)) unheard[id] = said }
        }

        /** Takes in what Android said of [id] before it was [register]ed. */
        fun hear(context: Context, id: String) {
            synchronized(unheard) { unheard.remove(id) }?.let { InstallStatusReceiver().onReceive(context, it) }
        }

        /** The user has answered [question], so there is nothing to bring back; the install goes on. */
        fun answered(question: Question) = _waiting.update { it - question }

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
        fun register(id: String, work: String? = null, opens: Boolean = true): Asked =
            Asked(id, work, opens).also { synchronized(unheard) { pending[id] = it } }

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
