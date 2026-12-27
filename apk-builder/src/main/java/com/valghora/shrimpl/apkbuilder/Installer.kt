package com.valghora.shrimpl.apkbuilder

import java.io.File

/** Whether an install method can be used right now (docs/SHRIMPL_SPEC.md R6.2). */
enum class Availability {
    AVAILABLE,

    /** Shevery is running but hasn't granted Shrimpl permission yet. */
    NEEDS_PERMISSION,
    UNAVAILABLE,
}

/** How an install or uninstall ended. */
sealed interface InstallResult {
    data object Success : InstallResult

    /** Session installs need "Install unknown apps" for Shrimpl first (R6.3). */
    data object NeedsUnknownSources : InstallResult

    /** The user turned down the system installer's confirmation, or stopped waiting for it (R6.5). */
    data object Cancelled : InstallResult

    /** [methodUnavailable]: Shevery stopped or root was denied, so the system installer is worth offering (R6.2). */
    data class Failure(val message: String, val methodUnavailable: Boolean = false) : InstallResult {
        /**
         * Android refused the update because the installed copy is signed with another key (R3.4):
         * every installer passes on the package manager's code, which only this case uses.
         */
        val otherKey: Boolean get() = OTHER_KEY_CODE in message
    }
}

/** The package manager's code for an update signed with a key that differs from the installed app's. */
private const val OTHER_KEY_CODE = "INSTALL_FAILED_UPDATE_INCOMPATIBLE"

/** One way to install and uninstall web apps (R1.4, R6.1): the system installer, Shevery or root. */
interface Installer {
    /** Whether this method can be used now (Shevery running and permitted, root granted). */
    suspend fun availability(): Availability

    /** Whether Android's "Install unknown apps" is missing for Shrimpl (R6.3), which only the system installer needs. */
    fun needsUnknownSources(): Boolean = false

    /** Installs or updates [apk]; the system installer may wait for the user to confirm (R6.5), a question of [work]'s. */
    suspend fun install(apk: File, work: String? = null, onSession: suspend (Int) -> Unit = {}): InstallResult

    /** Uninstalls [packageName] with this method; the system installer shows its own dialog (R6.4), a question of [work]'s. */
    suspend fun uninstall(packageName: String, work: String? = null): InstallResult

    /** Whether this method's access is already granted, so Settings shows it without asking (R6.2). */
    fun grantedWithoutAsking(): Boolean = false

    /** Asks for this method's access (the root manager's prompt, Shevery's dialog); whether it was granted. */
    suspend fun requestAccess(): Boolean = availability() == Availability.AVAILABLE
}
