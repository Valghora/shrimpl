package com.valghora.shrimpl.build

import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord

/** What the build sheet shows (docs/SHRIMPL_SPEC.md R3.4). */
sealed interface BuildState {
    /**
     * Building [name], as a new app, an update or a reinstall ([kind]). [batch]: the Update all or
     * Fix all it is part of; null for a single build. [uninstalling]: for Fix (R11.7), whether
     * the old copy is still being uninstalled (true) or already is (false); null without that step.
     * [waitingForUser]: installing or uninstalling, and the system is waiting for the user to
     * confirm (R6.5). [cancelling]: the user no longer waits, and Android hasn't said yet what came of it.
     * [agreed]: the user has agreed to the install and Android works on it, so no screen of Android's is open that could
     * cancel it instead.
     */
    data class Running(
        val stage: BuildStage,
        val name: String,
        val kind: BuildKind,
        val batch: Batch? = null,
        val uninstalling: Boolean? = null,
        val waitingForUser: Boolean = false,
        val cancelling: Boolean = false,
        val agreed: Boolean = false,
        /** What to say of who works on it ([com.valghora.shrimpl.backend.BuildingBackend.note]). */
        val note: Wording? = null,
    ) : BuildState {
        /** The system's own screen is in charge: installing, or uninstalling for Fix. */
        val withSystem: Boolean get() = stage == BuildStage.INSTALLING || uninstalling == true
    }

    /** One app is installed: made, updated or installed again ([kind]), or [fixed] (R11.7). */
    data class Done(val record: WebAppRecord, val kind: BuildKind, val fixed: Boolean = false) : BuildState

    /** Update all or Fix all ended, or was stopped: what became of each app. */
    data class BatchDone(val batch: Batch) : BuildState {
        /** As in [Failed]. */
        val offerSystemInstaller: Boolean get() = batch.apps.any { (it.result as? BatchApp.Result.Failed)?.methodUnavailable == true }
    }

    /** The system installer needs "Install unknown apps" for Shrimpl (R6.3). */
    data object NeedsUnknownSources : BuildState

    /**
     * One app wasn't built: [message] is why, or null when Fix was cancelled once it had uninstalled the app, or
     * when Shrimpl's process ended during the build ([interrupted], R11.13).
     * [offerSystemInstaller]: Shevery or root stopped working; the system installer can do this one (R6.2).
     * [otherKey]: the installed copy is signed with another key, which trying again can't get past
     * (R3.4); [canFix]: Shrimpl has the app's record, so Fix (R11.7) can uninstall and rebuild it.
     * [uninstalled]: Fix has uninstalled the app, or found it gone, and it isn't back.
     */
    data class Failed(
        val message: String?,
        val offerSystemInstaller: Boolean = false,
        val otherKey: Boolean = false,
        val canFix: Boolean = false,
        val uninstalled: Boolean = false,
        /** The app's name. */
        val name: String? = null,
        val interrupted: Boolean = false,
        /** It was a Migrate (R11.14) that uninstalled the app, not a Fix. */
        val migrating: Boolean = false,
        /** The plugin whose key it is about, with [otherKey]; null for the builder in Shrimpl. */
        val plugin: BackendRef? = null,
    ) : BuildState
}

/** What a build does: makes a new app, updates an installed one, or installs a known one again. */
enum class BuildKind { CREATE, UPDATE, REINSTALL }

/** The [apps] of an Update all, or of a Fix all ([fixing]), in the order they are built (docs/SHRIMPL_SPEC.md R2.4). */
data class Batch(val apps: List<BatchApp>, val fixing: Boolean = false) {
    /** How many are updated or fixed so far. */
    val done: Int get() = apps.count { it.result == BatchApp.Result.Done }
}

/** An app of a [Batch] and what has come of it so far. [uninstalled]: Fix has uninstalled it, or found it gone, and it isn't back (R11.7). */
data class BatchApp(val name: String, val packageName: String, val result: Result = Result.Waiting, val uninstalled: Boolean = false) {
    sealed interface Result {
        /** Its turn hasn't come; once the batch has ended, it never did. */
        data object Waiting : Result

        /** It is the one [BuildState.Running] is about. */
        data object Building : Result

        data object Done : Result

        /** The user turned its install or uninstall down, or cancelled its build, which stopped the batch. */
        data object Cancelled : Result

        /**
         * [otherKey] is [BuildState.Failed.otherKey], and [methodUnavailable] its [BuildState.Failed.offerSystemInstaller].
         * [why] is null when Shrimpl's process ended during the build (R11.13).
         */
        data class Failed(val why: String?, val otherKey: Boolean = false, val methodUnavailable: Boolean = false) : Result
    }

    /** Whether building it again can work: not while it is done, nor when only Fix would help (R3.4). */
    val canTryAgain: Boolean get() = result != Result.Done && (result as? Result.Failed)?.otherKey != true
}

/** What the buttons of the build sheet ([BuildSheet]) do. */
interface BuildActions {
    /**
     * Stops a build before it is handed to the installer, or, while the system installer waits for
     * the user, cancels that install (R6.5). One app alone ends with nothing to show, unless Fix has
     * uninstalled it, Update all and Fix all with what became of each app.
     */
    fun cancel()

    /** Brings back the system installer's confirmation screen the user left unfinished (R6.5). */
    fun showInstaller()

    /**
     * Try again: builds what can still be built, the app that failed or those of an Update all or Fix all that aren't
     * done, [withSystemInstaller] or as before. After "Install unknown apps" it goes on where the run stopped.
     */
    fun retry(withSystemInstaller: Boolean = false)

    /** Fix (R11.7) for the app whose update Android refused as signed with another key (R3.4). */
    fun fixFailed()

    /** Closes the build sheet once nothing is running; a running build keeps it. */
    fun dismiss()
}
