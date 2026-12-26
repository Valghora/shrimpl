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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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

    /**
     * Installs [apk] through a session (R6.1). A failure or a cancellation at any point abandons the
     * session and drops its waiter, so the install can't finish later without a record (R11.3) and
     * nothing is left behind; failures come back as [InstallResult.Failure] (R6.2).
     */
    override suspend fun install(apk: File): InstallResult {
        if (needsUnknownSources()) return InstallResult.NeedsUnknownSources
        val installer = context.packageManager.packageInstaller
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
                    InstallStatusReceiver.register(id).also { session.commit(InstallStatusReceiver.sender(context, id)) }
                }
            }
            return answer(asked, INSTALL_ANSWER_MS) { isInstalled(apk) }
        } catch (e: CancellationException) {
            abandon(sessionId)
            InstallStatusReceiver.finish(sessionRequest(sessionId), InstallResult.Cancelled)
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
     * Gives up the installs of [packageName] that an earlier process left waiting (R11.13), so none can finish later
     * unnoticed. One that is running already finishes first; afterwards what is installed is final.
     */
    suspend fun giveUp(packageName: String): Unit = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val left = installer.mySessions.filter { it.appPackageName == packageName }.map { it.sessionId }
        left.forEach(::abandon)
        withTimeoutOrNull(INSTALL_ANSWER_MS) {
            while (left.any { installer.getSessionInfo(it) != null }) delay(SESSION_CHECK_MS)
        }
    }

    private fun abandon(sessionId: Int) {
        if (sessionId == NO_SESSION) return
        try {
            context.packageManager.packageInstaller.abandonSession(sessionId)
        } catch (_: RuntimeException) {
            // SecurityException or IllegalStateException: already finished or abandoned by the
            // system, so nothing is left to stop.
        }
    }

    /** The install or uninstall waiting for the user to confirm it in the system's screen, if any. */
    val confirmation: StateFlow<Confirmation?> get() = InstallStatusReceiver.waiting

    /** Brings the system's confirmation screen back, for when the user left it unfinished (R6.5). */
    fun showConfirmation() {
        InstallStatusReceiver.waiting.value?.let { context.startActivity(Intent(it.screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /**
     * The user no longer wants to confirm (R6.5): abandons the install session. The install or uninstall ends with what
     * came of it ([answer]).
     */
    fun cancelConfirmation() {
        val waiting = InstallStatusReceiver.waiting.value ?: return
        InstallStatusReceiver.cancel(waiting.id)
        abandon(waiting.sessionId)
    }

    /**
     * What Android says came of [asked]. After [cancelConfirmation] its answer still counts, as it can be too late: Android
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
    override suspend fun uninstall(packageName: String): InstallResult {
        val asked = InstallStatusReceiver.register("uninstall ${UUID.randomUUID()}")
        try {
            context.packageManager.packageInstaller.uninstall(packageName, InstallStatusReceiver.sender(context, asked.id))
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

/** A system confirmation screen ([screen]) waiting for the user; [sessionId] is the install session, if any. */
data class Confirmation(val id: String, val sessionId: Int, val screen: Intent)

/**
 * An install or uninstall the system was asked for: what came of it, and that the user [cancelled] it before that. [id]
 * is one no earlier process used, or Android's late answer to that one would be taken for this one's: an install's
 * names its session, an uninstall's is made up.
 */
class Asked(val id: String) {
    val result = CompletableDeferred<InstallResult>()
    val cancelled = CompletableDeferred<Unit>()
}

/** How long an install that is running may take to end after Cancel; one that isn't ends at once. */
private const val INSTALL_ANSWER_MS = 10_000L

/** The same for an uninstall, shorter: Android says nothing while its question is still open behind Shrimpl. */
private const val UNINSTALL_ANSWER_MS = 2_000L

/** [Confirmation.sessionId] for a confirmation that belongs to no install session. */
internal const val NO_SESSION = -1

/** The [Asked.id] of the install in [sessionId]. */
internal fun sessionRequest(sessionId: Int) = "session $sessionId"

/** How often an abandoned session is looked for until Android has dropped it. */
private const val SESSION_CHECK_MS = 100L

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
                } else if (pending[id]?.cancelled?.isActive == true) {
                    val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION)
                    _waiting.value = Confirmation(id, sessionId, Intent(confirm))
                    // CLEAR_TASK: Android tells its questions apart by no session, so an earlier one that is still open,
                    // which answers nothing any more, would come to the front in place of this one.
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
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
        private val _waiting = MutableStateFlow<Confirmation?>(null)
        val waiting: StateFlow<Confirmation?> = _waiting.asStateFlow()

        /** The [Asked.id]s of what Android hasn't answered yet. */
        val unanswered: Set<String> get() = pending.keys.toSet()

        /** Completes the waiting install or uninstall [id] once; later statuses for it are ignored. */
        fun finish(id: String, result: InstallResult) {
            _waiting.update { if (it?.id == id) null else it }
            pending.remove(id)?.result?.complete(result)
        }

        /** The user stopped waiting for [id]: its screen isn't shown again, and a status still ends it. */
        fun cancel(id: String) {
            _waiting.update { if (it?.id == id) null else it }
            pending[id]?.cancelled?.complete(Unit)
        }

        /** Waits for the answer to [id]; asked for before Android is, as the answer can come at once. */
        fun register(id: String): Asked = Asked(id).also { pending[id] = it }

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
