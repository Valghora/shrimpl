package com.valghora.shrimpl.core.backend

import com.valghora.shrimpl.core.icons.IconSet
import com.valghora.shrimpl.core.profile.Profile

/**
 * What a backend is asked to do (docs/SHRIMPL_SPEC.md R4.6): the [apps] of one build, Update all or Fix all, in order.
 * [id] is Shrimpl's, and names the work for as long as anything is left of it (R11.13). [systemInstaller]: the user
 * chose the system installer for this work instead of the method in Settings (R6.2).
 */
class BackendWork(val id: String, val apps: List<App>, val systemInstaller: Boolean = false) {
    /** One app; [removeFirst] for Fix (R11.7): its installed copy has to go before it is built. */
    class App(val packageName: String, val removeFirst: Boolean)
}

/**
 * What one app is made of. [entries] are files for its `assets/shrimpl/` folder, by path in the APK (R11.6), and [icons]
 * draws its icon, the step a build begins with (R3.4).
 */
class AppContents(
    val profile: Profile,
    val buildNumber: Int,
    val entries: Map<String, ByteArray>,
    val icons: suspend () -> IconSet,
)

/** The fewest characters of the password that protects a signing key's backup (docs/SHRIMPL_SPEC.md R5.2). */
const val MIN_KEY_PASSWORD = 8

/** The steps of a build, in order (docs/SHRIMPL_SPEC.md R3.4). */
enum class BuildStage { RENDERING_ICON, BUILDING, SIGNING, VERIFYING, INSTALLING }

/** How the work on one app ended. */
sealed interface AppResult {
    /** Installed, signed with the certificate [signerFingerprint] and made from the template [templateVersion]. */
    data class Installed(val templateVersion: Int, val signerFingerprint: String) : AppResult

    /** The user turned its install or uninstall down (R6.5), which ends the work. */
    data object Cancelled : AppResult

    /** Android's "Install unknown apps" is missing (R6.3), which ends the work too. */
    data object NeedsPermission : AppResult

    /**
     * [methodUnavailable]: the install method stopped working, so the system installer is worth offering (R6.2).
     * [otherKey]: the installed copy is signed with another key, so Android refused the update (R3.4).
     */
    data class Failed(val message: String, val methodUnavailable: Boolean = false, val otherKey: Boolean = false) : AppResult
}

/** How an uninstall ended. */
sealed interface RemoveResult {
    data object Removed : RemoveResult

    /** The user turned it down. */
    data object Kept : RemoveResult

    data class Failed(val message: String) : RemoveResult
}

/**
 * What a backend tells about its [BackendWork] while it does it; `app` is the app's place in the work's list. For each
 * app [next] comes first and [ended] last, once, unless [next] gave nothing to build. An app may be asked for before the one before it has ended. [building]
 * can be called from any thread, the rest from the work's own coroutine.
 */
interface WorkObserver {
    /**
     * The turn of [app] has come: what to build, or null when there is nothing to build and nothing more to say of the app,
     * also because what it is built from can't be read or written down. Asked only now, as an app's settings can change
     * while the ones before it are built.
     */
    suspend fun next(app: Int): AppContents?

    /** [app]'s installed copy is gone (R11.7). */
    fun removed(app: Int)

    /** [app] has come to [stage]. */
    fun building(app: Int, stage: BuildStage)

    /** [app]'s install is about to be handed to Android, in its install session [session]; not every install method has one. */
    suspend fun installing(app: Int, session: Int)

    /** The work on [app] ended. */
    suspend fun ended(app: Int, result: AppResult)
}
