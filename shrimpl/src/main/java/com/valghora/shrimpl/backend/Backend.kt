package com.valghora.shrimpl.backend

import android.content.Context
import android.content.res.Resources
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstalledApps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/** A text of a backend's, which can come from a plugin, so it isn't a number of Shrimpl's own. */
typealias Wording = (Resources) -> String

/**
 * A way to have web apps (docs/SHRIMPL_SPEC.md R4.6): a [BuildingBackend] builds them, a [DirectBackend] has nothing to build. It
 * opens its apps and says what they can do, so that Shrimpl's screens don't have to know how they work, nor ask which one it is.
 */
interface Backend {
    val ref: BackendRef

    /** Whether each of its apps is an app on the device, which can be missing there, and not only in Shrimpl's list. */
    val installsApps: Boolean

    /** Whether its apps can open a site on the local network (R16.7). */
    val opensLocalNetwork: Boolean get() = true

    /** Why it can't make or open an app now, or null when it can. */
    suspend fun problem(): Wording? = null

    /** How the pages offer it for a new app (R3.3); null for one that can't make any. */
    val card: BackendCard?

    /** Whether its apps can have [option]; the pages turn one off that they can't (R3.3). */
    fun supports(option: AppOption): Boolean = true

    /** Whether [record]'s app was made by an older version of what makes it now, so that it has an update (R11.4). */
    fun hasUpdate(record: WebAppRecord): Boolean = false

    /** Why its apps can only be opened, edited and removed now: it is a plugin that Shrimpl can't use (R17.10). Null for one that is there. */
    val away: Away? get() = null

    /** The key it signs its apps with; null for one that signs nothing. */
    val key: BackendKey? get() = null

    /** Opens the app of [record] from the screen [context]; false when it isn't there. */
    fun open(context: Context, record: WebAppRecord): Boolean
}

/** What a backend's card says and shows where the user picks how an app opens (docs/SHRIMPL_SPEC.md R3.3). */
class BackendCard(val name: Wording, val detail: Wording, val icon: CardIcon)

/** What a [BackendCard] can show. A value, as the backend can be in another app. */
enum class CardIcon { DEVICE, WINDOW }

/**
 * The plugin [name], which made apps that are in the list, can't be used now ([why], docs/SHRIMPL_SPEC.md R17.10). [keyCopied]: the user has a copy
 * of the key it signed them with, as far as it said.
 */
data class Away(val packageName: String, val name: String, val why: Why, val keyCopied: Boolean = false) {
    enum class Why {
        /** It isn't on the device. */
        GONE,

        /** It is, and waits for the user to allow it, or what is new in it. */
        NOT_ALLOWED,

        /** The user has taken back that they allowed it. */
        STOPPED,

        /** It needs a newer Shrimpl. */
        TOO_NEW,
    }

    /** Why nothing that needs it works. */
    val sentence: Wording = {
        it.getString(
            when (why) {
                Why.GONE -> R.string.plugin_gone
                Why.NOT_ALLOWED, Why.STOPPED -> R.string.plugin_not_allowed
                Why.TOO_NEW -> R.string.plugin_needs_newer
            },
            name,
        )
    }
}

/**
 * A backend with nothing to build (docs/SHRIMPL_SPEC.md R4.6), such as Shrimpl's own windows: an app is there, and has its settings,
 * once its record is saved. [DirectApps] keeps the records and tells it.
 */
interface DirectBackend : Backend {
    /** [record], about to be saved for an app of this backend's, with what else it has to keep. */
    fun prepared(record: WebAppRecord): WebAppRecord = record

    /** [record] was saved. */
    suspend fun saved(record: WebAppRecord, how: SavedAs)

    /**
     * What to do as the app of [record] becomes another backend's (R2.3): this comes before the new record is saved, and can still
     * stop it with an IOException. What it returns is for when it is saved.
     */
    fun leaving(record: WebAppRecord): () -> Unit = {}

    /**
     * Removes the app of [record] with its data (R16.6). [forget] takes it off the list, once the rest is sure to follow. False when
     * some of the data goes later. Throws an IOException, with the app as it was, when it can't.
     */
    suspend fun remove(record: WebAppRecord, forget: suspend () -> Unit): Boolean

    /** Whether its apps can have a shortcut now (R16.8). */
    suspend fun takesShortcuts(): Boolean = false

    /** Has Android ask the user to add [record]'s shortcut. */
    fun askForShortcut(record: WebAppRecord) = Unit
}

