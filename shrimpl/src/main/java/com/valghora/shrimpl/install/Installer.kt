package com.valghora.shrimpl.install

import com.valghora.shrimpl.data.InstallMethod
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
    data class Failure(val message: String, val methodUnavailable: Boolean = false) : InstallResult
}

/** One way to install and uninstall web apps (R1.4, R6.1): the system installer, Shevery or root. */
interface Installer {
    val method: InstallMethod

    /** Whether this method can be used now (Shevery running and permitted, root granted). */
    suspend fun availability(): Availability

    /** Installs or updates [apk]; the system installer may wait for the user to confirm (R6.5). */
    suspend fun install(apk: File): InstallResult

    /** Uninstalls [packageName] with this method; the system installer shows its own dialog (R6.4). */
    suspend fun uninstall(packageName: String): InstallResult

    /** Whether this method's access is already granted, so Settings shows it without asking (R6.2). */
    fun grantedWithoutAsking(): Boolean = false

    /** Asks for this method's access (the root manager's prompt, Shevery's dialog); whether it was granted. */
    suspend fun requestAccess(): Boolean = availability() == Availability.AVAILABLE
}
