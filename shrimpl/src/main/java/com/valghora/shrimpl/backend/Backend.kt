package com.valghora.shrimpl.backend

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.MIN_KEY_PASSWORD
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstalledApps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * A way to have web apps (docs/SHRIMPL_SPEC.md R4.6): installed ones, which a [BuildingBackend] makes, or a window of
 * Shrimpl's own (R16). It opens its apps and says what they can do, so that Shrimpl's screens don't have to know how
 * they work.
 */
interface Backend {
    val ref: BackendRef

    /** How the pages offer it for a new app (R3.3); null for one that can't make any. */
    val card: BackendCard?

    /** Whether its apps can have [option]; the pages turn one off that they can't (R3.3). */
    fun supports(option: AppOption): Boolean = true

    /** Whether [record]'s app was made by an older version of what makes it now, so that it has an update (R11.4). */
    fun hasUpdate(record: WebAppRecord): Boolean

    /** The key it signs its apps with, which the user can export and import (R5.2); null for one that signs nothing. */
    val key: BackendKey?

    /** Opens the app of [record] from the screen [context]; false when it isn't there. */
    fun open(context: Context, record: WebAppRecord): Boolean
}

/** What a backend's card says and shows where the user picks how an app opens (docs/SHRIMPL_SPEC.md R3.3). */
class BackendCard(@StringRes val name: Int, @StringRes val detail: Int, @DrawableRes val icon: Int)

/**
 * What makes and installs web apps (docs/SHRIMPL_SPEC.md R4.6): a plugin, or the one included in Shrimpl, which its
 * screens can't tell apart. Shrimpl keeps the records, draws the icons and looks on the device for what is installed;
 * a backend does the work and says how it goes.
 */
interface BuildingBackend : Backend {
    /** The version of the template it builds from; an app built from an older one has an update (R11.4). */
    val templateVersion: Int

    override val key: BackendKey

    override fun hasUpdate(record: WebAppRecord) = record.updateAvailable(templateVersion)

    override fun open(context: Context, record: WebAppRecord) = InstalledApps.open(context, record.packageName)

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

/** The signing key of a [BuildingBackend] (docs/SHRIMPL_SPEC.md R5). All calls can be slow: off the main thread. */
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

/**
 * The backends there are (docs/SHRIMPL_SPEC.md R4.6): the one that builds apps, if this Shrimpl has one (R12.8), then Shrimpl's
 * own windows (R16), and which one each web app belongs to.
 */
class Backends(builder: BuildingBackend?, windows: Backend, private val missing: () -> String) {
    /** Every backend, in the order the pages offer them; a new app starts with the first. */
    val all: List<Backend> = listOfNotNull(builder, windows)

    /** What builds new apps, or null in a Shrimpl that builds none. */
    val builder: BuildingBackend? = builder

    /** The one [record]'s app belongs to. */
    fun of(record: WebAppRecord): Backend = of(record.backend)

    /** The backend [ref], or, when this Shrimpl doesn't have it, one that fails every piece of work with [missing]'s text. */
    fun of(ref: BackendRef): Backend = all.firstOrNull { it.ref == ref } ?: MissingBackend(ref, missing)

    /** What builds the apps of [ref] again, or [of]'s stand-in for one that isn't there or builds nothing. */
    fun builder(ref: BackendRef): BuildingBackend = of(ref) as? BuildingBackend ?: MissingBackend(ref, missing)

    /** Whether the apps of [ref] are installed on the device, rather than windows of Shrimpl's. */
    fun installs(ref: BackendRef): Boolean = of(ref) is BuildingBackend

    /** What is known of the key of each backend that has one. Slow: off the main thread. */
    fun keys(): Map<BackendRef, SigningKeyCheck> = all.mapNotNull { backend -> backend.key?.let { backend.ref to it.check() } }.toMap()
}

/**
 * Stands in for a backend this Shrimpl doesn't have, such as the APK builder's in a store's build without it (R12.8): its
 * apps have no update or Fix, and work asked of it ends with [why].
 */
private data class MissingBackend(override val ref: BackendRef, private val why: () -> String) : BuildingBackend {
    override val templateVersion = 0
    override val card: BackendCard? = null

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