/**
 * What makes and installs web apps (docs/SHRIMPL_SPEC.md R4.6): a plugin, or the one included in Shrimpl, which its
 * screens can't tell apart. Shrimpl keeps the records, draws the icons and looks on the device for what is installed;
 * a backend does the work and says how it goes.
 */
interface BuildingBackend : Backend {
    /** The version of the template it builds from; an app built from an older one has an update (R11.4). */
    val templateVersion: Int

    override val key: BackendKey

    override val installsApps: Boolean get() = true

    /** Whether Android asks the user about every install, so that many apps at once are many questions (R2.4). */
    val asksEachTime: Boolean

    override fun hasUpdate(record: WebAppRecord) = record.updateAvailable(templateVersion)

    override fun open(context: Context, record: WebAppRecord) = InstalledApps.open(context, record.packageName)

    /** What the build sheet says while it works, such as who does (R3.4); null for nothing. */
    val note: Wording? get() = null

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

    /** Whether the user is known to have a copy of it, so that nothing reminds them to make one (R5.3). */
    val isCopied: Boolean

    /** Whether an app on the device showed that [fingerprint] is true. A certificate can be read from any app, so anybody can name it. */
    val isProven: Boolean get() = true

    /** The app that keeps it, and with which it goes. */
    val keptBy: Wording

    /** [fingerprint] as a check, which a damaged key leaves unknown rather than failing. */
    fun check(): SigningKeyCheck = try {
        SigningKeyCheck.Read(fingerprint())
    } catch (_: KeyUnreadableException) {
        SigningKeyCheck.Unknown
    }
}

/** A signing key can't be read. */
class KeyUnreadableException(cause: Exception) : Exception(cause.message, cause)

/** A signing key as a screen knows it: not read, or not readable, or read ([fingerprint] null when there is none yet). */
sealed interface SigningKeyCheck {
    data object Unknown : SigningKeyCheck

    data class Read(val fingerprint: String?) : SigningKeyCheck
}

/**
 * The backends there are (docs/SHRIMPL_SPEC.md R4.6), and which one each web app belongs to. [included] are Shrimpl's own, in the
 * order the pages offer them; the plugins of [replaced], by package name, do what one of these does already, so their apps are that one's
 * (R17.11). An app of one that isn't there, but for one on the device, says [unknown] when it is opened, and a build that needs one ends with [missing]'s text.
 */
class Backends(
    private val included: List<Backend>,
    private val unknown: Wording,
    val replaced: Map<String, BackendRef> = emptyMap(),
    private val missing: (Wording?) -> String,
) {
    private val _plugins = MutableStateFlow(Plugged())

    /** The plugins that are there, and by package name why others aren't. */
    private data class Plugged(val backends: List<Backend> = emptyList(), val away: Map<String, Away> = emptyMap())

    /** The plugins' (R17), which come and go while Shrimpl runs. */
    val plugins: List<Backend> get() = _plugins.value.backends

    /** By package name, why the plugins that can't be used aren't among them. */
    val away: Map<String, Away> get() = _plugins.value.away

    /** The plugins are [backends] from now on, and those of [away], by package name, can't be used. */
    fun plug(backends: List<Backend>, away: Map<String, Away> = emptyMap()) {
        _plugins.value = Plugged(backends, away)
    }

    /** Every backend, in the order the pages offer them; a new app starts with the first. */
    val all: List<Backend> get() = included + plugins

    /** Another value each time [all] changes, or what is known of a plugin that can't be used. */
    val changes: Flow<Any> = _plugins

    /** What builds new apps, or null in a Shrimpl that builds none (R12.8). */
    val builder: BuildingBackend? get() = all.firstNotNullOfOrNull { it as? BuildingBackend }

    /** The builder whose key the user has no copy of, as far as is known (R5.3), or else [builder]. */
    val toBackUp: BuildingBackend? get() = all.filterIsInstance<BuildingBackend>().firstOrNull { !it.key.isCopied } ?: builder

    /** [ref], or the included one that does its work here. */
    fun current(ref: BackendRef): BackendRef = replaced[ref.packageName] ?: ref

    /** Whether this Shrimpl has the backend [ref]. */
    fun has(ref: BackendRef) = all.any { it.ref == ref }

    /**
     * The one [record]'s app belongs to, or its stand-in when this Shrimpl doesn't have it: the app stays in the list, to edit and to remove.
     * One that was built is an app on the device all the same, which opens without its builder, and keeps its key and what waits.
     */
    fun of(record: WebAppRecord): Backend = when {
        has(record.backend) || record.signerFingerprint.isEmpty() -> of(record.backend)
        else -> missingBuilder(record.backend)
    }

    private fun missingBuilder(ref: BackendRef) = MissingBuilder(ref, awayOf(ref), missing)

    private fun awayOf(ref: BackendRef) = away[ref.packageName]

    /** The backend [ref], or a stand-in when this Shrimpl doesn't have it. */
    fun of(ref: BackendRef): Backend =
        all.firstOrNull { it.ref == ref } ?: if (ref == BackendRef.APK_BUILDER || ref.plugin != null) missingBuilder(ref) else MissingBackend(ref, unknown)

    /** What builds the apps of [ref], or a stand-in that fails every piece of work, for one that isn't there or builds nothing. */
    fun builder(ref: BackendRef): BuildingBackend = of(ref) as? BuildingBackend ?: missingBuilder(ref)

    /**
     * The builder that signs with the certificate [fingerprint] now, or null. One that only says so counts where that [settles] it and no other one
     * does. Slow: off the main thread.
     */
    fun signing(fingerprint: String, settles: Boolean = false): BuildingBackend? {
        val its = all.filterIsInstance<BuildingBackend>().filter { it.key.check() == SigningKeyCheck.Read(fingerprint) }
        return its.firstOrNull { it.key.isProven } ?: its.singleOrNull()?.takeIf { settles }
    }

    /** What is known of the key of each backend that has one. Slow: off the main thread. */
    fun keys(): Map<BackendRef, SigningKeyCheck> = all.mapNotNull { backend -> backend.key?.let { backend.ref to it.check() } }.toMap()
}

