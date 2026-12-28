package com.valghora.shrimpl.backend

import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.MIN_KEY_PASSWORD
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * What makes and installs web apps (docs/SHRIMPL_SPEC.md R4.6): a plugin, or the one included in Shrimpl, which its
 * screens can't tell apart. Shrimpl keeps the records, draws the icons and looks on the device for what is installed;
 * a backend does the work and says how it goes.
 */
interface Backend {
    val ref: BackendRef

    /** The version of the template it builds from; an app built from an older one has an update (R11.4). */
    val templateVersion: Int

    /** The key it signs with, which the user can export and import (R5.2). */
    val key: BackendKey

    /** Whether Android asks the user to confirm an install or uninstall of the work [workId] now (R6.5). */
    fun asking(workId: String): Flow<Boolean>

    /** Whether the user has agreed to the install of the work [workId], and Android works on it now, which can take long. */
    fun agreed(workId: String): Flow<Boolean>

    /** Brings Android's question about [workId] back, for when the user left it unfinished (R6.5). */
    fun showQuestion(workId: String)

    /** The fingerprint of the certificate its next build is signed with; makes the key if there is none. Off the main thread. */
    fun signerForBuild(): String

    /**
     * Does [work], telling [observer] how it goes, and returns once it has ended: each app is done or failed, or one
     * ended it ([AppResult.Cancelled], [AppResult.NeedsPermission]). Cancelling the coroutine ends it before an app's install.
     */
    suspend fun run(work: BackendWork, observer: WorkObserver)

    /**
     * Cancels the install of [workId] that Android has, or the uninstall that it asks about (R6.5); [run] and [goOn] end
     * with what came of it. False when there is none, so that cancelling [run]'s coroutine is what ends it.
     */
    fun cancel(workId: String): Boolean

    /** Uninstalls [packageName] (R6.4). */
    suspend fun remove(packageName: String): RemoveResult

    /**
     * Gives up what an earlier process or window left of [app]'s installs (R11.13), so that none can finish later
     * unnoticed. True when Android is working on the one of its [SavedApp.build]: the user has agreed to it, so it goes
     * on, and [goOn] waits for it.
     */
    suspend fun giveUp(app: SavedApp): Boolean

    /**
     * Waits for the install of [app] that goes on ([giveUp]), now as part of the work [workId], and returns how it ended.
     * Null when that isn't known: it ended before anyone waited for it, or was given up.
     */
    suspend fun goOn(workId: String, app: SavedApp): AppResult?
}

/** The signing key of a [Backend] (docs/SHRIMPL_SPEC.md R5). All calls can be slow: off the main thread. */
interface BackendKey {
    /** Its certificate's SHA-256, or null while there is no key. Throws [KeyUnreadableException] when it is damaged. */
    fun fingerprint(): String?

    /** A backup protected by [password], of at least [MIN_KEY_PASSWORD] characters. */
    fun export(password: CharArray): ByteArray

    /** Reads a backup without using it, so that the user can be asked first; throws [KeyUnreadableException]. */
    fun read(backup: ByteArray, password: CharArray): KeyBackup

    /** Signs with [backup]'s key from now on. */
    fun replace(backup: KeyBackup)

    /** [fingerprint] as a check, which a damaged key leaves unknown rather than failing. */
    fun check(): SigningKeyCheck = try {
        SigningKeyCheck.Read(fingerprint())
    } catch (_: KeyUnreadableException) {
        SigningKeyCheck.Unknown
    }
}

/** A key read from a backup, for [BackendKey.replace]. */
interface KeyBackup {
    val fingerprint: String
}

/** A signing key, or a backup of one, can't be read. */
class KeyUnreadableException(cause: Exception) : Exception(cause.message, cause)

/** A signing key as a screen knows it: not read, or not readable, or read ([fingerprint] null when there is none yet). */
sealed interface SigningKeyCheck {
    data object Unknown : SigningKeyCheck

    data class Read(val fingerprint: String?) : SigningKeyCheck
}

/** The backends there are, and which one a web app belongs to (docs/SHRIMPL_SPEC.md R4.6). */
class Backends(included: Backend?, private val missing: () -> String) {
    /** Whether this build of Shrimpl has the APK builder (R12.8). */
    val hasIncluded = included != null

    /** The APK builder in Shrimpl, which also makes every new app. */
    val included: Backend = included ?: MissingBackend(BackendRef.APK_BUILDER, missing)
    private val byRef = listOfNotNull(included).associateBy { it.ref }

    /** The one that made [record]'s app, and builds it again. */
    fun of(record: WebAppRecord): Backend = of(record.backend)

    /** The backend [ref], or, when this Shrimpl doesn't have it, one that fails every piece of work with [missing]'s text. */
    fun of(ref: BackendRef): Backend = byRef[ref] ?: MissingBackend(ref, missing)
}

/**
 * Stands in for a backend this Shrimpl doesn't have, such as the APK builder's in a store's build without it (R12.8): its
 * apps have no update or Fix, and work asked of it ends with [why].
 */
private data class MissingBackend(override val ref: BackendRef, private val why: () -> String) : Backend {
    override val templateVersion = 0

    override val key = object : BackendKey {
        private fun none(): Nothing = throw KeyUnreadableException(IllegalStateException("No backend $ref"))

        override fun fingerprint(): String? = none()

        override fun export(password: CharArray): ByteArray = none()

        override fun read(backup: ByteArray, password: CharArray): KeyBackup = none()

        override fun replace(backup: KeyBackup) = none()
    }

    override fun asking(workId: String): Flow<Boolean> = flowOf(false)

    override fun agreed(workId: String): Flow<Boolean> = flowOf(false)

    override fun showQuestion(workId: String) = Unit

    override fun signerForBuild() = ""

    override suspend fun run(work: BackendWork, observer: WorkObserver) =
        work.apps.indices.forEach { app -> if (observer.next(app) != null) observer.ended(app, AppResult.Failed(why())) }

    override fun cancel(workId: String) = false

    override suspend fun remove(packageName: String): RemoveResult = RemoveResult.Failed(why())

    override suspend fun giveUp(app: SavedApp) = false

    override suspend fun goOn(workId: String, app: SavedApp): AppResult? = null
}