/** Why a [DirectBackend] is told that a record was saved. */
enum class SavedAs {
    /** The user made the app, or it was another backend's until now. */
    NEW,

    /** A restore added it, maybe among many: nothing may ask the user anything now (docs/SHRIMPL_SPEC.md R11.12). */
    RESTORED,

    /** An app of the backend's changed. */
    CHANGED,
}

/** Stands in for a backend this Shrimpl doesn't have, such as a plugin that was uninstalled, for the apps it had. */
private data class MissingBackend(override val ref: BackendRef, private val why: Wording) : DirectBackend {
    override val installsApps = false
    override val card: BackendCard? = null

    override suspend fun problem() = why

    override fun open(context: Context, record: WebAppRecord) = false

    override suspend fun saved(record: WebAppRecord, how: SavedAs) = Unit

    override suspend fun remove(record: WebAppRecord, forget: suspend () -> Unit): Boolean {
        forget()
        return true
    }
}

/**
 * Stands in for a builder this Shrimpl can't use, such as the APK Builder in a store's build without it (R12.8) or a plugin that is [away]: work asked
 * of it ends with [missing]'s text.
 */
private data class MissingBuilder(override val ref: BackendRef, override val away: Away?, private val missing: (Wording?) -> String) : BuildingBackend {
    override val templateVersion = 0
    override val asksEachTime = false

    // Only for the page of an app that it made.
    override val card = away?.let { its -> BackendCard({ it.getString(R.string.open_as_native) }, { it.getString(R.string.open_as_missing_detail, its.name) }, CardIcon.DEVICE) }

    override val key = object : BackendKey {
        override val isCopied = false
        override val keptBy: Wording = { away?.name.orEmpty() }

        override fun fingerprint(): String? = throw KeyUnreadableException(IllegalStateException("No backend $ref"))
    }

    private val why get() = missing(away?.sentence)

    override fun asking(workId: String): Flow<Boolean> = flowOf(false)

    override fun agreed(workId: String): Flow<Boolean> = flowOf(false)

    override fun showQuestion(workId: String) = Unit

    override fun signerForBuild() = ""

    override suspend fun run(work: BackendWork, observer: WorkObserver) =
        work.apps.indices.forEach { app -> if (observer.next(app) != null) observer.ended(app, AppResult.Failed(why)) }

    override fun cancel(workId: String) = false

    override suspend fun remove(packageName: String): RemoveResult = RemoveResult.Failed(why)

    override suspend fun giveUp(app: SavedApp) = false

    override suspend fun goOn(workId: String, app: SavedApp): AppResult? = null
}
